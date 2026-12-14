package com.arkrecruit.vision

/**
 * DONE 后的场景存在性判定（从 LiveRecruitAnalyzer 抽出的纯几何部分，便于 JVM 测试）。
 *
 * 场景必须在**取景带内**判断 —— 与锁定/OCR 产出结果的是同一条带。
 * v0.6.2 的守望 bug：全幅 pickTagGroup 是单胜者，带外更大的对齐组
 * （另一块屏幕、界面残留的 chip 行）会抢占胜者位置，带内的正确场景
 * 因此被判成「无场景」→ reset → 重新锁定 → OCR → 出结果，静止画面
 * 约 7 秒循环一次。修复方式与检测路径一致：先在带内过滤再分组。
 */
object ScenePresence {

    /**
     * 当前旋转视图中，带内是否存在完整的 5-chip 标签组。
     *
     * @param view 已按锁定角度旋转的行源（与锁定路径同一视角）
     * @param luminanceThreshold findDarkBars 的亮度阈值
     * @param angleDeg 锁定角度（view→source 反变换用）
     * @param centerX / centerY 旋转中心（display 坐标）
     * @param band 取景带（display 坐标）
     */
    fun present(
        view: ChipDetector.RowSource,
        luminanceThreshold: Int,
        angleDeg: Double,
        centerX: Double,
        centerY: Double,
        band: DeskewedDetection.BandRect?,
    ): Boolean {
        val boxes = ChipDetector.findDarkBars(view, luminanceThreshold)
        val candidates = DeskewedDetection.filterBoxesInBand(boxes, angleDeg, centerX, centerY, band)
        val medH = candidates.map { it.height }.sorted().let { if (it.isEmpty()) 20 else it[it.size / 2] }
        val group = ChipDetector.pickTagGroup(candidates, maxOf(8, (medH * 0.4).toInt()))
        return group.size == 5
    }
}
