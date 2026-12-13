package com.arkrecruit.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface

/**
 * 相册/分享图片的解码器。
 *
 * 三件事：
 *  1. inSampleSize 降采样：现代手机照片 50MP+，全尺寸解码单张 200MB+ 直接 OOM。
 *     公招识别只需要最长边 ~2000px，采样压到 ~2 倍目标尺寸即可；
 *  2. EXIF 旋转：JPEG 字节流是传感器朝向，不旋转 OCR 直接报废；
 *  3. 输入流用两次（先读边界再解码），EXIF 在第二次前单独开流读取。
 */
object ImageLoader {

    /** 目标最长边：与识别流水线的 maxDimension 对齐 */
    private const val TARGET_MAX_DIM = 2000

    fun decode(context: Context, uri: Uri): Bitmap? {
        val resolver = context.contentResolver

        // 第一遍：只读边界
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, bounds)
        } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        // 采样率：最长边压到 TARGET_MAX_DIM 附近（inSampleSize 是 2 的幂时最稳）
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (longest / (sample * 2) >= TARGET_MAX_DIM) sample *= 2

        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = resolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, opts)
        } ?: return null

        // EXIF 旋转
        val rotation = resolver.openInputStream(uri)?.use { input ->
            val exif = ExifInterface(input)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } ?: 0

        if (rotation == 0) return raw
        val m = Matrix().apply { postRotate(rotation.toFloat()) }
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
    }
}
