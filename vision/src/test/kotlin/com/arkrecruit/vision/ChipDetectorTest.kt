package com.arkrecruit.vision

import com.arkrecruit.vision.ChipDetector.IntRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ChipDetector 的 JVM 单元测试。
 *
 * 关键策略：测试图像不是随手编的 —— 几何数据直接取自参考项目注释里记录的
 * 真机实测（一加15、红米 KPad2 3008×1880），确保移植后的检测器在
 * 「曾经让参考项目出 bug 的画面」上行为正确。
 *
 * 注意：采样图上的坐标与原图坐标差一个采样倍率 sw（短边/320），
 * 测试里按参考注释给的**原图坐标**合成图像。
 */
class ChipDetectorTest {

    // ---------- 合成图像工具 ----------

    /** 在白色（亮）背景上画深色矩形，模拟公招界面 */
    private class Canvas(val w: Int, val h: Int) {
        val px = IntArray(w * h) { 0xFFCCCCCC.toInt() }  // 亮灰底（亮度 ~204 > 95）

        fun darkRect(l: Int, t: Int, r: Int, b: Int, lum: Int = 60) {
            // 深灰 chip（亮度 60 < 95）
            val c = 0xFF000000.toInt() or (lum shl 16) or (lum shl 8) or lum
            for (y in t until b.coerceAtMost(h)) {
                for (x in l until r.coerceAtMost(w)) {
                    if (x >= 0 && y >= 0) px[y * w + x] = c
                }
            }
        }

        fun toSource() = ChipDetector.ArrayRowSource(w, h, px)
    }

    /** 按参考实测数据合成的公招标签区（红米 KPad2 几何，3008×1880） */
    private fun recruitCanvas(): Pair<Canvas, List<IntRect>> {
        val c = Canvas(3008, 1880)
        // 标签第一行 y=442 x=[636,840,1046]，高 56，宽 ~170（间距 204/206 是「左起点间距」）
        // 第二行 y=530 x=[636,840]
        val chips = mutableListOf<IntRect>()
        val w = 170
        val h = 56
        var x = 636
        for (i in 0 until 3) {
            c.darkRect(x, 442, x + w, 442 + h)
            chips.add(IntRect(x, 442, x + w, 442 + h))
            x += if (i == 0) 204 else 206
        }
        x = 636
        for (i in 0 until 2) {
            c.darkRect(x, 530, x + w, 530 + h)
            chips.add(IntRect(x, 530, x + w, 530 + h))
            x += 204
        }
        return c to chips
    }

    /** 容差比较：检测框与原框中心接近即可（降采样会取整） */
    private fun assertRectNear(expect: IntRect, actual: IntRect, tol: Int = 24) {
        assertTrue(
            "期望 $expect 附近，实际 $actual",
            kotlin.math.abs(expect.left - actual.left) <= tol &&
                kotlin.math.abs(expect.top - actual.top) <= tol &&
                kotlin.math.abs(expect.width - actual.width) <= tol * 2 &&
                kotlin.math.abs(expect.height - actual.height) <= tol * 2,
        )
    }

    // ---------- findDarkBars ----------

    @Test
    fun `findDarkBars 检出标准5个标签按钮`() {
        val (canvas, chips) = recruitCanvas()
        val bars = ChipDetector.findDarkBars(canvas.toSource())
        // 5 个 chip 都应被检出（可能有其它噪声，但至少包含这 5 个位置）
        for (chip in chips) {
            assertTrue(
                "未检出 chip $chip，检出集: $bars",
                bars.any { kotlin.math.abs(it.left - chip.left) <= 24 && kotlin.math.abs(it.top - chip.top) <= 24 },
            )
        }
    }

    @Test
    fun `findDarkBars 亮底噪不误检`() {
        val c = Canvas(1280, 720)  // 全亮图
        val bars = ChipDetector.findDarkBars(c.toSource())
        assertTrue("亮图不应检出任何深色条", bars.isEmpty())
    }

    @Test
    fun `findDarkBars 竖屏分辨率不丢按钮`() {
        // 参考 v2.9 修复：竖屏时按钮采样宽 42~43px，minW=45 会漏检
        // 竖屏 1080×2400，标签区在中间横排
        val c = Canvas(1080, 2400)
        val w = 150
        val h = 52
        var x = 240
        for (i in 0 until 3) {
            c.darkRect(x, 1100, x + w, 1100 + h)
            x += 190
        }
        val bars = ChipDetector.findDarkBars(c.toSource())
        assertTrue("竖屏下应至少检出 3 个按钮，实际 ${bars.size}: $bars", bars.size >= 3)
    }

    @Test
    fun `findDarkBars 过滤掉长宽比不合格的噪声`() {
        val c = Canvas(3008, 1880)
        // 接近正方形的深色块（aspect ~1 < 1.4 应过滤）
        c.darkRect(100, 100, 180, 180)
        // 超细长条（aspect 20 > 7 应过滤）
        c.darkRect(100, 300, 1100, 340)
        // 合格的 chip 形状
        c.darkRect(636, 442, 806, 498)
        val bars = ChipDetector.findDarkBars(c.toSource())
        assertEquals("只有合格形状的 chip 应被保留: $bars", 1, bars.size)
    }

    // ---------- pickTagGroup ----------

    @Test
    fun `pickTagGroup 从干扰元素中选出3+2标签组`() {
        // 一加15 实测布局（参考注释）：
        //   y=154  x=[464,642,844,1538] 间距 178/202/694 → 不等距
        //   y=334  x=[638,840]          → 等距但孤立成行
        //   y=442  x=[636,840,1046]     → 标签第一行
        //   y=530  x=[636,840]          → 标签第二行
        val noise1 = listOf(464, 642, 844, 1538).map { IntRect(it, 154, it + 170, 210) }
        val noise2 = listOf(638, 840).map { IntRect(it, 334, it + 170, 402) }
        val row1 = listOf(636, 840, 1046).map { IntRect(it, 442, it + 170, 498) }
        val row2 = listOf(636, 840).map { IntRect(it, 530, it + 170, 586) }
        val all = noise1 + noise2 + row1 + row2

        val group = ChipDetector.pickTagGroup(all)
        assertEquals("应选出 5 个标签按钮: $group", 5, group.size)
        assertTrue(
            "选出的应全部是标签行成员",
            group.all { g -> (row1 + row2).any { it.left == g.left && it.top == g.top } },
        )
    }

    @Test
    fun `pickTagGroup 高度不一致的行不混组`() {
        // 「招募时限」箭头高 68 vs 按钮 56（差 21% > 15%）必须被排除
        val arrowRow = listOf(636, 840).map { IntRect(it, 340, it + 170, 408) }   // 高 68
        val row1 = listOf(636, 840, 1046).map { IntRect(it, 442, it + 170, 498) } // 高 56
        val row2 = listOf(636, 840).map { IntRect(it, 530, it + 170, 586) }
        val group = ChipDetector.pickTagGroup(arrowRow + row1 + row2)
        assertEquals(5, group.size)
        assertFalse(group.any { it.height == 68 })
    }

    @Test
    fun `dropOutliers 剔除点击刷新标签文字`() {
        // 红米实测：第二行 x=[885,1275,2615]，2615 是「点击刷新标签」文字，间距 1340 异常
        val row = listOf(885, 1275, 2615).map { IntRect(it, 530, it + 170, 586) }
        val clean = ChipDetector.dropOutliers(row)
        assertEquals("应剔除 x=2615 的离群文字: $clean", 2, clean.size)
        assertTrue(clean.none { it.left == 2615 })
    }

    @Test
    fun `dropOutliers 间距中位数取下中位`() {
        // 反例防御：间距 [390,1340]，若取上中位 1340，正常的 390 反而被判离群
        // 三元素 x=[885,1275,2615]: gaps 390/1340 → 下中位是 390 → 链 [885,1275] 保留
        val row = listOf(885, 1275, 2615).map { IntRect(it, 100, it + 170, 156) }
        val clean = ChipDetector.dropOutliers(row)
        assertTrue(clean.any { it.left == 885 })
    }

    // ---------- evenlySpaced ----------

    @Test
    fun `evenlySpaced 等距行通过`() {
        val row = listOf(636, 840, 1046).map { IntRect(it, 442, it + 170, 498) }
        assertTrue(ChipDetector.evenlySpaced(row))
    }

    @Test
    fun `evenlySpaced 不等距行拒绝`() {
        val row = listOf(464, 642, 844).map { IntRect(it, 154, it + 170, 210) }
        // 间距 178/202：sd/avg = 12/190 = 6.3% < 12% → 这个其实算等距！
        // 参考注释里不等距的是 [464,642,844,1538]：694 把均值拉爆
        val row4 = listOf(464, 642, 844, 1538).map { IntRect(it, 154, it + 170, 210) }
        assertFalse(ChipDetector.evenlySpaced(row4))
    }

    @Test
    fun `evenlySpaced 两元素用间隙判定`() {
        // 两元素：间隙 = 左2 - 右1（不是起点间距）
        val ok = listOf(IntRect(636, 442, 806, 498), IntRect(840, 442, 1010, 498))
        assertTrue(ChipDetector.evenlySpaced(ok))
        // 重叠（负间隙）不行
        val overlap = listOf(IntRect(636, 442, 900, 498), IntRect(840, 442, 1010, 498))
        assertFalse(ChipDetector.evenlySpaced(overlap))
    }

    // ---------- safeCropRect ----------

    @Test
    fun `safeCropRect 留边不越过相邻按钮`() {
        // 「费用回复」修法验证：间距 20px 时右留边必须 < 10
        val a = IntRect(636, 442, 806, 498)   // 费用回复
        val b = IntRect(826, 442, 996, 498)   // 紧邻的群攻（间距 20）
        val crop = ChipDetector.safeCropRect(a, listOf(a, b))
        assertTrue(
            "右缘 ${crop.right} 必须不越过邻居左缘 826（留边 gap/2-1=9）",
            crop.right <= 826,
        )
        assertTrue("仍要有少量留边", crop.right > a.right)
    }

    @Test
    fun `safeCropRect 无邻居时用默认留边`() {
        val a = IntRect(636, 442, 806, 498)  // 高 56 → base = 56/12 = 4
        val crop = ChipDetector.safeCropRect(a, listOf(a))
        assertEquals(a.left - 4, crop.left)
        assertEquals(a.right + 4, crop.right)
        assertEquals(a.top - 4, crop.top)
        assertEquals(a.bottom + 4, crop.bottom)
    }

    // ---------- rowsOf ----------

    @Test
    fun `rowsOf 统计横跨行数`() {
        val group = listOf(
            IntRect(636, 442, 806, 498),
            IntRect(840, 442, 1010, 498),
            IntRect(636, 530, 806, 586),
        )
        assertEquals(2, ChipDetector.rowsOf(group))
    }
}
