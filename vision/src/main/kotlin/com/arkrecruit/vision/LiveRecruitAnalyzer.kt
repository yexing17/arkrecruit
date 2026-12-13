package com.arkrecruit.vision

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.arkrecruit.core.TagCorrector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 精确 90/270° 旋转的行采样（传感器帧 → 显示朝向）。
 *
 * 不能用 FrameGeometry.RotatedRowSource 代替：90° 旋转后宽高互换，
 * 而 RotatedRowSource 保持原尺寸。四分之一圈旋转是精确的整数坐标变换，
 * 不需要三角函数，逐行零拷贝。
 *
 * rotationDegrees 语义与 CameraX ImageProxy.imageInfo.rotationDegrees 一致：
 * 传感器帧需要顺时针旋转该角度才是显示朝向。
 */
class QuarterTurnRowSource(
    private val src: ChipDetector.RowSource,
    private val rotationDegrees: Int,
) : ChipDetector.RowSource {

    private val quarter = ((rotationDegrees % 360) + 360) % 360

    override val width: Int
        get() = if (quarter == 90 || quarter == 270) src.height else src.width
    override val height: Int
        get() = if (quarter == 90 || quarter == 270) src.width else src.height

    override fun readRow(y: Int, dst: IntArray) {
        when (quarter) {
            0 -> {
                src.readRow(y, dst)
            }
            90 -> {
                // 显示 (x,y) ← 传感器 (x', y')：x' = y，y' = srcH-1-x（顺时针 90°）
                // 逐像素来自传感器的不同行 —— 只能逐点读（行缓存 miss 严重），
                // 但采样网格短边只有 ~320 点，单帧成本可接受。
                val rowBuf = IntArray(src.width)
                var cachedSy = -1
                for (x in 0 until width) {
                    val sx = y
                    val sy = src.height - 1 - x
                    if (sy != cachedSy) {
                        src.readRow(sy, rowBuf)
                        cachedSy = sy
                    }
                    dst[x] = if (sx in 0 until src.width) rowBuf[sx] else -1
                }
            }
            270 -> {
                val rowBuf = IntArray(src.width)
                var cachedSy = -1
                for (x in 0 until width) {
                    val sx = src.width - 1 - y
                    val sy = x
                    if (sy != cachedSy) {
                        src.readRow(sy, rowBuf)
                        cachedSy = sy
                    }
                    dst[x] = if (sx in 0 until src.width) rowBuf[sx] else -1
                }
            }
            else -> {
                // 180：行内逆序 + 行翻转
                val rowBuf = IntArray(src.width)
                src.readRow(src.height - 1 - y, rowBuf)
                for (x in 0 until width) {
                    dst[x] = rowBuf[src.width - 1 - x]
                }
            }
        }
    }
}

/** YUV_420_888 帧的 Y 平面行采样（灰度即亮度，几何检测只需要它） */
class YPlaneRowSource(image: ImageProxy) : ChipDetector.RowSource {
    private val plane = image.planes[0]
    private val buffer = plane.buffer
    override val width: Int = image.width
    override val height: Int = image.height
    private val rowStride = plane.rowStride
    private val pixelStride = plane.pixelStride

    override fun readRow(y: Int, dst: IntArray) {
        val base = y * rowStride
        if (pixelStride == 1) {
            for (x in 0 until width) {
                val v = buffer.get(base + x).toInt() and 0xFF
                // 灰度扩展到 ARGB：Y 平面亮度即全部信息
                dst[x] = 0xFF000000.toInt() or (v shl 16) or (v shl 8) or v
            }
        } else {
            for (x in 0 until width) {
                val v = buffer.get(base + x * pixelStride).toInt() and 0xFF
                dst[x] = 0xFF000000.toInt() or (v shl 16) or (v shl 8) or v
            }
        }
    }
}

/**
 * 实时识别分析器（M4）：ImageAnalysis 每帧几何检测 → 稳定后逐轮 OCR → 多帧投票。
 *
 * 资源纪律：
 *   · ImageProxy 在 analyze() 返回前必须 close —— OCR 是秒级操作，
 *     先把 bitmap 拷出来再 close，后台慢慢识别（KEEP_ONLY_LATEST 自然丢帧）；
 *   · OCR 串行：一轮没结束不开新轮（ML Kit 单实例线程安全边界 + 热控制）；
 *   · bitmap 回收契约与快门路径相同：回调确认结束才回收，超时泄漏给 GC。
 *
 * 状态机：SCANNING（几何扫描中）→ VOTING（已锁定几何，OCR 投票中）→ DONE（出结果，暂停）
 * 用户点「重新识别」复位回 SCANNING。
 */
class LiveRecruitAnalyzer(
    private val corrector: TagCorrector,
    private val engine: OcrEngine,
    private val scope: CoroutineScope,
    private val onOverlay: (quads: List<FloatArray>, locked: Boolean) -> Unit,
    private val onProgress: (done: Int, total: Int) -> Unit,
    private val onResult: (tags: List<String>, uncertain: Boolean, passPath: String) -> Unit,
) : ImageAnalysis.Analyzer {

    private enum class Phase { SCANNING, VOTING, DONE }

    @Volatile
    private var phase = Phase.SCANNING

    @Volatile
    private var ocrInFlight = false

    private val voting = VotingTracker()

    /** 连续检出 5 chip 的帧数 —— 几何稳定才开 OCR（对齐即锁，防抖动帧浪费 OCR） */
    private var stableFrames = 0

    /** 上次胜出的扫描角度：锁定后跟踪用它，不再每帧全扫（省 6/7 的检测成本） */
    private var lockedAngle = 0.0


    /** 投票总预算：超时出部分结果（计划 p95 ≤ 3s 是目标，10s 是硬顶） */
    @Volatile
    private var votingDeadlineMs = 0L

    /** 重置回扫描状态（用户手动「重新识别」或场景变化后调用） */
    fun reset() {
        voting.reset()
        stableFrames = 0
        doneWatchCounter = 0
        doneEmptyStreak = 0
        phase = Phase.SCANNING
    }

    /** DONE 后的场景变化监视：每 10 帧检测一次，连续 20 次无 5-chip 组则自动复位 */
    private var doneWatchCounter = 0
    private var doneEmptyStreak = 0

    override fun analyze(image: ImageProxy) {
        if (phase == Phase.DONE) {
            // 出结果后不废帧：低频几何监视，场景换了（用户招完/移开）自动回到扫描。
            // 没有这条，用户必须发现「识别停了」再手动点重新识别 —— 体验断裂。
            doneWatchCounter++
            if (doneWatchCounter >= 10) {
                doneWatchCounter = 0
                val yuv = YPlaneRowSource(image)
                val display = QuarterTurnRowSource(yuv, image.imageInfo.rotationDegrees)
                val thr = ChipDetector.adaptiveLuminanceThreshold(display)
                val view = if (lockedAngle == 0.0) display else
                    FrameGeometry.RotatedRowSource(display, lockedAngle, display.width / 2.0, display.height / 2.0)
                val watchBoxes = ChipDetector.findDarkBars(view, thr)
                val watchMedH = watchBoxes.map { it.height }.sorted().let { if (it.isEmpty()) 20 else it[it.size / 2] }
                val group = ChipDetector.pickTagGroup(watchBoxes, maxOf(8, (watchMedH * 0.4).toInt()))
                if (group.size == 5) {
                    doneEmptyStreak = 0
                } else {
                    doneEmptyStreak++
                    if (doneEmptyStreak >= 20) {
                        DebugLog.log("live", "scene changed, auto reset")
                        doneEmptyStreak = 0
                        reset()
                        onOverlay(emptyList(), false)
                        onProgress(-1, 5)
                    }
                }
            }
            image.close()
            return
        }
        val rotation = image.imageInfo.rotationDegrees
        val yuv = YPlaneRowSource(image)
        val display = QuarterTurnRowSource(yuv, rotation)

        // ① 几何检测：未锁定时全角度扫描，锁定后只跟踪胜出角度
        val thr = ChipDetector.adaptiveLuminanceThreshold(display)
        val det = if (phase == Phase.SCANNING) {
            DeskewedDetection.detect(display, thr, refine = false)
        } else {
            val view = if (lockedAngle == 0.0) display else
                FrameGeometry.RotatedRowSource(display, lockedAngle, display.width / 2.0, display.height / 2.0)
            val boxes = ChipDetector.findDarkBars(view, thr)
            val medH = boxes.map { it.height }.sorted().let { if (it.isEmpty()) 20 else it[it.size / 2] }
            DeskewedDetection.Deskewed(
                group = ChipDetector.pickTagGroup(boxes, maxOf(8, (medH * 0.4).toInt())),
                allBoxes = boxes,
                angleDeg = lockedAngle,
                centerX = display.width / 2.0,
                centerY = display.height / 2.0,
                threshold = thr,
            )
        }

        // ② overlay 反馈（检测坐标 → 归一化四边形，UI 层绘制）
        val fw = display.width.toFloat()
        val fh = display.height.toFloat()
        val quads = det.group.map { r ->
            val q = det.quadInSource(r)
            for (i in 0 until 4) {
                q[i * 2] /= fw
                q[i * 2 + 1] /= fh
            }
            q
        }
        val locked = phase != Phase.SCANNING && det.group.size == 5
        onOverlay(quads, locked)

        // ③ 几何稳定性跟踪
        if (det.group.size == 5) {
            stableFrames++
        } else {
            stableFrames = 0
        }

        // ④ OCR 触发：几何稳定 2 帧以上、无在飞 OCR、投票未结束
        val needOcr = stableFrames >= 2 && !ocrInFlight &&
            (phase == Phase.SCANNING || votingDeadlineMs == 0L ||
                android.os.SystemClock.elapsedRealtime() < votingDeadlineMs)

        if (needOcr && det.group.size == 5) {
            // 拷出 bitmap 再 close —— 代理帧不能带过 analyze()
            val snapshot: Bitmap? = try {
                image.toBitmap()
            } catch (t: Throwable) {
                DebugLog.log("live", "toBitmap failed: ${t.javaClass.simpleName}")
                null
            }
            val rotationDeg = image.imageInfo.rotationDegrees
            val detCopy = det
            image.close()
            if (snapshot != null) {
                lockedAngle = det.angleDeg
                if (phase == Phase.SCANNING) {
                    phase = Phase.VOTING
                    votingDeadlineMs = android.os.SystemClock.elapsedRealtime() + VOTING_BUDGET_MS
                }
                ocrInFlight = true
                val analyzer = this
                scope.launch(Dispatchers.Default) {
                    try {
                        analyzer.runOcrRound(snapshot, rotationDeg, detCopy)
                    } finally {
                        ocrInFlight = false
                    }
                }
            }
        } else {
            image.close()
        }
    }

    /** 一轮 OCR：旋转对齐 → 逐 chip 单尺度识别 → 投票 → 共识评估 */
    private suspend fun runOcrRound(
        sensorBitmap: Bitmap,
        rotationDegrees: Int,
        det: DeskewedDetection.Deskewed,
    ) {
        val started = android.os.SystemClock.elapsedRealtime()
        // 变换链所有权规则（避免漏回收/双回收）：
        //   sensorBitmap 是本轮私有拷贝，链上每一步若产生新 bitmap，旧图立即回收
        //   （这些图在提交 OCR 之前从未被 ML Kit 看过，回收零风险）；
        //   链尾 owner 是唯一需要按「回调确认结束」契约处理的 bitmap。
        var owner: Bitmap = sensorBitmap
        try {
            if (rotationDegrees != 0) {
                val m = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                val rotated = Bitmap.createBitmap(owner, 0, 0, owner.width, owner.height, m, true)
                if (rotated !== owner) {
                    owner.recycle()
                    owner = rotated
                }
            }
            if (det.angleDeg != 0.0) {
                val m = Matrix().apply {
                    postRotate(det.angleDeg.toFloat(), det.centerX.toFloat(), det.centerY.toFloat())
                }
                val rotated = Bitmap.createBitmap(owner, 0, 0, owner.width, owner.height, m, true)
                if (rotated !== owner) {
                    owner.recycle()
                    owner = rotated
                }
            }
        } catch (t: Throwable) {
            DebugLog.log("live", "rotate failed: ${t.javaClass.simpleName}")
            try { owner.recycle() } catch (_: Throwable) {}
            return
        }

        val deadline = started + ROUND_BUDGET_MS
        val slotCands = HashMap<Int, List<String>>()
        val slotExact = HashMap<Int, Boolean>()
        // owner 系 bitmap 回收跟踪：任何 chip 超时即放弃回收权（宁泄漏不崩溃）
        var ownerTainted = false
        val buttonOcr = ButtonOcr(engine, corrector)

        try {
            val now = { android.os.SystemClock.elapsedRealtime() }
            det.group.forEachIndexed { slot, rect ->
                if (android.os.SystemClock.elapsedRealtime() >= deadline) return@forEachIndexed
                val safe = ChipDetector.safeCropRect(rect, det.allBoxes)
                val cropRect = android.graphics.Rect(safe.left, safe.top, safe.right, safe.bottom)
                val read = buttonOcr.readButtonCandidates(owner, cropRect, now, deadline)
                if (read.srcTainted) ownerTainted = true
                if (read.candidates.isNotEmpty()) {
                    slotCands[slot] = read.candidates
                    slotExact[slot] = read.bestIsExact
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            DebugLog.log("live", "ocr round crashed: ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            if (!ownerTainted) {
                // 全部 chip OCR 回调确认结束 —— owner 确定无 native 引用，回收安全
                try { owner.recycle() } catch (_: Throwable) {}
            }
            // 污染路径：泄漏给 GC（单次 OCR 帧几百 KB~几 MB，代价远小于 SIGSEGV）
        }

        // 投票与共识评估
        voting.addRound(slotCands, slotExact)
        val consensus = voting.consensus(0 until det.group.size)
        val (doneCount, total) = voting.progress(0 until det.group.size)
        onProgress(doneCount, total)
        DebugLog.log(
            "live",
            "round#${voting.rounds} consensus=$doneCount/$total cands=$slotCands " +
                "elapsed=${android.os.SystemClock.elapsedRealtime() - started}ms",
        )

        val outOfTime = android.os.SystemClock.elapsedRealtime() >= votingDeadlineMs
        if (doneCount == total && total > 0) {
            // 全槽共识：按计划「全部高置信度才自动出结论」
            val tags = consensus.toSortedMap().values.toList()
            phase = Phase.DONE
            onOverlay(emptyList(), true)
            onResult(tags, false, "live-vote${voting.rounds}")
        } else if (outOfTime) {
            // 超时降级：出已共识的部分 + uncertain（计划降级路径第 1 条）
            val tags = consensus.toSortedMap().values.toList()
            phase = Phase.DONE
            onResult(tags, true, "live-timeout-r${voting.rounds}")
        }
    }

    companion object {
        /** 单轮 OCR 预算（5 chip × 单尺度，真机 1~2.5s 典型） */
        const val ROUND_BUDGET_MS = 6_000L

        /** 投票总预算：超时出部分结果 */
        const val VOTING_BUDGET_MS = 10_000L
    }
}
