package com.arkrecruit.vision

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer

/**
 * DisplayPlane 旋转搬运的像素级验证（合成 2x3 平面，每个像素值唯一）。
 *
 * 逆映射代数与 CameraX rotationDegrees 语义：
 *   传感器帧需要顺时针旋转 rotationDegrees 才是显示朝向。
 *   90° 顺时针：display(x,y) ← sensor(y, H-1-x)
 *   270°：      display(x,y) ← sensor(W-1-y, x)
 *   180°：      display(x,y) ← sensor(W-1-x, H-1-y)
 */
class DisplayPlaneTest {

    /** 2x3 传感器平面（W=2, H=3），像素值 = y*10+x+1（唯一可寻） */
    private fun plane(): ByteBuffer {
        // rowStride = width（无 padding 情形）
        val buf = ByteBuffer.allocate(6)
        for (y in 0 until 3) for (x in 0 until 2) {
            buf.put((y * 10 + x + 1).toByte())
        }
        buf.flip()
        return buf
    }

    @Test
    fun `0度原样`() {
        val p = DisplayPlane.build(2, 3, 2, 1, plane(), 0)
        assertEquals(2, p.width)
        assertEquals(3, p.height)
        assertEquals(1, p.lumAt(0, 0))
        assertEquals(21, p.lumAt(0, 2))
        assertEquals(22, p.lumAt(1, 2))
    }

    @Test
    fun `90度顺时针旋转`() {
        val p = DisplayPlane.build(2, 3, 2, 1, plane(), 90)
        // 显示宽高互换：3x2
        assertEquals(3, p.width)
        assertEquals(2, p.height)
        // display(x,y) ← sensor(y, H-1-x) = sensor(y, 2-x)
        // display(0,0) ← sensor(0,2) = 21
        assertEquals(21, p.lumAt(0, 0))
        // display(1,0) ← sensor(0,1) = 11
        assertEquals(11, p.lumAt(1, 0))
        // display(2,0) ← sensor(0,0) = 1
        assertEquals(1, p.lumAt(2, 0))
        // display(0,1) ← sensor(1,2) = 22
        assertEquals(22, p.lumAt(0, 1))
        // display(2,1) ← sensor(1,0) = 2
        assertEquals(2, p.lumAt(2, 1))
    }

    @Test
    fun `270度旋转`() {
        val p = DisplayPlane.build(2, 3, 2, 1, plane(), 270)
        assertEquals(3, p.width)
        assertEquals(2, p.height)
        // display(x,y) ← sensor(W-1-y, x) = sensor(1-y, x)
        // display(0,0) ← sensor(1,0) = 2
        assertEquals(2, p.lumAt(0, 0))
        // display(2,0) ← sensor(1,2) = 22
        assertEquals(22, p.lumAt(2, 0))
        // display(0,1) ← sensor(0,0) = 1
        assertEquals(1, p.lumAt(0, 1))
        // display(2,1) ← sensor(0,2) = 21
        assertEquals(21, p.lumAt(2, 1))
    }

    @Test
    fun `180度旋转`() {
        val p = DisplayPlane.build(2, 3, 2, 1, plane(), 180)
        assertEquals(2, p.width)
        assertEquals(3, p.height)
        // display(x,y) ← sensor(1-x, 2-y)
        assertEquals(22, p.lumAt(0, 0))
        assertEquals(1, p.lumAt(1, 2))
    }

    @Test
    fun `rowStride padding 不串行`() {
        // rowStride = 4 > width 2：行间 2 字节 padding，读错 stride 会把 padding 当像素
        val buf = ByteBuffer.allocate(12)
        for (y in 0 until 3) {
            buf.put((y * 10 + 1).toByte())
            buf.put((y * 10 + 2).toByte())
            buf.put(0xEE.toByte()) // padding 标记，绝不能出现在输出里
            buf.put(0xEE.toByte())
        }
        buf.flip()
        val p = DisplayPlane.build(2, 3, 4, 1, buf, 0)
        assertEquals(1, p.lumAt(0, 0))
        assertEquals(11, p.lumAt(0, 1))
        assertEquals(22, p.lumAt(1, 2))
        // 行读接口同样正确
        val row = IntArray(2)
        p.readRow(1, row)
        assertEquals(11, row[0] and 0xFF)
        assertEquals(12, row[1] and 0xFF)
    }

    @Test
    fun `pixelStride 2 隔像素读取`() {
        // 有些设备 Y 平面 pixelStride=2（与 UV 交错）：每像素隔一字节
        val buf = ByteBuffer.allocate(12)
        for (y in 0 until 3) for (x in 0 until 2) {
            buf.put((y * 10 + x + 1).toByte())
            buf.put(0x55) // 交错字节
        }
        buf.flip()
        val p = DisplayPlane.build(2, 3, 4, 2, buf, 0)
        assertEquals(1, p.lumAt(0, 0))
        assertEquals(12, p.lumAt(1, 1))
    }
}
