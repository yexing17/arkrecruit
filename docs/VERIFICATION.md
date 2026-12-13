# 验证记录（M0 + M2）

## 已完成的自动化验证

| 验证 | 方法 | 结果 |
|---|---|---|
| 求解器移植保真 | 差分测试：4492 组输入（全部 1~3 标签组合 + 随机 4/5 标签 + 边界），逐字段比对参考 Java 原版 vs Kotlin 移植版 | **零差异** `tools/difftest/run_difftest.sh` |
| OCR 纠错移植保真 | 差分测试：348 条输入（抽字/易混字/截断/粘连/跨行/噪声变异），比对参考 oracle vs Kotlin 移植版 | **零差异** `tools/difftest/run_corrector_difftest.sh` |
| 几何检测移植保真 | 差分测试：306 组输入（真实设备布局复刻 + 300 组随机扰动网格 + 干扰元素 + 空/单元素/大集合边界），比对参考 oracle pickTagGroup/safeCropRect vs Kotlin ChipDetector | **零差异** `tools/difftest/run_geometry_difftest.sh` |
| 几何检测逻辑 | 14 条 JVM 单元测试（合成图像，真实设备几何参数） | 全绿 |
| 求解器回归 | 34 条 JUnit（AlgoTest 21 条移植 + 13 条边界补充） | 全绿 |
| 纠错器规则 | 23 条 JUnit（每条对应参考实现修过的真实坑） | 全绿 |
| 数据管道 | MAA 最新数据加载 + 结构不变量（资深系标签一致性等） | 通过，156 干员 29 标签 |
| 隐私红线 | `aapt dump permissions` 检查最终 APK | 仅 CAMERA，无 INTERNET |
| ML Kit 离线 | bundled 模型在 APK 内（assets/mlkit-google-ocr-models/） | 确认 |
| APK 体积 | arm64-only | 30.4 MB（预估区间内） |
| APK 编译 | AGP 9.5.3 + Gradle 9.9.4 + compileSdk 37.2 | 成功 |

## 无法在服务器环境验证（需真机）

- 实际 OCR 准确率（ML Kit 是 Android native 库，JVM 跑不了；无 KVM 无法模拟器）
- 相机预览/对焦/快门链路
- 端到端耗时

## 复现

```bash
./gradlew :core:test                          # 60 条单元测试
bash tools/difftest/run_difftest.sh           # 求解器差分
bash tools/difftest/run_corrector_difftest.sh # 纠错器差分
bash tools/difftest/run_geometry_difftest.sh   # 几何检测差分
./gradlew :vision:testDebugUnitTest            # 14 条几何 JVM 测试
```
