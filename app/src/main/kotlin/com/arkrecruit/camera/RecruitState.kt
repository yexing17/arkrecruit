package com.arkrecruit.camera

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import com.arkrecruit.core.OperatorRepository
import com.arkrecruit.core.RecruitSolver
import com.arkrecruit.core.TagCorrector
import java.util.Locale

/**
 * M0 的 UI 状态与求解胶水层。
 *
 * 故意不用 ViewModel：M0 配置变化直接重建 Activity，代价可接受；
 * M4 打磨期再迁 ViewModel + 进程重建恢复。
 */
class RecruitState {
    /** 一个推荐组合 + 展开明细 */
    data class ComboView(
        val countText: String,
        val timeFloor: Int,
        val time: String,
        val guaranteed: Int,
        val ceiling: Int,
        /** 组合的标签（PRTS 式卡片展示用） */
        val tags: List<String>,
        /** 星级（降序）→ 干员名列表 */
        val members: List<Pair<Int, List<String>>>,
        val isSeniorLock: Boolean,
        val wastedOnLongRun: Boolean,
        val requiresTopSenior: Boolean,
        val supportMech: Boolean,
    )

    // ---- 数据层 ----
    var solver: RecruitSolver? = null
        private set
    var corrector: TagCorrector = TagCorrector()
        private set
    val dataError = mutableStateOf<String?>(null)
    val dataInfo = mutableStateOf("")

    // ---- 识别/求解状态 ----
    val analyzing = mutableStateOf(false)
    val recognizedTags = mutableStateOf<List<String>>(emptyList())
    val uncertain = mutableStateOf(false)
    val passPath = mutableStateOf("")
    val elapsedMs = mutableStateOf(0L)
    val statusLine = mutableStateOf("对准公招标签，点击快门识别")
    val topCombos = mutableStateListOf<ComboView>()
    val noComboMessage = mutableStateOf<String?>(null)
    /** 当前结果面板顶部的一两行速览（与微信小程序 quickVerdict 同口径） */
    val panelVerdict = mutableStateOf<RecruitSolver.Verdict?>(null)

    // ---- 实时识别（M4）----
    /** 检测到的 chip 四边形（归一化坐标），空列表 = 无检出/不绘制 */
    val liveQuads = mutableStateOf<List<FloatArray>>(emptyList())
    /** 几何已锁定（稳定 5 chip） */
    val liveLocked = mutableStateOf(false)
    /** 投票共识进度：-1 = 未开始 */
    val liveProgressDone = mutableStateOf(-1)
    val liveProgressTotal = mutableStateOf(5)

    // ---- 手动输入 ----
    val manualSelected = mutableStateListOf<String>()
    val manualOpen = mutableStateOf(false)

    /** 结果面板展开态（PRTS 式大面板）：true 时占满全屏隐藏预览 */
    val panelExpanded = mutableStateOf(false)

    fun loadData(context: Context) {
        try {
            val opsText = context.assets.open("operators.json").bufferedReader().use { it.readText() }
            val tagsText = context.assets.open("tags.json").bufferedReader().use { it.readText() }
            val opsFile = OperatorRepository.parseOperators(opsText)
            val tagsFile = OperatorRepository.parseTags(tagsText)
            corrector = TagCorrector(tagsFile.validTags, tagsFile.ocrAliases)
            solver = OperatorRepository.loadSolver(opsText, tagsFile.validTags)
            dataInfo.value = "数据 ${opsFile.operators.size} 名干员 · ${opsFile.updatedAt.take(10)} · 简中服"
        } catch (e: Exception) {
            dataError.value = "干员数据加载失败：${e.message}"
        }
    }

    /** 用给定标签集求解并刷新推荐面板。主线程调用。 */
    fun analyze(tags: List<String>) {
        val s = solver ?: return
        topCombos.clear()
        noComboMessage.value = null
        val combos = s.analyze(tags.distinct().take(5))
        panelVerdict.value = s.quickVerdict(combos)
        if (combos.isEmpty()) {
            noComboMessage.value = "这组标签没有可用组合"
            return
        }
        // 排序参考口径：6★>5★>4★>支援机械>3★。
        // PRTS 式分组展示需要全量组合（按保底星级分组色条），不再截前 3；
        // 量级可控：5 标签全组合 ≤ 31 个，去空后通常十几个
        for (c in combos) {
            topCombos.add(
                ComboView(
                    countText = c.countText(),
                    timeFloor = c.timeFloor,
                    time = c.minTime,
                    guaranteed = c.guaranteed,
                    ceiling = c.ceiling,
                    tags = c.tags,
                    members = c.byRarity.entries
                        .sortedByDescending { it.key }
                        .map { it.key to it.value },
                    isSeniorLock = c.tags.contains("资深干员") || c.tags.contains("高级资深干员"),
                    wastedOnLongRun = c.wastedOnLongRun,
                    requiresTopSenior = c.requiresTopSenior,
                    supportMech = c.supportMech,
                )
            )
        }
    }

    /** 识别结果（已排序去重的标签）进入面板 */
    fun onRecognized(tags: List<String>, uncertain: Boolean, passPath: String, elapsedMs: Long) {
        recognizedTags.value = tags
        this.uncertain.value = uncertain
        this.passPath.value = passPath
        this.elapsedMs.value = elapsedMs
        analyzing.value = false
        if (tags.isEmpty()) {
            statusLine.value = "没认出任何标签 —— 靠近一点、避免反光，或改用手动输入"
            topCombos.clear()
            return
        }
        statusLine.value = if (uncertain) {
            "识别到 ${tags.size}/5 个标签，请核对"
        } else {
            "识别到 5/5 个标签"
        }
        analyze(tags)
    }

    fun clearManual() {
        manualSelected.clear()
    }

    fun onManualToggle(tag: String) {
        if (manualSelected.contains(tag)) {
            manualSelected.remove(tag)
        } else {
            if (manualSelected.size >= 5) return  // 公招一次最多 5 个
            manualSelected.add(tag)
        }
    }

    fun applyManual() {
        val tags = manualSelected.toList()
        manualOpen.value = false
        recognizedTags.value = tags
        uncertain.value = false
        passPath.value = "manual"
        statusLine.value = "手动输入 ${tags.size} 个标签"
        analyze(tags)
    }

    /**
     * 单标签保底表（PRTS 式角标的数据源）：标签 → 9:00 单选它的最低必出星级。
     * 只收 ≥4★ 的（4★紫/5★黄角标），其余不出现在表里。
     * 资深系锁星不走时长过滤：资深=5★、高级资深=6★ 直接标定。
     */
    val singleTagFloor: Map<String, Int> by lazy {
        val s = solver
        if (s == null) {
            emptyMap()
        } else {
            val out = HashMap<String, Int>()
            for (tag in corrector.validTags) {
                when {
                    tag == "高级资深干员" -> out[tag] = 6
                    tag == "资深干员" -> out[tag] = 5
                    else -> {
                        val band = s.match(listOf(tag)).filter { it.rarity in 3..5 }
                        if (band.isNotEmpty()) {
                            val lo = band.minOf { it.rarity }
                            if (lo >= 4) out[tag] = lo
                        }
                    }
                }
            }
            out
        }
    }

    /** 职业标签 → 职业名（PRTS 风格干员卡左下角的职业标志数据源；数据无职业字段但标签可推导） */
    private val classTags = listOf(
        "近卫干员" to "近卫", "狙击干员" to "狙击", "重装干员" to "重装",
        "医疗干员" to "医疗", "辅助干员" to "辅助", "术师干员" to "术师",
        "特种干员" to "特种", "先锋干员" to "先锋",
    )

    /** 干员名 → 职业名（懒构建；数据加载失败时为空表，卡片上不显示职业标志） */
    val classOf: Map<String, String> by lazy {
        val s = solver ?: return@lazy emptyMap()
        val out = HashMap<String, String>()
        for (op in s.ops) {
            for ((tag, cls) in classTags) {
                if (tag in op.tags) { out[op.name] = cls; break }
            }
        }
        out
    }

    fun starOf(rarity: Int): String =
        if (rarity in 1..6) RecruitSolver.STAR[rarity] else "$rarity★"

    fun formatElapsed(): String =
        String.format(Locale.ROOT, "%.1fs", elapsedMs.value / 1000.0)
}
