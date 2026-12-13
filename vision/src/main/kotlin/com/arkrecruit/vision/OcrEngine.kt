package com.arkrecruit.vision

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * ML Kit 中文 OCR 封装。
 *
 * 关键点（继承参考项目 TagFinder 用崩溃换来的教训）：
 *  1. bundled 中文模型（text-recognition-chinese），完全离线，不需要 Google 服务框架；
 *  2. 识别回调显式用直接执行的 executor，不依赖主线程 Looper —— 主线程卡住时
 *     回调不会推迟，后台调用方不会白等；
 *  3. await 结束（成功或失败）之前绝不 recycle Bitmap —— 超时只代表「不等了」，
 *     ML Kit 仍可能在 native 层读这块内存，recycle 会 SIGSEGV。
 *     用 suspend 协程封装后，只有 process 回调回来函数才返回，调用方之后回收是安全的；
 *  4. 文本行之间用 '\n' 分隔 —— 相邻两行直接拼接会把「近战」「位移」合成
 *     「近战位移」，下游 contains 出假阳性「近战位」。
 */
class OcrEngine : Closeable {

    /** 一行识别文本及其在源图中的位置 */
    data class OcrLine(
        val text: String,
        /** 在传入 Bitmap 坐标系下的包围盒；ML Kit 偶发不给框时为 null */
        val box: Rect?,
    )

    data class OcrOutput(
        val lines: List<OcrLine>,
        /** 全部行用 '\n' 拼接的文本（保持行分隔，防跨行拼接假阳性） */
        val joinedText: String,
    )

    private val recognizer = TextRecognition.getClient(
        ChineseTextRecognizerOptions.Builder().build()
    )

    /**
     * 对整图做 OCR。挂起直到 ML Kit 回调结束 —— 返回后传入的 bitmap 才可安全回收。
     *
     * 调用方若要限时，用 [recognizeAttempt] —— 裸 recognize() 没有超时，
     * ML Kit 回调一旦丢失会永久挂起（参考项目 v2.9 用真实事故换来的教训）。
     */
    suspend fun recognize(bitmap: Bitmap, rotationDegrees: Int = 0): OcrOutput {
        val image = InputImage.fromBitmap(bitmap, rotationDegrees)
        val result = suspendCancellableCoroutine<Text> { cont ->
            recognizer.process(image)
                .addOnSuccessListener(DIRECT_EXECUTOR) { cont.resume(it) }
                .addOnFailureListener(DIRECT_EXECUTOR) { cont.resumeWithException(it) }
        }
        return extract(result)
    }

    /** 一次限时 OCR 尝试的结果 */
    data class Attempt(
        /** 回调正常结束时的识别结果；超时或失败为 null */
        val output: OcrOutput?,
        /** true = ML Kit 在限时内没有回调。此时它仍可能在 native 层读传入的 bitmap —— 不可回收 */
        val timedOut: Boolean,
        /** 失败/超时/内部异常的原因描述（对应参考实现的 lastFailure），成功为 null */
        val failure: String?,
    )

    /**
     * 限时 OCR 尝试 —— 对齐参考实现 ocr() 的 latch.await(timeoutMs) 语义。
     *
     * 与参考的三条对应关系：
     *  1. 超时（回调不来）→ 返回 timedOut=true，传入 bitmap 视为「可能仍在被 native 读」，
     *     调用方不得 recycle，交 GC；
     *  2. ML Kit 失败回调 → output=null、timedOut=false（回调已结束，回收安全）、failure 带原因；
     *  3. process() 本身抛异常（参考的 catch Throwable）→ 同样容错为 failure，不炸穿流水线。
     *
     * 协程取消不是失败：CancellationException 照常向上传播（此时 bitmap 同样不可回收）。
     */
    suspend fun recognizeAttempt(
        bitmap: Bitmap,
        timeoutMs: Long,
        rotationDegrees: Int = 0,
    ): Attempt {
        if (timeoutMs <= 0) return Attempt(null, timedOut = true, failure = "OCR 超时(${timeoutMs}ms)")
        val image = InputImage.fromBitmap(bitmap, rotationDegrees)
        var failure: String? = null
        val result: Text? = try {
            withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine<Text?> { cont ->
                    // 关键安全区分（审查发现）：process() 一旦返回 Task，native 推理已在途，
                    // 此后注册监听器链上若抛异常，任务仍在跑、仍可能读 bitmap ——
                    // 绝不能按「失败=回调已结束=回收安全」分类，否则调用方 recycle 即 SIGSEGV。
                    // 所以：提交前的异常 = 失败（未提交，回收安全）；
                    //       提交后的任何异常 = 按超时同类的「状态未知」处理（不可回收）。
                    val task = try {
                        recognizer.process(image)
                    } catch (t: Throwable) {
                        failure = t.javaClass.simpleName + ": " + t.message
                        cont.resume(null)
                        return@suspendCancellableCoroutine
                    }
                    try {
                        task.addOnSuccessListener(DIRECT_EXECUTOR) { cont.resume(it) }
                            .addOnFailureListener(DIRECT_EXECUTOR) { e ->
                                failure = e.javaClass.simpleName + ": " + e.message
                                cont.resume(null)
                            }
                    } catch (_: Throwable) {
                        // 任务已在途但监听器没挂上：结果永远回不来。
                        // 不 resume、不设 failure —— 让 withTimeoutOrNull 按超时收尾
                        // （result==null 且 failure==null → timedOut=true，回收不安全），
                        // 这正是本场景的正确分类。
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            // 兜底容错：任何意外都不允许炸穿调用方流水线
            return Attempt(null, timedOut = false, failure = t.javaClass.simpleName + ": " + t.message)
        }
        if (result == null) {
            return if (failure != null) {
                // 失败回调/提交异常：回调路径已结束，传入 bitmap 回收安全
                Attempt(null, timedOut = false, failure = failure)
            } else {
                // 没有失败原因却返回 null = 超时取消：native 可能仍在读，bitmap 不可回收
                Attempt(null, timedOut = true, failure = "OCR 超时(${timeoutMs}ms)")
            }
        }
        return Attempt(extract(result), timedOut = false, failure = null)
    }

    /** 从 ML Kit 结果中提取行，行间以 '\n' 分隔 */
    private fun extract(result: Text): OcrOutput {
        val lines = ArrayList<OcrLine>()
        val sb = StringBuilder()
        for (block in result.textBlocks) {
            if (sb.isNotEmpty()) sb.append('\n')
            for (line in block.lines) {
                if (sb.isNotEmpty() && sb.last() != '\n') sb.append('\n')
                sb.append(line.text)
                val box = line.boundingBox?.let { Rect(it) }
                lines.add(OcrLine(line.text, box))
            }
        }
        return OcrOutput(lines, sb.toString())
    }

    override fun close() {
        recognizer.close()
    }

    companion object {
        /** 直接在当前线程（ML Kit 的回调线程）执行，不绕主线程 */
        private val DIRECT_EXECUTOR = java.util.concurrent.Executor { it.run() }

        /**
         * 「深底白字 → 黑字白底」反色增强。
         *
         * 公招标签是「深灰底 + 白字」，ML Kit 对这类低对比小字的识别率明显
         * 低于「白底黑字」。做三件事：转灰度、对比度拉伸、反色。
         * 批量 getPixels/setPixels，不逐像素 getPixel（慢 100 倍）。
         */
        fun enhanceForOcr(src: Bitmap): Bitmap {
            val w = src.width
            val h = src.height
            val px = IntArray(w * h)
            src.getPixels(px, 0, w, 0, 0, w, h)

            // 第一遍：灰度 + 直方图极值
            var minL = 255
            var maxL = 0
            val lum = IntArray(px.size)
            for (i in px.indices) {
                val p = px[i]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val l = (r * 299 + g * 587 + b * 114) / 1000
                lum[i] = l
                if (l < minL) minL = l
                if (l > maxL) maxL = l
            }
            // 对比度拉伸到 [0,255] 后反色
            val span = maxOf(1, maxL - minL)
            for (i in px.indices) {
                var v = (lum[i] - minL) * 255 / span
                v = v.coerceIn(0, 255)
                v = 255 - v
                px[i] = 0xFF000000.toInt() or (v shl 16) or (v shl 8) or v
            }
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            out.setPixels(px, 0, w, 0, 0, w, h)
            return out
        }

        /** 等比缩放（filter=true），scale==1f 时直接返回原图 */
        fun scaled(src: Bitmap, scale: Float): Bitmap {
            if (scale == 1f) return src
            return Bitmap.createScaledBitmap(
                src,
                maxOf(1, (src.width * scale).toInt()),
                maxOf(1, (src.height * scale).toInt()),
                true,
            )
        }

        /** 限制最长边，返回（可能缩小的）位图；未缩放时返回原图本身 */
        fun downscaleToMaxDimension(src: Bitmap, maxDim: Int): Bitmap {
            val longest = maxOf(src.width, src.height)
            if (longest <= maxDim) return src
            val scale = maxDim.toFloat() / longest
            return scaled(src, scale)
        }
    }
}
