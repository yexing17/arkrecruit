package com.arkrecruit.vision

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * 实时帧的几何变换工具（M4）：虚拟旋转行采样 + 倾斜角估计。
 *
 * 与 ChipDetector 的关系：检测器本身只认「行是水平的」，
 * 相机画面倾斜 15° 时同一行 chip 的纵向跨度超过行聚类容差，直接检测会碎行。
 * 这里的思路是不改检测器，而是把**采样网格**旋转到与画面对齐 ——
 * RowSource 是纯接口，旋转载体零拷贝、JVM 可测。
 */
object FrameGeometry {

    /**
     * 逆映射仿射行采样：把源图像按 angleDeg（绕 centerX/centerY）虚拟旋转。
     *
     * 正向旋转定义：源图像内容顺时针旋转 angleDeg 度后得到本视图。
     * 用途：画面里的 chip 行倾斜 +θ（右端偏低）时，用 angleDeg=-θ 采样，
     * 旋转视图里行恢复水平，检测器的行聚类/列对齐全部照旧工作。
     *
     * 采样是最近邻（检测只需要亮度粗采样，不需要双线性）。
     * 旋转视图外的区域读作白色（亮），不产生假深色像素。
     */
    class RotatedRowSource(
        private val src: ChipDetector.RowSource,
        val angleDeg: Double,
        val centerX: Double,
        val centerY: Double,
    ) : ChipDetector.RowSource {
        override val width: Int get() = src.width
        override val height: Int get() = src.height

        private val rad = Math.toRadians(angleDeg)
        private val cosA = cos(rad)
        private val sinA = sin(rad)

        override fun readRow(y: Int, dst: IntArray) {
            // 逆映射：旋转视图的 (x,y) 来自源的哪个像素。
            // 正向旋转 R(θ) 的逆是 R(-θ)：source = center + R(-θ)·(view - center)
            val rowBuf = IntArray(src.width)
            var lastSy = -1
            for (x in 0 until width) {
                val dx = x - centerX
                val dy = y - centerY
                val sx = (centerX + dx * cosA + dy * sinA).toInt()
                val sy = (centerY - dx * sinA + dy * cosA).toInt()
                dst[x] = if (sx in 0 until src.width && sy in 0 until src.height) {
                    if (sy != lastSy) {
                        src.readRow(sy, rowBuf)
                        lastSy = sy
                    }
                    rowBuf[sx]
                } else {
                    // 视图外 = 白色（亮），不参与深色连通域
                    -1  // 0xFFFFFFFF as Int
                }
            }
        }

        /**
         * 正向变换：旋转视图坐标 → 源图坐标。
         * 检测得到的矩形在旋转视图里，画 overlay 和裁切都要回到源坐标系。
         */
        fun viewToSourceX(vx: Double, vy: Double): Double =
            centerX + (vx - centerX) * cosA + (vy - centerY) * sinA

        fun viewToSourceY(vx: Double, vy: Double): Double =
            centerY - (vx - centerX) * sinA + (vy - centerY) * cosA
    }

}
