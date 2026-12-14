"use strict";
/**
 * OCR 文本 → 合法公招标签 的纠错器。
 *
 * 逐行移植自 core/src/main/kotlin/com/arkrecruit/core/TagCorrector.kt，
 * 规则与阈值逐条对齐，执行顺序敏感（不能换）：
 *   ⓪ 易混别名表直查（相机 OCR 高频错字）
 *   ① 完全相等
 *   ④ 候选标签包含整串 —— 必须唯一命中，否则放弃
 *      （「干员」「资深」这类残片会被放大成「高级资深干员」→ 凭空给出 6★ 结论）
 *   ⑥ 有序子序列，必须唯一命中（专治 4 字标签被抽掉中间一字）
 *   ② 等长 + 编辑距离 ≤1（必须先于 contains，避免「支援机槭」被「支援」吃掉）
 *   ③ 整串包含候选标签，取最长
 *   ⑤ 编辑距离 ≤1 的近似匹配（长度差 ≤1）
 *   ⑦ 字符重合度 jaccard − 长度差惩罚 ≥ 0.55 兜底
 *
 * Java/Kotlin 正则陷阱：Kotlin 的清洗字符类是 [\s + U+00A0] ——
 * \s 在 JVM 上只匹配 ASCII 空白（空格、\t、\n、\u000B、\f、\r），
 * 后面还跟一个字面 NBSP（U+00A0）；JS 的 \s 则还会匹配 U+3000 等。
 * 所以既不能用 /\s/，也不能只写 ASCII 空白：清洗一律用显式字符类
 * KOTLIN_CLEAN_WHITESPACE（含 U+00A0，不含 U+3000）。
 * normalize 的「非空行」判据是行内存在 code > 0x20 的字符（对齐 Java
 * trim().length() > 0），不能用 trim()/isBlank()。
 *
 * Kotlin 的 String.length/substring 与 JS 一样按 UTF-16 码元，这里不做码点处理。
 */
Object.defineProperty(exports, "__esModule", { value: true });
exports.TagCorrector = exports.DEFAULT_VALID_TAGS = void 0;
const kotlinText_1 = require("./kotlinText");
/** 与 Kotlin DEFAULT_VALID_TAGS 一致（简中服 29 个合法标签，顺序一致） */
exports.DEFAULT_VALID_TAGS = [
    // 职业（8）
    '近卫干员', '狙击干员', '重装干员', '医疗干员', '辅助干员',
    '术师干员', '特种干员', '先锋干员',
    // 部署位置（2）
    '近战位', '远程位',
    // 特性标签（16）
    '控场', '爆发', '治疗', '支援', '费用回复', '输出', '生存',
    '群攻', '防护', '减速', '削弱', '快速复活', '位移', '召唤',
    '支援机械', '元素',
    // 干员资历（3）
    '新手', '资深干员', '高级资深干员',
];
/** 与 Kotlin 的清洗链完全一致（剥 ASCII 空白与 NBSP，再去四种括号） */
function cleanText(raw) {
    return raw
        .replace(kotlinText_1.KOTLIN_CLEAN_WHITESPACE, '')
        .replace(/（/g, '')
        .replace(/）/g, '')
        .replace(/\(/g, '')
        .replace(/\)/g, '');
}
/** 行内是否存在 code > 0x20 的 UTF-16 码元（Java trim 剥除 ≤ U+0020） */
function hasCodeAbove0x20(line) {
    for (let i = 0; i < line.length; i++) {
        if (line.charCodeAt(i) > 0x20)
            return true;
    }
    return false;
}
class TagCorrector {
    constructor(validTags, aliases) {
        this.validTags =
            validTags === undefined ? exports.DEFAULT_VALID_TAGS.slice() : validTags.slice();
        const aliasToTag = new Map();
        if (aliases !== undefined) {
            if (aliases instanceof Map) {
                aliases.forEach((forms, tag) => {
                    for (const f of forms)
                        aliasToTag.set(f, tag);
                });
            }
            else {
                const tags = Object.keys(aliases);
                for (const tag of tags) {
                    const forms = aliases[tag];
                    for (const f of forms)
                        aliasToTag.set(f, tag);
                }
            }
        }
        this.aliasToTag = aliasToTag;
        // Kotlin: validTags.filter { short -> any { longer.contains(short) } }.toSet()
        const ambiguous = [];
        for (const short of this.validTags) {
            let hit = false;
            for (const longer of this.validTags) {
                if (longer.length > short.length && longer.indexOf(short) >= 0) {
                    hit = true;
                    break;
                }
            }
            // 去重且保持首次出现顺序（对应 LinkedHashSet）
            if (hit && ambiguous.indexOf(short) < 0)
                ambiguous.push(short);
        }
        this.ambiguousShortTags = ambiguous;
    }
    /**
     * 整屏 OCR 文本的保守标签提取（行级贪心最长优先扫描）。
     *
     * 不能 whole.contains(v) 逐标签判断：「资深干员」是「高级资深干员」的真子串，
     * OCR 正确读出长标签时会凭空多认一个短标签。逐行扫描、每次取最长的可匹配
     * 标签，命中后从行中移除，残躯不许再产生标签；行级隔离防跨行拼接。
     */
    extractTagsFromWholeText(whole) {
        const found = new Set();
        // 长标签优先是正确性的核心：子串永远不能先于母串命中
        const byLenDesc = this.validTags.slice().sort((a, b) => b.length - a.length);
        for (const line of whole.split('\n')) {
            if ((0, kotlinText_1.isKotlinBlank)(line))
                continue;
            let rest = line;
            let progressed = true;
            while (progressed) {
                progressed = false;
                for (const tag of byLenDesc) {
                    if (found.has(tag))
                        continue;
                    const idx = rest.indexOf(tag);
                    if (idx >= 0) {
                        found.add(tag);
                        // 移除命中片段，残躯不许再产生标签
                        rest = rest.substring(0, idx) + rest.substring(idx + tag.length);
                        progressed = true;
                        break;
                    }
                }
            }
        }
        const result = [];
        found.forEach((tag) => result.push(tag));
        return result;
    }
    normalize(raw) {
        if (raw === null)
            return null;
        const lines = raw.split(/[\r\n]+/);
        // 判据与 Kotlin/Java trim 严格对齐：「非空行」= 存在 code > 0x20 的字符。
        // 不能用 trim()/isBlank()：U+3000 会被当空白，U+000E 等控制字符却不会。
        let nonEmpty = 0;
        for (const line of lines) {
            if (hasCodeAbove0x20(line))
                nonEmpty++;
        }
        if (nonEmpty <= 1)
            return this.normalizeOne(raw);
        for (const line of lines) {
            const hit = this.normalizeOne(line);
            if (hit !== null)
                return hit;
        }
        return null;
    }
    /** 单段（不含换行）的规整 + 纠错 */
    normalizeOne(raw) {
        if (raw === null)
            return null;
        const t = cleanText(raw);
        if (t.length === 0)
            return null;
        // ⓪ 别名表（实测高频错字，权重高于一切启发式）
        const alias = this.aliasToTag.get(t);
        if (alias !== undefined)
            return alias;
        // ① 完全相等
        for (const v of this.validTags) {
            if (t === v)
                return v;
        }
        // ④ 候选标签包含整串（OCR 只认出了标签的一部分，如「费用回」）—— 唯一命中才接受
        let longest2 = null;
        let hit2 = 0;
        for (const v of this.validTags) {
            if (t.length >= 2 && t.length < v.length && v.indexOf(t) >= 0) {
                hit2++;
                if (longest2 === null || v.length > longest2.length)
                    longest2 = v;
            }
        }
        if (hit2 === 1)
            return longest2;
        // ⑥ 有序子序列 —— 唯一命中才接受
        if (t.length >= 2) {
            let bestSub = null;
            let hitSub = 0;
            for (const v of this.validTags) {
                if (v.length < 3)
                    continue;
                if (v.length <= t.length)
                    continue;
                if (TagCorrector.isSubsequence(t, v)) {
                    hitSub++;
                    if (bestSub === null || v.length > bestSub.length)
                        bestSub = v;
                }
            }
            if (hitSub === 1)
                return bestSub;
        }
        // ② 等长 + 编辑距离 ≤1
        let bestSame = null;
        let bestSameDist = 99;
        for (const v of this.validTags) {
            if (v.length !== t.length)
                continue;
            const d = TagCorrector.editDistance(t, v);
            if (d < bestSameDist) {
                bestSameDist = d;
                bestSame = v;
            }
        }
        if (bestSameDist <= 1 && bestSame !== null)
            return bestSame;
        // ③ 整串包含候选标签，取最长命中
        let longest = null;
        for (const v of this.validTags) {
            if (t.length > v.length && t.indexOf(v) >= 0) {
                if (longest === null || v.length > longest.length)
                    longest = v;
            }
        }
        if (longest !== null)
            return longest;
        // ⑤ 编辑距离 ≤1 的近似匹配
        let bestEdit = null;
        let bestDist = 99;
        for (const v of this.validTags) {
            if (Math.abs(t.length - v.length) > 1)
                continue;
            const d = TagCorrector.editDistance(t, v);
            if (d < bestDist) {
                bestDist = d;
                bestEdit = v;
            }
        }
        if (bestDist <= 1 && bestEdit !== null)
            return bestEdit;
        // ⑦ 兜底：字符重合度
        let best = null;
        let bestScore = 0.0;
        for (const v of this.validTags) {
            const s = TagCorrector.jaccard(t, v) - Math.abs(t.length - v.length) * 0.04;
            if (s > bestScore) {
                bestScore = s;
                best = v;
            }
        }
        return bestScore >= 0.55 ? best : null;
    }
    /**
     * 原始 OCR 文本是否包含恰好等于某个合法标签的行（逐行判定，绝不拼接）。
     */
    isExactTag(raw) {
        if (raw === null)
            return false;
        for (const line of raw.split(/[\r\n]+/)) {
            const t = cleanText(line);
            if (t.length > 0 && this.validTags.indexOf(t) >= 0)
                return true;
        }
        return false;
    }
    /**
     * 指定标签是否作为独立一行精确出现在 OCR 原文里（逐行判定）。
     * 投票的证据强度必须落在真正被逐字读出的标签上。
     */
    hasExactLine(raw, tag) {
        if (raw === null)
            return false;
        for (const line of raw.split(/[\r\n]+/)) {
            const t = cleanText(line);
            if (t === tag)
                return true;
        }
        return false;
    }
    /**
     * 给一段 OCR 原始文本，列出所有「它可能是哪个合法标签」的候选，按相似度从高到低。
     *
     * 只接受三种强相关：
     *   1. 完全相等；
     *   2. 原文是某个合法标签的真前缀；
     *   3. 与某个合法标签等长且编辑距离 ≤1。
     * 结果按「候选长度升序」+ 字典序，保证确定。
     */
    plausibleTags(raw) {
        if (raw === null)
            return [];
        const t = cleanText(raw);
        if (t.length < 2)
            return [];
        const pool = [];
        for (const v of this.validTags) {
            if (t === v) {
                pool.push(v);
            }
            else if (v.length > t.length && v.indexOf(t) === 0) {
                pool.push(v);
            }
            else if (v.length === t.length &&
                TagCorrector.editDistance(t, v) <= 1) {
                pool.push(v);
            }
        }
        // 按「候选长度升序」（越短越保守）+ 字典序（UTF-16 码元序）
        pool.sort((a, b) => {
            if (a.length !== b.length)
                return a.length - b.length;
            if (a < b)
                return -1;
            if (a > b)
                return 1;
            return 0;
        });
        return pool;
    }
    /** a 是否为 b 的有序子序列（允许跳过中间字符） */
    static isSubsequence(a, b) {
        let i = 0;
        let j = 0;
        while (j < b.length && i < a.length) {
            if (b.charCodeAt(j) === a.charCodeAt(i))
                i++;
            j++;
        }
        return i === a.length;
    }
    /** 编辑距离（Levenshtein），按 UTF-16 码元比较 */
    static editDistance(a, b) {
        const n = a.length;
        const m = b.length;
        let prev = [];
        for (let j = 0; j <= m; j++)
            prev.push(j);
        let cur = new Array(m + 1);
        for (let i = 1; i <= n; i++) {
            cur[0] = i;
            for (let j = 1; j <= m; j++) {
                const sub = prev[j - 1] + (a.charCodeAt(i - 1) === b.charCodeAt(j - 1) ? 0 : 1);
                cur[j] = Math.min(Math.min(prev[j] + 1, cur[j - 1] + 1), sub);
            }
            const tmp = prev;
            prev = cur;
            cur = tmp;
        }
        return prev[m];
    }
    /** 字符集合的 Jaccard 相似度；Kotlin String.toSet() 是 UTF-16 码元集合 */
    static jaccard(a, b) {
        const sa = new Set();
        for (let i = 0; i < a.length; i++)
            sa.add(a.charCodeAt(i));
        const sb = new Set();
        for (let i = 0; i < b.length; i++)
            sb.add(b.charCodeAt(i));
        let inter = 0;
        sa.forEach((c) => {
            if (sb.has(c))
                inter++;
        });
        const uni = sa.size + sb.size - inter;
        return uni === 0 ? 0.0 : inter / uni;
    }
}
exports.TagCorrector = TagCorrector;
