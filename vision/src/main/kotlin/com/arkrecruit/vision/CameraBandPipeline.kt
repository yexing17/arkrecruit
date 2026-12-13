package com.arkrecruit.vision

import android.graphics.Bitmap
import com.arkrecruit.core.TagAssigner
import com.arkrecruit.core.TagCorrector
import kotlinx.coroutines.CancellationException

/**
 * 相机取景带识别流水线（M3）：取景框裁切 → 自适应几何检测 → 逐 chip OCR → 全幅兜底。
 *
 * 与截图流水线（ScreenshotPipeline）的关系：
 *   · 截图像素准确，固定亮度阈值 95 可靠；
 *   · 相机照片有透视/反光/环境光，固定阈值失效 —— 取景带内用 Otsu 自适应阈值；
 *   · 用户把标签对准取景框，所以几何检测只在取景带内进行，
 *     噪声元素（确认按钮、状态栏、时限箭头）天然被排除大半；
 *   · 识别不足 3 个标签时退回全幅 OCR 精确包含兜底（保守，宁可少认）。
 *
 * 取景框契约：UI 层用归一化坐标 [BandSpec] 绘制取景框（相对预览内容），
 * 拍照后按同一归一化矩形裁切照片 —— 预览所见即所得，无映射误差。
 *
 * 内存安全约定同 ScreenshotPipeline：超时 OCR 的相关 bitmap 交 GC；
 * src 被直接提交且超时（全幅兜底）时 srcMayBeInUse=true，调用方不得回收。
 */
class CameraBandPipeline(
    private val corrector: TagCorrector,
    private val engine: OcrEngine,
) {

    /** 取景框的归一化位置（相对预览/照片内容，0~1） */
    data class BandSpec(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
    ) {
        companion object {
            /**
             * 默认取景带：横向几乎全宽（两行标签的行宽约占界面 80%），
             * 纵向居中偏上一条扁带（标签两行 + 行间距）。
             * 用户只需把两行标签对齐进框，上下位置有一定容差。
             */
            val DEFAULT = BandSpec(0.04f, 0.36f, 0.96f, 0.64f)
        }
    }

    data class Result(
        val tags: List<String>,
        val chipCandidates: List<List<String>>,
        /** 取景带内检测到的 chip 组大小（正常 5） */
        val groupSize: Int,
        val uncertain: Boolean,
        /** "band" / "band+wholeFrame" / "wholeFrameOnly" */
        val passPath: String,
        val note: String? = null,
        val srcMayBeInUse: Boolean = false,
        /** 本次自适应阈值（诊断日志用） */
        val threshold: Int = 0,
    )

    companion object {
        const val TOTAL_BUDGET_MS = 20_000L
        const val WHOLE_FRAME_MIN_BUDGET_MS = 2_500L
        const val WHOLE_FRAME_TIMEOUT_CAP_MS = 12_000L
    }

    suspend fun recognize(
        src: Bitmap,
        band: BandSpec = BandSpec.DEFAULT,
        nowMs: () -> Long = android.os.SystemClock::elapsedRealtime,
    ): Result {
        val deadline = nowMs() + TOTAL_BUDGET_MS
        var tainted = false
        var note: String? = null

        // ① 取景带裁切（归一化 → 像素，收在图内）
        val bl = (band.left * src.width).toInt().coerceIn(0, src.width - 8)
        val bt = (band.top * src.height).toInt().coerceIn(0, src.height - 8)
        val br = (band.right * src.width).toInt().coerceIn(bl + 8, src.width)
        val bb = (band.bottom * src.height).toInt().coerceIn(bt + 8, src.height)
        val strip = Bitmap.createBitmap(src, bl, bt, br - bl, bb - bt)

        val rows = ScreenshotPipeline.BitmapRowSource(strip)
        var threshold = ChipDetector.adaptiveLuminanceThreshold(rows)

        // 阈值回退扫描（审查确认项的对策）：取景带内混入深色侵入像素
        // （手影/屏幕边框/暗环境）时，全局 Otsu 会在错误的类间下刀，
        // 阈值落进 chip 分布内部导致填充率崩坏。此时正确阈值系统性偏高，
        // 反之照明过亮时偏低 —— 用检出组大小作为目标函数直接优化，比
        // 任何直方图启发式都更接近我们真正关心的东西。
        var boxes = emptyList<ChipDetector.IntRect>()
        var group = emptyList<ChipDetector.IntRect>()
        for (delta in intArrayOf(0, 35, -25, 70)) {
            val thr = (threshold + delta).coerceIn(40, 240)
            val b = ChipDetector.findDarkBars(rows, thr)
            // 列对齐容差随 chip 尺寸缩放：绝对 8px 是高分辨率相机照片的系统性漏检源
            // （手持 roll 1~2.5° 两行起点偏移就超 8px，第二行整行被丢弃 —— 审查确认项）。
            // 用矩高中位数的 0.4 倍，下限保持参考口径 8px（截图级轻微倾斜不受影响）
            val medH = b.map { it.height }.sorted().let { if (it.isEmpty()) 20 else it[it.size / 2] }
            val colTol = maxOf(8, (medH * 0.4).toInt())
            val g = ChipDetector.pickTagGroup(b, colTol)
            if (g.size > group.size) {
                group = g
                boxes = b
                if (delta != 0) threshold = thr
            }
            // 检出完整 5 chip 就收工；全扫一遍也只有几毫秒（检测在降采样网格上）
            if (group.size >= 5) break
        }
        DebugLog.log(
            "bandGeometry",
            "src=${src.width}x${src.height} strip=${strip.width}x${strip.height} " +
                "thr=$threshold bars=${boxes.size} group=${group.size} " +
                "rects=${group.joinToString(";") { "${it.left},${it.top}-${it.right},${it.bottom}" }}",
        )

        val buttonOcr = ButtonOcr(engine, corrector)
        val cands = ArrayList<List<String>>()
        var uncertain = group.size != 5
        // strip 是 src 的副本：chip 超时只污染 strip 系 bitmap（GC 处理），不污染 src。
        // 反之若全部 chip OCR 回调确认结束（无一超时），strip 确定无 native 引用，
        // 正常路径回收它避免大副本悬挂（审查确认项）
        var stripMayBeInUse = false
        try {
            for (b in group) {
                if (nowMs() >= deadline) {
                    uncertain = true
                    break
                }
                val safe = ChipDetector.safeCropRect(b, boxes)
                val rect = android.graphics.Rect(safe.left, safe.top, safe.right, safe.bottom)
                val read = buttonOcr.readButtonCandidates(strip, rect, nowMs, deadline)
                // chip 的 crop 不会等于 strip 本身吗？—— 会：若 chip 框等于整条带。
                // srcTainted 语义精确覆盖此情况：超时且提交图是 strip 的视图
                if (read.srcTainted) stripMayBeInUse = true
                cands.add(read.candidates)
            }

            val tags = TagAssigner.assign(cands).toMutableList()
            if (tags.size != 5 && group.size == 5) uncertain = true

            var passPath = "band"

            if (tags.size < 3) {
                // 兜底：全幅 OCR 精确包含。与截图路径同一保守原则 ——
                // 相机全幅错字更多，更不能用编辑距离放大匹配。宁可少认，不能认错。
                val left = deadline - nowMs()
                val timeout = maxOf(0L, minOf(WHOLE_FRAME_TIMEOUT_CAP_MS, left))
                if (timeout < WHOLE_FRAME_MIN_BUDGET_MS) {
                    note = "时间预算不足，跳过全幅兜底"
                } else {
                    // 全幅 OCR 必须先降采样（与 M0 整帧流水线同一事实：
                    // 公招文字 2000px 足够清晰；50MP 原图直交 OCR 必超 12s 上限 ——
                    // 白等、零产出、还污染 src 迫使泄漏）。缩放副本超时不污染 src。
                    val frame = OcrEngine.downscaleToMaxDimension(src, 2000)
                    val attempt = engine.recognizeAttempt(frame, timeout)
                    if (attempt.failure != null) buttonOcr.markFailure(attempt.failure)
                    // frame 是缩放副本时超时不污染 src；未缩放（frame===src）才污染
                    if (attempt.timedOut && frame === src) tainted = true
                    // 缩放副本的回收（审查确认修复）：回调确认结束时安全回收 —
                    // 旧实现任何路径都不回收，每次兜底泄漏一张 ~9-12MB 位图给 GC。
                    // 超时路径按契约泄漏给 GC（native 可能仍在读）。
                    if (frame !== src && !attempt.timedOut) {
                        try { frame.recycle() } catch (_: Throwable) {}
                    }
                    val whole = attempt.output?.joinedText.orEmpty()
                    if (whole.isEmpty()) {
                        note = attempt.failure?.let { "全幅 OCR 失败：$it" } ?: "全幅 OCR 返回空"
                    } else {
                        val extracted = corrector.extractTagsFromWholeText(whole)
                        var added = false
                        for (v in extracted) {
                            if (!tags.contains(v)) {
                                tags.add(v)
                                added = true
                            }
                        }
                        passPath = if (added || tags.isNotEmpty()) "band+wholeFrame" else "wholeFrameOnly"
                    }
                }
            }

            if (tags.isEmpty() && note == null) {
                buttonOcr.lastFailure?.let { note = "OCR 底层失败：$it" }
            }

            if (!stripMayBeInUse) {
                try { strip.recycle() } catch (_: Throwable) {}
            }
            return Result(
                tags = tags.distinct().take(5),
                chipCandidates = cands,
                groupSize = group.size,
                uncertain = uncertain,
                passPath = passPath,
                note = note,
                srcMayBeInUse = tainted,
                threshold = threshold,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            val tags = TagAssigner.assign(cands).distinct().take(5)
            val failNote = "OCR 异常: " + t.javaClass.simpleName + ": " + t.message
            if (!stripMayBeInUse) {
                try { strip.recycle() } catch (_: Throwable) {}
            }
            return Result(
                tags = tags,
                chipCandidates = cands,
                groupSize = group.size,
                uncertain = true,
                passPath = "band",
                note = if (tags.isEmpty()) failNote else "$failNote（保留部分结果）",
                srcMayBeInUse = tainted,
                threshold = threshold,
            )
        }
    }
}
