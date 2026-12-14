package com.arkrecruit.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * DONE 守望的场景存在性判定（ScenePresence）回归测试。
 *
 * v0.6.2 确认项：全幅 pickTagGroup 是单胜者，带外更大的对齐组抢占胜者后
 * 带内的真实场景被判「无场景」→ 静止画面约 7 秒 reset→锁定→OCR→出结果循环。
 * 修复：先在取景带内过滤再分组 —— 这里验证的就是这条链。
 */
class ScenePresenceTest {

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

    /** 与 DeskewedDetectionTest 同一几何：倾斜 tilt 度的 3+2 标签区（逆时针为正） */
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

    /** 覆盖公招标签区的取景带（含 2% 容差余量语义，测试里直接用宽边距） */
    private val band = DeskewedDetection.BandRect(250f, 180f, 620f, 320f)

    private fun outOfBandGroup(c: Canvas, y0: Double = 800.0) {
        for ((xs, y) in listOf(
            listOf(300.0, 403.0, 506.0) to y0,
            listOf(300.0, 403.0, 506.0) to (y0 + 44.0),
        )) {
            for (x in xs) c.rotatedRect(x, y, 95.0, 28.0, 0.0)
        }
    }

    private fun presentOf(src: ChipDetector.RowSource, angle: Double, useBand: Boolean): Boolean {
        val cx = src.width / 2.0
        val cy = src.height / 2.0
        val thr = ChipDetector.adaptiveLuminanceThreshold(src)
        val view = if (angle == 0.0) src else FrameGeometry.RotatedRowSource(src, angle, cx, cy)
        return ScenePresence.present(view, thr, angle, cx, cy, if (useBand) band else null)
    }

    @Test
    fun `带内 5 chip + 带外更大组：带过滤后场景存在`() {
        val c = tiltedRecruit(0.0)
        outOfBandGroup(c)
        val src = c.toSource()
        assertTrue("带内场景应判存在", presentOf(src, 0.0, useBand = true))
    }

    @Test
    fun `回归复现：不带过滤时带外 6 chip 组抢占胜者（不等于5）`() {
        val c = tiltedRecruit(0.0)
        outOfBandGroup(c)
        val src = c.toSource()
        // 旧守望语义（全幅 pickTagGroup）：胜出组是带外 6 chip，size != 5 → 误判无场景。
        // 这就是静止画面周期性 reset 的根因，测试固化这个反例确保过滤是必要的。
        assertFalse("全幅守望会把带内场景误判为不存在", presentOf(src, 0.0, useBand = false))
    }

    @Test
    fun `只有带外组：带内场景不存在（不误判为存在）`() {
        val c = Canvas(1500, 940)
        outOfBandGroup(c)
        val src = c.toSource()
        assertFalse("带外组不能算带内场景", presentOf(src, 0.0, useBand = true))
    }

    @Test
    fun `空白画面：场景不存在`() {
        val c = Canvas(1500, 940)
        assertFalse(presentOf(c.toSource(), 0.0, useBand = true))
    }

    @Test
    fun `倾斜 15°：非零锁定角度下带过滤按源坐标判断`() {
        // 锁定阶段的等价流程：先在干净画面扫描出胜出角并记录组位置，
        // 之后帧里可能混入带外大组 —— 守望必须仍按非零角度反变换判带内场景。
        // 这条 view→source 分支是 v0.6.2 测试缺口（tilt=5° 时胜出角实为 0°）。
        val clean = tiltedRecruit(15.0).toSource()
        val thr = ChipDetector.adaptiveLuminanceThreshold(clean)
        val initial = DeskewedDetection.detect(clean, thr, refine = false)
        assertTrue("15° 倾斜的胜出角应非零", kotlin.math.abs(initial.angleDeg) >= 5.0)
        assertEquals(5, initial.group.size)

        // 用检出组的源坐标外接框+边距建带（真实条带有纵向余量，覆盖倾斜位移）
        var l = Float.MAX_VALUE
        var t = Float.MAX_VALUE
        var r = Float.MIN_VALUE
        var b = Float.MIN_VALUE
        for (chip in initial.group) {
            val q = initial.quadInSource(chip)
            for (i in 0 until 4) {
                l = kotlin.math.min(l, q[i * 2])
                r = kotlin.math.max(r, q[i * 2])
                t = kotlin.math.min(t, q[i * 2 + 1])
                b = kotlin.math.max(b, q[i * 2 + 1])
            }
        }
        val tiltBand = DeskewedDetection.BandRect(l - 12f, t - 12f, r + 12f, b + 12f)

        // 之后的帧：同样的倾斜标签 + 带外更大的 6 chip 组
        val c2 = tiltedRecruit(15.0)
        outOfBandGroup(c2)
        val src2 = c2.toSource()
        val thr2 = ChipDetector.adaptiveLuminanceThreshold(src2)
        val cx = src2.width / 2.0
        val cy = src2.height / 2.0
        val view = FrameGeometry.RotatedRowSource(src2, initial.angleDeg, cx, cy)
        assertTrue(
            "非零角度下带内场景应判存在（angle=${initial.angleDeg}）",
            ScenePresence.present(view, thr2, initial.angleDeg, cx, cy, tiltBand),
        )
        // 对照：反变换角度错置（按 0° 映射）时不能保证组落在同一带内 —
        // 验证上面通过的断言确实依赖正确的 view→source 映射，而不是宽松带
        assertFalse(
            "角度错置时映射错位，场景不应误判存在",
            ScenePresence.present(view, thr2, 0.0, cx, cy, tiltBand),
        )
    }
}
