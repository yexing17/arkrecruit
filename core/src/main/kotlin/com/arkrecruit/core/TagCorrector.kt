package com.arkrecruit.core

/**
 * OCR 文本 → 合法公招标签 的纠错器。
 *
 * 移植自 TttMc/arknights-recruit-helper 的 TagFinder 文本纠错部分，
 * 全部规则与阈值逐条对齐。核心原则：**宁可少认，不能认错** ——
 * 认不出返回 null 让用户手动修正，绝不能猜出一个导致错误星级结论的标签。
 *
 * 规则流水线（顺序敏感，不能换）：
 *   ⓪ 易混别名表直查（相机 OCR 高频错字）
 *   ① 完全相等
 *   ④ 候选标签包含整串 —— 必须唯一命中，否则放弃
 *      （「干员」「资深」这类残片会被放大成「高级资深干员」→ 凭空给出 6★ 结论）
 *   ⑥ 有序子序列，必须唯一命中（专治 4 字标签被抽掉中间一字：「费回」「用复」）
 *   ② 等长 + 编辑距离 ≤1（必须先于 contains，否则「支援机槭」被「支援」吃掉）
 *   ③ 整串包含候选标签，取最长（「位移干员」→「位移」；
 *      「费用回复治疗」必须命中 4 字的「费用回复」而不是先撞见「治疗」）
 *   ⑤ 编辑距离 ≤1 的近似匹配（长度差 ≤1）
 *   ⑦ 字符重合度 jaccard − 长度差惩罚 ≥ 0.55 兜底
 *
 * 与参考实现的偏离（v0.4.2 审查确认修复，有意为之）：
 *   补全规则 ④⑥ 提到编辑距离 ② 之前。参考顺序下，「医疗干员」被截断读出
 *   「医疗」时被等长编辑距离纠错成「治疗」（d=1）—— 参考实现自己的注释
 *   也记录了这是实测发生的错误形态。截断（补全方向）是比错字（编辑方向）
 *   高频得多的 OCR 退化模式，且 ④⑥ 有唯一性约束兜底，
 *   符合「宁可少认不能认错」：补全猜对星级不变，替换猜错结论全错。
 *   「支援机」同样受益：旧顺序产出「支援」，新顺序产出正确的「支援机械」。
 *   规则编号保持参考原序号以便对照，执行顺序即文档所列。
 */
class TagCorrector(
    val validTags: List<String> = DEFAULT_VALID_TAGS,
    aliases: Map<String, List<String>> = emptyMap(),
) {
    /** 错字形态 → 合法标签。数据方向与 tags.json 相反（那里是 标签 → [错字]），这里反转索引 */
    private val aliasToTag: Map<String, String> = buildMap {
        for ((tag, forms) in aliases) {
            for (f in forms) put(f, tag)
        }
    }

    /**
     * 多行 OCR 文本的入口：按行分段，逐段单段匹配，取第一个能对上的段。
     *
     * 为什么按行分段：如果先把 '\n' 抹掉，「近战」+「位移」两行会拼成
     * 「近战位移」，规则③ 的 contains 就会产出假阳性「近战位」。
     */
    /**
     * 整屏 OCR 文本的保守标签提取（行级贪心最长优先扫描）。
     *
     * 为什么不能用 whole.contains(v) 逐标签判断（审查实锤的子串膨胀）：
     * 「资深干员」是「高级资深干员」的真子串 —— OCR 完全正确读出
     * 「高级资深干员」时，contains 判断会凭空多认一个并不存在的「资深干员」，
     * 直接违反「宁可少认不能认错」铁律，还会把真标签挤出 take(5)。
     *
     * 正确语义：逐行扫描，每次取**最长**的可匹配标签，命中后从行中移除
     * （防止短标签从长标签的残躯里再认一次），同一行内继续扫直到无命中。
     * 行级隔离同时保留了参考实现的防跨行拼接设计。
     */
    fun extractTagsFromWholeText(whole: String): List<String> {
        val found = LinkedHashSet<String>()
        // 长标签优先是正确性的核心：子串永远不能先于母串命中
        val byLenDesc = validTags.sortedByDescending { it.length }
        for (line in whole.split('\n')) {
            if (line.isBlank()) continue
            var rest = line
            var progressed = true
            while (progressed) {
                progressed = false
                for (tag in byLenDesc) {
                    if (tag in found) continue
                    val idx = rest.indexOf(tag)
                    if (idx >= 0) {
                        found.add(tag)
                        // 移除命中片段，残躯不许再产生标签
                        rest = rest.substring(0, idx) + rest.substring(idx + tag.length)
                        progressed = true
                        break
                    }
                }
            }
        }
        return found.toList()
    }

    fun normalize(raw: String?): String? {
        if (raw == null) return null
        val lines = raw.split(Regex("[\\r\\n]+"))
        // 注意判据与参考实现（Java trim().length()>0）严格对齐：
        // Java trim 只剥除 codepoint ≤ U+0020 的字符，所以「非空行」=
        // 存在至少一个 codepoint > 0x20 的字符。不能用 Kotlin isNotBlank() ——
        // 它把 U+3000（表意空格，中文 OCR 真实会输出的字符）当空白，
        // 却不算 U+000E 等控制字符，计数翻转会让两版走上不同路径。
        val nonEmpty = lines.count { ln -> ln.any { it.code > 0x20 } }
        if (nonEmpty <= 1) return normalizeOne(raw)
        for (ln in lines) {
            val hit = normalizeOne(ln)
            if (hit != null) return hit
        }
        return null
    }

    /** 单段（不含换行）的规整 + 纠错 */
    fun normalizeOne(raw: String?): String? {
        if (raw == null) return null
        val t = raw
            .replace(Regex("[\\s ]"), "")
            .replace("（", "").replace("）", "")
            .replace("(", "").replace(")", "")
        if (t.isEmpty()) return null

        // ⓪ 别名表（实测高频错字，权重高于一切启发式）
        aliasToTag[t]?.let { return it }

        // ① 完全相等
        for (v in validTags) if (t == v) return v

        // ④ 候选标签包含整串（OCR 只认出了标签的一部分，如「费用回」）—— 唯一命中才接受
        var longest2: String? = null
        var hit2 = 0
        for (v in validTags) {
            if (t.length >= 2 && t.length < v.length && v.contains(t)) {
                hit2++
                if (longest2 == null || v.length > longest2.length) longest2 = v
            }
        }
        if (hit2 == 1) return longest2

        // ⑥ 有序子序列 —— 唯一命中才接受
        if (t.length >= 2) {
            var bestSub: String? = null
            var hitSub = 0
            for (v in validTags) {
                if (v.length < 3) continue
                if (v.length <= t.length) continue
                if (isSubsequence(t, v)) {
                    hitSub++
                    if (bestSub == null || v.length > bestSub.length) bestSub = v
                }
            }
            if (hitSub == 1) return bestSub
        }

        // ② 等长 + 编辑距离 ≤1
        var bestSame: String? = null
        var bestSameDist = 99
        for (v in validTags) {
            if (v.length != t.length) continue
            val d = editDistance(t, v)
            if (d < bestSameDist) { bestSameDist = d; bestSame = v }
        }
        if (bestSameDist <= 1 && bestSame != null) return bestSame

        // ③ 整串包含候选标签，取最长命中
        var longest: String? = null
        for (v in validTags) {
            if (t.length > v.length && t.contains(v)) {
                if (longest == null || v.length > longest.length) longest = v
            }
        }
        if (longest != null) return longest

        // ⑤ 编辑距离 ≤1 的近似匹配
        var bestEdit: String? = null
        var bestDist = 99
        for (v in validTags) {
            if (kotlin.math.abs(t.length - v.length) > 1) continue
            val d = editDistance(t, v)
            if (d < bestDist) { bestDist = d; bestEdit = v }
        }
        if (bestDist <= 1 && bestEdit != null) return bestEdit

        // ⑦ 兜底：字符重合度
        var best: String? = null
        var bestScore = 0.0
        for (v in validTags) {
            val s = jaccard(t, v) - kotlin.math.abs(t.length - v.length) * 0.04
            if (s > bestScore) { bestScore = s; best = v }
        }
        return if (bestScore >= 0.55) best else null
    }

    /**
     * 原始 OCR 文本是否包含**恰好等于**某个合法标签的行（逐行判定）。
     *
     * 用来区分「真读到了完整标签」和「靠纠错规则猜出来的」：
     * 前者可以直接采信并停止重试，后者应该继续尝试更大倍率（4 字标签尤其如此）。
     */
    fun isExactTag(raw: String?): Boolean {
        if (raw == null) return false
        // 逐行判定（审查确认修复）：normalize 逐行匹配且绝不拼接，
        // 这里也不能把 '\n' 抹掉拼接 —— 「资深\n干员」拼出的 exact 会
        // 在 normalize 判空的情况下短路全部重试，正确读出变零投票。
        for (ln in raw.split(Regex("[\\r\\n]+"))) {
            val t = ln
                .replace(Regex("[\\s ]"), "")
                .replace("（", "").replace("）", "")
                .replace("(", "").replace(")", "")
            if (t.isNotEmpty() && validTags.any { it == t }) return true
        }
        return false
    }

    /**
     * 指定标签是否作为**独立一行**精确出现在 OCR 原文里（逐行判定）。
     *
     * 与 isExactTag 的区别：isExactTag 问「有没有任意一行是合法标签」，
     * 这里问「这**一个**标签有没有被精确读出」。多行 OCR 里两者可能错位 ——
     * 「近战\n远程位」：isExactTag=true（第二行精确）但 normalize 命中的是
     * 第一行纠错产物「近战位」，用 isExactTag 给「近战位」记精确信用就记错了对象
     * （审查确认修复）。投票的证据强度必须落在真正被逐字读出的标签上。
     */
    fun hasExactLine(raw: String?, tag: String): Boolean {
        if (raw == null) return false
        for (ln in raw.split(Regex("[\r\n]+"))) {
            val t = ln
                .replace(Regex("[\\s ]"), "")
                .replace("（", "").replace("）", "")
                .replace("(", "").replace(")", "")
            if (t == tag) return true
        }
        return false
    }

    /**
     * 歧义短标签：本身是合法标签、同时是某个更长合法标签的真子串。
     * （当前标签集里是「支援」⊂「支援机械」、「资深干员」⊂「高级资深干员」。）
     *
     * 它们的「精确命中」信用要打折（审查确认修复）：
     * 长标签右半被反光/模糊吃掉时，OCR 逐字读出的就是短标签 —— exact=true
     * 会提前终止放大重试，并把跨轮高度相关的误读强化成高置信错误共识。
     * 遇到这类命中应该继续扫剩余倍率：真长标签在更大倍率下有机会全长读出。
     */
    val ambiguousShortTags: Set<String> by lazy {
        // 子串而非仅前缀：「资深干员」是「高级资深干员」的后段 ——
        // chip 左侧被裁/反光吃掉前两字时逐字读出的正是它
        validTags.filter { short ->
            validTags.any { it.length > short.length && it.contains(short) }
        }.toSet()
    }

    /**
     * 给一段 OCR 原始文本，列出所有「它可能是哪个合法标签」的候选，按相似度从高到低。
     *
     * 严格限定候选范围，只接受三种**强相关**：
     *   1. 完全相等；
     *   2. 原文是某个合法标签的**真前缀**（「辅助」→「辅助干员」、「费用回」→「费用回复」）；
     *   3. 与某个合法标签等长且编辑距离 ≤1。
     * 更早的版本把子序列/编辑距离 ≤2 都算进来，残片「辅助」能匹配出一大堆无关标签，
     * 全局分配取次优时就编出了假标签 —— 那比认不出严重得多。
     */
    fun plausibleTags(raw: String?): List<String> {
        if (raw == null) return emptyList()
        val t = raw
            .replace(Regex("[\\s ]"), "")
            .replace("（", "").replace("）", "")
            .replace("(", "").replace(")", "")
        if (t.length < 2) return emptyList()

        val pool = ArrayList<String>()
        for (v in validTags) {
            when {
                t == v -> pool.add(v)
                v.length > t.length && v.startsWith(t) -> pool.add(v)
                v.length == t.length && editDistance(t, v) <= 1 -> pool.add(v)
            }
        }
        // 按「候选长度升序」（越短越保守）+ 字典序，保证结果确定
        return pool.sortedWith(compareBy({ it.length }, { it }))
    }

    companion object {
        /** 与参考项目 TagFinder.VALID 一致（简中服 29 个合法标签） */
        val DEFAULT_VALID_TAGS: List<String> = listOf(
            // 职业（8）
            "近卫干员", "狙击干员", "重装干员", "医疗干员", "辅助干员",
            "术师干员", "特种干员", "先锋干员",
            // 部署位置（2）
            "近战位", "远程位",
            // 特性标签（16）
            "控场", "爆发", "治疗", "支援", "费用回复", "输出", "生存",
            "群攻", "防护", "减速", "削弱", "快速复活", "位移", "召唤",
            "支援机械", "元素",
            // 干员资历（3）
            "新手", "资深干员", "高级资深干员",
        )

        /** a 是否为 b 的有序子序列（允许跳过中间字符） */
        fun isSubsequence(a: String, b: String): Boolean {
            var i = 0
            var j = 0
            while (j < b.length && i < a.length) {
                if (b[j] == a[i]) i++
                j++
            }
            return i == a.length
        }

        /** 编辑距离（Levenshtein），用于纠正 OCR 的单字误识 */
        fun editDistance(a: String, b: String): Int {
            val n = a.length
            val m = b.length
            var prev = IntArray(m + 1) { it }
            var cur = IntArray(m + 1)
            for (i in 1..n) {
                cur[0] = i
                for (j in 1..m) {
                    val sub = prev[j - 1] + (if (a[i - 1] == b[j - 1]) 0 else 1)
                    cur[j] = minOf(minOf(prev[j] + 1, cur[j - 1] + 1), sub)
                }
                val tmp = prev; prev = cur; cur = tmp
            }
            return prev[m]
        }

        fun jaccard(a: String, b: String): Double {
            val sa = a.toSet()
            val sb = b.toSet()
            val inter = sa.count { it in sb }
            val uni = sa.size + sb.size - inter
            return if (uni == 0) 0.0 else inter.toDouble() / uni
        }
    }
}
