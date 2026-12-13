package com.arkrecruit.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * OCR 纠错规则的单元测试。用例全部对应参考项目修复过的真实误识别形态，
 * 每条注释标注它防御的是哪类坑。
 */
class TagCorrectorTest {

    private val corrector = TagCorrector()

    // ============ ① 完全相等 ============

    @Test fun `完全相等直接命中`() {
        assertEquals("费用回复", corrector.normalize("费用回复"))
        assertEquals("高级资深干员", corrector.normalize("高级资深干员"))
    }

    @Test fun `空白与括号被清理`() {
        assertEquals("位移", corrector.normalize(" 位移 "))
        assertEquals("位移", corrector.normalize("（位移）"))
        assertEquals("位移", corrector.normalize("位移 "))  // 非断行空格
    }

    // ============ ② 等长+编辑距离≤1 必须先于 contains ============

    @Test
    fun `支援机槭纠错为支援机械而不是被支援吃掉`() {
        // 反例防御：OCR 把「支援机械」认成「支援机槭」（4 字对 3 个），
        // 若 contains 先跑会命中 2 字的「支援」，长标签被短标签吃掉。
        assertEquals("支援机械", corrector.normalize("支援机槭"))
    }

    @Test fun `佗移纠错为位移`() {
        assertEquals("位移", corrector.normalize("佗移"))
    }

    // ============ ③ 整串包含取最长 ============

    @Test fun `位移干员命中位移`() {
        assertEquals("位移", corrector.normalize("位移干员"))
    }

    @Test
    fun `费用回复治疗必须命中费用回复`() {
        // 同时包含「费用回复」和「治疗」，按声明顺序会先命中 2 字「治疗」—— 必须取最长
        assertEquals("费用回复", corrector.normalize("费用回复治疗"))
    }

    // ============ ④ 残片必须唯一命中 ============

    @Test
    fun `干员残片不唯一必须放弃`() {
        // 「干员」能装进近卫/狙击/…/高级资深干员等 9 个标签 —— 取最长会凭空造出 6★ 结论
        assertNull(corrector.normalize("干员"))
    }

    @Test
    fun `资深残片不唯一必须放弃`() {
        // 「资深」同时是「资深干员」「高级资深干员」的子串 → 不唯一 → null
        assertNull(corrector.normalize("资深"))
    }

    @Test
    fun `费用回唯一前缀可纠正`() {
        // 「费用回」只可能是「费用回复」→ 唯一命中接受
        assertEquals("费用回复", corrector.normalize("费用回"))
    }

    // ============ ⑥ 有序子序列必须唯一 ============

    @Test
    fun `费复子序列纠正为费用回复`() {
        // OCR 抽掉中间字：费用回复 → 「费复」，编辑距离为 2，只有子序列规则够得到
        assertEquals("费用回复", corrector.normalize("费复"))
    }

    @Test
    fun `快速活子序列唯一时纠正`() {
        val hit = corrector.normalize("快速活")
        // 「快速活」是「快速复活」的子序列；若命中必须只能是它
        if (hit != null) assertEquals("快速复活", hit)
    }

    // ============ 跨行防拼接 ============

    @Test
    fun `跨行不拼接 资深加干员不得拼出资深干员`() {
        // 判别有足够区分度的用例：
        //   · 若两行被拼成「资深干员」→ 规则① 精确命中（假阳性路径）
        //   · 按行分段时：「资深」规则④不唯一→null，「干员」同样不唯一→null
        // 所以 null 才证明行边界被守住了。
        assertNull(corrector.normalize("资深\n干员"))
    }

    @Test
    fun `跨行首行可命中时按行优先`() {
        // 「近战」单行本身会被兜底纠错成「近战位」（见下条测试），
        // 多行时按行序取第一个命中 —— 钉住这个顺序语义。
        assertEquals("近战位", corrector.normalize("近战\n位移"))
    }

    @Test
    fun `记录参考行为 单行近战会被jaccard兜底成近战位`() {
        // 注意：这是参考实现⑦兜底规则的已知特性 —— 「近战」与「近战位」字符完全重合，
        // jaccard 得分 0.96 ≥ 0.55，即使规则④ 判它信息不足，兜底仍会命中。
        // 防假阳性靠的是「行不拼接 + 整帧 OCR 行边界清晰」，而不是这条规则本身。
        // 此测试钉住该行为，若未来收紧兜底阈值需同步评估。
        assertEquals("近战位", corrector.normalize("近战"))
    }

    @Test
    fun `多行取第一个能命中的行`() {
        assertEquals("位移", corrector.normalize("杂物噪点\n位移\n"))
    }

    @Test
    fun `行计数判据与Java trim对齐 U+3000不算空白`() {
        // U+3000（表意空格）在 Java trim 语义下不算空白 → 「费回\n　」是两行 →
        // 逐行路径，「费回」子序列唯一命中「费用回复」。
        // 若误用 Kotlin isNotBlank()，表意空格行被当空白 → 单行拼接路径 → null。
        assertEquals("费用回复", corrector.normalize("费回\n　"))
    }

    // ============ isExactTag / plausibleTags ============

    @Test fun `isExactTag 区分真命中与纠错猜测`() {
        assertTrue(corrector.isExactTag("费用回复"))
        assertFalse(corrector.isExactTag("费用回"))      // 截断残片不算真命中
        assertFalse(corrector.isExactTag("佗移"))
    }

    @Test
    fun `plausibleTags 只收强相关`() {
        val c = corrector.plausibleTags("辅助")
        assertTrue("「辅助」是真前缀，应指向辅助干员", c.contains("辅助干员"))
        assertFalse("不应扩散到无关词", c.contains("位移"))
        assertFalse(c.contains("生存"))
    }

    @Test
    fun `plausibleTags 费用回指向费用回复`() {
        assertEquals(listOf("费用回复"), corrector.plausibleTags("费用回"))
    }

    // ============ 别名表 ============

    @Test
    fun `别名表优先于启发式`() {
        val withAlias = TagCorrector(
            aliases = mapOf("支援机械" to listOf("支揾机械"))
        )
        assertEquals("支援机械", withAlias.normalize("支揾机械"))
        // 没有别名表的实例对同一输入可能 null 或纠错，但不能崩
        corrector.normalize("支揾机械")
    }

    // ============ 基本工具函数 ============

    @Test fun `编辑距离基本正确`() {
        assertEquals(0, TagCorrector.editDistance("位移", "位移"))
        assertEquals(1, TagCorrector.editDistance("佗移", "位移"))
        assertEquals(2, TagCorrector.editDistance("费复", "费用回复"))
    }

    @Test fun `子序列判断`() {
        assertTrue(TagCorrector.isSubsequence("费复", "费用回复"))
        assertFalse(TagCorrector.isSubsequence("复费", "费用回复"))  // 顺序敏感
    }

    // ============ TagAssigner 全局分配 ============

    @Test
    fun `全局分配 轮转匹配保证互不相同`() {
        // 注意：参考实现是贪心轮转，不做最优二分匹配 ——
        // 槽位0候选[辅助干员,位移]、槽位1候选[辅助干员] 时，
        // 槽位0先抢走「辅助干员」，槽位1落空，结果只有 1 个。
        // 这符合「宁可少认不编造」的铁律；更优匹配（槽位0取位移）留待 M2 改进。
        val greedy = TagAssigner.assign(listOf(
            listOf("辅助干员", "位移"),
            listOf("辅助干员"),
        ))
        assertEquals(1, greedy.size)
        assertEquals(listOf("辅助干员"), greedy)

        // 候选错开时能正常分满
        val out = TagAssigner.assign(listOf(
            listOf("位移", "辅助干员"),
            listOf("辅助干员"),
        ))
        assertEquals(2, out.size)
        assertEquals(out.size, out.toSet().size)
    }

    @Test
    fun `全局分配 宁可少认不编造`() {
        // 两个槽位候选完全相同且只有一个候选 → 只能分到一个，绝不编第 2 个
        val out = TagAssigner.assign(listOf(
            listOf("位移"),
            listOf("位移"),
        ))
        assertEquals(1, out.size)
    }
}
