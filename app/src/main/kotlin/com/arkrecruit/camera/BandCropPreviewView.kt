package com.arkrecruit.camera

import android.content.Context
import android.util.AttributeSet
import android.widget.FrameLayout
import androidx.camera.view.PreviewView
import kotlin.math.roundToInt

/**
 * 取景带裁剪预览：把整幅相机预览按同一比例放大并负偏移，让
 * CameraBandPipeline.BandSpec 的取景带恰好铺满本 View 的边界 ——
 * 屏幕上看到的就是快门将裁下的区域，所见即所得从「框」变成「整屏」。
 *
 * 机制：内部 PreviewView 必须用 COMPATIBLE（TextureView）模式 ——
 * TextureView 是普通子 View，会被父级的 clipChildren 裁剪；
 * PERFORMANCE 模式的 SurfaceView 走独立图层，不吃父级裁剪。
 *
 * 比例契约：调用方必须让本 View 的宽高比 = previewAspect × bandW / bandH，
 * 这样横向/纵向放大倍数相同，画面不变形、取景带边缘与容器对齐。
 * （PreviewView 内部再以 FILL_CENTER 吸收取整误差，避免 1px 黑边。）
 */
class BandCropPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    /** 绑定 CameraX 用；模式在构造时固定为 COMPATIBLE */
    val previewView = PreviewView(context).apply {
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        scaleType = PreviewView.ScaleType.FILL_CENTER
    }

    private var bandLeft = 0.04f
    private var bandTop = 0.36f
    private var bandRight = 0.96f
    private var bandBottom = 0.64f

    /** 子 View 的布局帧（可能大于本 View，超出部分被裁剪） */
    private var fullW = 0
    private var fullH = 0
    private var offsetX = 0
    private var offsetY = 0

    init {
        clipChildren = true
        addView(previewView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** 取景带（显示坐标系归一化），与 CameraBandPipeline.BandSpec 逐值对应 */
    fun setBand(left: Float, top: Float, right: Float, bottom: Float) {
        if (left == bandLeft && top == bandTop && right == bandRight && bottom == bandBottom) return
        bandLeft = left
        bandTop = top
        bandRight = right
        bandBottom = bottom
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val w = measuredWidth
        val h = measuredHeight
        val bw = bandRight - bandLeft
        val bh = bandBottom - bandTop
        if (w <= 0 || h <= 0 || bw <= 0f || bh <= 0f) {
            fullW = w
            fullH = h
            offsetX = 0
            offsetY = 0
        } else {
            // 整幅预览的布局尺寸 = 容器 / 取景带占比；负偏移对齐带起点。
            // （容器宽高比已按 previewAspect × bandW / bandH 约束，横向
            //  与纵向放大倍数相等。）
            fullW = (w / bw).roundToInt().coerceAtLeast(w)
            fullH = (h / bh).roundToInt().coerceAtLeast(h)
            offsetX = (-bandLeft * fullW).roundToInt()
            offsetY = (-bandTop * fullH).roundToInt()
        }
        // 让 PreviewView 的测量尺寸 == 布局尺寸：其内部 TextureView 缩放/
        // 变换矩阵按 getWidth()/getHeight() 计算，两者一致才不出黑边。
        previewView.measure(
            MeasureSpec.makeMeasureSpec(fullW, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(fullH, MeasureSpec.EXACTLY),
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        previewView.layout(offsetX, offsetY, offsetX + fullW, offsetY + fullH)
    }
}
