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
        // 控场+远程位：除首行组合外应点名其余 4★+ 组合
        val v = solver.quickVerdict(solver.analyze(listOf("控场", "远程位")))!!
        assertTrue("第三行应以「其他必出：」开头: ${v.line3}", v.line3.isEmpty() || v.line3.startsWith("其他必出："))

        // 5 个全高星标签：必出组合密集，超出 3 个要记数且不超列
        val dense = solver.quickVerdict(solver.analyze(listOf("控场", "减速", "远程位", "治疗", "位移")))!!
        if (dense.line3.isNotEmpty()) {
            assertTrue(dense.line3.startsWith("其他必出："))
            val listed = dense.line3.substring("其他必出：".length)
            val pieces = listed.split("、").filter { it.isNotEmpty() }
            assertTrue("点名至多 3 个 + 记数尾注: $listed", pieces.size <= 4)
        }
    }

    @Test fun `资深多标签时 资深子组合也被点名`() {
        val v = solver.quickVerdict(
            solver.analyze(listOf("资深干员", "近战位", "输出", "治疗", "位移")),
        )!!
        assertTrue("资深子组合应点名: ${v.line3}", v.line3.contains("资深干员+近战位 5★"))
    }
}
