# 第三方致谢与许可

## TttMc/arknights-recruit-helper（MIT）

本项目核心求解逻辑（`core/RecruitSolver.kt`）、OCR 纠错规则（`core/TagCorrector.kt`、
`core/TagAssigner.kt`）、截图几何检测（`vision/ChipDetector.kt`）与算法回归测试
移植自 [TttMc/arknights-recruit-helper](https://github.com/TttMc/arknights-recruit-helper)，
原作者 TttMc，MIT License。`_reference/` 目录保留其源码快照供差分测试对照，
版权属于原作者。

## MaaAssistantArknights（AGPL-3.0）

干员数据（`data/operators.json`）转换自
[MAA](https://github.com/MaaAssistantArknights/MaaAssistantArknights) 的
`resource/recruitment.json`。本项目仅使用其**数据文件**，不链接、不包含其代码。
数据内容（干员名称/标签）的版权归鹰角网络所有。

## 其他依赖

- ML Kit Text Recognition（Google）—— 按 Google ML Kit 服务条款使用，模型离线打包
- CameraX / Jetpack Compose / kotlinx-serialization —— Apache-2.0

## 免责声明

本项目与鹰角网络/明日方舟官方无关，为玩家自制开源工具，仅供学习交流。
《明日方舟》及相关素材版权归上海鹰角网络科技有限公司所有。
