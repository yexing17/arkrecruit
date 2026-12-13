package com.arkrecruit.vision

/**
 * 多帧投票（M4，对齐计划 §5.4）：对 5 个槽位跨 OCR 轮次统计候选标签。
 *
 * 规则：
 *   · 每轮每槽位只有一票，投给该槽位置信度最高的候选（候选列表首元素 ——
 *     ButtonOcr 保证精确命中排最前）；
 *   · 精确命中（OCR 原文就是合法标签）不额外加票 —— 严格按计划
 *     「同一标签出现 ≥2 帧才接受」，精确命中只用于同票平局裁决
 *     （它的证据强度体现在几乎不会输平局，而不是绕过两帧要求）；
 *   · 槽位达成共识：某标签票数 ≥ 2 且为该槽位最高票；
 *   · 冲突处理：两标签同票时取精确命中次数多的，仍并列则该槽位不共识（uncertain）；
 *   · 互斥约束：同一标签被多个槽位共识时，票数少的槽位失去该标签
 *     （公招 5 标签必然互不相同 —— 与 TagAssigner 同一不变量）。
 *
 * 纯逻辑、无 Android 依赖 —— JVM 单测覆盖投票行为矩阵。
 */
class VotingTracker {

    /** 槽位 → 标签 → 票数 */
    private val votes = HashMap<Int, HashMap<String, Int>>()

    /** 槽位 → 标签 → 精确命中次数 */
    private val exacts = HashMap<Int, HashMap<String, Int>>()

    /** 已完成的 OCR 轮数 */
    var rounds = 0
        private set

    /**
     * 录入一轮 OCR 结果。
     *
     * @param slotCandidates 槽位序号 → 候选列表（首元素为最佳候选，可为空列表）
     * @param slotExact 槽位序号 → 本轮是否有精确命中（与首元素对应的布尔）
     */
    fun addRound(slotCandidates: Map<Int, List<String>>, slotExact: Map<Int, Boolean>) {
        rounds++
        for ((slot, cands) in slotCandidates) {
            val best = cands.firstOrNull() ?: continue
            votes.getOrPut(slot) { HashMap() }.merge(best, 1, Int::plus)
            if (slotExact[slot] == true) {
                exacts.getOrPut(slot) { HashMap() }.merge(best, 1, Int::plus)
            }
        }
    }

    /** 槽位当前共识标签（无共识为 null） */
    fun consensusOf(slot: Int): String? {
        val v = votes[slot] ?: return null
        val top = v.entries.maxByOrNull { it.value } ?: return null
        if (top.value < 2) return null
        // 并列第一时：精确命中多的胜；仍并列则不共识
        val tied = v.entries.filter { it.value == top.value }
        if (tied.size > 1) {
            val ex = exacts[slot] ?: return null
            val bestExact = tied.maxByOrNull { ex[it.key] ?: 0 }!!
            val tiedExact = tied.filter { (ex[it.key] ?: 0) == (ex[bestExact.key] ?: 0) }
            if (tiedExact.size > 1) return null
            return bestExact.key
        }
        return top.key
    }

    /**
     * 全局共识（应用互斥约束后）：槽位 → 标签。
     * 同一标签多槽位共识时，只保留票数最多的槽位；并列则两边都丢（宁缺毋滥）。
     */
    fun consensus(slots: IntRange): Map<Int, String> {
        val raw = slots.mapNotNull { s -> consensusOf(s)?.let { s to it } }.toMap()
        val byTag = raw.entries.groupBy({ it.value }, { it.key })
        val out = HashMap<Int, String>()
        for ((tag, owners) in byTag) {
            if (owners.size == 1) {
                out[owners[0]] = tag
                continue
            }
            val best = owners.maxByOrNull { votes[it]!![tag]!! }!!
            val tied = owners.filter { votes[it]!![tag]!! == votes[best]!![tag]!! }
            if (tied.size == 1) out[best] = tag
            // 并列归属不明：两边都不给这个标签（各自退回次优候选的事交给下一轮投票）
        }
        return out.toSortedMap()
    }

    /** 共识进度：已共识槽位数 / 总槽位数 */
    fun progress(slots: IntRange): Pair<Int, Int> {
        val c = consensus(slots)
        return c.size to slots.count()
    }

    fun reset() {
        votes.clear()
        exacts.clear()
        rounds = 0
    }
}
