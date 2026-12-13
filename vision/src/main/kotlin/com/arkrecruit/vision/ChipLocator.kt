package com.arkrecruit.vision

import android.graphics.Bitmap
import android.graphics.Rect

/**
 * 标签 chip 几何定位 —— M2/M3 的占位接口。
 *
 * 计划移植参考项目 TagFinder.findDarkBars() 的思路：
 *   截图路径（M2，相册导入）：降采样 → 亮度阈值二值化 → 连通域 →
 *     宽高/长宽比/填充率过滤 → 多行对齐分组 → 推断 5 个槽位；
 *   相机路径（M3+）：自适应阈值/Otsu 或 HSV 低亮度低饱和分割，
 *     降低长宽比门槛容忍透视，找不到时退回全帧 OCR 锚点定位。
 *
 * 注意：参考实现的固定阈值（亮度<95、长宽比 1.4~7.0、填充率>50%）
 * 只适用于截图，相机画面不能直接套用。
 */
interface ChipLocator {
    /** 在整图中找标签 chip 的包围盒，按空间顺序返回；找不到返回空列表 */
    fun locate(frame: Bitmap): List<Rect>
}

/** 尚未实现：M0 走整帧 OCR，M2 才会实现截图检测版本 */
class UnimplementedChipLocator : ChipLocator {
    override fun locate(frame: Bitmap): List<Rect> = emptyList()
}
