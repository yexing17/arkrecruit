package com.arkrecruit.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 抗倾斜扫描检测的 JVM 测试 —— M4「倾斜 15° 内可用」验收的算法底座。
 *
 * 合成画面是**反向旋转**出来的（内容逆时针转 tilt），扫描必须找到
 * 正确的采样角度并检出完整 5 chip 组。符号正确性由检出结果本身背书 ——
 * 错误方向会把行进一步打碎，组必然更小。
 */
class DeskewedDetectionTest {

    private class Canvas(val w: Int, val h: Int) {
        val px = IntArray(w * h) { 0xFFCCCCCC.toInt() }

        fun rotatedRect(cx: Double, cy: Double, w: Double, h: Double, angleDeg: Double, lum: Int = 60) {
            val c = 0xFF000000.toInt() or (lum shl 16) or (lum shl 8) or lum
            val rad = Math.toRadians(angleDeg)
            val cosA = cos(rad)
            val sinA = sin(rad)
            for (y in (cy - w).toInt() - 10 until (cy + w).toInt() + 10) {
                for (x in (cx - w).toInt() - 10 until (cx + w).toInt() + 10) {
                    if (x !in 0 until this.w || y !in 0 until this.h) continue
                    val dx = x - cx
                    val dy = y - cy
                    val lx = dx * cosA + dy * sinA
                    val ly = -dx * sinA + dy * cosA
                    if (abs(lx) <= w / 2 && abs(ly) <= h / 2) px[y * this.w + x] = c
                }
            }
        }

        fun toSource() = ChipDetector.ArrayRowSource(w, h, px)
    }

    /** 倾斜 tilt 度的公招标签区（逆时针为正），几何缩放自红米 KPad2 实测 */
    private fun tiltedRecruit(tiltDeg: Double): Canvas {
        val c = Canvas(1500, 940)
        val rcx = 750.0
        val rcy = 470.0
        val rows = listOf(
            listOf(318.0, 420.0, 523.0) to 221.0,
            listOf(318.0, 420.0) to 265.0,
        )
        val rad = Math.toRadians(tiltDeg)
        val cosA = cos(rad)
        val sinA = sin(rad)
        for ((xs, y) in rows) {
            for (x in xs) {
                val dx = x - rcx
                val dy = y - rcy
                val rx = rcx + dx * cosA - dy * sinA
                val ry = rcy + dx * sinA + dy * cosA
                c.rotatedRect(rx, ry, 95.0, 28.0, tiltDeg)
            }
        }
        return c
    }

    private fun scan(c: Canvas): DeskewedDetection.Deskewed {
        val src = c.toSource()
        val thr = ChipDetector.adaptiveLuminanceThreshold(src)
        return DeskewedDetection.detect(src, thr)
    }

    @Test
    fun `水平画面：检出 5 chip，角度为 0`() {
        val r = scan(tiltedRecruit(0.0))
        assertEquals(5, r.group.size)
        assertEquals(0.0, r.angleDeg, 0.001)
    }

    @Test
    fun `倾斜 +5°：检出完整 5 chip`() {
        val r = scan(tiltedRecruit(5.0))
        assertEquals(5, r.group.size)
    }

    @Test
    fun `倾斜 -10°：检出完整 5 chip`() {
        val r = scan(tiltedRecruit(-10.0))
        assertEquals(5, r.group.size)
    }

    @Test
    fun `倾斜 +15°：验收边界，检出完整 5 chip`() {
        val r = scan(tiltedRecruit(15.0))
        assertEquals(5, r.group.size)
    }

    @Test
    fun `倾斜 -15°：验收边界（反向），检出完整 5 chip`() {
        val r = scan(tiltedRecruit(-15.0))
        assertEquals(5, r.group.size)
    }

    @Test
    fun `胜出角度与画面倾斜符号相反且数值接近`() {
        // 内容逆时针转 +10°（右端抬高）→ 采样需要顺时针转回 → 胜出角应为负
        val r = scan(tiltedRecruit(10.0))
        assertEquals(5, r.group.size)
        assertTrue("采样角 ${r.angleDeg} 应与倾斜 +10° 反号", r.angleDeg < 0)
        assertTrue("采样角 ${r.angleDeg} 数值应在 5~15 之间", abs(r.angleDeg) in 5.0..15.0)
    }

    @Test
    fun `反投影：旋转视图四角映射回源图坐标有界`() {
        val c = tiltedRecruit(10.0)
        val r = scan(c)
        assertEquals(5, r.group.size)
        for (chip in r.group) {
            val q = r.quadInSource(chip)
            for (i in 0 until 4) {
                assertTrue("x 应在画面附近", q[i * 2] > -100 && q[i * 2] < c.w + 100)
                assertTrue("y 应在画面附近", q[i * 2 + 1] > -100 && q[i * 2 + 1] < c.h + 100)
            }
        }
    }

    @Test
    fun `无标签画面：组为空不崩溃`() {
        val c = Canvas(1500, 940)
        val r = scan(c)
        assertTrue(r.group.size <= 1)
    }
}
