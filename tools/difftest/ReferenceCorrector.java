import java.util.*;

/** 参考实现文本纠错逻辑的逐字抽取（无 Android 依赖的部分），作为差分 oracle */
public class ReferenceCorrector {
    public static final String[] VALID = {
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
            "新手", "资深干员", "高级资深干员"
    };

    /**
     * ★ v2.9.2 修复（交叉审查）：按行分段匹配 ★
     *
     * ocr() 刻意用 '\n' 分隔识别出来的行（见那里的注释），目的是防止
     * 「近战」+「位移」两行被拼成「近战位移」而 contains 出假阳性「近战位」。
     * 但这里的 `replaceAll("[\\s\\u00A0]","")` 会把 '\n' 一起抹掉 ——
     * 防拼接的努力在下游被抵消了。
     *
     * 现在先按换行切段，逐段做原来的单段匹配（normalizeOne），
     * 取第一个能对上的段；这样跨行的拼接不再可能发生。
     * 只有一段时行为与旧版完全一致。
     */
    public static String normalize(String raw) {
        if (raw == null) return null;
        String[] lines = raw.split("[\\r\\n]+");
        int nonEmpty = 0;
        for (String ln : lines) if (ln != null && ln.trim().length() > 0) nonEmpty++;
        if (nonEmpty <= 1) return normalizeOne(raw);
        for (String ln : lines) {
            if (ln == null) continue;
            String hit = normalizeOne(ln);
            if (hit != null) return hit;
        }
        return null;
    }

    /** 单段（不含换行）的规整 + 纠错 */
    public static String normalizeOne(String raw) {
        if (raw == null) return null;
        String t = raw.replaceAll("[\\s\\u00A0]", "")
                .replace("（", "").replace("）", "")
                .replace("(", "").replace(")", "");
        if (t.isEmpty()) return null;

        // ① 完全相等
        for (String v : VALID) if (t.equals(v)) return v;

        // ★ arkrecruit 修正后规范（v0.4.2 审查确认偏离上游）★
        // 补全规则 ④⑥ 先于编辑距离 ②：上游顺序把截断读出的「医疗」错纠成
        // 「治疗」（上游自己的注释也记录了这是实测错误形态）。截断是比错字
        // 高频的 OCR 退化模式，且 ④⑥ 有唯一性约束兜底。
        // 规则编号保留上游原序号以便对照。
        // ④ 候选标签包含整串（OCR 只认出了标签的一部分，如「费用回」）
        //
        // ★ v2.9.1 修复（交叉审查发现的假阳性）★
        // 原来这里同样取「最长」，于是 2 字残片会被放大成最长的长标签：
        //   t="干员" → 同时命中「近卫干员」「高级资深干员」… → 取最长 → 「高级资深干员」
        //   t="资深" → 「高级资深干员」
        // 结果是裁到半个按钮、或识别只剩公共尾缀时，凭空给出 6★ 结论 ——
        // 这比「没认出来」严重得多（会让用户去选一个根本不保底的组合）。
        //
        // 现在要求「唯一命中」：只要有两个以上候选能容纳它，就说明信息不足，
        // 直接放弃（返回 null），交给后面的规则或整屏兜底。
        // 这与本文件既有的原则一致：宁可少认，不能认错。
        String longest2 = null;
        int hit2 = 0;
        for (String v : VALID) {
            if (t.length() >= 2 && t.length() < v.length() && v.contains(t)) {
                hit2++;
                if (longest2 == null || v.length() > longest2.length()) longest2 = v;
            }
        }
        if (hit2 == 1) return longest2;

        // ⑥ ★ 子序列匹配（2026-10-30 加，专治「费用回复」）★
        //
        // OCR 读 4 字长标签时，最容易「抽掉中间一个字」：
        //   费用回复 → 「费回」/「用复」/「费复」
        // 这类输出编辑距离是 2，上面所有规则都够不到，直接返回 null。
        // 但它们的字符是原文的**有序子序列**，这个特征很稳定。
        // 限定：目标标签 ≥3 字、输入 ≥2 字、且输入字符全部按序出现在标签里。
        //
        // ★ v2.9.1：同样要求唯一命中 ★
        // 「干员」「位」这类公共残片能同时是多个标签的子序列，取最长同样会
        // 凭空造出「高级资深干员」。命中不唯一就放弃。
        if (t.length() >= 2) {
            String bestSub = null;
            int hitSub = 0;
            for (String v : VALID) {
                if (v.length() < 3) continue;
                if (v.length() <= t.length()) continue;
                if (isSubsequence(t, v)) {
                    hitSub++;
                    if (bestSub == null || v.length() > bestSub.length()) bestSub = v;
                }
            }
            if (hitSub == 1) return bestSub;
        }

        // ② 等长 + 编辑距离 ≤1 —— 必须排在 contains 之前
        //
        // 反例：OCR 把「支援机械」认成「支援机槭」（4 字对 3 个），
        // 若先跑 contains 会命中 2 字的「支援」并直接返回，长标签被短标签吃掉。
        String bestSame = null;
        int bestSameDist = 99;
        for (String v : VALID) {
            if (v.length() != t.length()) continue;
            int d = editDistance(t, v);
            if (d < bestSameDist) { bestSameDist = d; bestSame = v; }
        }
        if (bestSameDist <= 1 && bestSame != null) return bestSame;

        // ③ 整串包含候选标签（如「位移干员」→「位移」）
        //
        // 这里必须先挑「最长」的命中，不能用 VALID 的声明顺序。
        // 反例：「费用回复治疗」同时包含「费用回复」和「治疗」，
        // 按声明顺序会先命中「治疗」，把 4 字标签错判成 2 字。
        String longest = null;
        for (String v : VALID) {
            if (t.length() > v.length() && t.contains(v)) {
                if (longest == null || v.length() > longest.length()) longest = v;
            }
        }
        if (longest != null) return longest;

        // ⑤ 编辑距离 ≤1 的近似匹配
        String bestEdit = null;
        int bestDist = 99;
        for (String v : VALID) {
            if (Math.abs(t.length() - v.length()) > 1) continue;
            int d = editDistance(t, v);
            if (d < bestDist) { bestDist = d; bestEdit = v; }
        }
        if (bestDist <= 1 && bestEdit != null) return bestEdit;

        // ⑦ 兜底：字符重合度
        String best = null;
        double bestScore = 0;
        for (String v : VALID) {
            double s = jaccard(t, v) - Math.abs(t.length() - v.length()) * 0.04;
            if (s > bestScore) { bestScore = s; best = v; }
        }
        return bestScore >= 0.55 ? best : null;
    }

    /** a 是否为 b 的有序子序列（允许跳过中间字符） */
    private static boolean isSubsequence(String a, String b) {
        int i = 0;
        for (int j = 0; j < b.length() && i < a.length(); j++) {
            if (b.charAt(j) == a.charAt(i)) i++;
        }
        return i == a.length();
    }
    /** 编辑距离（Levenshtein），用于纠正 OCR 的单字误识 */
    private static int editDistance(String a, String b) {
        int n = a.length(), m = b.length();
        int[] prev = new int[m + 1];
        int[] cur = new int[m + 1];
        for (int j = 0; j <= m; j++) prev[j] = j;
        for (int i = 1; i <= n; i++) {
            cur[0] = i;
            for (int j = 1; j <= m; j++) {
                int sub = prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1);
                cur[j] = Math.min(Math.min(prev[j] + 1, cur[j - 1] + 1), sub);
            }
            int[] tmp = prev; prev = cur; cur = tmp;
        }
        return prev[m];
    }

    private static double jaccard(String a, String b) {
        Set<Character> sa = new LinkedHashSet<>(), sb = new LinkedHashSet<>();
        for (char c : a.toCharArray()) sa.add(c);
        for (char c : b.toCharArray()) sb.add(c);
        int inter = 0;
        for (char c : sa) if (sb.contains(c)) inter++;
        int uni = sa.size() + sb.size() - inter;
        return uni == 0 ? 0 : inter / (double) uni;
    }


    /** ★ arkrecruit 修正后规范：逐行判定，不跨行拼接（与 normalize 的行语义对齐）★ */
    public static boolean isExactTag(String raw) {
        if (raw == null) return false;
        for (String ln : raw.split("[\\r\\n]+")) {
            String t = ln.replaceAll("[\\s\\u00A0]", "")
                    .replace("（", "").replace("）", "")
                    .replace("(", "").replace(")", "");
            if (!t.isEmpty()) {
                for (String v : VALID) if (v.equals(t)) return true;
            }
        }
        return false;
    }


    public static List<String> plausibleTags(String raw) {
        List<String> res = new ArrayList<>();
        if (raw == null) return res;
        String t = raw.replaceAll("[\\s\\u00A0]", "")
                .replace("（", "").replace("）", "")
                .replace("(", "").replace(")", "");
        if (t.length() < 2) return res;

        final String tt = t;
        List<String> pool = new ArrayList<>();
        for (String v : VALID) {
            if (tt.equals(v)) { pool.add(v); continue; }
            // 真前缀：OCR 截断了尾部
            if (v.length() > tt.length() && v.startsWith(tt)) { pool.add(v); continue; }
            // 等长且只错一个字
            if (v.length() == tt.length() && editDistance(tt, v) <= 1) { pool.add(v); }
        }
        // 按「候选长度升序」（越短越保守）+ 字典序，保证结果确定
        Collections.sort(pool, new Comparator<String>() {
            public int compare(String a, String b) {
                if (a.length() != b.length()) return a.length() - b.length();
                return a.compareTo(b);
            }
        });
        return pool;
    }


}
