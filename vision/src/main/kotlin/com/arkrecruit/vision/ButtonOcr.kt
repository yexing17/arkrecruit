package com.arkrecruit.vision

import android.graphics.Bitmap
import com.arkrecruit.core.TagCorrector
import kotlinx.coroutines.CancellationException

/**
 * 单个标签 chip 的多尺度 OCR —— 移植参考项目 TagFinder.readButtonCandidates。
 *
 * 返回**候选列表**（按置信度从高到低），而不是单值：
 *   · 两个按钮归一化撞成同一标签时，全局分配（TagAssigner）需要次优候选纠错；
 *   · 只认出前 2 字被放错大时（快速复活→减速），候选列表让分配层有得选。
 *
 * 档位逻辑（与参考一致）：
 *   第一轮 2x/3x/1.5x/4x 原图 —— 只有「精确命中」才提前收工；
 *     靠纠错规则猜出来的（4 字被截成前缀）继续试更大倍率。
 *   第二轮 2x/3x 反色增强 —— 深底白字转白底黑字，对长标签更稳。
 *   第三轮 仍无候选但有原始文本 → plausibleTags 列出强相关候选交全局分配。
 *
 * 容错与超时（与参考 ocr() 对齐）：
 *   · 每次 OCR 限时 min(SLOT_TIMEOUT_MS, 剩余预算)，超时就放弃该档继续下一档；
 *   · 单次失败/异常只损失该档，绝不炸穿整条流水线；
 *   · 最近的失败原因记录在 [lastFailure]，整次识别为空时供 UI 诊断。
 *
 * 内存安全（参考项目 SIGSEGV 教训）：
 *   · 只有确认 ML Kit 回调结束（成功或失败）才回收中间 Bitmap；
 *   · 超时/取消的路径宁愿泄漏给 GC，绝不 recycle。
 */
class ButtonOcr(
    private val engine: OcrEngine,
    private val corrector: TagCorrector,
) {

    /** 最近一次 OCR 失败/超时的原因（参考实现的 lastFailure），诊断用 */
    @Volatile
    var lastFailure: String? = null
        private set

    fun clearFailure() {
        lastFailure = null
    }

    /** 流水线级 OCR（整屏兜底等）的失败原因也汇入同一诊断通道 */
    internal fun markFailure(failure: String) {
        lastFailure = failure
    }

    /** 单 chip 读取结果：候选 + 源图是否可能仍被 native 占用 */
    data class ChipRead(
        val candidates: List<String>,
        /** 本轮有超时 OCR 且其提交图可能是 src 本身的视图（crop == src）→ 调用方不得回收 src */
        val srcTainted: Boolean,
        /** 最佳候选（首元素）是否来自精确命中（OCR 原文就是合法标签）——
         *  多帧投票的平局裁决需要它：精确读出的证据强度远高于纠错猜测 */
        val bestIsExact: Boolean = false,
    )

    companion object {
        /**
         * 单档 OCR 限时（参考 SLOT_TIMEOUT_MS）。正常 0.5~1.5 秒即返回，6 秒已是异常。
         *
         * 为什么不是 3s（验证 workflow 字节码实证后回退）：ML Kit 文本识别的
         * 任务队列是进程级共享且严格串行 —— 一次 wedged 推理占满队列的全部
         * 自然时长，后续 chip 的推理全在排队，等待方的超时阈值改变不了止损
         * （超时被丢弃的推理照样占着 native 队列）。3s 对 wedge 无济于事，
         * 却会误杀慢设备上 3~6s 的正常推理（低端机首次冷推理带模型解压
         * 完全可能落进此区间）—— 净退化。
         */
        const val SLOT_TIMEOUT_MS = 6_000L
    }

    /**
     * @param src 整图
     * @param box chip 裁剪区域（已含安全留边）
     * @param deadlineMs 总预算截止时刻（SystemClock 域）
     * @param nowMs 当前时刻的提供者（便于测试；Android 端传 SystemClock::elapsedRealtime）
     */
    suspend fun readButtonCandidates(
        src: Bitmap,
        box: android.graphics.Rect,
        nowMs: () -> Long = android.os.SystemClock::elapsedRealtime,
        deadlineMs: Long,
    ): ChipRead {
        val out = ArrayList<String>()
        var firstRaw: String? = null
        var tainted = false

        // 本轮是否有过精确命中（其对应标签必为 out[0]）
        var exactHit = false

        fun finish(): ChipRead {
            // 精确命中即提前收工且排最前 —— 首候选是否精确命中等价于
            // 「首个候选对应一次精确命中」。out[0] 是精确标签的判定：
            // 精确命中路径 return 时它必在首位，纠错猜测路径不会产生精确命中标记。
            return ChipRead(out, tainted, bestIsExact = exactHit)
        }

        // 4 字标签在 2x 下容易截断，所以 3x/4x 也在主循环
        val plain = floatArrayOf(2f, 3f, 1.5f, 4f)
        for (s in plain) {
            val left = deadlineMs - nowMs()
            if (left < 600) return finish()
            val attempt = ocrScaled(src, box, s, enhance = false, timeoutMs = minOf(SLOT_TIMEOUT_MS, left))
            if (attempt.srcTainted) tainted = true
            val raw = attempt.text ?: continue
            if (firstRaw == null) firstRaw = raw

            val tag = corrector.normalize(raw)
            // 精确信用必须落在 normalize 命中的同一个标签上（审查确认修复）：
            // isExactTag 是「任意一行精确」，多行 OCR 时精确行和命中行可以不是
            // 同一行 —— 纠错产物会白得精确信用，真精确标签反而进不了候选。
            val exact = tag != null && corrector.hasExactLine(raw, tag)
            if (tag != null) {
                if (exact) {
                    // 精确命中的候选必须排到最前 ——
                    // 「医疗」会被纠错成「治疗」，而 3x 才给出真正的「医疗干员」，
                    // 先到先得会让正确的永远排在后面
                    out.remove(tag)
                    out.add(0, tag)
                    exactHit = true
                } else if (!out.contains(tag)) {
                    out.add(tag)
                }
            }

            // 只有真读到完整标签才停止重试；纠错猜出的继续试更大倍率。
            // 例外（审查确认修复）：短歧义标签（支援⊂支援机械、资深干员⊂高级资深干员）
            // 的 exact 可能是长标签右半被吃掉的残骸 —— exact 短路会把跨轮高度
            // 相关的误读强化成高置信错误共识。继续扫剩余倍率：真身是长标签时
            // 更大倍率有机会全长读出并抢占首位（exact 命中也排最前）。
            if (exact && tag !in corrector.ambiguousShortTags) return finish()
        }
        if (!out.isEmpty()) return finish()

        // 第二轮：反色增强（深底白字 → 白底黑字）
        val boost = floatArrayOf(2f, 3f)
        for (s in boost) {
            val left = deadlineMs - nowMs()
            if (left < 600) return finish()
            val attempt = ocrScaled(src, box, s, enhance = true, timeoutMs = minOf(SLOT_TIMEOUT_MS, left))
            if (attempt.srcTainted) tainted = true
            val raw = attempt.text ?: continue
            if (firstRaw == null) firstRaw = raw
            val tag = corrector.normalize(raw)
            if (tag != null) {
                if (corrector.hasExactLine(raw, tag) && tag !in corrector.ambiguousShortTags) {
                    out.remove(tag)
                    out.add(0, tag)
                    exactHit = true
                    return finish()
                }
                if (!out.contains(tag)) out.add(tag)
            }
        }
        if (!out.isEmpty()) return finish()

        // 第三轮：有原始文本但 normalize 判不出（残片）→ 列出强相关候选交全局分配
        if (firstRaw != null) {
            out.addAll(corrector.plausibleTags(firstRaw))
        }
        return finish()
    }

    private class ScaledOcr(
        val text: String?,
        val srcTainted: Boolean,
    )

    /** 裁剪 + 缩放 + （可选）反色增强后限时 OCR，拼接全部行文本（行间 '\n'） */
    private suspend fun ocrScaled(
        src: Bitmap,
        box: android.graphics.Rect,
        scale: Float,
        enhance: Boolean,
        timeoutMs: Long,
    ): ScaledOcr {
        // 裁剪区域必须收在图内；留边已由 safeCropRect 算好，这里不再二次扩张
        val l = box.left.coerceIn(0, src.width)
        val t = box.top.coerceIn(0, src.height)
        val r = box.right.coerceIn(0, src.width)
        val b = box.bottom.coerceIn(0, src.height)
        if (r - l < 8 || b - t < 8) return ScaledOcr(null, false)

        // submitted = 已把 bitmap 交给 ML Kit；done = 回调确认结束（成功/失败都算）。
        // 回收条件：!submitted || done —— 对齐参考实现的 finally 回收逻辑。
        var crop: Bitmap? = null
        var scaled: Bitmap? = null
        var processed: Bitmap? = null
        var submitted = false
        var done = false
        var cropIsSrc = false
        try {
            crop = Bitmap.createBitmap(src, l, t, r - l, b - t)
            // 区域等于整图时 createBitmap 直接返回 src 本身（不是副本）——
            // 此时「临时 Bitmap」就是调用方的图，超时也不能让调用方回收它
            cropIsSrc = crop === src
            val base = if (enhance) {
                processed = OcrEngine.enhanceForOcr(crop)
                processed!!
            } else {
                crop
            }
            scaled = if (scale == 1f) base else Bitmap.createScaledBitmap(
                base,
                maxOf(1, (base.width * scale).toInt()),
                maxOf(1, (base.height * scale).toInt()),
                true,
            )

            submitted = true
            val attempt = engine.recognizeAttempt(scaled, timeoutMs)
            done = !attempt.timedOut
            if (attempt.failure != null) lastFailure = attempt.failure
            val text = attempt.output?.joinedText?.ifEmpty { null }
            DebugLog.log(
                "chipOcr",
                "scale=$scale enhance=$enhance timeout=${timeoutMs}ms " +
                    (if (attempt.timedOut) "TIMEOUT" else if (attempt.failure != null) "FAIL(${attempt.failure})" else "ok") +
                    " raw=" + (text?.let { DebugLog.truncate(it.replace("\n", "⏎")) } ?: "null"),
            )
            // 超时且提交图就是 src 本身的视图 → 源图可能被 native 占用
            val tainted = attempt.timedOut && cropIsSrc
            return ScaledOcr(text, tainted)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            // 单档失败只损失该档（参考 catch (Throwable) 返回 null），原因留给诊断
            lastFailure = t.javaClass.simpleName + ": " + t.message
            return ScaledOcr(null, false)
        } finally {
            if (!submitted || done) {
                // 回调确认结束（或根本未提交）→ 回收安全。
                // 注意 crop == src 时绝不能回收：那是调用方的图。
                if (scaled != null && scaled !== crop && scaled !== processed) {
                    try { scaled.recycle() } catch (_: Throwable) {}
                }
                if (processed != null) {
                    try { processed.recycle() } catch (_: Throwable) {}
                }
                if (crop != null && !cropIsSrc) {
                    try { crop.recycle() } catch (_: Throwable) {}
                }
            }
            // 超时路径：不回收，交 GC（几 MB 的代价远小于 SIGSEGV）
        }
    }
}
