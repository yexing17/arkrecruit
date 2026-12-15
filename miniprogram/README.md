# 公招相机 · 微信小程序（手动标签版 MVP）

把 Android 版「拍照识别 5 个标签 → 招募推荐」的**文本层**搬进微信小程序。
这一版只做手动输入：从 29 个合法标签里点选屏幕上至多 5 个，本地枚举至多 3 标签
的组合，给出必出 / 风险组合。**没有相机、没有 OCR、没有任何业务网络请求。**

规划与取舍见仓库外部分析（只读规划页）：小程序版先以手动 MVP 上线，VisionKit
端侧 OCR 作为 P2 独立决策，不在本目录内实现。

## 版本

**v0.2.0**（2026-12-15）：与 Android 0.6.7 同构的视觉重构——速览分层卡
（角标 + 首选标签 + 时钟时长 + 标签保留/时长保底双指标 + 备选点名横滑）、
结果按「标签保留最低星级」分节、「需高资」组合独立、flex 布局底栏真实占位。
结构化字段（verdictView/pick/alternatives）与 Android `core.Verdict` 对齐；
求解器文本口径（line1/line2/line3）未变化。

## 目录

```
miniprogram/
  core/               TypeScript 源码（求解 / 纠错 / 分配 / 数据仓库）
  src/                微信小程序根目录（project.config.json 的 miniprogramRoot）
    app.js app.json app.wxss sitemap.json
    pages/index/      唯一的页面：标签选择 + 结果
    core/             ↑ core/ 的 tsc 输出（CommonJS，提交进仓库，开发者工具直接可用）
    data/             data/*.json 生成的数据模块（提交进仓库）
    ui/logic.js       纯函数视图模型（Node 可直接测试，不依赖 wx API）
  test/               node:test 测试（求解 / 纠错 / 分配 / 数据 / UI 逻辑 / 静态接线）
    golden/           Kotlin 侧生成的差分 golden（已提交，测试不需要 JDK）
  tools/              golden 生成器（需要 JDK / Gradle / Python）
  scripts/            build（tsc + 数据生成）
```

## 命令

```bash
cd miniprogram
npm install
npm run build      # core/*.ts → src/core/*.js + src/data/*.js（生成物提交）
npm run typecheck
npm test           # build + node --test test/*.test.cjs
npm run check      # typecheck + test
```

微信开发者工具：导入本目录（`miniprogram/`），`miniprogramRoot` 已指向 `src/`。
`project.config.json` 使用 `touristappid`，没有 AppID 也能以游客模式打开。

## 移植约束（改代码前必读）

- **逐行对齐 Kotlin**：`core/src/main/kotlin/com/arkrecruit/core/` 是唯一语义来源。
  求解器移植自参考实现并经过差分验证；不要在 TS 侧「顺手优化」排序、去重、
  时长或人数口径。
- **Kotlin 清洗字符类 = `\s` + 字面 NBSP**：JVM 的 `\s` 只匹配 ASCII 空白
  （`[ \t\n\u000B\f\r]`），而 `TagCorrector.kt` 的清洗正则在 `\s` 后还写了一个
  **字面 U+00A0**；JS 的 `\s` 反而会多匹配 U+3000 等。清洗统一用
  `core/kotlinText.ts` 的 `KOTLIN_CLEAN_WHITESPACE`，既不能用 `\s`，也不能漏 NBSP。
- **空白判定不能写 `trim()`/`isBlank()`**：Kotlin `Char.isWhitespace()` 含
  U+001C–U+001F、U+3000、U+00A0 等，且不含 U+FEFF。求解器/仓库/纠错器统一用
  `kotlinText.ts` 的 `isKotlinBlank()`；`normalize` 的「非空行」另按 Java
  `trim` 口径（存在 code > 0x20 的码元）。
- **数字格式契约**：`fmtMinutes` 在 TS 侧固定输出 ASCII 数字（`7:40`）。Kotlin
  `"%d:%02d".format()` 会随 JVM 默认 locale 本地化，因此 `tools/gen_golden.sh`
  用 `-Duser.language=en -Duser.country=US` 锁定生成环境；换机器重生成不会漂移。
- **错误文案顺序**：Kotlin 的未知标签列表来自 `HashMap` 键序（实现细节），
  TS 侧按字典序输出，保证同样数据得到同样消息。
- **排序稳定性**：`analyze()` 的最终排序在 `rank/ceiling/count/tags.size` 全相等时
  依赖稳定排序保持组合枚举顺序。JS 的 `Array.prototype.sort` 自 ES2019 起稳定，
  但比较器必须返回 0 而不是随意打破平局。
- **`byRarity` 的键序与成员序**：Kotlin 的 `Combo.byRarity` 是
  `HashMap<Int, List<String>>`，1..6 的整数键按哈希桶升序遍历；TS 的 `Map`
  保留插入序。`appendCombo` 显式按星级降序输出、`mechNames` 显式按星级升序
  对齐 Kotlin，其余消费方也不得依赖 `Map` 插入序。成员序仍来自 `match()` 的
  星级降序、同星级名字升序。
- **数据校验**：operators.json 的 `sha256` 只覆盖 `operators` 数组（Python
  `json.dumps(..., ensure_ascii=False, sort_keys=True)` 口径），由
  `scripts/gen-data.mjs` 在构建时复算；`tags.json` 没有内建哈希，manifest 里记录
  生成时的内容哈希。小程序运行时校验结构、版本、重名、星级、空标签，与
  `OperatorRepository.kt` 一致。
- **不做的事**：不显示官方素材；干员名默认不展示（`SHOW_OPERATOR_NAMES = false`），
  可在页面里显式打开用于本地核对。数据来自 MAA（AGPL-3.0），发布前需处理许可。

## 差分测试

`test/golden/` 里的 golden 由 Kotlin 代码在 **156 人上线数据**上生成：

- `solver.inputs.txt` + `solver.golden.txt`：4,492 组输入（全部 1/2/3 标签组合、
  随机 4/5 标签、边界），比对 `analyze()` 全部字段与 `match()` 成员。
- `solver.extra.inputs.txt` + `solver.extra.golden.txt`：代表性输入的
  `advice` / `summaryLine` / `countText` / `render`（base64 UTF-8）。
- `corrector.inputs.txt` + `corrector.golden.txt`：481 条 OCR 文本（含 tags.json
  全部 35 个别名形态、多行样本，以及 NBSP/U+3000 空白语义样例），比对
  `normalize` / `plausibleTags` / `isExactTag` / `hasExactLine` /
  `extractTagsFromWholeText`。

重新生成（需要 JDK + Gradle + Python）：

```bash
./tools/gen_golden.sh
```

生成器说明见 `tools/`。golden 提交进仓库，日常 `npm test` 不需要 Java。
