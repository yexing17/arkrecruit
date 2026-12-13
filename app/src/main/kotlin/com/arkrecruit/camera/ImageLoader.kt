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
 *
 * 失败诊断：每个可能失败的分支都带阶段与详情返回，UI 能把真实原因
 * （格式不支持/流打不开/尺寸无效）展示出来，而不是一句「解码失败」。
 */
object ImageLoader {

    /** 目标最长边：与识别流水线的 maxDimension 对齐 */
    private const val TARGET_MAX_DIM = 2000

    sealed class DecodeResult {
        data class Ok(val bitmap: Bitmap) : DecodeResult()
        /** stage：bounds/stream/decode/exif；detail：MIME 与原始尺寸等上下文 */
        data class Fail(val stage: String, val detail: String) : DecodeResult()
    }

    fun decode(context: Context, uri: Uri): DecodeResult {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: "未知"

        // 第一遍：只读边界。
        // 注意 inJustDecodeBounds 模式下 decodeStream 永远返回 null（设计上只填 out 参数），
        // 绝不能拿它的返回值判断成败 —— 判断依据是 outWidth/outHeight 是否被填上。
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val streamOpened = try {
            resolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, bounds)
                true
            } ?: false
        } catch (t: Throwable) {
            return DecodeResult.Fail("stream", "打开图片流失败（$mime）：${t.javaClass.simpleName}: ${t.message}")
        }
        if (!streamOpened) {
            return DecodeResult.Fail("stream", "无法打开图片流（$mime）—— 原图可能已被移动或删除")
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return DecodeResult.Fail(
                "bounds",
                "图片格式不支持或文件损坏（$mime）—— 请用系统相册截图（PNG/JPEG），不要用 HEIC/AVIF 转存",
            )
        }

        // 采样率：最长边压到 TARGET_MAX_DIM 附近（inSampleSize 是 2 的幂时最稳），
        // 且总像素不超过 12MP —— 只约束最长边时，接近正方形的巨图（8000x8000）
        // 采样后仍有 4000x4000=64MB，EXIF 旋转副本再翻倍，低端机直接 OOM
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (longest / (sample * 2) >= TARGET_MAX_DIM) sample *= 2
        while ((bounds.outWidth / sample).toLong() * (bounds.outHeight / sample) > 12_000_000L) sample *= 2

        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw: Bitmap = try {
            resolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, opts)
            }
        } catch (t: Throwable) {
            return DecodeResult.Fail("decode", "解码异常（$mime ${bounds.outWidth}x${bounds.outHeight}）：${t.javaClass.simpleName}: ${t.message}")
        } ?: return DecodeResult.Fail(
            "decode",
            "像素解码失败（$mime ${bounds.outWidth}x${bounds.outHeight}）—— 图片可能损坏或为不支持的编码",
        )

        // EXIF 方向校正：8 种方向都要处理。翻转类（镜像文字）不校正的话
        // ML Kit 对镜像中文识别率趋近于零，TRANSPOSE/TRANSVERSE 还叠加旋转。
        // 变换矩阵按 ExifInterface 文档口径：TRANSPOSE=逆时针90°+水平翻转，
        // TRANSVERSE=顺时针90°+水平翻转。
        val matrix = try {
            resolver.openInputStream(uri)?.use { input ->
                val exif = ExifInterface(input)
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> Matrix().apply { postRotate(90f) }
                    ExifInterface.ORIENTATION_ROTATE_180 -> Matrix().apply { postRotate(180f) }
                    ExifInterface.ORIENTATION_ROTATE_270 -> Matrix().apply { postRotate(270f) }
                    ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> Matrix().apply { postScale(-1f, 1f) }
                    ExifInterface.ORIENTATION_FLIP_VERTICAL -> Matrix().apply { postScale(1f, -1f) }
                    // 推导（EXIF spec + Android Matrix post-concat 语义）：
                    //   5 TRANSPOSE = 主对角线转置 [0 1;1 0] = FlipH∘R90cw → rotate(90) 后 flipH
                    //   7 TRANSVERSE = 反对角线 [0 -1;-1 0] = FlipH∘R90ccw → rotate(-90) 后 flipH
                    // postScale 是 post-concat（S·M），后写的变换后作用 —— 顺序不能反
                    ExifInterface.ORIENTATION_TRANSPOSE -> Matrix().apply {
                        postRotate(90f)
                        postScale(-1f, 1f)
                    }
                    ExifInterface.ORIENTATION_TRANSVERSE -> Matrix().apply {
                        postRotate(-90f)
                        postScale(-1f, 1f)
                    }
                    else -> null
                }
            }
        } catch (_: Throwable) {
            null  // 读不出方向按原样处理，不影响主流程
        }

        if (matrix == null) return DecodeResult.Ok(raw)
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (rotated !== raw) raw.recycle()
        return DecodeResult.Ok(rotated)
    }
}
