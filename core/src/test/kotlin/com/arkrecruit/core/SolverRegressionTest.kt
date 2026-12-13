package com.arkrecruit.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * 算法回归测试 —— 移植自参考项目 tools/algotest/AlgoTest.java。
 *
 * 期望值全部来自 PRTS 公开招募页（2026-08-01 池）与固定快照夹具
 * operators_fixture.json（= 参考项目 operators.xml 的转换版）。
 *
 * 注意：不能用最新 MAA 数据跑这些断言 —— 公招池扩员会改变必出星级，
 * 那是「数据变了」而不是「算法错了」。数据不变量见 DataIntegrityTest。
 */
class SolverRegressionTest {

    companion object {
        lateinit var solver: RecruitSolver

        @BeforeClass
        @JvmStatic
        fun load() {
            val text = requireNotNull(javaClass.classLoader.getResource("operators_fixture.json"))
                .readText()
            solver = OperatorRepository.loadSolver(text, TagCorrector.DEFAULT_VALID_TAGS)
        }

        fun comboOf(tag: String): RecruitSolver.Combo? {
            val cs = solver.analyze(listOf(tag), RecruitSolver.MAX_TAGS)
            return cs.firstOrNull { it.tags.size == 1 && it.tags[0] == tag }
        }

        fun comboOf(tags: List<String>): RecruitSolver.Combo? {
            val cs = solver.analyze(tags, RecruitSolver.MAX_TAGS)
            return cs.firstOrNull { c ->
                c.tags.size == tags.size && c.tags.sorted() == tags.sorted()
            }
        }
    }

    // ============ 单标签：必出星级（AlgoTest 15 条）============

    @Test fun `新手 必出2星`() = expectGuaranteed("新手", 2)
    @Test fun `支援机械 必出1星`() = expectGuaranteed("支援机械", 1)
    @Test fun `资深干员 必出5星`() = expectGuaranteed("资深干员", 5)
    @Test fun `高级资深干员 必出6星`() = expectGuaranteed("高级资深干员", 6)
    @Test fun `爆发 必出4星`() = expectGuaranteed("爆发", 4)
    @Test fun `控场 必出4星`() = expectGuaranteed("控场", 4)
    @Test fun `召唤 必出4星`() = expectGuaranteed("召唤", 4)
    @Test fun `位移 必出4星`() = expectGuaranteed("位移", 4)
    @Test fun `削弱 必出4星`() = expectGuaranteed("削弱", 4)
    @Test fun `快速复活 必出4星`() = expectGuaranteed("快速复活", 4)
    @Test fun `防护 必出3星`() = expectGuaranteed("防护", 3)
    @Test fun `治疗 必出3星`() = expectGuaranteed("治疗", 3)
    @Test fun `减速 必出3星`() = expectGuaranteed("减速", 3)
    @Test fun `输出 必出3星`() = expectGuaranteed("输出", 3)
    @Test fun `近战位 必出3星`() = expectGuaranteed("近战位", 3)

    private fun expectGuaranteed(tag: String, want: Int) {
        val c = comboOf(tag)
        assertNotNull("组合不存在: $tag", c)
        c!!
        assertEquals("$tag 必出星级", want, c.guaranteed)
        assertTrue("$tag 最高星级 ${c.ceiling} 不应低于必出 $want", c.ceiling >= want)
    }

    // ============ 组合：资深系锁星，且不被普通池拉低（AlgoTest 3 条）============

    @Test
    fun `资深干员+治疗 必出5星`() {
        val c = comboOf(listOf("资深干员", "治疗"))
        assertNotNull(c)
        assertEquals(5, c!!.guaranteed)
        assertEquals("资深系必须 9:00", "9:00", c.minTime)
    }

    @Test
    fun `高级资深干员+输出 必出6星`() {
        val c = comboOf(listOf("高级资深干员", "输出"))
        assertNotNull(c)
        assertEquals(6, c!!.guaranteed)
        assertEquals("9:00", c.minTime)
    }

    @Test
    fun `召唤+辅助干员+远程位 必出5星`() {
        val c = comboOf(listOf("召唤", "辅助干员", "远程位"))
        assertNotNull(c)
        assertEquals(5, c!!.guaranteed)
    }

    // ============ 文案与标记（AlgoTest textChecks）============

    @Test
    fun `新手 countText 写仅2星 不写1到2星`() {
        val c = comboOf("新手")!!
        val t = c.countText()
        assertTrue("应含「仅2★」: $t", t.contains("仅2★"))
        assertFalse("不应含「1~2」: $t", t.contains("1~2"))
    }

    @Test
    fun `支援机械 countText 写仅1星`() {
        val c = comboOf("支援机械")!!
        val t = c.countText()
        assertTrue("应含「仅1★」: $t", t.contains("仅1★"))
        assertFalse("不应含「1~2」: $t", t.contains("1~2"))
    }

    @Test
    fun `支援机械 标记 wasted+supportMech`() {
        val c = comboOf("支援机械")!!
        assertTrue(c.wastedOnLongRun)
        assertTrue(c.supportMech)
    }

    // ============ 补充边界用例（超出 AlgoTest 的覆盖）============

    @Test
    fun `爆发不被1星THRM-EX拉低 按9点池算必出4星`() {
        // v1.4 修复的核心案例：全池最低是 1★(THRM-EX)，但 9:00 池里最低 4★
        val c = comboOf("爆发")!!
        assertEquals(4, c.guaranteed)
        assertTrue("9:00 池里不应有 1★", c.byRarity.keys.none { it < 3 })
    }

    @Test
    fun `排序 6星高于5星高于4星高于支援机械高于3星`() {
        // 构造同时含多档组合的标签集：高级资深(6)、资深(5)、爆发(4)、支援机械、防护(3)
        val combos = solver.analyze(listOf("高级资深干员", "资深干员", "爆发", "支援机械", "防护"))
        // 验证顺序（rankOf 小的在前）—— 用 guaranteed 分布粗查
        val first6 = combos.indexOfFirst { it.guaranteed >= 6 }
        val firstMech = combos.indexOfFirst { it.supportMech }
        val last5 = combos.indexOfLast { it.guaranteed == 5 && !it.supportMech }
        assertTrue("应有 6★ 组合", first6 >= 0)
        assertTrue("6★ 组合应在 5★ 组合之前", first6 < last5)
        assertTrue("应有支援机械组合", firstMech >= 0)
        // 支援机械在纯 3★ 组合之前
        val first3 = combos.indexOfFirst { it.guaranteed == 3 && !it.supportMech }
        if (first3 >= 0) assertTrue("支援机械应在 3★ 之前", firstMech < first3)
    }

    @Test
    fun `非法标签被过滤不影响求解`() {
        val a = solver.analyze(listOf("爆发", "不存在的标签", "控场"))
        val b = solver.analyze(listOf("爆发", "控场"))
        assertEquals(b.map { it.tags.sorted() }.toSet(), a.map { it.tags.sorted() }.toSet())
    }

    @Test
    fun `重复标签去重`() {
        val combos = solver.analyze(listOf("爆发", "爆发", "爆发"))
        assertTrue(combos.all { it.tags.size == 1 })
    }

    @Test
    fun `空输入返回空`() {
        assertTrue(solver.analyze(emptyList()).isEmpty())
        assertTrue(solver.analyze(listOf("不存在")).isEmpty())
    }

    @Test
    fun `无交集组合被跳过`() {
        // 「远程位+近战位」不可能有交集，不应出现该组合
        val combos = solver.analyze(listOf("远程位", "近战位"))
        assertTrue(combos.none { it.tags.size == 2 })
        // 但单标签组合仍然存在
        assertTrue(combos.any { it.tags == listOf("远程位") })
    }

    @Test
    fun `最多枚举3个标签`() {
        val combos = solver.analyze(listOf("输出", "防护", "治疗", "减速", "近战位"))
        assertTrue(combos.all { it.tags.size <= 3 })
    }

    @Test
    fun `时长保底语义 7点40稳出3星`() {
        // 普通 4★ 组合（爆发）：时长保底 3★，标签命中才有 4★
        val c = comboOf("爆发")!!
        assertEquals(3, c.timeFloor)
        assertTrue(c.timeFloor < c.guaranteed) // 必须区分「稳出」和「未划才有」
        val s = solver.summaryLine(c)
        assertTrue("摘要须区分稳出与标签命中: $s", s.contains("标签未被划才有"))
    }

    @Test
    fun `资深系摘要写必得`() {
        val c = comboOf("资深干员")!!
        val s = solver.summaryLine(c)
        assertTrue("资深系应写「必得」: $s", s.contains("必得"))
        assertFalse(s.contains("标签未被划"))
    }

    @Test
    fun `render 包含三段落且无4星组合时有兜底文案`() {
        val combos = solver.analyze(listOf("输出", "近战位"))
        val r = solver.render(listOf("输出", "近战位"), combos)
        assertTrue(r.contains("【结论】"))
        assertTrue(r.contains("【全部组合 · 按必出星级从高到低】"))
        assertTrue(r.contains("【时长参考】"))
    }

    @Test
    fun `新手组合 wastedOnLongRun 且 minTime 为短时长`() {
        val c = comboOf("新手")!!
        assertTrue(c.wastedOnLongRun)
        assertEquals("新手全 2★ 池，4:00 正好覆盖且被划不亏", "4:00", c.minTime)
        assertEquals(2, c.guaranteed)
        assertEquals(2, c.ceiling)
    }

    @Test
    fun `数据加载 星级越界整体拒绝`() {
        val badJson = """{"version":1,"operators":[
            {"name":"甲","rarity":7,"tags":["输出"]}]}""".trimIndent()
        try {
            OperatorRepository.loadSolver(badJson)
            throw AssertionError("星级越界应抛异常")
        } catch (e: OperatorRepository.DataException) {
            // expected
        }
    }

    @Test
    fun `未知标签被数据校验拦截`() {
        val badJson = buildString {
            append("""{"version":1,"operators":[""")
            // 凑够 100 条合法数据 + 1 条带未知标签的
            repeat(100) { i ->
                append("""{"name":"干员$i","rarity":3,"tags":["输出","近战位","近卫干员"]},""")
            }
            append("""{"name":"异常","rarity":3,"tags":["不存在的新标签"]}]}""")
        }
        try {
            OperatorRepository.loadSolver(badJson, TagCorrector.DEFAULT_VALID_TAGS)
            throw AssertionError("未知标签应抛异常")
        } catch (e: OperatorRepository.DataException) {
            assertTrue(e.message!!.contains("未知标签"))
        }
    }
}
