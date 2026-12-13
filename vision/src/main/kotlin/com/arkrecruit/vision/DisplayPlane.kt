package com.arkrecruit.vision

import androidx.camera.core.ImageProxy

/**
 * 显示朝向的亮度平面（M4 实时分析的几何检测输入）。
 *
 * 为什么必须物化而不是虚拟行采样（对抗性审查实锤的成本爆炸）：
 *   旧 QuarterTurnRowSource 在 90/270° 下逐输出像素回溯源图 —— 沿一行遍历时
 *   源行号严格单调变化，行缓存数学上永零命中，每个输出像素触发一次完整
 *   YPlane.readRow（1280 次绝对定位字节读）。竖屏手机 rotationDegrees 恒为
 *   90/270，一帧检测就是数亿次字节读、秒级耗时 —— 实时识别实质不可用。
 *
 * 正确做法：每帧一次性把 Y 平面拷贝+旋转成显示朝向的紧凑 ByteArray（O(W·H)
 * 单次遍历，百万像素级 ≈ 几毫秒），之后所有行读都是数组切片复制。
 * 几何检测只需要亮度 —— 不存 ARGB，内存省 4 倍。
 *
 * 纯拷贝语义也可以独立单测（JVM 上是假的，旋转正确性由真机验证；
 * 但逆映射代数与像素级搬运可以用合成 buffer 在 Robolectric 缺席时手工验证 ——
 * 所以构造器同时接受裸参数，测试不必伪造 ImageProxy）。
 */
class DisplayPlane private constructor(
    override val width: Int,
    override val height: Int,
    private val lum: ByteArray, // row-major 显示朝向亮度
) : ChipDetector.RowSource {

    override fun readRow(y: Int, dst: IntArray) {
        val base = y * width
        for (x in 0 until width) {
            val v = lum[base + x].toInt() and 0xFF
            dst[x] = 0xFF000000.toInt() or (v shl 16) or (v shl 8) or v
        }
    }

    /** 只读访问内部亮度（测试用） */
    internal fun lumAt(x: Int, y: Int): Int = lum[y * width + x].toInt() and 0xFF

    companion object {

        /** 从 ImageProxy 的 Y 平面构造显示朝向亮度平面（rotationDegrees 同 CameraX 语义） */
        fun from(image: ImageProxy): DisplayPlane {
            val plane = image.planes[0]
            return build(
                width = image.width,
                height = image.height,
                rowStride = plane.rowStride,
                pixelStride = plane.pixelStride,
                buffer = plane.buffer,
                rotationDegrees = image.imageInfo.rotationDegrees,
            )
        }

        /**
         * 核心实现（与 ImageProxy 解耦，便于测试）：
         * 逐传感器行 bulk 拷贝 + 旋转写入显示平面。
         *
         * 逆映射代数（与已验证的旧 QuarterTurn 一致）：
         *   90° 顺时针：display(x,y) ← sensor(y, H-1-x)
         *   270°：      display(x,y) ← sensor(W-1-y, x)
         *   180°：      display(x,y) ← sensor(W-1-x, H-1-y)
         */
        fun build(
            width: Int,
            height: Int,
            rowStride: Int,
            pixelStride: Int,
            buffer: java.nio.ByteBuffer,
            rotationDegrees: Int,
        ): DisplayPlane {
            val quarter = ((rotationDegrees % 360) + 360) % 360
            val dw = if (quarter == 90 || quarter == 270) height else width
            val dh = if (quarter == 90 || quarter == 270) width else height
            val lum = ByteArray(dw * dh)

            // 逐传感器行读取，写旋转后的位置。行内 sensor x 递增时：
            //   90°:  dx=H-1-sy 固定, dy=x 递增 —— 写在同一显示列、行递增（列主序写）
            //   270°: dx=sy 固定, dy=W-1-x 递减 —— 同列、行递减
            //   0/180°: 行内连续 —— 直接数组拷贝
            val dup = buffer.duplicate()
            dup.clear()
            val rowBuf = ByteArray(if (pixelStride == 1) rowStride else width)

            for (sy in 0 until height) {
                // 读一行传感器亮度到 rowBuf[0..width)
                if (pixelStride == 1) {
                    val pos = sy * rowStride
                    val len = minOf(rowStride, dup.capacity() - pos)
                    if (len <= 0) break
                    dup.position(pos)
                    dup.get(rowBuf, 0, len)
                    // len 之后真补 0（rowBuf 跨行复用，不清零会残留上一行数据 —
                    // 验证 workflow 确认项；合法帧不可达此分支，防御性处理）
                    if (len < width) java.util.Arrays.fill(rowBuf, len, width, 0.toByte())
                } else {
                    val base = sy * rowStride
                    for (sx in 0 until width) {
                        val pos = base + sx * pixelStride
                        rowBuf[sx] = if (pos < dup.capacity()) dup.get(pos) else 0
                    }
                }

                when (quarter) {
                    0 -> {
                        System.arraycopy(rowBuf, 0, lum, sy * width, width)
                    }
                    180 -> {
                        val dstBase = (dh - 1 - sy) * dw
                        for (sx in 0 until width) {
                            lum[dstBase + (dw - 1 - sx)] = rowBuf[sx]
                        }
                    }
                    90 -> {
                        // display(dx=H-1-sy, dy=sx)：列固定 H-1-sy，行随 sx 递增
                        val dx = height - 1 - sy
                        for (sx in 0 until width) {
                            lum[sx * dw + dx] = rowBuf[sx]
                        }
                    }
                    else -> { // 270
                        // display(dx=sy, dy=W-1-sx)：列固定 sy，行随 sx 递减
                        val dx = sy
                        for (sx in 0 until width) {
                            lum[(width - 1 - sx) * dw + dx] = rowBuf[sx]
                        }
                    }
                }
            }
            return DisplayPlane(dw, dh, lum)
        }
    }
}
