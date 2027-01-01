# 下一窗口交接说明：系统输入法与自研中文词库

> 接手时必须重新检查 GitHub 分支和 Actions。本文只记录当前工作方向和已提交内容，不代表最新 CI 已通过。

## 用户明确要求

- 仓库：`1352068103/hdbsns11111`
- 分支：`keyboard-rebuild`
- PR：[#1 重建系统输入法并升级中文词库引擎](https://github.com/1352068103/hdbsns11111/pull/1)
- **系统输入法是唯一正式键盘产品。**
- 应用内键盘只是临时测试界面，方便测试，不是第二套正式键盘，不应为了它做双份维护或让它约束正式架构。
- 用户希望直接连续动手，少问问题。先实现，再根据真实 CI/测试结果修复。
- 不要未经明确要求合并 PR 或修改 main。

## 最新代码状态

- 分支最新 SHA：`9ad46526779e7b64ef0d4219e1f9bd71b26aa062`
- 最近一次可见 Actions run：#53188184719，对应 SHA `9ad46526779e7b64ef0d4219e1f9bd71b26aa062`，当时 pending/queued。接手时重新查询状态。
- 较早的 run #53188146767 对应 SHA `44d4ee2e215eb3060dfef3ea6590fd4a03d8e56d`，在新提交到达后被取消，不代表最新代码通过。
- 早期提交 `196f26a2c3f22c31abb9228d8abb01d2c6066bad` 的 CI 失败原因已查明：`RimeDictParser.kt` 仍引用被删除的 `charToPrimaryPinyin`。已修复并在后续提交中替换成安全的词级拼音逻辑。不要把早期失败误报为最新代码状态。
- 之前按键改造 SHA `0a0e0917414f100c04e4fdb41794d869a95fa162` 的 Run #107（`53187078680`）成功，包含测试、lint、Release APK 和 artifact 上传。它早于词库新改动，不能作为当前词库代码的验证。

## 系统输入法方向

- `ZhiJianInputMethodService.kt` 的系统 IME 通过 ComposeView 承载键盘 UI，输入连接、候选计算、词频、词库、剪贴板、光标、Emoji 等业务逻辑仍由系统服务处理。
- 旧原生 View 键盘 renderer 已清理，Compose keyboard 是当前正式系统输入法界面。
- 应用内 Compose 键盘仅作临时 Typing Lab 测试表面。
- `SmartTypingEngine.kt` 的文档注释已更新为系统 InputMethodService 是正式使用入口。

## 已完成的按键体验

- 按键宽度独立调节，范围 0.90f..1.30f，默认 1.12f。
- 按键间距独立调节，范围 0.60f..1.60f，默认 1.0f。
- 设置页有标准/加宽/超宽预设；设置持久化。
- 字母键/数字键/空格键获得更多横向权重，功能键相应收窄，不只是增加高度。
- QWERTY、T9、Numpad、Symbols 和底部功能行均已接入宽度/间距控制。

## 中文词库第一阶段已提交

主要文件：`app/src/main/java/com/example/engine/RimeDictParser.kt`

- 原逻辑按每个汉字在拼音表中首次出现的读音推断拼音，容易把多音字导错。
- 已改为保留每个汉字所有已知读音；纯中文词表导入时，只有唯一读音才自动推断。
- 增加词级读音覆盖，包含重庆、银行、行业、旅行、成长、校长、乐器、薄荷、处理、给予、参差、便宜、数字、着急、朝阳、厦门、强迫、出差、落枕、藏起来等常见词。
- 未知多音字不再猜测，避免把错误拼音写入词库。
- 纯中文词表现在支持可靠的单字和多字词。
- 简拼从已确认的完整拼音生成，避免继续使用不安全的字符首读音映射。
- 导入词库支持完整拼音前缀候选。初版为每个词条重复建立多个前缀桶，CI 暴露大词库场景内存溢出风险；已改为复用 `byPinyin` 精确索引，只扫描不同拼音键并取有限候选，避免重复保存大量词条引用。
- 前缀候选现在按词库权重排序，避免低权重词因遍历顺序反而排在前面；已增加权重排序回归测试。
- `SmartTypingEngine.getChineseCandidates()` 已接入内存安全的导入词库前缀查询，并新增索引及 `nihao` / `nihaos` 对 `你好世界` 的回归测试。
- 已修正厦门为 `xiamen`、差使为 `chaishi`。
- 已增加测试：常见多音词读音、单字安全导入、未知歧义拒绝、重庆/银行/旅行/厦门的简拼生成。
- 早期误引用 `charToPrimaryPinyin` 的编译问题已修复，后续必须以最新 CI 确认。
- 当前词级映射是第一批规则，不是完整汉语词库。下一阶段要继续做更系统的词库数据、词频、分词和候选排序，不能把这批手写规则说成完整词库。

## 下一步

1. 先查询分支最新 SHA、PR #1 和最新 Actions run。
2. 检查最新 CI 是否通过 unit tests、Android lint、Release APK 构建和 artifact 上传。失败就取日志按真实报错修复。
3. 继续扩充词库基础：核对并优化导入词库的完整拼音前缀、简拼/T9 索引、词级多音字、词频排序、分词候选和用户学习词。优先服务系统输入法。
4. 研究并核对现有 `bundled_lexicon.tsv.gz`、Rime 导入和 `ImportedLexiconIndex` 的数据质量、许可/来源、索引与更新流程，避免重复造已有数据或盲目塞入来源不明语料。
5. 检查 `SmartTypingEngine.getChineseCandidates()` 对导入词库的精确匹配、简拼、T9、前缀、DP 分词和词频排序是否一致；补测试覆盖真实用户输入路径。
6. 不要只加手写短语。建立可持续扩充的数据结构和导入校验工具。
7. CI 通过后仍需真机验证系统输入法：候选显示/选择、退格、符号、剪贴板、光标、Emoji、按键大小和底部 Insets。

## 相关源码

- `app/src/main/java/com/example/engine/RimeDictParser.kt`
- `app/src/main/java/com/example/engine/FullPinyinSyllables.kt`
- `app/src/main/java/com/example/engine/PinyinLexicon.kt`
- `app/src/main/java/com/example/engine/SmartTypingEngine.kt`
- `app/src/main/java/com/example/data/ImportedLexiconStore.kt`
- `app/src/main/java/com/example/data/WordFrequencyStore.kt`
- `app/src/main/java/com/example/ime/ZhiJianInputMethodService.kt`
- `app/src/test/java/com/example/SmartTypingEngineTest.kt`
- 内置词库资源：`app/src/main/assets/bundled_lexicon.tsv.gz`

## 签名安全

历史对话曾暴露签名材料。不要在代码、日志、Markdown、PR 评论或回复中复述任何 keystore 密码、alias 密码或 Base64 内容。Secrets 名称：
- `SIGNING_KEY_BASE64`
- `SIGNING_KEY_ALIAS`
- `SIGNING_KEY_PASSWORD`
- `SIGNING_STORE_PASSWORD`

长期发布应考虑新建未曝光 release key 并轮换 Secrets。不要把公开仓库 Git 历史中曾出现过的 debug key 当生产签名。

## 交接原则

- 先查最新状态再行动。
- 以真实源码、测试和 CI 日志为准。
- 只在 `keyboard-rebuild` 分支提交，保留 PR 审查路径。
- 不宣称 APK ready，除非最新代码对应的 Release APK artifact 已成功上传并确认。
- 不要将应用内测试键盘描述成第二个正式键盘。
