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

- 最近一次完整 CI 全绿的提交：`072f1190d11803900cf9f5c4ecef54fad19882e8`。
- Actions Run #53189757789 全部成功：unit tests、Android lint、签名 Release APK、APK artifact 上传均通过。
- 随后新增词频跨实例同步修复与回归测试，最新提交需重新查询分支 SHA 和 Actions，**这些新提交尚未经过 CI 验证**。
- 词频修复提交：
  - `9d428013c5ea83b902d2cc441401b90eed721704`: 使用进程级共享锁，并在写入前刷新 SharedPreferences 最新状态。
  - `8f10d8c7476c154daca85180acace460754078d4`: 补齐置顶和屏蔽操作的写前刷新。
  - `cd9ebce86cde96f45c659460137d44d5784ba915`: 增加两个独立 WordFrequencyStore 实例交错写入的 Robolectric 回归测试。
- 当前需重点检查上述同步逻辑及新测试在 CI 中是否通过。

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

## 最近一轮词频同步修复

文件：`app/src/main/java/com/example/data/WordFrequencyStore.kt`

- 发现 Main app 与系统 IME 可能各自持有独立的 WordFrequencyStore 实例。
- 原实现每个实例有自己的锁和内存快照。两个实例交错写入时，后写入的实例可能基于旧快照序列化整张表，覆盖另一个实例刚记录的学习数据。
- 已改为进程级共享锁，并在 recordSelection、pinWord、suppressWord、removeEntry 写入前读取最新 SharedPreferences 状态，再执行变更。
- 新增 Robolectric 测试：两个独立实例交错记录不同词条，并由第三个实例验证两边记录都保留，且同一词条累计次数正确。
- **注意：该修复刚提交，尚未通过 CI。** 先检查最新 workflow，再继续优化。不要宣称修复已验证。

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
