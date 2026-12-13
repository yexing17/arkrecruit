package com.arkrecruit.core

/**
 * 全局分配：把「每个槽位的候选标签列表」摊成「尽量互不相同」的标签集合。
 *
 * 移植自参考项目 TagFinder.assignTags。核心洞察：
 * **公招同一次出现的 5 个标签一定互不相同**。
 *
 * 做法是轮转匹配：每轮让还没着落的槽位去取「自己候选里第一个未被占用」的；
 * 某一轮全员都没有新进展就停。
 *
 * 铁律：绝不为了凑满 5 个而编造。
 * 候选全被占的槽位，早期版本直接拿 cands[i][0]（哪怕撞车）硬塞进结果，
 * 会把根本没出现的标签造出来 —— 用户会照着去选一个根本不保底的组合，
 * 这比「少认一个、提示不可靠」糟糕得多。所以宁可返回 4 个，也不编第 5 个。
 */
object TagAssigner {

    /**
     * @param candidates 每个槽位的候选列表（候选内部按置信度从高到低）
     * @return 分配结果，长度 ≤ 槽位数，互不重复
     */
    fun assign(candidates: List<List<String>>, maxRounds: Int = 31): List<String> {
        if (candidates.isEmpty()) return emptyList()

        val n = candidates.size
        val ptr = IntArray(n)
        val satisfied = BooleanArray(n)
        val used = LinkedHashSet<String>()

        for (round in 0 until maxRounds) {
            var progress = false
            for (i in 0 until n) {
                if (satisfied[i]) continue
                val c = candidates[i]
                while (ptr[i] < c.size && c[ptr[i]] in used) {
                    ptr[i]++
                }
                if (ptr[i] < c.size) {
                    used.add(c[ptr[i]])
                    satisfied[i] = true
                    progress = true
                }
            }
            if (!progress) break
        }

        // 没有「兜底硬塞」。没拿到的就是没识别出来，由调用方标记不确定。
        return used.toList()
    }
}
