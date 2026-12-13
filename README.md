# 公招相机（ArkRecruit）

用安卓手机相机拍摄**另一台设备**上的明日方舟公开招募界面，识别 5 个标签并给出招募建议。
纯本地识别，**无 INTERNET 权限**，不读取游戏进程，不做自动点击。

> 当前进度：**M0 技术验证** —— CameraX 预览 + 快门拍照 + ML Kit 中文 OCR +
> 标签纠错 + 求解推荐 + 手动输入兜底，端到端链路已打通。
> 参考实现：[TttMc/arknights-recruit-helper](https://github.com/TttMc/arknights-recruit-helper)
> （截屏+悬浮窗方案；本项目求解规则、OCR 纠错规则、测试断言均移植自它）。

## 适用场景

| 游戏画面在哪 | 用法 |
|---|---|
| 另一台手机 / 平板 / PC 模拟器 | 本 App 相机对准拍摄（主路径） |
| 已有截图 | （M2 计划）相册导入 |
| 识别失败/不全 | 手动输入标签，求解器照常工作 |

## 构建

要求：JDK 17+（推荐 21）、Android SDK platform 37 + build-tools。

```bash
# local.properties 里配置 sdk.dir=<你的 sdk 路径>
./gradlew :app:assembleDebug      # 产出 app/build/outputs/apk/debug/app-debug.apk
./gradlew :core:test              # 求解器/纠错回归测试（纯 JVM，不需要 SDK）
```

首次构建会下载 Gradle 与依赖（约 1~2GB）。APK 预计 20~30MB（ML Kit 中文模型占大头）。

## 项目结构

```
app/        Android 应用（Compose UI + CameraX），M0 为快门拍照识别
vision/     视觉流水线：OcrEngine（ML Kit 封装）、RecruitImagePipeline（M0 整帧识别）、
            ChipLocator（M2/M3 几何检测占位）
core/       纯 JVM 模块，无 Android 依赖：
            RecruitSolver（组合枚举/必出/时长保底/排序）、TagCorrector（OCR 纠错）、
            TagAssigner（全局去重分配）、OperatorRepository（数据加载校验）
data/       operators.json / tags.json（由 tools/fetch_maa_data.py 生成）
tools/      fetch_maa_data.py（数据更新）、make_fixture.py（测试快照）、eval_dataset.py（离线评测）
_reference/ 参考项目关键源码快照（仅开发对照用，发布前移除）
```

## 求解口径（与参考项目一致）

- 一次最多选 3 个标签；「必出」= 同时命中全部标签的干员中最低星级，**按 9:00 的 3~5★ 池计算**；
- 时长才是真保底：1:00→1~4★、4:00→2~5★、7:40/9:00→3~5★，标签被划后按池子随机；
- 资深干员/高级资深干员 9:00 锁 5★/6★（唯一不会被划的情况）；
- 排序：6★ > 5★ > 4★ > 支援机械 > 3★；
- 展示措辞严格区分「稳出」（时长保底）与「标签未被划才有」（有风险）。

## 数据来源与更新

- 干员数据：[MAA](https://github.com/MaaAssistantArknights/MaaAssistantArknights) 的
  `resource/recruitment.json`（简中服公招池），由 `tools/fetch_maa_data.py` 转换并校验；
- 更新数据：`python3 tools/fetch_maa_data.py`（会同时写入 `data/` 和 `app/src/main/assets/`），
  校验失败（未知标签/星级不符/数量异常）会整体拒绝，不会生成半个数据集；
- 回归测试使用**固定快照**（`core/src/test/resources/operators_fixture.json`），
  公招池扩员不会导致测试误红。

## 路线图

- [x] **M0** 技术验证：CameraX + ML Kit 整帧识别 + 求解 + 手动输入
- [ ] **M1** 核心完善：ViewModel 化、结果面板交互、配置变化恢复
- [ ] **M2** 相册导入闭环：截图检测（findDarkBars 移植）+ 逐 chip 多尺度重试 OCR
- [ ] **M3** 相机 v0.1：取景框几何检测、chip 定位裁剪
- [ ] **M4** 相机 v0.2：实时抽帧、多帧投票、检测框 overlay
- [ ] **M5** 打磨发布：多设备测试、签名 APK、数据版本管理

## 隐私

- 无 INTERNET 权限：照片与识别结果不可能离开设备；
- 唯一的权限是相机；拍照数据仅在本机内存中处理，不落盘；
- 不读取游戏进程、不做自动点击、不注入任何东西 —— 与游戏零交互。

## 许可与致谢

- 求解逻辑/OCR 纠错规则移植自 [TttMc/arknights-recruit-helper](https://github.com/TttMc/arknights-recruit-helper)（MIT）；
- 干员数据来自 [MAA](https://github.com/MaaAssistantArknights/MaaAssistantArknights)（AGPL-3.0，仅取数据文件）；
- 本项目与鹰角网络/明日方舟官方无关，仅供学习交流。
