package com.arkrecruit.vision

/**
 * 多帧投票（M4，对齐计划 §5.4）：对 5 个槽位跨 OCR 轮次统计候选标签。
 *
 * 规则：
 *   · 每轮每槽位只有一票，投给该槽位置信度最高的候选（候选列表首元素 ——
 *     ButtonOcr 保证精确命中排最前）；
 *   · 精确命中不额外加票 —— 严格按计划「同一标签出现 ≥2 帧才接受」，
 *     精确命中次数只在同票平局与互斥仲裁时作为证据强度；
 *   · 槽位候选排序：票数降序 → 精确命中次数降序 → 标签字典序（全序，确定性）；
 *   · 共识门槛：票数 ≥ 2；
 *   · 互斥约束（公招 5 标签必然互不相同）：全局贪心指派 —— 所有 (槽位, 候选标签)
 *     对按证据强度排序，标签未被占用且槽位未指派时胜出；榜首被抢走的槽位
 *     **回填次优候选**（审查确认修复：旧实现并列双双丢弃且无回填，
 *     正确标签可被噪声占位永久压制）。
 *
 * 线程安全（审查确认修复）：UI 线程 reset() 与 OCR 协程 addRound/consensus
 * 真实并发，旧实现裸 HashMap 可抛 CME/结构性损坏并穿透 lifecycleScope 闪退。
 * 全部公共方法 synchronized —— 投票操作都是微秒级，锁竞争无实际成本。
 *
 * 纯逻辑、无 Android 依赖 —— JVM 单测覆盖投票行为矩阵。
 */
class VotingTracker {

    /** 单标签的累计证据 */
    private class Entry {
        var votes = 0
        var exacts = 0
    }

    /** 槽位 → 标签 → 证据 */
    private val votes = HashMap<Int, HashMap<String, Entry>>()

    /** 已完成的 OCR 轮数（@Volatile：分析线程读它做轮次轮转偏移，addRound 在锁内递增） */
    @Volatile
    var rounds = 0
        private set

    /**
     * 录入一轮 OCR 结果。
     *
     * @param slotCandidates 槽位序号 → 候选列表（首元素为最佳候选，可为空列表）
     * @param slotExact 槽位序号 → 本轮是否有精确命中（与首元素对应的布尔）
     */
    @Synchronized
    fun addRound(slotCandidates: Map<Int, List<String>>, slotExact: Map<Int, Boolean>) {
        rounds++
        for ((slot, cands) in slotCandidates) {
            val best = cands.firstOrNull() ?: continue
            val e = votes.getOrPut(slot) { HashMap() }.getOrPut(best) { Entry() }
            e.votes++
            if (slotExact[slot] == true) e.exacts++
        }
    }

    /** 槽位候选按证据强度排序（全序、确定性）：票数 → 精确命中次数 → 字典序 */
    private fun ranked(slot: Int): List<Pair<String, Entry>> {
        val v = votes[slot] ?: return emptyList()
        return v.entries
            .map { it.key to it.value }
            .sortedWith(compareByDescending<Pair<String, Entry>> { it.second.votes }
                .thenByDescending { it.second.exacts }
                .thenBy { it.first })
    }

    /** 槽位当前共识标签（无互斥约束的单槽视角；无共识为 null） */
    @Synchronized
    fun consensusOf(slot: Int): String? {
        val top = ranked(slot).firstOrNull() ?: return null
        return if (top.second.votes >= 2) top.first else null
    }

    /**
     * 全局共识（应用互斥约束后）：槽位 → 标签。
     *
     * 贪心指派：全部 (槽位, 标签) 候选对按 (票数, 精确数) 全局降序，
     * 逐个尝试 —— 标签未被更强证据占用、槽位尚未指派即成共识。
     * 榜首被抢的槽位自然回填次优候选（只要它也过 ≥2 票门槛）。
     */
    @Synchronized
    fun consensus(slots: IntRange): Map<Int, String> {
        // (slot, tag)，只收过共识门槛的候选
        val pairs = ArrayList<Pair<Int, String>>()
        for (s in slots) {
            for ((tag, e) in ranked(s)) {
                if (e.votes >= 2) pairs.add(s to tag)
            }
        }
        fun ev(slot: Int, tag: String) = votes[slot]!![tag]!!

        // 竞争度（审查确认修复）：同一标签的主张槽位数。
        // 强度相同时优先「无竞争」的候选 —— 旧实现用标签 Unicode 码点破平局，
        // 同样的证据分布仅因标签名码点次序不同，共识覆盖在 1/3 与 2/3 间摆动：
        // 槽位把有竞争的标签抢走后，竞争链另一端的槽位空手，
        // 而选择无竞争标签既不违反互斥又能解释全部证据。
        val claimantCount = pairs.groupingBy { it.second }.eachCount()

        val strength = compareByDescending<Pair<Int, String>> { ev(it.first, it.second).votes }
            .thenByDescending { ev(it.first, it.second).exacts }
            .thenBy { claimantCount[it.second] ?: 0 }
            .thenBy { it.first }
            .thenBy { it.second }
        val ordered = pairs.sortedWith(strength)

        val out = HashMap<Int, String>()
        val claimed = HashSet<String>()
        val blocked = HashSet<String>()
        for ((slot, tag) in ordered) {
            if (slot in out) continue
            if (tag in claimed || tag in blocked) continue
            // 动态归属仲裁（审查确认修复：静态封锁株连）。
            // 旧实现指派前一次性算封锁集：平局方已被更强证据指派到他处后，
            // 其主张仍参与平局构成 —— 归属明明已经明确的标签被永久拒发。
            // 正确语义：处理到本候选对时标签仍无主，则严格更强的主张者
            // 必然已经拿过它（排序保证）；剩余主张者里若还有与本品证据
            // **完全相同**（票数+精确数）的，归属才真正不明 → 本轮封锁。
            val e = ev(slot, tag)
            val tied = pairs.any { (s2, t2) ->
                t2 == tag && s2 != slot && s2 !in out &&
                    ev(s2, tag).votes == e.votes && ev(s2, tag).exacts == e.exacts
            }
            if (tied) {
                blocked.add(tag)
                continue
            }
            out[slot] = tag
            claimed.add(tag)
        }
        return out.toSortedMap()
    }

    /** 共识进度：已共识槽位数 / 总槽位数 */
    @Synchronized
    fun progress(slots: IntRange): Pair<Int, Int> {
        val c = consensus(slots)
        return c.size to slots.count()
    }

    @Synchronized
    fun reset() {
        votes.clear()
        rounds = 0
    }
}
