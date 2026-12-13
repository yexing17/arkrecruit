package com.arkrecruit.vision

/**
 * 抗倾斜检测（M4）：角度扫描式 deskew。
 *
 * 为什么不走「粗检 → 回归估计倾斜角 → 旋转重检」的常规路线（实测教训）：
 *   1. 倾斜超过 ~8° 时粗检本身退化 —— 两行 chip 纵向融合成一个大 blob，
 *      在融合矩形的中心点上做回归，角度既偏 sign 又偏 magnitude；
 *   2. 3+2 布局两行 x 分布不对称，合并回归在水平画面都有 -0.7° 系统偏差；
 *   3. 旋转方向的符号约定（图像 y 向下 vs 数学 y 向上）极易搞反，
 *      错了就是把倾斜放大而不是校正。
 *
 * 扫描路线直接优化我们真正关心的目标 —— 「哪个角度下能检出完整 chip 组」：
 *   · 对 ±15° 内按 5° 步长做旋转采样检测，选 chip 组最大的角度；
 *   · 错误方向会把倾斜放大、行进一步碎裂/融合，组必然更小 —— 符号问题自然消解；
 *   · 噪声矩形（箭头/图标）不构成对齐行组，不影响比较；
 *   · 单次检测在降采样网格上是毫秒级，7 个角度全扫一次 OCR 间隙完全够。
 *
 * 输出同时携带「源图坐标系的四边形顶点」，供 overlay 绘制与 OCR 裁切反投影。
 */
object DeskewedDetection {

    /** 扫描的候选角度（度）。验收口径「倾斜 15° 内可用」决定边界 */
    val SCAN_ANGLES = doubleArrayOf(0.0, 5.0, -5.0, 10.0, -10.0, 15.0, -15.0)

    /** 最佳角度附近是否再做 ±2.5° 精修（多出 2 次检测，锁定后通常值得） */
    const val REFINE_STEP = 2.5

    data class Deskewed(
        /** 检出 chip 组（旋转视图坐标系，轴对齐矩形） */
        val group: List<ChipDetector.IntRect>,
        /** 全部候选矩形（旋转视图坐标系），safeCropRect 的邻居计算需要 */
        val allBoxes: List<ChipDetector.IntRect>,
        /** 胜出的采样角度（度）。旋转视图 = 源图内容**顺时针**转 angle
         *  （RotatedRowSource 约定 —— 图像 y 向下坐标系里屏幕视觉顺时针）。
         *  注意别再改成「逆时针」：第一性原理验证过，源图中心正右的点在
         *  +90° 视图里出现在中心正下方 = 顺时针。本项目最大的历史风险就是
         *  旋转符号约定，改注释前先用点映射手算。 */
        val angleDeg: Double,
        /** 旋转中心（源图坐标），反投影需要 */
        val centerX: Double,
        val centerY: Double,
        /** 实际胜出的亮度阈值（回退扫描可能上浮，诊断用） */
        val threshold: Int,
    ) {
        /** 旋转视图点 → 源图坐标（画 overlay、裁切用） */
        fun viewToSourceX(vx: Double, vy: Double): Double {
            val rad = Math.toRadians(angleDeg)
            return centerX + (vx - centerX) * kotlin.math.cos(rad) + (vy - centerY) * kotlin.math.sin(rad)
        }

        fun viewToSourceY(vx: Double, vy: Double): Double {
            val rad = Math.toRadians(angleDeg)
            return centerY - (vx - centerX) * kotlin.math.sin(rad) + (vy - centerY) * kotlin.math.cos(rad)
        }

        /** chip 矩形在源图坐标系的四角（顺时针：左上右上右下左下） */
        fun quadInSource(r: ChipDetector.IntRect): FloatArray {
            val xs = doubleArrayOf(r.left.toDouble(), r.right.toDouble(), r.right.toDouble(), r.left.toDouble())
            val ys = doubleArrayOf(r.top.toDouble(), r.top.toDouble(), r.bottom.toDouble(), r.bottom.toDouble())
            val out = FloatArray(8)
            for (i in 0 until 4) {
                out[i * 2] = viewToSourceX(xs[i], ys[i]).toFloat()
                out[i * 2 + 1] = viewToSourceY(xs[i], ys[i]).toFloat()
            }
            return out
        }
    }

    /**
     * 扫描检测：对每个候选角度做旋转采样 + findDarkBars + pickTagGroup，
     * 选 chip 组最大的角度；并列时偏好小角度（0° 优先），无检出时角度为 0。
     *
     * @param refine 是否在最佳角度 ±2.5° 再做精修（多两次检测）
     */
    fun detect(
        src: ChipDetector.RowSource,
        luminanceThreshold: Int,
        refine: Boolean = true,
    ): Deskewed {
        val cx = src.width / 2.0
        val cy = src.height / 2.0

        fun scanWith(thr: Int, angle: Double): Pair<List<ChipDetector.IntRect>, List<ChipDetector.IntRect>> {
            val view = if (angle == 0.0) src else FrameGeometry.RotatedRowSource(src, angle, cx, cy)
            val boxes = ChipDetector.findDarkBars(view, thr)
            // 相机帧路径：列对齐容差随 chip 高度缩放（绝对 8px 在倾斜+高分辨率下丢第二行）
            val medH = boxes.map { it.height }.sorted().let { if (it.isEmpty()) 20 else it[it.size / 2] }
            val colTol = maxOf(8, (medH * 0.4).toInt())
            return ChipDetector.pickTagGroup(boxes, colTol) to boxes
        }

        var bestAngle = 0.0
        var bestThr = luminanceThreshold
        var bestGroup: List<ChipDetector.IntRect> = emptyList()
        var bestBoxes: List<ChipDetector.IntRect> = emptyList()

        fun scanAll(thr: Int) {
            for (a in SCAN_ANGLES) {
                val (group, boxes) = scanWith(thr, a)
                // 严格更大才换 —— 扫描顺序里 0° 在前，并列时自然偏好小角度
                if (group.size > bestGroup.size) {
                    bestAngle = a
                    bestThr = thr
                    bestGroup = group
                    bestBoxes = boxes
                }
            }
        }

        scanAll(luminanceThreshold)
        // 阈值回退（非双峰反例的兜底）：Otsu 被深色侵入像素带偏时，
        // 正确分割点系统性偏高；扫不出像样组时上浮重试一轮
        if (bestGroup.size < 4) {
            scanAll((luminanceThreshold + 35).coerceAtMost(240))
        }

        if (refine && bestAngle != 0.0 && bestGroup.isNotEmpty()) {
            for (delta in doubleArrayOf(REFINE_STEP, -REFINE_STEP)) {
                val a = bestAngle + delta
                if (a !in -15.0..15.0) continue
                // 用「胜出时」的阈值精修 —— 若回退阈值赢下了扫描，
                // 用基础阈值精修可能检出更"大"的错误组把结果拉回坏阈值
                val (group, boxes) = scanWith(bestThr, a)
                if (group.size > bestGroup.size) {
                    bestAngle = a
                    bestGroup = group
                    bestBoxes = boxes
                }
            }
        }

        return Deskewed(
            group = bestGroup,
            allBoxes = bestBoxes,
            angleDeg = bestAngle,
            centerX = cx,
            centerY = cy,
            threshold = bestThr,
        )
    }
}
