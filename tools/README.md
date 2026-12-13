# tools/ 工具链说明

| 工具 | 用途 | 何时运行 |
|---|---|---|
| `fetch_maa_data.py` | 从 MAA 拉取公招池 → 生成 `data/operators.json` + `tags.json`（含校验，异常整体拒绝） | 游戏版本更新公招池后 |
| `make_fixture.py` | 参考项目 operators.xml → 固定测试快照 `operators_fixture.json` | 一次性；快照需要更换基准时 |
| `eval_dataset.py` | 汇总 App 批量评测结果 → 准确率指标 | M2 起，配合数据集 |
| `difftest/run_difftest.sh` | 求解器差分测试：参考 Java 原版 vs Kotlin 移植版，4492 组输入逐字段比对 | **每次改 RecruitSolver 后必跑** |
| `difftest/run_corrector_difftest.sh` | 纠错器差分测试：348 条变异输入比对 | **每次改 TagCorrector 后必跑** |

## 差分测试的工作方式

```
_reference/ (参考项目 Java 源码，逐字不动)
      │                                    ┌─────────────────┐
      ▼                                    │ core/ Kotlin 移植 │
  javac 编译原版                     javac 编译调用器 + core.jar
      │                                    │
      ▼                                    ▼
  同一输入集 (stdin) ──────────► 输出逐行 diff ──► 零差异 = PASS
```

这是「移植保真」的最强证据形式：不依赖人读代码判断等价性，直接证明
**在所有测试输入上行为可观测地一致**。输入集可以无限扩大 ——
要更高置信度就在 gen_corrector_inputs.py / run_difftest.sh 里加用例。

注意：`ReferenceCorrector.java` 是从 `TagFinder.java` 机械抽取的纯文本部分
（不改任何逻辑，只改了两个方法的可访问性以便驱动调用）。
参考项目更新后需重新抽取。
