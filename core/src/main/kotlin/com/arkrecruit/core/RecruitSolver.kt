package com.arkrecruit.core

/**
 * 公招数据与组合求解。
 *
 * 移植自 TttMc/arknights-recruit-helper 的 Recruit.java（v2.9.2+ 口径），
 * 语义逐条对齐，包括每处修复注释背后的坑。与参考实现唯一的结构性差异：
 *   · 参考实现是静态全局表（ops/byTag），这里改为实例 —— 加载失败不会留下半初始化状态，
 *     多数据版本并存（测试/换服）也更安全。单条数据非法仍然是整体拒绝（构造时抛异常）。
 *
 * 规则（决定了怎么算）：
 *   · 一次最多选 3 个标签；
 *   · 一个组合的「必出」= 同时命中全部标签的干员中最低星级（按 9:00 的 3~5★ 池计）；
 *   · 招募时长才是真保底：1:00→1~4★、4:00→2~5★、7:40/9:00→3~5★；
 *   · 资深干员必得 5★，高级资深干员必得 6★（9:00 下标签不会被划）；
 *   · 排序：6★ > 5★ > 4★ > 支援机械 > 3★。
 */
class RecruitSolver(ops: List<Op>) {

    data class Op(val name: String, val rarity: Int, val tags: List<String>)

    class Combo(
        val tags: List<String>,
        val guaranteed: Int,
        val ceiling: Int,
        byR: Map<Int, List<String>>,
    ) {
        val byRarity: Map<Int, List<String>> = byR.toMap()
        val count: Int = byR.values.sumOf { it.size }

        /** 只用于 UI 高亮的「稀有标签」命中（含爆发/控场等，这些仍需时长过滤） */
        var hasRareTag: Boolean = false

        /** 普通组合的 3~5★ 池为空：可能是短时标签，也可能只匹配到六星。 */
        var wastedOnLongRun: Boolean = false

        /** 只匹配六星又没有高资，不应把全池星级误标为可招募星级。 */
        val requiresTopSenior: Boolean get() = wastedOnLongRun && guaranteed == 6

        /** 含「支援机械」标签：必出 1★ 支援机械干员，寻访拿不到，单独排序 */
        var supportMech: Boolean = false

        /** 推荐时长，如 "7:40" / "9:00" */
        var minTime: String = "9:00"

        /**
         * 该时长下的「时长保底」—— 即使标签全被划，也至少是这个星级。
         * 这才是真正的保底；标签命中属于运气加成。
         */
        var timeFloor: Int = 1

        fun label(): String = tags.joinToString(" + ")

        /**
         * 人数文案。
         *
         * wastedOnLongRun 的组合（新手 / 支援机械）在 3~5★ 池里是空的，
         * count 统计的是**全池**人数，直接显示「8 人」会让用户以为是
         * 「拉到长时长后 8 人可选」，实际那个时长根本招不到这些人。
         * 范围按实际星级动态生成：「支援机械」全是 1★、「新手」全是 2★。
         */
        fun countText(): String {
            if (wastedOnLongRun) {
                if (guaranteed == ceiling) {
                    return "$count 人（仅${STAR[guaranteed]}）"
                }
                return "$count 人（仅${STAR[guaranteed]}~${STAR[ceiling]}）"
            }
            return "$count 人"
        }
    }

    /** 干员全表（构造时校验完毕，之后只读） */
    val ops: List<Op> = ops.toList()
    private val byTag: Map<String, List<Op>>

    init {
        require(ops.isNotEmpty()) { "干员数据为空" }
        val map = HashMap<String, MutableList<Op>>()
        for (op in ops) {
            require(op.rarity in 1..6) { "干员数据星级越界(1..6): ${op.name} rarity=${op.rarity}" }
            require(op.name.isNotBlank()) { "干员名为空" }
            require(op.tags.isNotEmpty()) { "干员 ${op.name} 没有标签" }
            for (t in op.tags) {
                map.getOrPut(t) { ArrayList() }.add(op)
            }
        }
        byTag = map
    }

    fun isKnownTag(t: String): Boolean = byTag.containsKey(t)

    /** 所有在数据里出现过的标签 */
    val allTags: Set<String> get() = byTag.keys

    /** 同时命中所有 tags 的干员，按星级降序（同星级按名字） */
    fun match(tags: List<String>): List<Op> {
        if (tags.isEmpty()) return emptyList()

        // 先筛稀有标签，交集收缩更快 —— 行为与参考一致（不影响结果，只影响比较次数）
        val sorted = tags.sortedBy { byTag[it]?.size ?: 0 }

        var pool: List<Op>? = null
        for (t in sorted) {
            val l = byTag[t] ?: return emptyList()
            pool = if (pool == null) {
                ArrayList(l)
            } else {
                pool!!.filter { op -> op.tags.contains(t) }
            }
            if (pool!!.isEmpty()) return emptyList()
        }
        return pool!!.sortedWith(compareByDescending<Op> { it.rarity }.thenBy { it.name })
    }

    /** 枚举 1..maxTags 的所有组合并求解 */
    fun analyze(tags: List<String>, maxTags: Int = MAX_TAGS): List<Combo> {
        val uniq = tags.filter { it.isNotEmpty() && isKnownTag(it) }.distinct()
        val result = ArrayList<Combo>()
        val n = uniq.size
        val kmax = minOf(maxTags, n)

        for (k in 1..kmax) {
            for (idx in combinations(n, k)) {
                val combo = (0 until k).map { uniq[idx[it]] }
                val full = match(combo)
                if (full.isEmpty()) continue

                val rare = combo.any { it in RARE_TAGS }
                val byR = HashMap<Int, MutableList<String>>()

                // 资深系优先：即使同时带支援机械，也按资深锁星级算
                if (isSeniorTag(combo)) {
                    // 资深系：标签直接锁星级，不用时长过滤
                    for (o in full) {
                        byR.getOrPut(o.rarity) { ArrayList() }.add(o.name)
                    }
                    val lo = if ("高级资深干员" in combo) 6 else 5
                    val hi = full.maxOf { it.rarity }
                    val c = Combo(combo, lo, hi, byR)
                    c.hasRareTag = rare
                    c.supportMech = !isSeniorTag(combo) && combo.contains("支援机械")
                    c.minTime = calcMinTime(combo, full, lo)
                    c.timeFloor = floorOfTime(c.minTime)
                    result.add(c)
                    continue
                }

                // 普通组合：只算 3~5★ 池（9:00 的实际可出范围）。
                //
                // 原因：9:00 时 1★/2★ 根本刷不出来（官方 recruitRarityTable：
                // 7:40 起下限就是 3★）。直接取全池最低星会让「爆发」被
                // THRM-EX(1★) 拉成必出 1★，而实际 9:00 只有刻刀(4★)起步。
                val band = full.filter { it.rarity in 3..5 }
                if (band.isEmpty()) {
                    // 3~5★ 池为空：这个组合在 7:40 以上根本招不到人
                    // （典型是「支援机械」「新手」这种只有 1~2★ 的标签）。
                    // 不丢弃，标记出来让用户知道「该标签对 9:00 毫无意义」。
                    for (o in full) {
                        byR.getOrPut(o.rarity) { ArrayList() }.add(o.name)
                    }
                    // 按实际成员取最低星：「新手」全是 2★，写死 1★ 会自相矛盾
                    val lo = full.minOf { it.rarity }
                    val hi = full.maxOf { it.rarity }
                    val ce = Combo(combo, lo, hi, byR)
                    ce.hasRareTag = rare
                    ce.wastedOnLongRun = true
                    ce.supportMech = !isSeniorTag(combo) && combo.contains("支援机械")
                    ce.minTime = calcMinTime(combo, full, lo)
                    ce.timeFloor = floorOfTime(ce.minTime)
                    result.add(ce)
                    continue
                }

                var lo = 99
                var hi = 0
                for (o in band) {
                    if (o.rarity < lo) lo = o.rarity
                    if (o.rarity > hi) hi = o.rarity
                    byR.getOrPut(o.rarity) { ArrayList() }.add(o.name)
                }

                val c = Combo(combo, lo, hi, byR)
                c.hasRareTag = rare
                c.supportMech = !isSeniorTag(combo) && combo.contains("支援机械")
                c.minTime = calcMinTime(combo, full, lo)
                c.timeFloor = floorOfTime(c.minTime)
                result.add(c)
            }
        }

        return result.sortedWith(compareBy({ rankOf(it) }, { -it.ceiling }, { -it.count }, { it.tags.size }))
    }

    /**
     * 推荐时长。
     *
     * 玩家选的标签只是「期望」—— 系统有权把它们划掉，
     * 划掉之后你拿到的是「该时长下整个池子」里的随机干员。
     *
     * 所以「必出 N 星」这个保底，来源只能是时长，不是标签：
     *   · 1:00 → 池子 1~4★，标签全被划 → 保底 1★
     *   · 4:00 → 池子 2~5★，标签全被划 → 保底 2★
     *   · 7:40 → 池子 3~5★，标签全被划 → 保底 3★
     *
     * 推荐规则：
     *   · 想靠资深锁 5★/6★ → 必须 9:00（短了标签会被划）
     *   · 其余一律给「覆盖该组合全部成员所需的最短门槛」，
     *     再挑第一个「被划也不亏」（时长保底已达 targetGuaranteed）的档位
     */
    internal fun calcMinTime(combo: List<String>, full: List<Op>, targetGuaranteed: Int): String {
        if (combo.contains("高级资深干员") || combo.contains("资深干员")) return "9:00"

        val lows = intArrayOf(1, 2, 3)
        val highs = intArrayOf(4, 5, 5)
        val labels = arrayOf("1:00", "4:00", "7:40")

        // 找出「能容纳该组合全部成员的最低时长档」作为起点；
        // 三档都装不下（例如带 6★）时取最高档 7:40 作为起点。
        var needIdx = 2
        for (i in 0 until 3) {
            if (full.all { it.rarity <= highs[i] }) {
                needIdx = i
                break
            }
        }

        for (i in needIdx until 3) {
            if (lows[i] >= targetGuaranteed) return labels[i]
        }

        // 保底靠时长达不到目标（只能靠标签）：7:40 是免费提升（不加星也把 1~2★ 过滤了）
        return "7:40"
    }

    /** 时长 → 该时长下「标签全被划」时的保底星级 */
    internal fun floorOfTime(t: String): Int = when (t) {
        "9:00", "7:40" -> 3
        "4:00" -> 2
        else -> 1
    }

    /**
     * 给一个组合算出「应该挂多长时长」的文字说明。口径以 minTime 为准。
     */
    fun advice(c: Combo): String {
        if (c.wastedOnLongRun) {
            return "该标签在 7:40 以上招不到人，只能短时长碰 1~2★"
        }
        if (c.tags.contains("高级资深干员")) return "9:00（必得 6★）"
        if (c.tags.contains("资深干员")) return "9:00（必得 5★）"

        val need = requiredMinutes(c.guaranteed)
        if (need < 0) {
            // 必出 4★+ 但没有资深标签（如「爆发」「控场」）：时长给不出 4★ 保底，
            // 9:00 与 7:40 的池子上限一样都是 5★，多花时间不加星。统一以 minTime 为准。
            return c.minTime
        }
        if (c.guaranteed >= 3) return "${fmtMinutes(need)}（守住必出 3★）"
        if (c.guaranteed == 2) return fmtMinutes(need)
        return "7:40（建议拉满保 3★）"
    }

    /** 推荐用的时长（分钟制字符串） */
    fun recommendTime(c: Combo): String = c.minTime

    /**
     * 一行式摘要：组合 + 时长 + 保底 + 瞄准目标。
     *
     * 措辞刻意区分两件事：
     *   稳出 —— 标签全被划也至少拿到（来自时长，确定）
     *   标签未被划才有 —— 目标高星（来自标签，有风险）
     */
    fun summaryLine(c: Combo): String {
        val sb = StringBuilder()
        sb.append(c.label()).append("  ").append(recommendTime(c))

        if (c.tags.contains("高级资深干员") || c.tags.contains("资深干员")) {
            // 资深系是唯一「标签不会被划」的情况 → 真·必得
            sb.append("  必得").append(STAR[c.guaranteed])
        } else if (c.timeFloor >= c.guaranteed) {
            sb.append("  稳出").append(STAR[c.timeFloor])
        } else {
            sb.append("  稳出").append(STAR[c.timeFloor])
                .append("，标签未被划才有").append(STAR[c.guaranteed])
        }
        sb.append("  共").append(c.countText())
        return sb.toString()
    }

    /** 速览的语气分类（UI 上色用） */
    enum class VerdictTone { SENIOR, STABLE, RISK, MECH, WASTED }

    /**
     * 选完标签立即给出的一两行速览，不等用户点「计算」。
     *
     * 与 render 同口径分类，但用户看到的是即时提示而不是整段报告；
     * 文案保留「保住标签 / 被划则」的区别（标签可能被划掉是最坑人的点）：
     *   · 资深系是唯一标签不会被划的情形 → 必得；
     *   · 稳出（时长兜底 ≥ 必出）→ 保底，被划也不怕；
     *   · 其他 → 保住标签才有高星，被划则回落到时长保底。
     * line3 点名其他能必出（4★+）的组合（至多 3 个，超出记数），
     * 因为用户要据此决定招募时选哪几个标签。
     */
    data class Verdict(
        val line1: String,
        val line2: String,
        val line3: String,
        val tone: VerdictTone,
        // 结构化展示直接复用生成文本的组合，不解析文案，也不让 UI 重新排序。
        val pick: Combo,
        val alternatives: List<Combo> = emptyList(),
        val remaining: Int = 0,
    )

    fun quickVerdict(combos: List<Combo>, minGood: Int = 4): Verdict? {
        val good = ArrayList<Combo>()
        val bad = ArrayList<Combo>()
        val mech = ArrayList<Combo>()
        val wasted = ArrayList<Combo>()
        for (c in combos) {
            when {
                c.supportMech -> mech.add(c)
                c.wastedOnLongRun -> wasted.add(c)
                c.guaranteed >= minGood -> good.add(c)
                else -> bad.add(c)
            }
        }

        if (good.isEmpty() && bad.isEmpty() && mech.isEmpty()) {
            return if (wasted.isNotEmpty()) {
                Verdict("这组标签在长时长招不到人", "只能短时长碰 1~2★", "", VerdictTone.WASTED, wasted.first())
            } else {
                null
            }
        }
        if (good.isEmpty() && bad.isEmpty()) {
            return Verdict("只有 1★ 支援机械", "寻访拿不到 · 只能公招短时长", "", VerdictTone.MECH, mech.first())
        }

        val pick = if (good.isNotEmpty()) good[0] else bad[0]
        val tagsText = pick.label()
        val ceilingText = " · 最高 " + STAR[pick.ceiling]
        val seniorLock = pick.tags.contains("资深干员") || pick.tags.contains("高级资深干员")

        // 其他必出（4★+）组合点名：首行已占 good[0]，从 good[1] 起至多 3 个，超出记数
        val others = good.drop(1)
        val alternatives = others.take(3)
        val remaining = others.size - alternatives.size
        val line3 = if (alternatives.isEmpty()) "" else alternatives.joinToString(
            separator = "、", prefix = "其他必出：",
            postfix = if (remaining > 0) "、…另 $remaining 组" else "",
        ) { it.tags.joinToString("+") + " " + STAR[it.guaranteed] }

        fun verdict(line1: String, line2: String, tone: VerdictTone) =
            Verdict(line1, line2, line3, tone, pick, alternatives, remaining)

        return when {
            seniorLock -> verdict(
                "$tagsText → 必得 " + STAR[pick.guaranteed] + ceilingText,
                "时长必须 9:00 · 标签不会被划",
                VerdictTone.SENIOR,
            )
            pick.timeFloor >= pick.guaranteed -> verdict(
                "$tagsText → 保底 " + STAR[pick.timeFloor] + ceilingText,
                "时长 " + pick.minTime + " · 标签被划也不亏",
                VerdictTone.STABLE,
            )
            else -> verdict(
                "$tagsText → 保住标签 " + STAR[pick.guaranteed] + " 起" + ceilingText,
                "时长 " + pick.minTime + " · 被划则 " + STAR[pick.timeFloor] + " 起",
                VerdictTone.RISK,
            )
        }
    }

    /**
     * 生成给人看的完整报告（结论 → 明细 → 时长参考）。
     */
    fun render(tags: List<String>, combos: List<Combo>, minGood: Int = 4): String {
        val good = ArrayList<Combo>()
        val bad = ArrayList<Combo>()
        val mech = ArrayList<Combo>()
        val wasted = ArrayList<Combo>()
        for (c in combos) {
            when {
                c.supportMech -> mech.add(c)
                c.wastedOnLongRun -> wasted.add(c)
                c.guaranteed >= minGood -> good.add(c)
                else -> bad.add(c)
            }
        }

        val sb = StringBuilder()

        // ① 顶部结论
        sb.append("【结论】\n")
        if (good.isNotEmpty()) {
            for ((i, c) in good.withIndex()) {
                if (i >= 3) break
                sb.append("第").append(i + 1).append("选  ").append(summaryLine(c)).append("\n")
            }
            if (good.size > 3) {
                sb.append("     另 ").append(good.size - 3).append(" 个 4★ 以上组合见下方\n")
            }
        } else {
            val top = bad.firstOrNull()
            if (top != null) {
                sb.append("无 4★ 以上组合。最好的一个是：\n")
                sb.append("     ").append(summaryLine(top)).append("\n")
            } else {
                sb.append("这组标签里没有可用组合。\n")
            }
        }
        if (mech.isNotEmpty()) {
            val m = mech[0]
            // 支援机械不是资深系，标签同样会被划掉，所以不能写「必得」
            sb.append("※ 支援机械：").append(m.label()).append(" → ").append(recommendTime(m))
                .append(" 目标").append(mechNames(m))
                .append("（1★，寻访拿不到，只能公招）\n")
        }
        if (wasted.isNotEmpty()) {
            sb.append("不推荐：")
            wasted.forEachIndexed { i, c ->
                if (i > 0) sb.append("、")
                sb.append(c.label())
            }
            sb.append("（这些标签在长时长下池里只有 1~2★）\n")
        }
        sb.append("\n")

        // ② 明细（必出星级从高到低）
        sb.append("【全部组合 · 按必出星级从高到低】\n")
        sb.append("———————————————\n")
        for (c in good) appendCombo(sb, c, 8)
        for (c in mech) appendCombo(sb, c, 8)
        for (c in bad) appendCombo(sb, c, 5)
        for (c in wasted) appendCombo(sb, c, 5)
        if (good.isEmpty() && mech.isEmpty() && bad.isEmpty() && wasted.isEmpty()) {
            sb.append("（无）\n\n")
        }

        // ③ 参考
        sb.append("【时长参考】\n")
        sb.append(durationTable())
        return sb.toString()
    }

    private fun appendCombo(sb: StringBuilder, c: Combo, perRarity: Int) {
        sb.append(c.label())
            .append("   ").append(recommendTime(c))
            .append(
                if (c.tags.contains("高级资深干员") || c.tags.contains("资深干员"))
                    "   必得" + STAR[c.guaranteed]
                else
                    "   稳出" + STAR[c.timeFloor] + " / 未划才有" + STAR[c.guaranteed]
            )
            .append(" / 最高").append(STAR[c.ceiling])
            .append(" / ").append(c.countText())
            .append(if (c.hasRareTag) " *" else "")
            .append("\n")

        for (r in c.byRarity.keys.sortedDescending()) {
            val names = c.byRarity.getValue(r)
            sb.append("   ").append(STAR[r]).append(" ")
            names.take(perRarity).forEachIndexed { i, name ->
                if (i > 0) sb.append("、")
                sb.append(name)
            }
            if (names.size > perRarity) sb.append(" …+").append(names.size - perRarity)
            sb.append("\n")
        }
        sb.append("\n")
    }

    /** 支援机械组合下的干员名（都是 1★），"/" 连接 */
    private fun mechNames(c: Combo): String =
        c.byRarity.values.flatten().joinToString("/")

    companion object {
        const val MAX_TAGS = 3

        /** 只用于 UI 高亮的「稀有标签」（含爆发/控场等，这些仍需时长过滤） */
        val RARE_TAGS = setOf("高级资深干员", "资深干员", "支援机械", "爆发", "控场", "召唤", "位移")

        val STAR = arrayOf("", "1★", "2★", "3★", "4★", "5★", "6★")

        // 招募时长表（官方 gacha_table.json 的 recruitRarityTable 实测值），单位：分钟
        const val MIN_LEN_BOOST_2 = 4 * 60        // 4:00 → 下限 2★
        const val MIN_LEN_BOOST_3 = 7 * 60 + 40   // 7:40 → 下限 3★
        const val MIN_LEN_RARE = 9 * 60           // 9:00 → 资深系标签生效

        /**
         * 真正的「资深系」标签 —— 只有这两个会直接把星级锁死，
         * 且 9:00 下不会被划掉。其余稀有标签（爆发/控场/召唤/位移/支援机械）
         * 必须按时长过滤 3~5★ 池来算必出，否则会被 1★ 支援机械拉低。
         */
        internal fun isSeniorTag(combo: List<String>): Boolean =
            combo.contains("资深干员") || combo.contains("高级资深干员")

        /** 某个「必出星级」需要的最短时长（分钟）；-1 表示仅靠时长做不到 */
        fun requiredMinutes(guaranteed: Int): Int = when {
            guaranteed <= 1 -> 60          // 1:00 就够，但下限仍是 1★
            guaranteed == 2 -> MIN_LEN_BOOST_2
            guaranteed == 3 -> MIN_LEN_BOOST_3
            else -> -1                     // 4★+ 必须靠标签，时长做不到
        }

        /** 分钟 → "7:40" */
        fun fmtMinutes(m: Int): String =
            if (m < 0) "—" else "%d:%02d".format(m / 60, m % 60)

        /** 时长表说明，面板底部常驻显示 */
        fun durationTable(): String = buildString {
            append("招募时长 → 可能出现星级\n")
            append("  1:00  1~4★\n")
            append("  4:00  2~5★  (下限提到 2★)\n")
            append("  7:40  3~5★  (下限提到 3★)\n")
            append("  9:00  3~5★  ★前提是带资深标签才需要\n")
            append("\n")
            append("要点\n")
            append("  · 标签只是「期望」，系统可能把标签划掉\n")
            append("  · 划掉后按整个池子随机，所以真正的下限来自时长\n")
            append("    例：减速+治疗 挂 1:00，标签保住才出波登可(4★)，\n")
            append("        被划就落回 1~2★；挂 7:40 则稳出 3★ 起\n")
            append("  · 无稀有标签时 7:40 和 9:00 上限都是 5★，\n")
            append("    拉 9:00 只多花龙门币和时间，没必要\n")
            append("  · 资深干员 / 高级资深 必须 9:00，否则标签会被划掉\n")
            append("  · 资深系是唯一「标签不会被划」的情况\n")
            append("    · 资深干员 → 必得 5★\n")
            append("    · 高级资深 → 必得 6★\n")
        }

        /**
         * 排序权重（数字越小越靠前）。
         *
         * 用户口径：6★ 5★ 4★ 支援机械 3★。
         * 支援机械是 1★ 但寻访拿不到，只能靠公招，「支援机械」标签是唯一途径，
         * 所以对它来说价值不等于 1★，夹在 4★ 和 3★ 之间。
         */
        internal fun rankOf(c: Combo): Int {
            if (c.supportMech) return 40       // 夹在 4★(30) 和 3★(50) 之间
            return when {
                c.guaranteed >= 6 -> 0
                c.guaranteed == 5 -> 10
                c.guaranteed == 4 -> 30
                c.guaranteed == 3 -> 50
                c.guaranteed == 2 -> 70
                else -> 90                     // 1★ 及以下
            }
        }

        internal fun combinations(n: Int, k: Int): List<IntArray> {
            val all = ArrayList<IntArray>()
            val idx = IntArray(k) { it }
            while (true) {
                all.add(idx.clone())
                var pos = k - 1
                while (pos >= 0 && idx[pos] == n - k + pos) pos--
                if (pos < 0) break
                idx[pos]++
                for (j in pos + 1 until k) idx[j] = idx[j - 1] + 1
            }
            return all
        }
    }
}
