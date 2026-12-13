package com.arkrecruit.vision

/**
 * 截图里的标签 chip 几何检测 —— 移植自参考项目 TagFinder 的纯几何部分
 * （findDarkBars / pickTagGroup / dropOutliers / evenlySpaced / rowsOf / safeCropRect）。
 *
 * 与平台解耦：不依赖 android.graphics，输入是亮度采样图的行提取接口，
 * 输出是 IntRect。因此全部逻辑可以在 JVM 单元测试里用合成图像验证 ——
 * 参考项目里标注的每条实测阈值（真机分辨率踩坑记录）都逐条保留。
 *
 * ⚠️ 阈值口径：本实现针对**游戏截图**（像素准确、无透视无反光）。
 * 相机拍摄画面不能直接套用这套固定阈值（亮度 95、长宽比 1.4~7.0 等），
 * 那是 M3 取景框方案的课题。
 */
object ChipDetector {

    data class IntRect(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
    ) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top

        fun intersects(o: IntRect): Boolean =
            left < o.right && right > o.left && top < o.bottom && bottom > o.top

        fun intersectionArea(o: IntRect): Int {
            val w = minOf(right, o.right) - maxOf(left, o.left)
            val h = minOf(bottom, o.bottom) - maxOf(top, o.top)
            return if (w > 0 && h > 0) w * h else 0
        }

        val area: Int get() = width * height
    }

    /**
     * 图像的行提取抽象：避免依赖 android.graphics.Bitmap。
     * row(y) 返回第 y 行的像素（ARGB int），长度 = width。
     */
    interface RowSource {
        val width: Int
        val height: Int
        /** 填充 dst（长度 ≥ width）为第 y 行像素 */
        fun readRow(y: Int, dst: IntArray)
    }

    /** JVM 测试与 Bitmap 适配共用：直接给整幅 ARGB 像素 */
    class ArrayRowSource(
        override val width: Int,
        override val height: Int,
        private val pixels: IntArray,
    ) : RowSource {
        init {
            require(pixels.size >= width * height) { "像素数组长度不足" }
        }

        override fun readRow(y: Int, dst: IntArray) {
            System.arraycopy(pixels, y * width, dst, 0, width)
        }
    }

    /**
     * 找深色长条（标签按钮的原始候选）。
     *
     * 流程：短边降采样到 ~320 → 亮度 <luminanceThreshold 二值化 → 4 连通便域 →
     * 宽高/长宽比/填充率过滤 → 重叠去重 → 行排序。
     *
     * 阈值全部按短边比例（参考项目 2026-10-30 修复：横屏按宽度采样会把按钮
     * 压得只剩 20px 被误杀）。JNI 行读取优化（v2.9.1）由 RowSource 天然达成。
     *
     * @param luminanceThreshold 二值化亮度阈值。截图路径固定 95（参考实测口径）；
     *   相机路径用 [adaptiveLuminanceThreshold] 的 Otsu 自适应值 —— 固定阈值在
     *   暖光/反光下要么整片误判为深色、要么漏掉按钮。
     */
    fun findDarkBars(src: RowSource, luminanceThreshold: Int = 95): List<IntRect> {
        val W = src.width
        val H = src.height
        // 采样率按短边算：保证横竖屏下按钮在采样图上的像素尺寸一致，阈值才有可比性
        val shortPx = minOf(W, H)
        val sw = maxOf(1, shortPx / 320)
        val mw = maxOf(1, W / sw)
        val mh = maxOf(1, H / sw)

        val dark = BooleanArray(mw * mh)
        val row = IntArray(W)
        for (y in 0 until mh) {
            val sy = minOf(y * sw, H - 1)
            src.readRow(sy, row)
            val base = y * mw
            for (x in 0 until mw) {
                val sx = minOf(x * sw, W - 1)
                val p = row[sx]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                dark[base + x] = (r * 299 + g * 587 + b * 114) / 1000 < luminanceThreshold
            }
        }

        val label = IntArray(mw * mh)
        val stack = IntArray(mw * mh)
        var cur = 0
        val out = ArrayList<IntRect>()

        // 阈值按短边比例（经 6 种分辨率验算：竖屏按钮采样宽 42~43px，/8=45 会漏检，故放宽到 /10）
        val shortSide = minOf(mw, mh)
        val minW = maxOf(6, shortSide / 10)
        val maxW = (shortSide * 0.85f).toInt()
        val minH = maxOf(4, shortSide / 45)
        val maxH = maxOf(8, shortSide / 4)

        for (s in dark.indices) {
            if (!dark[s] || label[s] != 0) continue
            cur++
            var sp = 0
            stack[sp++] = s
            label[s] = cur
            var minx = mw
            var miny = mh
            var maxx = 0
            var maxy = 0
            var cnt = 0
            while (sp > 0) {
                val idx = stack[--sp]
                val x = idx % mw
                val y = idx / mw
                cnt++
                if (x < minx) minx = x
                if (y < miny) miny = y
                if (x > maxx) maxx = x
                if (y > maxy) maxy = y
                if (x > 0) {
                    val n = idx - 1
                    if (dark[n] && label[n] == 0) { label[n] = cur; stack[sp++] = n }
                }
                if (x < mw - 1) {
                    val n = idx + 1
                    if (dark[n] && label[n] == 0) { label[n] = cur; stack[sp++] = n }
                }
                if (y > 0) {
                    val n = idx - mw
                    if (dark[n] && label[n] == 0) { label[n] = cur; stack[sp++] = n }
                }
                if (y < mh - 1) {
                    val n = idx + mw
                    if (dark[n] && label[n] == 0) { label[n] = cur; stack[sp++] = n }
                }
            }
            val bw = maxx - minx + 1
            val bh = maxy - miny + 1
            if (bw < minW || bw > maxW) continue
            if (bh < minH || bh > maxH) continue
            val aspect = bw.toDouble() / bh
            if (aspect < 1.4 || aspect > 7.0) continue
            val fill = cnt.toDouble() / (bw * bh)
            if (fill < 0.50) continue
            out.add(IntRect(minx * sw, miny * sw, (maxx + 1) * sw, (maxy + 1) * sw))
        }

        // 重叠去重：交集面积超过自身 70% 视为重复
        val kept = ArrayList<IntRect>()
        for (a in out) {
            var dup = false
            for (b in kept) {
                if (a.intersects(b)) {
                    val ov = a.intersectionArea(b).toDouble() / a.area
                    if (ov > 0.7) { dup = true; break }
                }
            }
            if (!dup) kept.add(a)
        }
        return kept.sortedWith(compareBy({ it.top / 40 }, { it.left }))
    }

    /**
     * 相机画面的自适应二值化阈值（Otsu 类间方差最大化 + 上下限钳制）。
     *
     * 截图的固定 95 阈值在相机画面不成立：暖光下整张图亮度偏高，95 会把按钮
     * 连同背景一起判亮（漏检）；反光/暗光下 95 又可能把整片背景判暗（误判）。
     * Otsu 利用「深灰按钮 vs 亮底/环境」天然的双峰分布自动找分割点。
     *
     * 钳制 [60, 160] 的理由：
     *   下限 60 —— 画面整体很暗时 Otsu 可能给出 20~40，按钮和阴影粘连成块；
     *   上限 160 —— 强光/暖光下 Otsu 可能冲到 200+，把反光高光也判成深色。
     *
     * 采样口径与 findDarkBars 相同（短边 ~320 网格），保证阈值与二值化输入一致。
     * JVM 可测：输入是 RowSource，不依赖 android.graphics。
     */
    fun adaptiveLuminanceThreshold(src: RowSource): Int {
        val W = src.width
        val H = src.height
        val shortPx = minOf(W, H)
        val sw = maxOf(1, shortPx / 320)
        val mw = maxOf(1, W / sw)
        val mh = maxOf(1, H / sw)

        val hist = IntArray(256)
        val row = IntArray(W)
        var total = 0
        for (y in 0 until mh) {
            val sy = minOf(y * sw, H - 1)
            src.readRow(sy, row)
            for (x in 0 until mw) {
                val sx = minOf(x * sw, W - 1)
                val p = row[sx]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                hist[(r * 299 + g * 587 + b * 114) / 1000]++
                total++
            }
        }
        if (total == 0) return 95

        // Otsu：遍历分割点，最大化类间方差 σ² = w0·w1·(μ0-μ1)²
        //
        // 注意「最大方差平台」问题：按钮/背景都是低噪声的窄峰时，
        // 两峰之间的所有分割点给出完全相同的最大方差。若取第一个最大点，
        // 阈值会落在按钮峰值本身 —— 配合二值化的严格小于比较，按钮整片漏检。
        // 正确做法：取最大方差区间的中点，保证阈值严格落在两类之间。
        var sumAll = 0.0
        for (i in 0 until 256) sumAll += i * hist[i]
        var sumB = 0.0
        var wB = 0
        var bestVar = -1.0
        var firstBest = -1
        var lastBest = -1
        for (t in 0 until 256) {
            wB += hist[t]
            if (wB == 0) continue
            val wF = total - wB
            if (wF == 0) break
            sumB += t * hist[t]
            val mB = sumB / wB
            val mF = (sumAll - sumB) / wF
            val v = wB.toDouble() * wF * (mB - mF) * (mB - mF)
            if (v > bestVar * 1.0001) {
                // 明显更优：重开区间（留 0.01% 余量抗浮点抖动）
                bestVar = v
                firstBest = t
                lastBest = t
            } else if (firstBest >= 0 && v >= bestVar * 0.9999) {
                // 与最优持平：扩展平台区间
                lastBest = t
            }
        }
        // 钳制范围：下限 60 防全暗画面阈值崩塌；
        // 上限 220 —— 明亮场景（chip 160~200）的正确分割点天然在 160~220，
        // 早期钳 160 会把阈值按进 chip 分布内部导致全漏检（审查数值实锤）。
        // 「反光高光误判为深色」的担忧不成立：高光亮度远高于 chip，
        // 分割点落在 chip 与高光之间时 chip 仍是暗侧。
        val bestT = if (firstBest >= 0) (firstBest + lastBest + 1) / 2 else 95
        return bestT.coerceIn(60, 220)
    }

    /**
     * 从所有候选矩形里挑出「标签按钮组」。
     *
     * 公招界面的标签是 3+2 的两行网格，两行共享相同的列起点。
     * 界面上其他深色元素（招募时限箭头、顶部图标、确认按钮）尺寸相似，
     * 但不会形成「多行同列对齐」的规律。
     *
     *  1. 按行聚类（y 差值 < 高度的一半）
     *  2. 行内剔除离群元素后要求近似等距
     *  3. 找「列起点对齐 + 高度一致(±15%)」的连续行组，取元素总数最多
     *  4. 兜底：找不到成组规律时退回元素最多的一行
     */
    /**
     * @param columnAlignTol 两行「列起点对齐」容差（像素）。
     *   截图路径必须保持默认 8（参考实测口径，差分测试守护）；
     *   相机路径应传入随 chip 尺寸缩放的值（如 chip 高度的 0.3~0.5 倍）——
     *   手持 roll 1~2.5° 时两行列起点像素偏移就超过 8px，
     *   绝对容差在高分辨率照片上会把第二行整体丢弃（审查确认项）。
     */
    fun pickTagGroup(boxes: List<IntRect>, columnAlignTol: Int = 8): List<IntRect> {
        if (boxes.size <= 1) return boxes

        // ① 按行聚类
        val sorted = boxes.sortedWith(compareBy({ it.top }, { it.left }))
        val rows = ArrayList<MutableList<IntRect>>()
        for (r in sorted) {
            var placed = false
            for (row in rows) {
                val f = row[0]
                val tol = maxOf(8, minOf(f.height, r.height) / 2)
                if (kotlin.math.abs(r.top - f.top) <= tol) {
                    row.add(r)
                    placed = true
                    break
                }
            }
            if (!placed) rows.add(arrayListOf(r))
        }

        // ② 只保留「≥2 个」且「行内等距」的行（先剔除离群元素）
        val good = ArrayList<List<IntRect>>()
        for (row in rows) {
            if (row.size < 2) continue
            val clean = dropOutliers(row)
            if (clean.size < 2) continue
            if (!evenlySpaced(clean)) continue
            good.add(clean.sortedBy { it.left })
        }
        if (good.isEmpty()) {
            var best: List<IntRect> = emptyList()
            for (row in rows) if (row.size > best.size) best = row
            return best.ifEmpty { boxes }
        }

        // ③ 找「列起点对齐」的连续行组，取元素总数最多的
        var bestScore = -1
        var bestGroup: List<IntRect> = emptyList()
        for (i in good.indices) {
            val group = ArrayList(good[i])
            var prevTop = good[i][0].top
            var prevLeft = good[i][0].left

            for (j in i + 1 until good.size) {
                val row = good[j]
                // 列起点要对得上
                if (kotlin.math.abs(row[0].left - prevLeft) > columnAlignTol) break
                // 行间距要合理
                val gap = row[0].top - prevTop
                if (gap <= 0 || gap > maxOf(60, row[0].height * 4)) break
                // 高度必须一致（容差 15%）——「招募时限」箭头高 68 vs 按钮 56，靠这条排除
                val h1 = group[0].height
                val h2 = row[0].height
                val hmin = minOf(h1, h2)
                val hmax = maxOf(h1, h2)
                if (hmin <= 0 || (hmax - hmin) / hmin.toFloat() > 0.15f) break

                group.addAll(row)
                prevTop = row[0].top
                prevLeft = row[0].left
            }

            val score = group.size * 100 + rowsOf(group)
            if (score > bestScore) {
                bestScore = score
                bestGroup = group
            }
        }

        return bestGroup.ifEmpty { boxes }
    }

    /**
     * 剔除行内的离群元素。
     *
     * 实测场景（红米 KPad2 3008×1880）：标签第二行 x=[885, 1275, 2615]，
     * 885→1275 间距 390（正常），1275→2615 间距 1340（「点击刷新标签」文字）。
     * 按间距中位数连「间距相近的链」，保留最长的那条。
     * 注意取下中位数：偶数长度时取前一个，否则 [390,1340] 会把 390 误判成离群。
     */
    internal fun dropOutliers(row: List<IntRect>): List<IntRect> {
        if (row.size <= 2) return row

        val s = row.sortedBy { it.left }
        val gaps = (1 until s.size).map { s[it].left - s[it - 1].left }
        if (gaps.isEmpty()) return s

        val sortedGaps = gaps.sorted()
        val median = sortedGaps[(sortedGaps.size - 1) / 2]
        if (median <= 0) return s

        var bestStart = 0
        var bestLen = 1
        for (i in s.indices) {
            var len = 1
            for (j in i + 1 until s.size) {
                val gap = s[j].left - s[j - 1].left
                if (kotlin.math.abs(gap - median) <= median * 0.35) len++ else break
            }
            if (len > bestLen) {
                bestLen = len
                bestStart = i
            }
        }

        val out = ArrayList<IntRect>()
        var i = bestStart
        while (i < s.size && out.size < bestLen) {
            out.add(s[i])
            i++
        }
        return out
    }

    /** 行内元素是否近似等距（间距标准差 < 12%；两元素时间距合理即可） */
    internal fun evenlySpaced(row: List<IntRect>): Boolean {
        if (row.size < 2) return false
        val s = row.sortedBy { it.left }
        if (s.size == 2) {
            // 两个元素无法判断是否等距，只要间距合理即可
            // 注意参考实现此处用的是间隙（gap = 左2 - 右1），与多元素路径的起点间距不同
            val gap = s[1].left - s[0].right
            return gap >= 0 && gap < s[0].width * 2
        }
        val gaps = (1 until s.size).map { (s[it].left - s[it - 1].left).toDouble() }
        if (gaps.isEmpty()) return false
        val avg = gaps.average()
        if (avg <= 0) return false
        val variance = gaps.map { (it - avg) * (it - avg) }.average()
        val sd = kotlin.math.sqrt(variance)
        return sd / avg < 0.12
    }

    /** 统计 group 里横跨多少行（top/16 量化） */
    internal fun rowsOf(group: List<IntRect>): Int =
        group.map { Math.round(it.top / 16f) }.toSet().size

    /**
     * 计算安全的裁剪矩形：向外留边，但**绝不越过相邻按钮**。
     *
     * 这是参考项目「费用回复识别不到」的真正修法：
     * 公招标签按钮间距只有约 20px，而按钮高约 108px。
     * 固定留边 高度/6=18px 会把相邻按钮切进裁剪图 → OCR 稳定失败。
     * 现在每个方向单独算「到最近邻居的距离」，留边取
     * min(按钮高/12, 邻居距离/2 - 1)。
     *
     * 注意 all 里的元素比较是**引用语义**（data class equals 巧合时也不影响正确性，
     * 因为同一实例一定跳过；不同实例即使坐标完全相同，overlap 判定也不会产生错误的 padding）。
     */
    fun safeCropRect(box: IntRect, all: List<IntRect>): IntRect {
        val base = maxOf(2, box.height / 12)
        var padL = base
        var padT = base
        var padR = base
        var padB = base

        for (o in all) {
            if (o === box) continue
            val vOverlap = box.top < o.bottom && box.bottom > o.top
            val hOverlap = box.left < o.right && box.right > o.left

            if (vOverlap) {
                if (o.left >= box.right) {
                    val gap = o.left - box.right
                    padR = minOf(padR, maxOf(1, gap / 2 - 1))
                } else if (o.right <= box.left) {
                    val gap = box.left - o.right
                    padL = minOf(padL, maxOf(1, gap / 2 - 1))
                }
            }
            if (hOverlap) {
                if (o.top >= box.bottom) {
                    val gap = o.top - box.bottom
                    padB = minOf(padB, maxOf(1, gap / 2 - 1))
                } else if (o.bottom <= box.top) {
                    val gap = box.top - o.bottom
                    padT = minOf(padT, maxOf(1, gap / 2 - 1))
                }
            }
        }

        return IntRect(box.left - padL, box.top - padT, box.right + padR, box.bottom + padB)
    }
}
