package com.arkrecruit.vision

import android.graphics.Bitmap
import android.graphics.Rect
import com.arkrecruit.core.TagCorrector

/**
 * M0 识别流水线：整帧 OCR → 标签词典纠错 → 去重 → 空间排序 → 取前 5。
 *
 * 这是「技术验证级」实现，有意保持简单：
 *   · 不做 chip 几何检测（v0.1 取景框 / M2 截图检测再加）；
 *   · 不逐 chip 多尺度重试（M2 的 readButtonCandidates 移植时再加）；
 *   · 只做整帧两级尝试：原图 → （不足 4 个时）反色增强图。
 *
 * 但有两条底线已经守住：
 *   1. 纠错走 TagCorrector 的保守规则 —— 宁可少认，不认错；
 *   2. 同一次最多 5 个标签且互不相同 —— 多认的丢弃并标记 uncertain，
 *      绝不为凑数编造。
 */
class RecruitImagePipeline(
    private val corrector: TagCorrector,
    private val engine: OcrEngine,
) {

    data class RecognizedTag(
        val tag: String,
        /** OCR 原始文本（纠错前），UI 展示「识别依据」用 */
        val rawText: String,
        val box: Rect?,
        /** OCR 原文恰好等于合法标签（非纠错猜测） */
        val exact: Boolean,
    )

    data class Result(
        /** 空间顺序（先上后下、先左后右）的去重标签，最多 5 个 */
        val tags: List<RecognizedTag>,
        /** 不足 5 个或存在非精确命中时为 true —— UI 必须提示用户核对 */
        val uncertain: Boolean,
        /** 原始识别行数（含未命中标签的），诊断用 */
        val totalLines: Int,
        /** 走过的识别路径，诊断用（如 "native" / "native+enhanced"） */
        val passPath: String,
        /** OCR 超时/失败的原因（诊断用），正常为 null */
        val note: String? = null,
        /** true = 有超时的 OCR 提交过 photo 本身（未被缩放时），native 可能仍在读 —— 调用方不得 recycle photo */
        val srcMayBeInUse: Boolean = false,
    )

    /**
     * @param photo 拍照解码后的位图（EXIF 方向已校正）
     * @param maxDimension OCR 前把最长边压到该值以内；公招 UI 文字在 2000px 下足够清晰
     */
    suspend fun recognize(photo: Bitmap, maxDimension: Int = 2000): Result {
        val work = OcrEngine.downscaleToMaxDimension(photo, maxDimension)
        // work 是缩放副本时，超时只污染副本（GC 处理）；未缩放时 work === photo，
        // 超时的 OCR 可能仍在 native 层读 photo —— 必须告知调用方不得回收
        val photoIsSubmittedDirectly = (work === photo)
        var tainted = false
        var failure: String? = null

        // 两条路径都必须先去重+空间排序：原始候选里同一标签可能被整帧 OCR
        // 在多处命中（或文本块重叠），不去重会把重复当独立标签计数，
        // 既虚增数量跳过第二遍增强，又会挤占 take(5) 的名额。
        val attempt1 = engine.recognizeAttempt(work, FRAME_TIMEOUT_MS)
        if (attempt1.timedOut && photoIsSubmittedDirectly) tainted = true
        if (attempt1.failure != null) failure = attempt1.failure
        val first = mergeBySpatialOrder(collectTags(attempt1.output ?: OcrEngine.OcrOutput(emptyList(), "")))
        if (first.size >= 4) {
            return buildResult(first, totalLines = -1, passPath = "native", note = failure, srcMayBeInUse = tainted)
        }

        // 不足 4 个：反色增强整帧再试一次，合并两轮结果（第一轮优先）。
        // 增强图是新副本，即使超时也不污染 photo —— 但仍受回调未结束约束，副本交 GC。
        val enhanced = try {
            OcrEngine.enhanceForOcr(work)
        } catch (t: Throwable) {
            return buildResult(first, totalLines = -1, passPath = "native",
                note = (failure ?: "") + " 增强失败:" + t.javaClass.simpleName, srcMayBeInUse = tainted)
        }
        val attempt2 = engine.recognizeAttempt(enhanced, FRAME_TIMEOUT_MS)
        if (attempt2.failure != null && failure == null) failure = attempt2.failure
        val second = collectTags(attempt2.output ?: OcrEngine.OcrOutput(emptyList(), ""))
        val merged = mergeBySpatialOrder(first, second)
        return buildResult(merged, totalLines = -1, passPath = "native+enhanced", note = failure, srcMayBeInUse = tainted)
    }

    /**
     * 整帧行级 OCR 结果 → 命中合法标签的候选列表（未去重）。
     * 保留空间位置供排序与诊断 overlay 使用。
     */
    internal fun collectTags(output: OcrEngine.OcrOutput): List<RecognizedTag> {
        val out = ArrayList<RecognizedTag>()
        for (line in output.lines) {
            val tag = corrector.normalize(line.text) ?: continue
            out.add(
                RecognizedTag(
                    tag = tag,
                    rawText = line.text,
                    box = line.box,
                    exact = corrector.isExactTag(line.text),
                )
            )
        }
        return out
    }

    /**
     * 合并多轮候选：按空间顺序排序后去重（先到先得）。
     * 行号不是硬量化出来的，而是按纵中心间距聚类（见 rowClusterKey），
     * 否则同一物理行跨过量化边界会被拆行、不同行落进同一窗口会被并行。
     * 没有位置信息的行排在最后，保持出现顺序。
     */
    internal fun mergeBySpatialOrder(vararg rounds: List<RecognizedTag>): List<RecognizedTag> {
        val all = rounds.toList().flatten()
        val rowOf = clusterRows(all)
        val sorted = all.sortedWith(compareBy(
            { it.box == null },              // 无位置的排最后
            { rowOf[it.box] ?: Int.MAX_VALUE }, // 行分组：先上后下
            { it.box?.left ?: 0 },           // 同行先左后右
        ))
        val seen = HashSet<String>()
        val out = ArrayList<RecognizedTag>()
        for (t in sorted) {
            if (seen.add(t.tag)) out.add(t)
        }
        return out
    }

    /**
     * 纵向聚类分行：把所有框按纵中心排序，相邻中心距超过行高阈值就开新行。
     * 阈值取框高中位数的一半 —— 同一行 chip 的纵中心差远小于行高，
     * 相邻行间距则接近或超过行高，对倾斜拍摄也鲁棒。
     * 返回 框 → 行号（0 起，自上而下）。
     */
    internal fun clusterRows(tags: List<RecognizedTag>): Map<Rect?, Int> {
        val boxed = tags.mapNotNull { it.box }.distinct()
        if (boxed.isEmpty()) return emptyMap()
        val heights = boxed.map { it.height() }.sorted()
        val medianH = heights[heights.size / 2].coerceAtLeast(1)
        val threshold = medianH * 0.75f
        val byY = boxed.sortedBy { it.centerY() }
        val rowOf = HashMap<Rect?, Int>()
        var row = 0
        var prevY = byY[0].centerY()
        rowOf[byY[0]] = 0
        for (i in 1 until byY.size) {
            if (byY[i].centerY() - prevY > threshold) row++
            prevY = byY[i].centerY()
            rowOf[byY[i]] = row
        }
        return rowOf
    }

    internal fun buildResult(
        merged: List<RecognizedTag>,
        totalLines: Int,
        passPath: String,
        note: String? = null,
        srcMayBeInUse: Boolean = false,
    ): Result {
        val tags = merged.take(5)
        val uncertain = tags.size < 5 || tags.any { !it.exact } || merged.size > 5
        return Result(
            tags = tags,
            uncertain = uncertain,
            totalLines = totalLines,
            passPath = passPath,
            note = note,
            srcMayBeInUse = srcMayBeInUse,
        )
    }

    companion object {
        /** 整帧 OCR 单次限时：真机全屏中文 OCR 普遍 1~4 秒，12 秒已是异常（对齐参考整屏兜底上限） */
        const val FRAME_TIMEOUT_MS = 12_000L
    }
}
