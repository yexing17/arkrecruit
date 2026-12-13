package com.arkrecruit.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.util.Log
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.core.content.ContextCompat
import java.nio.ByteBuffer
import java.util.concurrent.Executor

/**
 * CameraX 拍照 → Bitmap 的胶水。
 *
 * 注意点：
 *  · 输出格式 JPEG —— ImageCapture 默认输出，直接从 plane 0 读取；
 *  · 必须按 imageInfo.rotationDegrees 手动旋转 Bitmap —— JPEG 字节流
 *    本身是传感器朝向，直接解码会得到横过来的图，OCR 直接报废；
 *  · 拍照回调在传入的 executor 上跑，这里用主线程 executor 只做「接结果」，
 *    重活（解码+OCR）在协程里切到后台线程。
 */
object CameraCapture {

    private const val TAG = "CameraCapture"

    fun takePicture(
        imageCapture: ImageCapture,
        executor: Executor,
        onBitmap: (Bitmap) -> Unit,
        onError: (String) -> Unit,
    ) {
        imageCapture.takePicture(executor, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                try {
                    val bitmap = decodeToBitmap(image)
                    if (bitmap == null) {
                        onError("照片解码失败")
                        return
                    }
                    val rotated = rotate(bitmap, image.imageInfo.rotationDegrees)
                    onBitmap(rotated)
                } catch (t: Throwable) {
                    // OOM 是 Error 不是 Exception —— 大照片解码/旋转分配失败也必须降级为提示而非闪退
                    Log.e(TAG, "decode failed", t)
                    onError("照片处理失败：${t.javaClass.simpleName}: ${t.message}")
                } finally {
                    image.close()
                }
            }

            override fun onError(exception: ImageCaptureException) {
                Log.e(TAG, "capture failed", exception)
                onError("拍照失败：${exception.message}")
            }
        })
    }

    private fun decodeToBitmap(image: ImageProxy): Bitmap? {
        val buffer: ByteBuffer = image.planes[0].buffer
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    private fun rotate(src: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return src
        val m = Matrix().apply { postRotate(degrees.toFloat()) }
        val rotated = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        // 原图从未提交给 ML Kit（只有返回值会进流水线），回收零风险；
        // 50MP 解码图上百 MB，挂着整个 OCR 时长是 OOM 温床（审查确认项）
        if (rotated !== src) src.recycle()
        return rotated
    }

    /** 主线程 executor 的便捷获取（仅用于接回调） */
    fun mainExecutor(context: android.content.Context): Executor =
        ContextCompat.getMainExecutor(context)
}
