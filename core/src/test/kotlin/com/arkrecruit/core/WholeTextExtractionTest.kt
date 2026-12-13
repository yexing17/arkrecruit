package com.arkrecruit.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 整屏文本标签提取的子串膨胀防护测试（审查确认项） */
class WholeTextExtractionTest {

    private val corrector = TagCorrector()

    @Test
    fun `高级资深干员不产生幻影资深干员`() {
        // 核心回归：OCR 完全正确时 contains 语义会凭空多认「资深干员」
        val tags = corrector.extractTagsFromWholeText("高级资深干员")
        assertEquals(listOf("高级资深干员"), tags)
        assertFalse("绝不能有幻影子串标签", tags.contains("资深干员"))
    }

    @Test
    fun `两个标签分别独立成行时都能认出`() {
        val tags = corrector.extractTagsFromWholeText("资深干员\n高级资深干员")
        assertTrue(tags.contains("资深干员"))
        assertTrue(tags.contains("高级资深干员"))
        assertEquals(2, tags.size)
    }

    @Test
    fun `同一行粘连的两个标签都能拆出`() {
        // 整屏 OCR 常把相邻标签拼进一行：「近战位费用回复」
        val tags = corrector.extractTagsFromWholeText("近战位费用回复")
        assertTrue(tags.contains("近战位"))
        assertTrue(tags.contains("费用回复"))
    }

    @Test
    fun `粘连长串里的长短标签各归其位`() {
        // 「高级资深干员新手」—— 长标签先命中，残躯「新手」独立成标签
        val tags = corrector.extractTagsFromWholeText("高级资深干员新手")
        assertTrue(tags.contains("高级资深干员"))
        assertTrue(tags.contains("新手"))
        assertFalse(tags.contains("资深干员"))
    }

    @Test
    fun `界面噪声文本不产生标签`() {
        val tags = corrector.extractTagsFromWholeText("招募时限\n01:00:00\n可获得的干员\n联络中")
        assertTrue(tags.isEmpty())
    }

    @Test
    fun `完整公招界面文本模拟`() {
        val whole = """
            招募说明
            招募时限 09:00:00
            可获得的干员
            职业需求(最多3项)
            医疗干员 术师干员 费用回复
            生存 群攻
            人脉资源联络中
        """.trimIndent()
        val tags = corrector.extractTagsFromWholeText(whole)
        assertEquals(5, tags.size)
        for (expect in listOf("医疗干员", "术师干员", "费用回复", "生存", "群攻")) {
            assertTrue("缺 $expect", tags.contains(expect))
        }
    }

    @Test
    fun `同一标签重复出现只认一次`() {
        val tags = corrector.extractTagsFromWholeText("近战位\n近战位")
        assertEquals(1, tags.size)
    }
}

/**
 * 规则重排回归（v0.4.2 审查确认修复）：
 * 补全规则 ④⑥ 先于等长编辑距离 ② —— 截断读出不再被错纠成别的合法标签。
 */
class CorrectorReorderRegressionTest {

    private val corrector = TagCorrector()

    @Test
    fun `医疗 补全为 医疗干员 而不是错纠成 治疗`() {
        // 参考实现自己的注释记录的错误形态：editDistance(医疗,治疗)=1
        assertEquals("医疗干员", corrector.normalize("医疗"))
    }

    @Test
    fun `快速 补全为 快速复活 而不是错纠成 减速`() {
        assertEquals("快速复活", corrector.normalize("快速"))
    }

    @Test
    fun `支援机 补全为 支援机械 而不是错纠成 支援`() {
        assertEquals("支援机械", corrector.normalize("支援机"))
    }

    @Test
    fun `支援机槭 错字仍纠错为 支援机械（编辑距离规则仍在 contains 之前）`() {
        assertEquals("支援机械", corrector.normalize("支援机槭"))
    }

    @Test
    fun `isExactTag 跨行拼接不算精确命中`() {
        // 「资深\n干员」拼起来是「资深干员」但任何一行都不是 —— 幻影 exact 曾短路全部重试
        assertFalse(corrector.isExactTag("资深\n干员"))
    }

    @Test
    fun `isExactTag 单行精确命中`() {
        assertTrue(corrector.isExactTag("高级资深干员\n治疗"))
        assertTrue(corrector.isExactTag("近战\n位移")) // 第二行「位移」是合法标签
    }
}
