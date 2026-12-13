package com.arkrecruit.vision

import android.graphics.Bitmap
import com.arkrecruit.core.TagAssigner
import com.arkrecruit.core.TagCorrector

/**
 * 截图识别流水线（M2）：几何检测 → 逐 chip 多尺度 OCR → 全局分配 → 整屏兜底。
 *
 * 与 M0 整帧流水线（RecruitImagePipeline）的关系：
 *   · 截图（相册导入）走这里 —— 像素准确，固定阈值的几何检测可靠，准确率最高；
 *   · 相机照片仍走 M0 整帧流水线 —— 透视/反光下固定阈值不成立（M3 课题）；
 *   · 几何检测失败或识别太少时，这里也退化为整屏兜底。
 *
 * 内存安全约定（参考项目 SIGSEGV 教训）：
 *   本流水线内所有中间 Bitmap 都不主动 recycle，统一交 GC；
 *   调用方对传入的 src 也只在「正常返回」后才可 recycle。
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
    )

    companion object {
        /** 一次识别的总时间预算（毫秒）。参考口径：正常第 1 档就命中，0.5~1.5 秒 */
        const val TOTAL_BUDGET_MS = 20_000L

        /** 整屏兜底允许的最低剩余预算：全屏中文 OCR 真机普遍 1~4 秒，预算不足白等还白泄内存 */
        const val WHOLE_SCREEN_MIN_BUDGET_MS = 2_500L
    }

    suspend fun recognize(
        src: Bitmap,
        nowMs: () -> Long = android.os.SystemClock::elapsedRealtime,
    ): Result {
        val deadline = nowMs() + TOTAL_BUDGET_MS
        val rows = BitmapRowSource(src)
        val boxes = ChipDetector.findDarkBars(rows)
        val group = ChipDetector.pickTagGroup(boxes)

        val buttonOcr = ButtonOcr(engine, corrector)
        val cands = ArrayList<List<String>>()
        var uncertain = group.size != 5

        for (b in group) {
            if (nowMs() >= deadline) {
                uncertain = true
                break
            }
            val safe = ChipDetector.safeCropRect(b, boxes)
            val rect = android.graphics.Rect(safe.left, safe.top, safe.right, safe.bottom)
            val c = buttonOcr.readButtonCandidates(src, rect, nowMs, deadline)
            cands.add(c)
        }

        val tags = TagAssigner.assign(cands).toMutableList()

        // 读到 4 个、只差一个，通常是最后一个按钮 OCR 失败 —— 结论可用但要提示
        if (tags.size != 5 && group.size == 5) uncertain = true

        var passPath = "geometry"
        var note: String? = null

        if (tags.size < 3) {
            // 兜底：整屏识别，从文本里挑合法标签。
            // 只做精确包含，不用滑窗+编辑距离 —— 实测「位治」会被判成「位移」，
            // 凭空多出标签，结论就错了。宁可少认，不能认错。
            val left = deadline - nowMs()
            if (left < WHOLE_SCREEN_MIN_BUDGET_MS) {
                note = "时间预算不足，跳过整屏兜底"
            } else {
                val output = engine.recognize(src)
                val whole = output.joinedText
                var added = false
                for (v in corrector.validTags) {
                    if (whole.contains(v) && !tags.contains(v)) {
                        tags.add(v)
                        added = true
                    }
                }
                passPath = if (added || tags.isNotEmpty()) "geometry+wholeScreen" else "wholeScreenOnly"
                if (whole.isEmpty()) note = "整屏 OCR 返回空"
            }
        }

        return Result(
            tags = tags.distinct().take(5),
            chipCandidates = cands,
            slots = boxes.size,
            uncertain = uncertain,
            passPath = passPath,
            note = note,
        )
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
