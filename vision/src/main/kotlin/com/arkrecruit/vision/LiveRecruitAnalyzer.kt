package com.arkrecruit.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.arkrecruit.core.TagCorrector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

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
 *
 * 并发模型（对抗性审查确认修复）：
 *   · analyze() 跑在分析线程，reset() 跑在 UI 线程，OCR 轮尾部跑在协程线程 ——
 *     状态迁移与投票录入全部经 stateLock 串行化；
 *   · reset() 递增 generation：在飞 OCR 轮完成时比对代际，
 *     不一致即整轮丢弃 —— 陈旧票不得污染新会话（旧实现可把新会话直接
 *     改写为 DONE 并弹出上个场景的结果）；
 *   · 投票预算耗尽的判定同时在「轮尾部」和「analyze()」评估 —— 旧实现只在
 *     轮尾部评估，预算过期后 needOcr 永 false 不再开轮，形成永久死锁。
 */
class LiveRecruitAnalyzer(
    private val corrector: TagCorrector,
    private val engine: OcrEngine,
    private val scope: CoroutineScope,
    private val onOverlay: (quads: List<FloatArray>, locked: Boolean) -> Unit,
    private val onProgress: (gen: Int, done: Int, total: Int) -> Unit,
    private val onResult: (gen: Int, tags: List<String>, uncertain: Boolean, passPath: String) -> Unit,
    // 取景带（display 归一化，相对预览内容 cropRect）。实时检测跑在整幅显示
    // 平面上，而预览只显示带内区域 —— 带外的 5-chip 组不能驱动锁定/投票/结果，
    // 否则状态胶囊显示「已锁定」但取景条里一条框都没有。默认全幅 = 旧行为。
    private val bandLeft: Float = 0f,
    private val bandTop: Float = 0f,
    private val bandRight: Float = 1f,
    private val bandBottom: Float = 1f,
) : ImageAnalysis.Analyzer {

    private enum class Phase { SCANNING, VOTING, DONE }

    /** 状态迁移锁：phase/generation/anchors/votingDeadlineMs 的 check-and-set 都在它下面 */
    private val stateLock = Any()

    @Volatile
    private var phase = Phase.SCANNING

    @Volatile
    private var ocrInFlight = false

    /** 代际：reset() 递增，OCR 轮启动时快照，完成时比对 —— 陈旧轮整轮丢弃 */
    @Volatile
    private var generation = 0

    private val voting = VotingTracker()

    /** 连续检出 5 chip 的帧数 —— 几何稳定才开 OCR（对齐即锁，防抖动帧浪费 OCR） */
    private var stableFrames = 0

    /** 上次胜出的扫描角度：锁定后跟踪用它，不再每帧全扫（省 6/7 的检测成本） */
    private var lockedAngle = 0.0

    /** 锁定帧的 chip 中心（display 坐标系）：跨轮槽位锚定。
     *  审查确认修复：投票按槽位索引累计，但检出 composition 变化会把同一物理
     *  chip 放进不同索引，票数被稀释甚至双 exact 永久平局。
     *  每轮用最近邻锚定把检出矩形映射回锁定时的槽位身份。 */
    private var anchors: Array<Pair<Float, Float>>? = null

    /** 投票总预算截止时刻；0 = 未开始投票 */
    @Volatile
    private var votingDeadlineMs = 0L

    /** 当前代际（UI 侧丢弃 reset 后落地的陈旧回调用） */
    fun currentGeneration(): Int = generation

    /**
     * 5 个 chip 的中心是否都落在取景带内（2% 容差）。
     * quads 与 UI overlay 同一坐标系：相对预览内容（cropRect）归一化。
     * 带外的组（其它界面残留、游戏其他栏位）一律不算「识别到 5 个标签」。
     */
    private fun groupInBand(quads: List<FloatArray>): Boolean {
        if (quads.size != 5) return false
        val m = 0.02f
        val l = bandLeft - m
        val t = bandTop - m
        val r = bandRight + m
        val b = bandBottom + m
        for (q in quads) {
            val cx = (q[0] + q[2] + q[4] + q[6]) / 4f
            val cy = (q[1] + q[3] + q[5] + q[7]) / 4f
            if (cx < l || cx > r || cy < t || cy > b) return false
        }
        return true
    }

    /**
     * 取景带的 display 像素矩形（参照系 cropRect，与 quads 归一化基准一致）。
     *
     * 全幅带（0..1）也不能返回 null：ViewPort 生效时「全幅」指的是整个
     * 预览内容 cropD，而不是未裁切的 sensor/display buffer。groupInBand 按
     * cropD 归一化，带外（cropD 之外）的组本来就会被拒绝；过滤器必须用
     * 同一个 cropD 区域，否则全幅模式下带外大组仍能抢占 pickTagGroup 胜者。
     * 带 2% 容差，与 [groupInBand] 保持同一口径。
     */
    private fun bandRectInDisplay(cropD: android.graphics.Rect): DeskewedDetection.BandRect {
        val fw = cropD.width().toFloat()
        val fh = cropD.height().toFloat()
        val m = 0.02f
        return DeskewedDetection.BandRect(
            left = cropD.left + (bandLeft - m) * fw,
            top = cropD.top + (bandTop - m) * fh,
            right = cropD.left + (bandRight + m) * fw,
            bottom = cropD.top + (bandBottom + m) * fh,
        )
    }

    /** 重置回扫描状态（用户手动「重新识别」或场景变化后调用） */
    fun reset() {
        synchronized(stateLock) {
            generation++
            voting.reset()
            stableFrames = 0
            doneWatchCounter = 0
            doneEmptyStreak = 0
            anchors = null
            votingDeadlineMs = 0L
            phase = Phase.SCANNING
        }
    }

    /** DONE 后的场景变化监视：每 10 帧检测一次，连续 20 次无 5-chip 组则自动复位 */
    private var doneWatchCounter = 0
    private var doneEmptyStreak = 0

    override fun analyze(image: ImageProxy) {
        try {
            analyzeInternal(image)
        } catch (t: Throwable) {
            // Error（如 OOM）也必须落在这里：CameraX 1.7.0 的异常表只捕 Exception，
            // 而 KEEP_ONLY_LATEST 的缓存帧代理靠 close 监听器驱动后续帧 ——
            // 任何一次穿透都是整条分析管道永久停摆（验证 workflow 字节码实证）。
            DebugLog.log("live", "analyze crashed: ${t.javaClass.simpleName}: ${DebugLog.truncate(t.message ?: "")}")
        } finally {
            // 幂等 backstop：正常路径在内层已 close，重复 close 的异常被吞掉
            try { image.close() } catch (_: Throwable) {}
        }
    }

    private fun analyzeInternal(image: ImageProxy) {
        if (phase == Phase.DONE) {
            // 出结果后不废帧：低频几何监视，场景换了（用户招完/移开）自动回到扫描。
            // 没有这条，用户必须发现「识别停了」再手动点重新识别 —— 体验断裂。
            // 场景存在性必须按取景带判定，不能全幅（v0.6.3 修复确认项）：
            // pickTagGroup 是全局单胜者，带外更大的对齐组会抢占胜者位置，
            // 带内的正确场景被判成「无场景」→ reset → 重新锁定 → OCR → 出结果，
            // 静止画面约 7 秒循环一次。过滤与锁定路径同一口径（ScenePresence）。
            doneWatchCounter++
            if (doneWatchCounter >= 10) {
                doneWatchCounter = 0
                val display = DisplayPlane.from(image)
                val thr = ChipDetector.adaptiveLuminanceThreshold(display)
                val view = if (lockedAngle == 0.0) display else
                    FrameGeometry.RotatedRowSource(display, lockedAngle, display.width / 2.0, display.height / 2.0)
                val cropD = cropInDisplay(image.cropRect, image.width, image.height, image.imageInfo.rotationDegrees)
                val bandPx = bandRectInDisplay(cropD)
                val scenePresent = ScenePresence.present(
                    view = view,
                    luminanceThreshold = thr,
                    angleDeg = lockedAngle,
                    centerX = display.width / 2.0,
                    centerY = display.height / 2.0,
                    band = bandPx,
                )
                if (scenePresent) {
                    doneEmptyStreak = 0
                } else {
                    doneEmptyStreak++
                    if (doneEmptyStreak >= 20) {
                        DebugLog.log("live", "scene changed, auto reset")
                        reset()
                        onOverlay(emptyList(), false)
                        onProgress(generation, -1, 5)
                    }
                }
            }
            return
        }
        val display = DisplayPlane.from(image)

        // 归一化参照系是 cropRect 而不是全帧（验证 workflow 确认项）：
        // ViewPort 生效后 PreviewView 只显示 cropRect 区域，而 ImageAnalysis
        // 交付未裁切全 buffer —— 按全帧归一化会让框偏移回修复前的量级。
        // 取景带的像素坐标也以它为基准，检测阶段就要用它剔除带外候选。
        val cropD = cropInDisplay(image.cropRect, image.width, image.height, image.imageInfo.rotationDegrees)
        val bandPx = bandRectInDisplay(cropD)

        // ① 几何检测：未锁定时全角度扫描，锁定后只跟踪胜出角度
        val thr = ChipDetector.adaptiveLuminanceThreshold(display)
        val det = if (phase == Phase.SCANNING) {
            // band 必须传进检测内部：pickTagGroup 是全局单胜者，事后过滤
            // 胜者会让带外更大的组永久挡住带内标签（验证确认项）
            DeskewedDetection.detect(display, thr, refine = false, band = bandPx)
        } else {
            val view = if (lockedAngle == 0.0) display else
                FrameGeometry.RotatedRowSource(display, lockedAngle, display.width / 2.0, display.height / 2.0)
            val boxes = ChipDetector.findDarkBars(view, thr)
            // 跟踪路径同样先按带过滤再分组 —— 锁定后带外出现更大的组时
            // 不能把 det.group 换成它，否则 stableFrames 清零、OCR 停摆
            val candidates = DeskewedDetection.filterBoxesInBand(
                boxes, lockedAngle, display.width / 2.0, display.height / 2.0, bandPx,
            )
            val medH = candidates.map { it.height }.sorted().let { if (it.isEmpty()) 20 else it[it.size / 2] }
            DeskewedDetection.Deskewed(
                group = ChipDetector.pickTagGroup(candidates, maxOf(8, (medH * 0.4).toInt())),
                // allBoxes 保留全幅：safeCropRect 的邻居计算需要知道所有矩形
                allBoxes = boxes,
                angleDeg = lockedAngle,
                centerX = display.width / 2.0,
                centerY = display.height / 2.0,
                threshold = thr,
            )
        }

        // ② overlay 反馈（检测坐标 → 归一化四边形，UI 层绘制）。
        val fw = cropD.width().toFloat()
        val fh = cropD.height().toFloat()
        val ox = cropD.left.toFloat()
        val oy = cropD.top.toFloat()
        val quads = det.group.map { r ->
            val q = det.quadInSource(r)
            for (i in 0 until 4) {
                q[i * 2] = (q[i * 2] - ox) / fw
                q[i * 2 + 1] = (q[i * 2 + 1] - oy) / fh
            }
            q
        }
        // 只有完整落在取景带内的 5-chip 组才算数（见 groupInBand）
        val inBand = groupInBand(quads)
        val locked = phase != Phase.SCANNING && inBand
        onOverlay(quads, locked)

        // ③ 几何稳定性跟踪
        if (inBand) {
            stableFrames++
        } else {
            stableFrames = 0
        }

        // ④ 投票预算超时评估（审查确认修复：死锁解锁点）。
        // 旧实现只在 OCR 轮尾部判定 outOfTime，而预算过期后 needOcr 永 false
        // 不再开新轮 ——「没有轮可完成 → 永不评估超时 → 永不开轮」循环死锁。
        // 这里在分析线程补一个评估点：无在飞轮且预算已过时直接超时降级。
        if (!ocrInFlight) {
            maybeFinalizeTimeout()
        }

        // ⑤ OCR 触发：几何稳定 2 帧以上、无在飞 OCR、投票未结束
        val needOcr = stableFrames >= 2 && !ocrInFlight &&
            (phase == Phase.SCANNING || votingDeadlineMs == 0L ||
                android.os.SystemClock.elapsedRealtime() < votingDeadlineMs)

        if (needOcr && inBand && phase != Phase.DONE) {
            // 拷出 bitmap 再 close —— 代理帧不能带过 analyze()
            val snapshot: Bitmap? = try {
                image.toBitmap()
            } catch (t: Throwable) {
                DebugLog.log("live", "toBitmap failed: ${t.javaClass.simpleName}")
                null
            }
            val rotationDeg = image.imageInfo.rotationDegrees
            val detCopy = det
            if (snapshot != null) {
                val genSnapshot: Int
                val skipSlots: Set<Int>
                synchronized(stateLock) {
                    if (phase == Phase.DONE) {
                        // 与超时降级/完成的竞态：已终结的会话不再开轮
                        genSnapshot = -1
                        skipSlots = emptySet()
                    } else {
                        lockedAngle = det.angleDeg
                        if (phase == Phase.SCANNING) {
                            phase = Phase.VOTING
                            votingDeadlineMs = android.os.SystemClock.elapsedRealtime() + VOTING_BUDGET_MS
                            anchors = null // 首轮锚定在 OCR 轮启动时重设
                        }
                        if (anchors == null) {
                            anchors = det.group.map {
                                ((it.left + it.right) / 2f) to ((it.top + it.bottom) / 2f)
                            }.toTypedArray()
                        }
                        genSnapshot = generation
                        // 已共识槽位不再消耗 OCR 预算（审查确认修复：结构性饥饿）。
                        // 共识在互斥仲裁下可能易主 —— 每轮重算，易主后槽位自动恢复 OCR。
                        skipSlots = voting.consensus(anchors!!.indices).keys
                        ocrInFlight = true
                    }
                }
                if (genSnapshot >= 0) {
                    val analyzer = this
                    scope.launch(Dispatchers.Default) {
                        try {
                            analyzer.runOcrRound(snapshot, rotationDeg, detCopy, genSnapshot, skipSlots)
                        } finally {
                            ocrInFlight = false
                        }
                    }
                } else {
                    snapshot.recycle()
                }
            }
        }
    }

    /**
     * 投票超时降级的统一出口（analyze 线程与 OCR 轮尾部共用）。
     * 必须在无在飞轮时调用；stateLock 内 check-and-set 保证只出一次结果。
     */
    private fun maybeFinalizeTimeout() {
        if (phase != Phase.VOTING) return
        if (votingDeadlineMs == 0L) return
        if (android.os.SystemClock.elapsedRealtime() < votingDeadlineMs) return
        val tags: List<String>
        val rounds: Int
        val gen: Int
        synchronized(stateLock) {
            if (phase != Phase.VOTING) return
            val slots = anchors?.indices ?: (0 until 5)
            val consensus = voting.consensus(slots)
            tags = consensus.toSortedMap().values.toList()
            rounds = voting.rounds
            gen = generation
            phase = Phase.DONE
        }
        DebugLog.log("live", "voting budget exhausted, partial=${tags.size} r$rounds")
        onResult(gen, tags, true, "live-timeout-r$rounds")
    }

    /** 一轮 OCR：旋转对齐 → 逐 chip 单尺度识别 → 投票 → 共识评估 */
    private suspend fun runOcrRound(
        sensorBitmap: Bitmap,
        rotationDegrees: Int,
        det: DeskewedDetection.Deskewed,
        gen: Int,
        skipSlots: Set<Int>,
    ) {
        val started = android.os.SystemClock.elapsedRealtime()
        // 变换链所有权规则（避免漏回收/双回收）：
        //   sensorBitmap 是本轮私有拷贝，链上每一步若产生新 bitmap，旧图立即回收
        //   （这些图在提交 OCR 之前从未被 ML Kit 看过，回收零风险）；
        //   链尾 owner 是唯一需要按「回调确认结束」契约处理的 bitmap。
        var owner: Bitmap = sensorBitmap
        try {
            if (rotationDegrees != 0) {
                owner = rotateExact(owner, rotationDegrees.toFloat())
            }
            if (det.angleDeg != 0.0) {
                // 审查确认修复：不用 createBitmap(src,…,matrix) —— 它的输出是
                // 变换后包围盒且内容带隐式平移，view 坐标裁剪矩形会系统性偏移
                // 几十到上百像素。旋转进同尺寸画布：view(q) ≡ canvas(q)，零补偿。
                val m = Matrix().apply {
                    postRotate(det.angleDeg.toFloat(), det.centerX.toFloat(), det.centerY.toFloat())
                }
                owner = rotateIntoCanvas(owner, m)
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
            // 槽位锚定（审查确认修复）：检出矩形按中心最近邻映射回锁定帧的槽位
            // 身份。composition 抖动（多/少一个噪声矩形）不再稀释票数。
            val anchorSet = anchors
            val maxDist = det.group.map { it.height }.sorted().let {
                if (it.isEmpty()) 40f else it[it.size / 2] * 1.0f
            }
            // (anchorSlot, rect) 工作清单；锚定失败的 chip 本轮不投票（宁可少认）
            val work = ArrayList<Pair<Int, ChipDetector.IntRect>>()
            // 本轮匹配成功的槽位 → 检出中心（用于锚点漂移跟踪，验证 workflow 确认项：
            // 冻结在首轮的锚点在手持呼吸漂移 20~80px/s 下数轮即全员失配、投票停滞）
            val anchorMoves = HashMap<Int, Pair<Float, Float>>()
            // 冻结槽位复验队列（验证 workflow 确认项：完全跳过使错误共识不可撤销 ——
            // 「支援机械」右半反光稳定读出 exact「支援」这类跨轮相关误读两轮即
            // 永久锁死）。未冻结槽位优先；预算剩余时复验给纠错机会，
            // 不改变饥饿修复的主结构（预算消耗主体仍是未共识槽位）。
            val reverify = ArrayList<Pair<Int, ChipDetector.IntRect>>()
            if (anchorSet != null) {
                val used = HashSet<Int>()
                for (rect in det.group) {
                    val cx = (rect.left + rect.right) / 2f
                    val cy = (rect.top + rect.bottom) / 2f
                    var bestSlot = -1
                    var bestD = Float.MAX_VALUE
                    for ((i, a) in anchorSet.withIndex()) {
                        if (i in used) continue
                        val dx = cx - a.first
                        val dy = cy - a.second
                        val d = dx * dx + dy * dy
                        if (d < bestD) { bestD = d; bestSlot = i }
                    }
                    if (bestSlot >= 0 && bestD <= maxDist * maxDist) {
                        used.add(bestSlot)
                        anchorMoves[bestSlot] = cx to cy
                        // 冻结槽位分流到尾部复验队列（单次匹配互斥 ——
                        // 同一 chip 绝不同时进两个队列）
                        if (bestSlot in skipSlots) reverify.add(bestSlot to rect)
                        else work.add(bestSlot to rect)
                    }
                }
                // 锚点向本轮检出中心吸附半距：单轮噪声/错配不会一把拉走锚点，
                // 持续真实漂移两轮内跟上。used 互斥匹配保证一锚一 chip 不会交汇。
                if (anchorMoves.isNotEmpty()) {
                    synchronized(stateLock) {
                        anchors?.let { arr ->
                            for ((slot, nc) in anchorMoves) {
                                if (slot < arr.size) {
                                    arr[slot] = ((arr[slot].first + nc.first) / 2f) to
                                        ((arr[slot].second + nc.second) / 2f)
                                }
                            }
                        }
                    }
                }
                // 跨轮轮转起始槽位（审查确认修复：固定升序 + 单调预算 =
                // 后排槽位结构性饥饿）。已共识槽位上面已剔除。
                work.sortBy { (it.first + voting.rounds) % anchorSet.size }
            } else {
                det.group.forEachIndexed { slot, rect ->
                    if (slot !in skipSlots) work.add(slot to rect)
                }
            }

            for ((slot, rect) in work + reverify) {
                if (android.os.SystemClock.elapsedRealtime() >= deadline) break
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

        // 投票与共识评估 —— 代际比对（审查确认修复）：
        // reset() 后完成的陈旧轮整轮丢弃，不得污染新会话的投票簿，
        // 更不得把新 SCANNING 改写为 DONE。
        var resultTags: List<String>? = null
        var resultUncertain = false
        var resultPath = ""
        var progressDone = -1
        var progressTotal = 0
        synchronized(stateLock) {
            if (gen != generation) {
                DebugLog.log("live", "stale round discarded (gen $gen vs $generation)")
                return@synchronized
            }
            if (phase == Phase.DONE) return@synchronized
            voting.addRound(slotCands, slotExact)
            val slots = anchors?.indices ?: (0 until det.group.size)
            val consensus = voting.consensus(slots)
            val (doneCount, total) = voting.progress(slots)
            progressDone = doneCount
            progressTotal = total
            DebugLog.log(
                "live",
                "round#${voting.rounds} consensus=$doneCount/$total cands=$slotCands " +
                    "elapsed=${android.os.SystemClock.elapsedRealtime() - started}ms",
            )

            val outOfTime = android.os.SystemClock.elapsedRealtime() >= votingDeadlineMs
            if (doneCount == total && total > 0) {
                // 全槽共识：按计划「全部高置信度才自动出结论」
                resultTags = consensus.toSortedMap().values.toList()
                resultUncertain = false
                resultPath = "live-vote${voting.rounds}"
                phase = Phase.DONE
            } else if (outOfTime && votingDeadlineMs != 0L) {
                // 超时降级：出已共识的部分 + uncertain（计划降级路径第 1 条）
                resultTags = consensus.toSortedMap().values.toList()
                resultUncertain = true
                resultPath = "live-timeout-r${voting.rounds}"
                phase = Phase.DONE
            }
        }
        if (progressDone >= 0) onProgress(gen, progressDone, progressTotal)
        resultTags?.let { tags ->
            onOverlay(emptyList(), true)
            onResult(gen, tags, resultUncertain, resultPath)
        }
    }

    /**
     * 精确 90 倍数旋转：输出尺寸按旋转后宽高互换，无包围盒分数偏移。
     * 绕中心旋转 + 中心对齐平移 —— 不做象限符号推导（推错一次就是 90° 反向），
     * 中心点映射到自身是不变量，平移量由新旧中心差直接给出。
     */
    private fun rotateExact(src: Bitmap, degrees: Float): Bitmap {
        val quarter = ((degrees.toInt() % 360) + 360) % 360
        val swap = quarter == 90 || quarter == 270
        val w = if (swap) src.height else src.width
        val h = if (swap) src.width else src.height
        val out = Bitmap.createBitmap(w, h, src.config ?: Bitmap.Config.ARGB_8888)
        val m = Matrix().apply {
            postRotate(degrees, src.width / 2f, src.height / 2f)
            postTranslate((w - src.width) / 2f, (h - src.height) / 2f)
        }
        Canvas(out).drawBitmap(src, m, null)
        src.recycle()
        return out
    }

    /**
     * 矩阵旋转进同尺寸画布：canvas(q) = src(M⁻¹·q)，与 RotatedRowSource 的
     * 逆映射采样严格同构 —— view 坐标系的裁剪矩形直接可用，无包围盒补偿。
     */
    private fun rotateIntoCanvas(src: Bitmap, m: Matrix): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, src.config ?: Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        // 界外填白与检测侧对齐（验证 workflow 确认项）：RotatedRowSource 逆映射
        // 出界读白色，零初始化画布却是透明黑 —— 贴帧边缘 chip 的旋转变换角落
        // 会楔入黑色三角，检测和 OCR 看到不同的边缘画面
        canvas.drawColor(android.graphics.Color.WHITE)
        canvas.drawBitmap(src, m, null)
        src.recycle()
        return out
    }

    companion object {
        /** 单轮 OCR 预算（5 chip × 单尺度，真机 1~2.5s 典型） */
        const val ROUND_BUDGET_MS = 6_000L

        /** 投票总预算：超时出部分结果 */
        const val VOTING_BUDGET_MS = 10_000L

        /**
         * ImageProxy.cropRect（传感器 buffer 坐标，[l,t) 含、[r,b) 不含）
         * 变换到显示朝向坐标系（验证 workflow 确认项：ViewPort 生效后
         * PreviewView 只显示 cropRect 区域，而 ImageAnalysis 交付未裁切全
         * buffer —— overlay 归一化必须以 cropRect 为参照系，否则修复无效）。
         *
         * 逐角映射（像素为单位的整数坐标，轴对齐矩形经 90 倍数旋转仍轴对齐）：
         *   90° 顺时针：display(x,y) ← sensor(y, H-1-x) ⟺ sensor(sx,sy) → (H-1-sy, sx)
         *   270°：      sensor(sx,sy) → (sy, W-1-sx)
         *   180°：      sensor(sx,sy) → (W-1-sx, H-1-sy)
         */
        fun cropInDisplay(
            crop: android.graphics.Rect,
            sensorW: Int,
            sensorH: Int,
            rotationDegrees: Int,
        ): android.graphics.Rect {
            val quarter = ((rotationDegrees % 360) + 360) % 360
            return when (quarter) {
                90 -> android.graphics.Rect(
                    sensorH - crop.bottom, crop.left,
                    sensorH - crop.top, crop.right,
                )
                270 -> android.graphics.Rect(
                    crop.top, sensorW - crop.right,
                    crop.bottom, sensorW - crop.left,
                )
                180 -> android.graphics.Rect(
                    sensorW - crop.right, sensorH - crop.bottom,
                    sensorW - crop.left, sensorH - crop.top,
                )
                else -> android.graphics.Rect(crop)
            }
        }
    }
}
