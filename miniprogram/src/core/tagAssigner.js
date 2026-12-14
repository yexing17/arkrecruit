"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.TagAssigner = void 0;
/**
 * 全局分配：把「每个槽位的候选标签列表」摊成「尽量互不相同」的标签集合。
 *
 * 逐行移植自 core/src/main/kotlin/com/arkrecruit/core/TagAssigner.kt。
 * 核心洞察：**公招同一次出现的 5 个标签一定互不相同**。
 *
 * 做法是轮转匹配：每轮让还没着落的槽位去取「自己候选里第一个未被占用」的；
 * 某一轮全员都没有新进展就停。
 *
 * 铁律：绝不为了凑满 5 个而编造。
 * 候选全被占的槽位，早期 Kotlin 版本直接拿 cands[i][0]（哪怕撞车）硬塞进结果，
 * 会把根本没出现的标签造出来 —— 用户会照着去选一个根本不保底的组合，
 * 这比「少认一个、提示不可靠」糟糕得多。所以宁可返回 4 个，也不编第 5 个。
 */
class TagAssigner {
    /**
     * @param candidates 每个槽位的候选列表（候选内部按置信度从高到低）
     * @param maxRounds 最多轮转的轮数（与 Kotlin 默认值 31 一致）
     * @return 分配结果，长度 ≤ 槽位数，互不重复；顺序 = 首次占用顺序
     */
    static assign(candidates, maxRounds = 31) {
        if (candidates.length === 0)
            return [];
        const n = candidates.length;
        const ptr = new Array(n).fill(0);
        const satisfied = new Array(n).fill(false);
        // 保持插入顺序，对应 Kotlin 的 LinkedHashSet<String>
        const used = new Set();
        for (let round = 0; round < maxRounds; round++) {
            let progress = false;
            for (let i = 0; i < n; i++) {
                if (satisfied[i])
                    continue;
                const c = candidates[i];
                while (ptr[i] < c.length && used.has(c[ptr[i]])) {
                    ptr[i]++;
                }
                if (ptr[i] < c.length) {
                    used.add(c[ptr[i]]);
                    satisfied[i] = true;
                    progress = true;
                }
            }
            if (!progress)
                break;
        }
        // 没有「兜底硬塞」。没拿到的就是没识别出来，由调用方标记不确定。
        return Array.from(used);
    }
}
exports.TagAssigner = TagAssigner;
