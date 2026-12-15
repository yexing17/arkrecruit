package com.arkrecruit.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * quickVerdict 速览的单元测试。
 *
 * 资深 / 支援机械 / 长时长无用三类用例与池子内容无关，可断言完整文案；
 * 风险 / 稳出两类依赖公招池，只断言结构与求解器字段自洽。
 * 逐字与微信小程序 quickVerdict 对齐（两端同一口径）。
 */
class QuickVerdictTest {

    companion object {
        lateinit var solver: RecruitSolver

        @BeforeClass
        @JvmStatic
        fun load() {
            val text = requireNotNull(javaClass.classLoader.getResource("operators_fixture.json"))
                .readText()
            solver = OperatorRepository.loadSolver(text, TagCorrector.DEFAULT_VALID_TAGS)
        }
    }

    @Test fun `高级资深 必得6星 标签不会被划`() {
        val v = solver.quickVerdict(solver.analyze(listOf("高级资深干员")))
        assertNotNull(v)
        assertEquals(RecruitSolver.VerdictTone.SENIOR, v!!.tone)
        assertEquals("高级资深干员 → 必得 6★ · 最高 6★", v.line1)
        assertEquals("时长必须 9:00 · 标签不会被划", v.line2)
    }

    @Test fun `资深干员 必得5星`() {
        val v = solver.quickVerdict(solver.analyze(listOf("资深干员")))!!
        assertEquals(RecruitSolver.VerdictTone.SENIOR, v.tone)
        assertEquals("资深干员 → 必得 5★ · 最高 5★", v.line1)
    }

    @Test fun `只有支援机械 单独提示寻访拿不到`() {
        val v = solver.quickVerdict(solver.analyze(listOf("支援机械")))!!
        assertEquals(RecruitSolver.VerdictTone.MECH, v.tone)
        assertEquals("只有 1★ 支援机械", v.line1)
        assertEquals("寻访拿不到 · 只能公招短时长", v.line2)
    }

    @Test fun `新手 长时长招不到人`() {
        val v = solver.quickVerdict(solver.analyze(listOf("新手")))!!
        assertEquals(RecruitSolver.VerdictTone.WASTED, v.tone)
        assertEquals("这组标签在长时长招不到人", v.line1)
        assertEquals("只能短时长碰 1~2★", v.line2)
    }

    @Test fun `空输入 返回null`() {
        assertNull(solver.quickVerdict(emptyList()))
    }

    @Test fun `控场 风险措辞与求解器字段自洽`() {
        val combos = solver.analyze(listOf("控场"))
        val v = solver.quickVerdict(combos)!!
        val pick = combos.first()
        assertEquals(RecruitSolver.VerdictTone.RISK, v.tone)
        assertTrue("line1 以组合开头: ${v.line1}", v.line1.startsWith(pick.label() + " → 保住标签 "))
        assertTrue("line1 必出星级与组合一致: ${v.line1}", v.line1.contains(RecruitSolver.STAR[pick.guaranteed] + " 起"))
        assertTrue("line2 带时长与被划后果: ${v.line2}", v.line2 == "时长 " + pick.minTime + " · 被划则 " + RecruitSolver.STAR[pick.timeFloor] + " 起")
    }

    @Test fun `输出 稳出措辞与求解器字段自洽`() {
        val combos = solver.analyze(listOf("输出"))
        val v = solver.quickVerdict(combos)!!
        val pick = combos.first()
        // 输出 保底3星，minTime 7:40 时长兜底 3★ ≥ 必出 3★ → 稳出
        assertEquals(RecruitSolver.VerdictTone.STABLE, v.tone)
        assertTrue(v.line1.contains(" → 保底 "))
        assertTrue(v.line2 == "时长 " + pick.minTime + " · 标签被划也不亏")
    }

    @Test fun `第三行点名其他必出组合 至多3个超出记数`() {
        val combos = solver.analyze(listOf("控场", "减速", "远程位", "治疗", "位移"))
        // 「控场 + 位移」只匹配六星，但没有高资标签，不能作为高星备选。
        assertTrue(combos.any { it.requiresTopSenior })
        val high = combos.filter { !it.wastedOnLongRun && !it.supportMech && it.guaranteed >= 4 }
        assertTrue("夹具必须覆盖超出三项的情况", high.size > 4)
        val dense = solver.quickVerdict(combos)!!
        assertEquals(high.first(), dense.pick)
        assertEquals(high.subList(1, 4), dense.alternatives)
        assertEquals(high.size - 4, dense.remaining)
        val names = dense.alternatives.joinToString("、") { it.tags.joinToString("+") + " ${it.guaranteed}★" }
        assertEquals("其他必出：$names、…另 ${dense.remaining} 组", dense.line3)
    }

    @Test fun `速览保留标签目标与时长保底并给出两个单签备选`() {
        val v = solver.quickVerdict(solver.analyze(listOf("控场", "爆发", "减速")))!!
        assertEquals(setOf("控场", "减速"), v.pick.tags.toSet())
        assertEquals("7:40", v.pick.minTime)
        assertEquals(5, v.pick.guaranteed)
        assertEquals(3, v.pick.timeFloor)
        assertEquals(setOf("控场", "爆发"), v.alternatives.map { it.tags.single() }.toSet())
        assertEquals(0, v.remaining)
    }

    @Test fun `特殊标签速览也使用实际组合的时长`() {
        for ((tag, duration) in mapOf("支援机械" to "1:00", "新手" to "4:00", "高级资深干员" to "9:00")) {
            val v = solver.quickVerdict(solver.analyze(listOf(tag)))!!
            assertEquals(listOf(tag), v.pick.tags)
            assertEquals(duration, v.pick.minTime)
            assertTrue(v.alternatives.isEmpty())
        }
    }

    @Test fun `资深多标签时 资深子组合也被点名`() {
        val v = solver.quickVerdict(
            solver.analyze(listOf("资深干员", "近战位", "输出", "治疗", "位移")),
        )!!
        assertTrue("资深子组合应点名: ${v.line3}", v.line3.contains("资深干员+近战位 5★"))
    }
}
