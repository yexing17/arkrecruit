import java.util.*;

/** 参考 TagFinder 纯几何函数的逐字抽取（Rect → 简化 shim），差分 oracle */
public class ReferenceGeometry {

    /** android.graphics.Rect 的最小 shim：字段语义一致 */
    public static class Rect {
        public int left, top, right, bottom;
        public Rect(int l, int t, int r, int b) { left=l; top=t; right=r; bottom=b; }
        public Rect(Rect o) { this(o.left, o.top, o.right, o.bottom); }
        public int width() { return right - left; }
        public int height() { return bottom - top; }
        public boolean intersect(Rect o) { return intersects(o); }
        public boolean intersects(Rect o) { return left < o.right && right > o.left && top < o.bottom && bottom > o.top; }
        public String toString() { return "R("+left+","+top+","+right+","+bottom+")"; }
    }

    public static List<Rect> pickTagGroup(List<Rect> boxes) {
        if (boxes.size() <= 1) return boxes;

        // ① 按行聚类（y 差值 < 较小高度的一半算同一行）
        List<Rect> sorted = new java.util.ArrayList<>(boxes);
        java.util.Collections.sort(sorted, new java.util.Comparator<Rect>() {
            public int compare(Rect a, Rect b) {
                if (a.top != b.top) return a.top - b.top;
                return a.left - b.left;
            }
        });

        List<List<Rect>> rows = new java.util.ArrayList<>();
        for (Rect r : sorted) {
            boolean placed = false;
            for (List<Rect> row : rows) {
                Rect f = row.get(0);
                int tol = Math.max(8, Math.min(f.height(), r.height()) / 2);
                if (Math.abs(r.top - f.top) <= tol) { row.add(r); placed = true; break; }
            }
            if (!placed) {
                List<Rect> nr = new java.util.ArrayList<>();
                nr.add(r);
                rows.add(nr);
            }
        }

        // ② 只保留「≥2 个」且「行内等距」的行
        //
        // 真实界面数据（一加15 截图实测）：
        //   y=154  x=[464,642,844,1538] 间距 178/202/694 → 不等距，剔除
        //   y=334  x=[638,840]          间距 202，等距但只有 2 个
        //   y=442  x=[636,840,1046]     间距 204/206   → 标签第一行
        //   y=530  x=[636,840]          间距 204       → 标签第二行
        List<List<Rect>> good = new java.util.ArrayList<>();
        for (List<Rect> row : rows) {
            if (row.size() < 2) continue;
            // 先剔除行内离群元素，再判断等距 —— 不能因为混进一个干扰元素
            // 就把整行丢掉（平板上「点击刷新标签」文字会混进标签第二行）。
            List<Rect> clean = dropOutliers(row);
            if (clean.size() < 2) continue;
            if (!evenlySpaced(clean)) continue;
            java.util.Collections.sort(clean, new java.util.Comparator<Rect>() {
                public int compare(Rect a, Rect b) { return a.left - b.left; }
            });
            good.add(clean);
        }
        if (good.isEmpty()) {
            List<Rect> best = new java.util.ArrayList<>();
            for (List<Rect> row : rows) if (row.size() > best.size()) best = row;
            return best.isEmpty() ? boxes : best;
        }

        // ③ 找「列起点对齐」的连续行组，取元素总数最多的
        int bestScore = -1;
        List<Rect> bestGroup = new java.util.ArrayList<>();
        for (int i = 0; i < good.size(); i++) {
            List<Rect> group = new java.util.ArrayList<>(good.get(i));
            int prevTop = good.get(i).get(0).top;
            int prevLeft = good.get(i).get(0).left;

            for (int j = i + 1; j < good.size(); j++) {
                List<Rect> row = good.get(j);
                // 列起点要对得上（容差 8px）
                if (Math.abs(row.get(0).left - prevLeft) > 8) break;
                // 行间距要合理
                int gap = row.get(0).top - prevTop;
                if (gap <= 0 || gap > Math.max(60, row.get(0).height() * 4)) break;
                // ★ 高度必须一致（容差 15%）★
                //
                // 实测：标签区两行按钮高都是 56（采样值），
                // 而「招募时限」那行的箭头高 68 —— 差 21%，
                // 靠这条规则就能把它排除，不会混进标签组。
                int h1 = group.get(0).height(), h2 = row.get(0).height();
                int hmin = Math.min(h1, h2), hmax = Math.max(h1, h2);
                if (hmin <= 0 || (hmax - hmin) / (float) hmin > 0.15f) break;

                group.addAll(row);
                prevTop = row.get(0).top;
                prevLeft = row.get(0).left;
            }

            int score = group.size() * 100 + rowsOf(group);
            if (score > bestScore) { bestScore = score; bestGroup = group; }
        }

        return bestGroup.isEmpty() ? boxes : bestGroup;
    }


    public static List<Rect> dropOutliers(List<Rect> row) {
        if (row.size() <= 2) return row;

        List<Rect> s = new java.util.ArrayList<>(row);
        java.util.Collections.sort(s, new java.util.Comparator<Rect>() {
            public int compare(Rect a, Rect b) { return a.left - b.left; }
        });

        // 算所有相邻间距
        java.util.List<Integer> gaps = new java.util.ArrayList<>();
        for (int i = 1; i < s.size(); i++) gaps.add(s.get(i).left - s.get(i - 1).left);
        if (gaps.isEmpty()) return s;

        // 取间距中位数作为「正常间距」
        java.util.List<Integer> sortedGaps = new java.util.ArrayList<>(gaps);
        java.util.Collections.sort(sortedGaps);
        // 取下中位数：偶数长度时取前一个。
        // 反例：间距 [390, 1340]，若取 index 1 会得到 1340，
        // 把正常的 390 判成离群，整行就选错起点了。
        int median = sortedGaps.get((sortedGaps.size() - 1) / 2);
        if (median <= 0) return s;

        // 从每个元素出发向右连链，间距与 median 差 < 35% 才算同一链
        int bestStart = 0, bestLen = 1;
        for (int i = 0; i < s.size(); i++) {
            int len = 1;
            for (int j = i + 1; j < s.size(); j++) {
                int gap = s.get(j).left - s.get(j - 1).left;
                if (Math.abs(gap - median) <= median * 0.35) len++;
                else break;
            }
            if (len > bestLen) { bestLen = len; bestStart = i; }
        }

        List<Rect> out = new java.util.ArrayList<>();
        for (int i = bestStart; i < s.size() && out.size() < bestLen; i++) out.add(s.get(i));
        return out;
    }


    public static boolean evenlySpaced(List<Rect> row) {
        if (row.size() < 2) return false;
        List<Rect> s = new java.util.ArrayList<>(row);
        java.util.Collections.sort(s, new java.util.Comparator<Rect>() {
            public int compare(Rect a, Rect b) { return a.left - b.left; }
        });
        if (s.size() == 2) {
            // 两个元素无法判断是否等距，只要间距合理即可
            int gap = s.get(1).left - (s.get(0).left + s.get(0).width());
            return gap >= 0 && gap < s.get(0).width() * 2;
        }
        double sum = 0;
        int n = 0;
        for (int i = 1; i < s.size(); i++) {
            sum += s.get(i).left - s.get(i - 1).left;
            n++;
        }
        if (n == 0) return false;
        double avg = sum / n;
        if (avg <= 0) return false;
        double var = 0;
        for (int i = 1; i < s.size(); i++) {
            double d = (s.get(i).left - s.get(i - 1).left) - avg;
            var += d * d;
        }
        double sd = Math.sqrt(var / n);
        return sd / avg < 0.12;
    }


    public static int rowsOf(List<Rect> group) {
        java.util.Set<Integer> tops = new java.util.HashSet<>();
        for (Rect r : group) tops.add(Math.round(r.top / 16f));
        return tops.size();
    }

    public static Rect safeCropRect(Rect box, List<Rect> all) {
        int base = Math.max(2, box.height() / 12);

        int padL = base, padT = base, padR = base, padB = base;

        for (Rect o : all) {
            if (o == box) continue;
            boolean vOverlap = box.top < o.bottom && box.bottom > o.top;
            boolean hOverlap = box.left < o.right && box.right > o.left;

            if (vOverlap) {
                // 左右邻居
                if (o.left >= box.right) {
                    int gap = o.left - box.right;
                    padR = Math.min(padR, Math.max(1, gap / 2 - 1));
                } else if (o.right <= box.left) {
                    int gap = box.left - o.right;
                    padL = Math.min(padL, Math.max(1, gap / 2 - 1));
                }
            }
            if (hOverlap) {
                // 上下邻居
                if (o.top >= box.bottom) {
                    int gap = o.top - box.bottom;
                    padB = Math.min(padB, Math.max(1, gap / 2 - 1));
                } else if (o.bottom <= box.top) {
                    int gap = box.top - o.bottom;
                    padT = Math.min(padT, Math.max(1, gap / 2 - 1));
                }
            }
        }

        return new Rect(box.left - padL, box.top - padT,
                box.right + padR, box.bottom + padB);
    }


}
