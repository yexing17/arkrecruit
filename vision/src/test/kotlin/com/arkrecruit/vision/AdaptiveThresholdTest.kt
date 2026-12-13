package com.arkrecruit.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 相机自适应阈值（Otsu）的 JVM 单元测试。
 *
 * 核心场景：相机画面不像截图那样「深灰按钮 + 浅灰底」，
 * 环境光会让整体亮度偏移 —— 固定 95 阈值在暖光下漏检、暗光下粘连。
 * Otsu 必须在各种亮度偏移下都给出能分离按钮与背景的分割点。
 */
class AdaptiveThresholdTest {

    /** 亮度可整体偏移的合成画布：chip 深灰、背景亮灰，差距固定但基准可变 */
    private class Canvas(val w: Int, val h: Int, val bgLum: Int) {
        val px = IntArray(w * h) { lum2argb(bgLum) }

        fun rect(l: Int, t: Int, r: Int, b: Int, lum: Int) {
            val c = lum2argb(lum)
            for (y in t until b.coerceAtMost(h)) {
                for (x in l until r.coerceAtMost(w)) {
                    if (x >= 0 && y >= 0) px[y * w + x] = c
                }
            }
        }

        fun toSource() = ChipDetector.ArrayRowSource(w, h, px)

        companion object {
            fun lum2argb(l: Int): Int = 0xFF000000.toInt() or (l shl 16) or (l shl 8) or l
        }
    }

    /** 取景带内合成两行 chip（3+2），带指定基准亮度偏移 */
    private fun bandCanvas(bgLum: Int, chipLum: Int): Canvas {
        // 取景带典型尺寸：2000px 宽 × 560px 高（对应 4:3 照片 0.28 高度比）
        val c = Canvas(2000, 560, bgLum)
        val w = 190
        val h = 56
        // 第一行 y=120，第二行 y=240，x 起点 200/420/640 与 200/420
        var x = 200
        for (i in 0 until 3) {
            c.rect(x, 120, x + w, 120 + h, chipLum)
            x += 220
        }
        x = 200
        for (i in 0 until 2) {
            c.rect(x, 240, x + w, 240 + h, chipLum)
            x += 220
        }
        return c
    }

    @Test
    fun `截图亮度场景：阈值接近参考的 95`() {
        // bg 204 / chip 60 —— 截图的典型分布
        val c = bandCanvas(bgLum = 204, chipLum = 60)
        val t = ChipDetector.adaptiveLuminanceThreshold(c.toSource())
        assertTrue("阈值 $t 应能把 chip(60) 与 bg(204) 分开", t in 61..203)
    }

    @Test
    fun `暖光高亮场景：阈值自动上浮，不漏检`() {
        // 暖光下整体 +40：bg 244 / chip 100。固定 95 会把 chip(100) 判亮 → 漏检
        val c = bandCanvas(bgLum = 244, chipLum = 100)
        val t = ChipDetector.adaptiveLuminanceThreshold(c.toSource())
        assertTrue("暖光下阈值 $t 必须 > chip 亮度 100", t > 100)
        // 且自适应阈值下 chip 能被检出 5 个
        val boxes = ChipDetector.findDarkBars(c.toSource(), t)
        val group = ChipDetector.pickTagGroup(boxes)
        assertEquals(5, group.size)
    }

    @Test
    fun `暗光场景：阈值自动下浮但不低于钳制下限`() {
        // 暗光：bg 120 / chip 40。固定 95 会把 bg(120) 大片误判边缘情况
        val c = bandCanvas(bgLum = 120, chipLum = 40)
        val t = ChipDetector.adaptiveLuminanceThreshold(c.toSource())
        assertTrue("暗光下阈值 $t 应在 chip(40) 与 bg(120) 之间", t in 41..119)
        assertTrue("阈值 $t 不低于钳制下限 60", t >= 60)
        val boxes = ChipDetector.findDarkBars(c.toSource(), t)
        val group = ChipDetector.pickTagGroup(boxes)
        assertEquals(5, group.size)
    }

    @Test
    fun `强光极限：阈值上浮后 chip 仍被检出（钳制 160 曾把此场景变成全漏检）`() {
        // 接近纯白 bg 252 / chip 200（极端反光）：Otsu 裸值 ~226，天然正确分割点。
        // 审查实锤：钳制上限 160 时 chip 暗像素占比精确为 0 —— 必漏检。
        // 正确语义是「分割点落在 chip 与 bg 之间」，而不是「阈值越低越安全」。
        val c = bandCanvas(bgLum = 252, chipLum = 200)
        val src = c.toSource()
        val t = ChipDetector.adaptiveLuminanceThreshold(src)
        assertTrue("阈值 $t 必须 > chip 亮度 200 才能把 chip 判暗", t > 200)
        val boxes = ChipDetector.findDarkBars(src, t)
        assertEquals(5, ChipDetector.pickTagGroup(boxes).size)
    }

    @Test
    fun `明亮场景 chip165 bg225 分割点上浮不丢检`() {
        // 审查数值复现场景：台灯反光下 chip 与面板同时变亮但间隔仍 60
        val c = bandCanvas(bgLum = 225, chipLum = 165)
        val src = c.toSource()
        val t = ChipDetector.adaptiveLuminanceThreshold(src)
        assertTrue("阈值 $t 应在 chip(165) 与 bg(225) 之间", t in 166..224)
        val boxes = ChipDetector.findDarkBars(src, t)
        assertEquals(5, ChipDetector.pickTagGroup(boxes).size)
    }

    @Test
    fun `全黑画面：不崩溃，返回钳制值`() {
        val c = Canvas(800, 400, 10)
        val t = ChipDetector.adaptiveLuminanceThreshold(c.toSource())
        assertTrue(t in 60..160)
    }

    @Test
    fun `全白画面：不崩溃，返回钳制值`() {
        val c = Canvas(800, 400, 250)
        val t = ChipDetector.adaptiveLuminanceThreshold(c.toSource())
        assertTrue(t in 60..160)
    }

    @Test
    fun `自适应阈值下真实几何仍检出 5 chip（红米 KPad2 参数 + 暖光偏移）`() {
        // 用参考实测几何，但整体亮度偏移到暖光口径
        val c = Canvas(3008, 1880, 230)
        val chipLum = 95  // 暖光下 chip 亮度 95 —— 固定阈值边界，必漏
        val w = 190
        val h = 56
        var x = 636
        for (i in 0 until 3) {
            c.rect(x, 442, x + w, 442 + h, chipLum)
            x += if (i == 0) 204 else 206
        }
        x = 636
        for (i in 0 until 2) {
            c.rect(x, 530, x + w, 530 + h, chipLum)
            x += 204
        }
        val t = ChipDetector.adaptiveLuminanceThreshold(c.toSource())
        val boxes = ChipDetector.findDarkBars(c.toSource(), t)
        val group = ChipDetector.pickTagGroup(boxes)
        assertEquals("暖光下(chip=95)固定阈值必漏检，自适应应检出全部 5 个", 5, group.size)
    }

    @Test
    fun `固定阈值路径不受影响：默认参数仍为 95`() {
        // 差分测试与 M2 截图路径的契约：不传参时行为与参考完全一致
        val c = bandCanvas(bgLum = 204, chipLum = 60)
        val boxesDefault = ChipDetector.findDarkBars(c.toSource())
        val boxes95 = ChipDetector.findDarkBars(c.toSource(), 95)
        assertEquals(boxes95, boxesDefault)
        assertEquals(5, ChipDetector.pickTagGroup(boxesDefault).size)
    }
}
