package com.arkrecruit.vision

import android.graphics.Bitmap
import com.arkrecruit.core.TagCorrector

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
 * 内存安全：crop/scaled/enhanced 的中间 Bitmap 都不主动 recycle ——
 * OCR 挂起返回即代表回调结束，但超时（withTimeoutOrNull）取消时
 * native 层可能仍在读，统一交 GC（参考项目 SIGSEGV 教训）。
 */
class ButtonOcr(
    private val engine: OcrEngine,
    private val corrector: TagCorrector,
) {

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
    ): List<String> {
        val out = ArrayList<String>()
        var firstRaw: String? = null

        // 4 字标签在 2x 下容易截断，所以 3x/4x 也在主循环
        val plain = floatArrayOf(2f, 3f, 1.5f, 4f)
        for (s in plain) {
            val left = deadlineMs - nowMs()
            if (left < 600) return out
            val raw = ocrScaled(src, box, s, enhance = false) ?: continue
            if (firstRaw == null) firstRaw = raw

            val exact = corrector.isExactTag(raw)
            val tag = corrector.normalize(raw)
            if (tag != null) {
                if (exact) {
                    // 精确命中的候选必须排到最前 ——
                    // 「医疗」会被纠错成「治疗」，而 3x 才给出真正的「医疗干员」，
                    // 先到先得会让正确的永远排在后面
                    out.remove(tag)
                    out.add(0, tag)
                } else if (!out.contains(tag)) {
                    out.add(tag)
                }
            }

            // 只有真读到完整标签才停止重试；纠错猜出的继续试更大倍率
            if (exact) return out
        }
        if (!out.isEmpty()) return out

        // 第二轮：反色增强（深底白字 → 白底黑字）
        val boost = floatArrayOf(2f, 3f)
        for (s in boost) {
            val left = deadlineMs - nowMs()
            if (left < 600) return out
            val raw = ocrScaled(src, box, s, enhance = true) ?: continue
            if (firstRaw == null) firstRaw = raw
            val tag = corrector.normalize(raw)
            if (tag != null) {
                if (corrector.isExactTag(raw)) {
                    out.remove(tag)
                    out.add(0, tag)
                    return out
                }
                if (!out.contains(tag)) out.add(tag)
            }
        }
        if (!out.isEmpty()) return out

        // 第三轮：有原始文本但 normalize 判不出（残片）→ 列出强相关候选交全局分配
        if (firstRaw != null) {
            out.addAll(corrector.plausibleTags(firstRaw))
        }
        return out
    }

    /** 裁剪 + 缩放 + （可选）反色增强后 OCR，拼接全部行文本（行间 '\n'） */
    private suspend fun ocrScaled(
        src: Bitmap,
        box: android.graphics.Rect,
        scale: Float,
        enhance: Boolean,
    ): String? {
        // 裁剪区域必须收在图内；留边已由 safeCropRect 算好，这里不再二次扩张
        val l = box.left.coerceIn(0, src.width)
        val t = box.top.coerceIn(0, src.height)
        val r = box.right.coerceIn(0, src.width)
        val b = box.bottom.coerceIn(0, src.height)
        if (r - l < 8 || b - t < 8) return null

        val crop = Bitmap.createBitmap(src, l, t, r - l, b - t)
        val base = if (enhance) OcrEngine.enhanceForOcr(crop) else crop
        val scaled = if (scale == 1f) base else Bitmap.createScaledBitmap(
            base,
            maxOf(1, (base.width * scale).toInt()),
            maxOf(1, (base.height * scale).toInt()),
            true,
        )
        val output = engine.recognize(scaled)
        return output.joinedText.ifEmpty { null }
    }
}
