package com.arkrecruit.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 多帧投票的行为矩阵测试 */
class VotingTrackerTest {

    private fun round(vararg slotBest: Pair<Int, String>): Pair<Map<Int, List<String>>, Map<Int, Boolean>> {
        val cands = slotBest.associate { it.first to listOf(it.second) }
        val exact = slotBest.associate { it.first to true }
        return cands to exact
    }

    @Test
    fun `同一标签两轮出现即共识`() {
        val v = VotingTracker()
        val (c, e) = round(0 to "近战位")
        v.addRound(c, e)
        assertNull("一轮不共识（需 ≥2 帧）", v.consensusOf(0))
        v.addRound(c, e)
        assertEquals("近战位", v.consensusOf(0))
    }

    @Test
    fun `不同结果交替时不共识`() {
        val v = VotingTracker()
        v.addRound(mapOf(0 to listOf("近战位")), mapOf(0 to true))
        v.addRound(mapOf(0 to listOf("群攻")), mapOf(0 to true))
        assertNull("1:1 平局不共识", v.consensusOf(0))
    }

    @Test
    fun `平局时精确命中多的胜`() {
        val v = VotingTracker()
        // 近战位两轮（一轮精确一轮不精确），群攻两轮（都不精确）→ 2:2 但近战位有精确
        v.addRound(mapOf(0 to listOf("近战位")), mapOf(0 to true))
        v.addRound(mapOf(0 to listOf("群攻")), mapOf(0 to false))
        v.addRound(mapOf(0 to listOf("近战位")), mapOf(0 to false))
        v.addRound(mapOf(0 to listOf("群攻")), mapOf(0 to false))
        assertEquals("近战位", v.consensusOf(0))
    }

    @Test
    fun `互斥约束：同标签多槽共识只留票数最多的`() {
        val v = VotingTracker()
        // 槽0 三轮近战位，槽1 两轮近战位 → 槽0 留下，槽1 失去
        repeat(3) { v.addRound(mapOf(0 to listOf("近战位")), mapOf(0 to true)) }
        repeat(2) { v.addRound(mapOf(1 to listOf("近战位")), mapOf(1 to true)) }
        val c = v.consensus(0..1)
        assertEquals("近战位", c[0])
        assertNull("票数少的槽位失去该标签", c[1])
    }

    @Test
    fun `互斥平局：两边都丢`() {
        val v = VotingTracker()
        repeat(2) {
            v.addRound(
                mapOf(0 to listOf("近战位"), 1 to listOf("近战位")),
                mapOf(0 to true, 1 to true),
            )
        }
        val c = v.consensus(0..1)
        assertNull(c[0])
        assertNull(c[1])
    }

    @Test
    fun `空候选槽位不参与也不报错`() {
        val v = VotingTracker()
        v.addRound(mapOf(0 to emptyList(), 1 to listOf("群攻")), emptyMap())
        v.addRound(mapOf(1 to listOf("群攻")), mapOf(1 to true))
        assertNull(v.consensusOf(0))
        assertEquals("群攻", v.consensusOf(1))
    }

    @Test
    fun `reset 清空全部状态`() {
        val v = VotingTracker()
        repeat(2) { v.addRound(mapOf(0 to listOf("近战位")), mapOf(0 to true)) }
        assertEquals("近战位", v.consensusOf(0))
        v.reset()
        assertNull(v.consensusOf(0))
        assertEquals(0, v.rounds)
    }

    @Test
    fun `progress 统计正确`() {
        val v = VotingTracker()
        repeat(2) {
            v.addRound(
                mapOf(0 to listOf("a"), 2 to listOf("b")),
                mapOf(0 to true, 2 to true),
            )
        }
        // 注：a/b 不是真实标签但投票器不校验合法性（上层保证候选来自 corrector）
        val (done, total) = v.progress(0..4)
        assertEquals(2, done)
        assertEquals(5, total)
    }
}
