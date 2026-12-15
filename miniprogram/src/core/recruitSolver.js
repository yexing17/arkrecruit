"use strict";
/**
 * 公招数据与组合求解。
 *
 * 逐行移植自 core/src/main/kotlin/com/arkrecruit/core/RecruitSolver.kt。
 * 与 Kotlin 版保持同一语义，包括每处修复注释背后的口径；不要在这里
 * 「顺手优化」排序、去重、时长或人数口径。
 *
 * 规则（决定了怎么算）：
 *   · 一次最多选 3 个标签；
 *   · 一个组合的「必出」= 同时命中全部标签的干员中最低星级（按 9:00 的 3~5★ 池计）；
 *   · 招募时长才是真保底：1:00→1~4★、4:00→2~5★、7:40/9:00→3~5★；
 *   · 资深干员必得 5★，高级资深干员必得 6★（9:00 下标签不会被划）；
 *   · 排序：6★ > 5★ > 4★ > 支援机械 > 3★。
 */
Object.defineProperty(exports, "__esModule", { value: true });
exports.RecruitSolver = exports.Combo = exports.MIN_LEN_RARE = exports.MIN_LEN_BOOST_3 = exports.MIN_LEN_BOOST_2 = exports.STAR = exports.RARE_TAGS = exports.MAX_TAGS = void 0;
exports.isSeniorTag = isSeniorTag;
exports.requiredMinutes = requiredMinutes;
exports.fmtMinutes = fmtMinutes;
exports.durationTable = durationTable;
exports.rankOf = rankOf;
exports.combinations = combinations;
const kotlinText_1 = require("./kotlinText");
exports.MAX_TAGS = 3;
/** 只用于 UI 高亮的「稀有标签」（含爆发/控场等，这些仍需时长过滤） */
exports.RARE_TAGS = new Set([
    '高级资深干员',
    '资深干员',
    '支援机械',
    '爆发',
    '控场',
    '召唤',
    '位移',
]);
exports.STAR = ['', '1★', '2★', '3★', '4★', '5★', '6★'];
// 招募时长表（官方 gacha_table.json 的 recruitRarityTable 实测值），单位：分钟
exports.MIN_LEN_BOOST_2 = 4 * 60; // 4:00 → 下限 2★
exports.MIN_LEN_BOOST_3 = 7 * 60 + 40; // 7:40 → 下限 3★
exports.MIN_LEN_RARE = 9 * 60; // 9:00 → 资深系标签生效
class Combo {
    /** 只匹配六星又没有高资，不应把全池星级误标为可招募星级（对齐 Kotlin 派生属性） */
    get requiresTopSenior() {
        return this.wastedOnLongRun && this.guaranteed === 6;
    }
    constructor(tags, guaranteed, ceiling, byR) {
        /** 只用于 UI 高亮的「稀有标签」命中（含爆发/控场等，这些仍需时长过滤） */
        this.hasRareTag = false;
        /** 3~5★ 池为空：该组合在 7:40 以上招不到人，只能用很短时长碰 1~2★ */
        this.wastedOnLongRun = false;
        /** 含「支援机械」标签：必出 1★ 支援机械干员，寻访拿不到，单独排序 */
        this.supportMech = false;
        /** 推荐时长，如 "7:40" / "9:00" */
        this.minTime = '9:00';
        /**
         * 该时长下的「时长保底」—— 即使标签全被划，也至少是这个星级。
         * 这才是真正的保底；标签命中属于运气加成。
         */
        this.timeFloor = 1;
        this.tags = tags;
        this.guaranteed = guaranteed;
        this.ceiling = ceiling;
        this.byRarity = new Map(byR);
        let count = 0;
        for (const names of byR.values())
            count += names.length;
        this.count = count;
    }
    label() {
        return this.tags.join(' + ');
    }
    /**
     * 人数文案。
     *
     * wastedOnLongRun 的组合（新手 / 支援机械）在 3~5★ 池里是空的，
     * count 统计的是**全池**人数，直接显示「8 人」会让用户以为是
     * 「拉到长时长后 8 人可选」，实际那个时长根本招不到这些人。
     * 范围按实际星级动态生成：「支援机械」全是 1★、「新手」全是 2★。
     */
    countText() {
        if (this.wastedOnLongRun) {
            if (this.guaranteed === this.ceiling) {
                return this.count + ' 人（仅' + exports.STAR[this.guaranteed] + '）';
            }
            return (this.count +
                ' 人（仅' +
                exports.STAR[this.guaranteed] +
                '~' +
                exports.STAR[this.ceiling] +
                '）');
        }
        return this.count + ' 人';
    }
}
exports.Combo = Combo;
/**
 * 真正的「资深系」标签 —— 只有这两个会直接把星级锁死，
 * 且 9:00 下不会被划掉。其余稀有标签（爆发/控场/召唤/位移/支援机械）
 * 必须按时长过滤 3~5★ 池来算必出，否则会被 1★ 支援机械拉低。
 */
function isSeniorTag(combo) {
    return combo.indexOf('资深干员') >= 0 || combo.indexOf('高级资深干员') >= 0;
}
/** 某个「必出星级」需要的最短时长（分钟）；-1 表示仅靠时长做不到 */
function requiredMinutes(guaranteed) {
    if (guaranteed <= 1)
        return 60; // 1:00 就够，但下限仍是 1★
    if (guaranteed === 2)
        return exports.MIN_LEN_BOOST_2;
    if (guaranteed === 3)
        return exports.MIN_LEN_BOOST_3;
    return -1; // 4★+ 必须靠标签，时长做不到
}
/** 分钟 → "7:40" */
function fmtMinutes(m) {
    if (m < 0)
        return '—';
    const h = Math.floor(m / 60);
    const mm = m % 60;
    return h + ':' + String(mm).padStart(2, '0');
}
/** 时长表说明，面板底部常驻显示 */
function durationTable() {
    return ('招募时长 → 可能出现星级\n' +
        '  1:00  1~4★\n' +
        '  4:00  2~5★  (下限提到 2★)\n' +
        '  7:40  3~5★  (下限提到 3★)\n' +
        '  9:00  3~5★  ★前提是带资深标签才需要\n' +
        '\n' +
        '要点\n' +
        '  · 标签只是「期望」，系统可能把标签划掉\n' +
        '  · 划掉后按整个池子随机，所以真正的下限来自时长\n' +
        '    例：减速+治疗 挂 1:00，标签保住才出波登可(4★)，\n' +
        '        被划就落回 1~2★；挂 7:40 则稳出 3★ 起\n' +
        '  · 无稀有标签时 7:40 和 9:00 上限都是 5★，\n' +
        '    拉 9:00 只多花龙门币和时间，没必要\n' +
        '  · 资深干员 / 高级资深 必须 9:00，否则标签会被划掉\n' +
        '  · 资深系是唯一「标签不会被划」的情况\n' +
        '    · 资深干员 → 必得 5★\n' +
        '    · 高级资深 → 必得 6★\n');
}
/**
 * 排序权重（数字越小越靠前）。
 *
 * 用户口径：6★ 5★ 4★ 支援机械 3★。
 * 支援机械是 1★ 但寻访拿不到，只能靠公招，「支援机械」标签是唯一途径，
 * 所以对它来说价值不等于 1★，夹在 4★ 和 3★ 之间。
 */
function rankOf(c) {
    if (c.supportMech)
        return 40; // 夹在 4★(30) 和 3★(50) 之间
    if (c.guaranteed >= 6)
        return 0;
    if (c.guaranteed === 5)
        return 10;
    if (c.guaranteed === 4)
        return 30;
    if (c.guaranteed === 3)
        return 50;
    if (c.guaranteed === 2)
        return 70;
    return 90; // 1★ 及以下
}
/**
 * 枚举 0..n-1 中所有 k 元组合（下标数组，字典序），顺序与 Kotlin 版一致。
 */
function combinations(n, k) {
    const all = [];
    const idx = [];
    for (let i = 0; i < k; i++)
        idx.push(i);
    for (;;) {
        all.push(idx.slice());
        let pos = k - 1;
        while (pos >= 0 && idx[pos] === n - k + pos)
            pos--;
        if (pos < 0)
            break;
        idx[pos]++;
        for (let j = pos + 1; j < k; j++)
            idx[j] = idx[j - 1] + 1;
    }
    return all;
}
/** Java/Kotlin String.compareTo / JS 字符串比较都是 UTF-16 码元序 */
function compareStrings(a, b) {
    if (a < b)
        return -1;
    if (a > b)
        return 1;
    return 0;
}
/** match() 的最终序：星级降序、同星级按名字 UTF-16 码元升序 */
function compareOps(a, b) {
    if (a.rarity !== b.rarity)
        return b.rarity - a.rarity;
    return compareStrings(a.name, b.name);
}
class RecruitSolver {
    constructor(ops) {
        if (ops.length === 0)
            throw new Error('干员数据为空');
        const map = new Map();
        for (const op of ops) {
            if (typeof op.name !== 'string') {
                throw new Error('干员名不是字符串');
            }
            if (!Number.isInteger(op.rarity) || op.rarity < 1 || op.rarity > 6) {
                throw new Error('干员数据星级越界(1..6): ' + op.name + ' rarity=' + op.rarity);
            }
            // Kotlin 用 op.name.isNotBlank()：空白集合与 JS trim() 不同
            // （含 U+001C–U+001F/U+3000，不含 U+FEFF），不能写成 trim()
            if ((0, kotlinText_1.isKotlinBlank)(op.name))
                throw new Error('干员名为空');
            if (!Array.isArray(op.tags)) {
                throw new Error('干员 ' + op.name + ' 的标签不是数组');
            }
            if (op.tags.length === 0)
                throw new Error('干员 ' + op.name + ' 没有标签');
            for (const t of op.tags) {
                if (typeof t !== 'string') {
                    throw new Error('干员 ' + op.name + ' 的标签不是字符串');
                }
                let list = map.get(t);
                if (list === undefined) {
                    list = [];
                    map.set(t, list);
                }
                list.push(op);
            }
        }
        this.ops = ops.slice();
        this.byTag = map;
    }
    isKnownTag(t) {
        return this.byTag.has(t);
    }
    /** 所有在数据里出现过的标签 */
    get allTags() {
        return new Set(this.byTag.keys());
    }
    /** 同时命中所有 tags 的干员，按星级降序（同星级按名字） */
    match(tags) {
        if (tags.length === 0)
            return [];
        // 先筛稀有标签，交集收缩更快 —— 行为与参考一致（不影响结果，只影响比较次数）
        const sorted = tags.slice().sort((a, b) => {
            const la = this.byTag.get(a);
            const lb = this.byTag.get(b);
            const ca = la === undefined ? 0 : la.length;
            const cb = lb === undefined ? 0 : lb.length;
            return ca - cb;
        });
        let pool = null;
        for (const t of sorted) {
            const l = this.byTag.get(t);
            if (l === undefined)
                return [];
            if (pool === null) {
                pool = l.slice();
            }
            else {
                pool = pool.filter((op) => op.tags.indexOf(t) >= 0);
            }
            if (pool.length === 0)
                return [];
        }
        return pool.slice().sort(compareOps);
    }
    /** 枚举 1..maxTags 的所有组合并求解 */
    analyze(tags, maxTags = exports.MAX_TAGS) {
        const uniq = [];
        for (const t of tags) {
            if (t.length > 0 && this.isKnownTag(t) && uniq.indexOf(t) < 0)
                uniq.push(t);
        }
        const result = [];
        const n = uniq.length;
        const kmax = Math.min(maxTags, n);
        for (let k = 1; k <= kmax; k++) {
            for (const idx of combinations(n, k)) {
                const combo = [];
                for (let i = 0; i < k; i++)
                    combo.push(uniq[idx[i]]);
                const full = this.match(combo);
                if (full.length === 0)
                    continue;
                const rare = combo.some((t) => exports.RARE_TAGS.has(t));
                const byR = new Map();
                // 资深系优先：即使同时带支援机械，也按资深锁星级算
                if (isSeniorTag(combo)) {
                    // 资深系：标签直接锁星级，不用时长过滤
                    for (const o of full) {
                        let names = byR.get(o.rarity);
                        if (names === undefined) {
                            names = [];
                            byR.set(o.rarity, names);
                        }
                        names.push(o.name);
                    }
                    const lo = combo.indexOf('高级资深干员') >= 0 ? 6 : 5;
                    let hi = 0;
                    for (const o of full) {
                        if (o.rarity > hi)
                            hi = o.rarity;
                    }
                    const c = new Combo(combo, lo, hi, byR);
                    c.hasRareTag = rare;
                    c.supportMech = !isSeniorTag(combo) && combo.indexOf('支援机械') >= 0;
                    c.minTime = this.calcMinTime(combo, full, lo);
                    c.timeFloor = this.floorOfTime(c.minTime);
                    result.push(c);
                    continue;
                }
                // 普通组合：只算 3~5★ 池（9:00 的实际可出范围）。
                //
                // 原因：9:00 时 1★/2★ 根本刷不出来（官方 recruitRarityTable：
                // 7:40 起下限就是 3★）。直接取全池最低星会让「爆发」被
                // THRM-EX(1★) 拉成必出 1★，而实际 9:00 只有刻刀(4★)起步。
                const band = [];
                for (const o of full) {
                    if (o.rarity >= 3 && o.rarity <= 5)
                        band.push(o);
                }
                if (band.length === 0) {
                    // 3~5★ 池为空：这个组合在 7:40 以上根本招不到人
                    // （典型是「支援机械」「新手」这种只有 1~2★ 的标签）。
                    // 不丢弃，标记出来让用户知道「该标签对 9:00 毫无意义」。
                    for (const o of full) {
                        let names = byR.get(o.rarity);
                        if (names === undefined) {
                            names = [];
                            byR.set(o.rarity, names);
                        }
                        names.push(o.name);
                    }
                    // 按实际成员取最低星：「新手」全是 2★，写死 1★ 会自相矛盾
                    let lo = 99;
                    let hi = 0;
                    for (const o of full) {
                        if (o.rarity < lo)
                            lo = o.rarity;
                        if (o.rarity > hi)
                            hi = o.rarity;
                    }
                    const ce = new Combo(combo, lo, hi, byR);
                    ce.hasRareTag = rare;
                    ce.wastedOnLongRun = true;
                    ce.supportMech = !isSeniorTag(combo) && combo.indexOf('支援机械') >= 0;
                    ce.minTime = this.calcMinTime(combo, full, lo);
                    ce.timeFloor = this.floorOfTime(ce.minTime);
                    result.push(ce);
                    continue;
                }
                let lo = 99;
                let hi = 0;
                for (const o of band) {
                    if (o.rarity < lo)
                        lo = o.rarity;
                    if (o.rarity > hi)
                        hi = o.rarity;
                    let names = byR.get(o.rarity);
                    if (names === undefined) {
                        names = [];
                        byR.set(o.rarity, names);
                    }
                    names.push(o.name);
                }
                const c = new Combo(combo, lo, hi, byR);
                c.hasRareTag = rare;
                c.supportMech = !isSeniorTag(combo) && combo.indexOf('支援机械') >= 0;
                c.minTime = this.calcMinTime(combo, full, lo);
                c.timeFloor = this.floorOfTime(c.minTime);
                result.push(c);
            }
        }
        // 与 Kotlin compareBy 一致：全相等时返回 0，依赖稳定排序保持组合枚举顺序。
        result.sort((a, b) => {
            const ra = rankOf(a);
            const rb = rankOf(b);
            if (ra !== rb)
                return ra - rb;
            if (a.ceiling !== b.ceiling)
                return b.ceiling - a.ceiling;
            if (a.count !== b.count)
                return b.count - a.count;
            if (a.tags.length !== b.tags.length)
                return a.tags.length - b.tags.length;
            return 0;
        });
        return result;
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
    calcMinTime(combo, full, targetGuaranteed) {
        if (combo.indexOf('高级资深干员') >= 0 || combo.indexOf('资深干员') >= 0) {
            return '9:00';
        }
        const lows = [1, 2, 3];
        const highs = [4, 5, 5];
        const labels = ['1:00', '4:00', '7:40'];
        // 找出「能容纳该组合全部成员的最低时长档」作为起点；
        // 三档都装不下（例如带 6★）时取最高档 7:40 作为起点。
        let needIdx = 2;
        for (let i = 0; i < 3; i++) {
            let fits = true;
            for (const o of full) {
                if (o.rarity > highs[i]) {
                    fits = false;
                    break;
                }
            }
            if (fits) {
                needIdx = i;
                break;
            }
        }
        for (let i = needIdx; i < 3; i++) {
            if (lows[i] >= targetGuaranteed)
                return labels[i];
        }
        // 保底靠时长达不到目标（只能靠标签）：7:40 是免费提升（不加星也把 1~2★ 过滤了）
        return '7:40';
    }
    /** 时长 → 该时长下「标签全被划」时的保底星级 */
    floorOfTime(t) {
        if (t === '9:00' || t === '7:40')
            return 3;
        if (t === '4:00')
            return 2;
        return 1;
    }
    /**
     * 给一个组合算出「应该挂多长时长」的文字说明。口径以 minTime 为准。
     */
    advice(c) {
        if (c.wastedOnLongRun) {
            return '该标签在 7:40 以上招不到人，只能短时长碰 1~2★';
        }
        if (c.tags.indexOf('高级资深干员') >= 0)
            return '9:00（必得 6★）';
        if (c.tags.indexOf('资深干员') >= 0)
            return '9:00（必得 5★）';
        const need = requiredMinutes(c.guaranteed);
        if (need < 0) {
            // 必出 4★+ 但没有资深标签（如「爆发」「控场」）：时长给不出 4★ 保底，
            // 9:00 与 7:40 的池子上限一样都是 5★，多花时间不加星。统一以 minTime 为准。
            return c.minTime;
        }
        if (c.guaranteed >= 3)
            return fmtMinutes(need) + '（守住必出 3★）';
        if (c.guaranteed === 2)
            return fmtMinutes(need);
        return '7:40（建议拉满保 3★）';
    }
    /** 推荐用的时长（分钟制字符串） */
    recommendTime(c) {
        return c.minTime;
    }
    /**
     * 一行式摘要：组合 + 时长 + 保底 + 瞄准目标。
     *
     * 措辞刻意区分两件事：
     *   稳出 —— 标签全被划也至少拿到（来自时长，确定）
     *   标签未被划才有 —— 目标高星（来自标签，有风险）
     */
    summaryLine(c) {
        let sb = c.label() + '  ' + this.recommendTime(c);
        if (c.tags.indexOf('高级资深干员') >= 0 || c.tags.indexOf('资深干员') >= 0) {
            // 资深系是唯一「标签不会被划」的情况 → 真·必得
            sb += '  必得' + exports.STAR[c.guaranteed];
        }
        else if (c.timeFloor >= c.guaranteed) {
            sb += '  稳出' + exports.STAR[c.timeFloor];
        }
        else {
            sb +=
                '  稳出' +
                    exports.STAR[c.timeFloor] +
                    '，标签未被划才有' +
                    exports.STAR[c.guaranteed];
        }
        sb += '  共' + c.countText();
        return sb;
    }
    /**
     * 生成给人看的完整报告（结论 → 明细 → 时长参考）。
     */
    render(tags, combos, minGood = 4) {
        const good = [];
        const bad = [];
        const mech = [];
        const wasted = [];
        for (const c of combos) {
            if (c.supportMech)
                mech.push(c);
            else if (c.wastedOnLongRun)
                wasted.push(c);
            else if (c.guaranteed >= minGood)
                good.push(c);
            else
                bad.push(c);
        }
        const sb = [];
        // ① 顶部结论
        sb.push('【结论】\n');
        if (good.length > 0) {
            const shown = Math.min(3, good.length);
            for (let i = 0; i < shown; i++) {
                sb.push('第' + (i + 1) + '选  ' + this.summaryLine(good[i]) + '\n');
            }
            if (good.length > 3) {
                sb.push('     另 ' + (good.length - 3) + ' 个 4★ 以上组合见下方\n');
            }
        }
        else {
            const top = bad.length > 0 ? bad[0] : null;
            if (top !== null) {
                sb.push('无 4★ 以上组合。最好的一个是：\n');
                sb.push('     ' + this.summaryLine(top) + '\n');
            }
            else {
                sb.push('这组标签里没有可用组合。\n');
            }
        }
        if (mech.length > 0) {
            const m = mech[0];
            // 支援机械不是资深系，标签同样会被划掉，所以不能写「必得」
            sb.push('※ 支援机械：' +
                m.label() +
                ' → ' +
                this.recommendTime(m) +
                ' 目标' +
                this.mechNames(m) +
                '（1★，寻访拿不到，只能公招）\n');
        }
        if (wasted.length > 0) {
            let line = '不推荐：';
            for (let i = 0; i < wasted.length; i++) {
                if (i > 0)
                    line += '、';
                line += wasted[i].label();
            }
            line += '（这些标签在长时长下池里只有 1~2★）\n';
            sb.push(line);
        }
        sb.push('\n');
        // ② 明细（必出星级从高到低）
        sb.push('【全部组合 · 按必出星级从高到低】\n');
        sb.push('———————————————\n');
        for (const c of good)
            this.appendCombo(sb, c, 8);
        for (const c of mech)
            this.appendCombo(sb, c, 8);
        for (const c of bad)
            this.appendCombo(sb, c, 5);
        for (const c of wasted)
            this.appendCombo(sb, c, 5);
        if (good.length === 0 && mech.length === 0 && bad.length === 0 && wasted.length === 0) {
            sb.push('（无）\n\n');
        }
        // ③ 参考
        sb.push('【时长参考】\n');
        sb.push(durationTable());
        return sb.join('');
    }
    appendCombo(sb, c, perRarity) {
        let head = c.label() + '   ' + this.recommendTime(c);
        if (c.tags.indexOf('高级资深干员') >= 0 || c.tags.indexOf('资深干员') >= 0) {
            head += '   必得' + exports.STAR[c.guaranteed];
        }
        else {
            head +=
                '   稳出' + exports.STAR[c.timeFloor] + ' / 未划才有' + exports.STAR[c.guaranteed];
        }
        head += ' / 最高' + exports.STAR[c.ceiling];
        head += ' / ' + c.countText();
        if (c.hasRareTag)
            head += ' *';
        sb.push(head + '\n');
        const rs = Array.from(c.byRarity.keys()).sort((a, b) => b - a);
        for (const r of rs) {
            const names = c.byRarity.get(r);
            let line = '   ' + exports.STAR[r] + ' ';
            const take = Math.min(perRarity, names.length);
            for (let i = 0; i < take; i++) {
                if (i > 0)
                    line += '、';
                line += names[i];
            }
            if (names.length > perRarity)
                line += ' …+' + (names.length - perRarity);
            sb.push(line + '\n');
        }
        sb.push('\n');
    }
    /** 支援机械组合下的干员名（都是 1★），"/" 连接 */
    mechNames(c) {
        // Kotlin 的 byRarity 是 HashMap<Int, _>，1..6 的整数键按哈希桶升序遍历；
        // TS 的 Map 保留插入序（analyze 里是星级降序插入），必须显式升序对齐。
        const rarities = Array.from(c.byRarity.keys()).sort((a, b) => a - b);
        const names = [];
        for (const r of rarities) {
            const group = c.byRarity.get(r);
            for (const name of group)
                names.push(name);
        }
        return names.join('/');
    }
}
exports.RecruitSolver = RecruitSolver;
