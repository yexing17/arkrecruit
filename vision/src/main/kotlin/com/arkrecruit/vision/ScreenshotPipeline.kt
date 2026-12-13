package com.arkrecruit.vision

import android.graphics.Bitmap
import com.arkrecruit.core.TagAssigner
import com.arkrecruit.core.TagCorrector
import kotlinx.coroutines.CancellationException

/**
 * 截图识别流水线（M2）：几何检测 → 逐 chip 多尺度 OCR → 全局分配 → 整屏兜底。
 *
 * 与 M0 整帧流水线（RecruitImagePipeline）的关系：
 *   · 截图（相册导入）走这里 —— 像素准确，固定阈值的几何检测可靠，准确率最高；
 *   · 相机照片仍走 M0 整帧流水线 —— 透视/反光下固定阈值不成立（M3 课题）；
 *   · 几何检测失败或识别太少时，这里也退化为整屏兜底。
 *
 * 容错与内存安全约定（参考项目用崩溃换来的教训）：
 *   · 每次 OCR 限时，单次失败只损失该档/该 chip，不炸穿流水线；
 *   · 超时的 OCR 意味着 ML Kit 可能仍在 native 层读图 —— 相关 bitmap 一律交 GC；
 *   · 若源图 src 本身可能被占用，Result.srcMayBeInUse=true，调用方不得 recycle src。
 */
class ScreenshotPipeline(
    private val corrector: TagCorrector,
    private val engine: OcrEngine,
) {

    data class Result(
        /** 全局分配后的标签（互不相同，≤5），按 chip 空间顺序 */
        val tags: List<String>,
        /** 每个 chip 的候选列表（诊断/手动修正 UI 用），与检测到的 chip 一一对应 */
        val chipCandidates: List<List<String>>,
        /** 检测到的 chip 数（正常 5） */
        val slots: Int,
        /** 定位或识别不完整 —— UI 必须提示用户核对 */
        val uncertain: Boolean,
        /** 走了哪条路径："geometry" / "geometry+wholeScreen" / "wholeScreenOnly" */
        val passPath: String,
        val note: String? = null,
        /** true = 有超时的 OCR 提交过 src（或其视图），native 可能仍在读 —— 调用方不得 recycle src */
        val srcMayBeInUse: Boolean = false,
    )

    companion object {
        /** 一次识别的总时间预算（毫秒）。参考口径：正常第 1 档就命中，0.5~1.5 秒 */
        const val TOTAL_BUDGET_MS = 20_000L

        /** 整屏兜底允许的最低剩余预算：全屏中文 OCR 真机普遍 1~4 秒，预算不足白等还白泄内存 */
        const val WHOLE_SCREEN_MIN_BUDGET_MS = 2_500L

        /** 整屏兜底单次限时上限（参考：min(12000, left)） */
        const val WHOLE_SCREEN_TIMEOUT_CAP_MS = 12_000L
    }

    suspend fun recognize(
        src: Bitmap,
        nowMs: () -> Long = android.os.SystemClock::elapsedRealtime,
    ): Result {
        val deadline = nowMs() + TOTAL_BUDGET_MS
        val rows = BitmapRowSource(src)
        val boxes = ChipDetector.findDarkBars(rows)
        val group = ChipDetector.pickTagGroup(boxes)
        DebugLog.log(
            "geometry",
            "src=${src.width}x${src.height} bars=${boxes.size} group=${group.size} " +
                "rects=${group.joinToString(";") { "${it.left},${it.top}-${it.right},${it.bottom}" }}",
        )

        val buttonOcr = ButtonOcr(engine, corrector)
        val cands = ArrayList<List<String>>()
        var uncertain = group.size != 5
        var tainted = false
        var note: String? = null

        try {
            for (b in group) {
                if (nowMs() >= deadline) {
                    uncertain = true
                    break
                }
                val safe = ChipDetector.safeCropRect(b, boxes)
                val rect = android.graphics.Rect(safe.left, safe.top, safe.right, safe.bottom)
                val read = buttonOcr.readButtonCandidates(src, rect, nowMs, deadline)
                if (read.srcTainted) tainted = true
                cands.add(read.candidates)
            }

            val tags = TagAssigner.assign(cands).toMutableList()

            // 读到 4 个、只差一个，通常是最后一个按钮 OCR 失败 —— 结论可用但要提示
            if (tags.size != 5 && group.size == 5) uncertain = true

            var passPath = "geometry"

            if (tags.size < 3) {
                // 兜底：整屏识别，从文本里挑合法标签。
                // 只做精确包含，不用滑窗+编辑距离 —— 实测「位治」会被判成「位移」，
                // 凭空多出标签，结论就错了。宁可少认，不能认错。
                val left = deadline - nowMs()
                val wholeTimeout = maxOf(0L, minOf(WHOLE_SCREEN_TIMEOUT_CAP_MS, left))
                if (wholeTimeout < WHOLE_SCREEN_MIN_BUDGET_MS) {
                    note = "时间预算不足，跳过整屏兜底"
                } else {
                    // 整屏提交的就是 src 本身：超时则 src 可能被 native 占用
                    val attempt = engine.recognizeAttempt(src, wholeTimeout)
                    if (attempt.failure != null) buttonOcr.markFailure(attempt.failure)
                    if (attempt.timedOut) tainted = true
                    val whole = attempt.output?.joinedText.orEmpty()
                    if (whole.isEmpty()) {
                        note = attempt.failure?.let { "整屏 OCR 失败：$it" } ?: "整屏 OCR 返回空"
                    } else {
                        // 行级最长优先扫描 —— contains 逐个判断会把「高级资深干员」
                        // 拆出幻影「资深干员」（子串膨胀，审查确认项）
                        val extracted = corrector.extractTagsFromWholeText(whole)
                        var added = false
                        for (v in extracted) {
                            if (!tags.contains(v)) {
                                tags.add(v)
                                added = true
                            }
                        }
                        passPath = if (added || tags.isNotEmpty()) "geometry+wholeScreen" else "wholeScreenOnly"
                    }
                }
            }

            // 识别结果为空时，把底层真实原因补进 note（参考 finally 的 lastFailure 逻辑），
            // 否则 UI 只会写「没识别到标签」，无从排查
            if (tags.isEmpty() && note == null) {
                buttonOcr.lastFailure?.let { note = "OCR 底层失败：$it" }
            }

            return Result(
                tags = tags.distinct().take(5),
                chipCandidates = cands,
                slots = boxes.size,
                uncertain = uncertain,
                passPath = passPath,
                note = note,
                srcMayBeInUse = tainted,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            // 参考 find() 的 catch (Throwable)：保住部分结果，原因写进 note
            val tags = TagAssigner.assign(cands).distinct().take(5)
            val failNote = "OCR 异常: " + t.javaClass.simpleName + ": " + t.message
            return Result(
                tags = tags,
                chipCandidates = cands,
                slots = boxes.size,
                uncertain = true,
                passPath = "geometry",
                note = if (tags.isEmpty()) failNote else "$failNote（保留部分结果）",
                srcMayBeInUse = tainted,
            )
        }
    }

    /** Bitmap → ChipDetector.RowSource 适配器（行批量读取，避免逐像素 JNI） */
    class BitmapRowSource(private val bitmap: Bitmap) : ChipDetector.RowSource {
        override val width: Int get() = bitmap.width
        override val height: Int get() = bitmap.height

        override fun readRow(y: Int, dst: IntArray) {
            bitmap.getPixels(dst, 0, width, 0, y, width, 1)
        }
    }
}
