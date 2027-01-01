# 下一窗口交接说明：键盘重构

> 这份文档用于让后续会话接手时不必重新猜测背景。请先读完，再检查 GitHub 上的最新实际状态。本文记录的是写入时已知状态，不代表后续 CI 或代码一定仍相同。

## 用户的核心要求

- 当前仓库：[`1352068103/hdbsns11111`](https://github.com/1352068103/hdbsns11111)
- 用户要求把键盘相关实现删掉重做，认为旧实现已经难以维护。
- 最重要的方向：**系统输入法直接复用应用内的 Compose 键盘 UI**，不要再维护两套外观和交互不一致的键盘。
- 只优先照顾最新版，不需要为了旧版兼容而牺牲重构。
- 用户希望助手直接动手，少问重复问题；不要只给建议，要实际检查、修复、构建和验证。
- 不要宣称“修好了”或“APK 已可安装”，除非最新提交确实通过构建并确认产物。

## Git 分支与 PR

- 工作分支：`keyboard-rebuild`
- 草稿 PR：[#1 重建系统输入法键盘：复用应用内 Compose 键盘](https://github.com/1352068103/hdbsns11111/pull/1)
- 本文写入时已知最新提交：`a9002a6c6a6f5981f48785cd7104eb204c2b0675`
- 不要未经验证直接合并到 `main`。

## 已完成的第一阶段改造（尚待验证）

最近修改文件：
`app/src/main/java/com/example/ime/ZhiJianInputMethodService.kt`

已将 `onCreateInputView()` 改为创建 `ComposeView`，并装载应用内的 `TactileComposeKeyboard`，通过回调接回系统输入服务的输入逻辑。已接入的状态/能力包括：

- 拼音组合串和候选词状态
- 中英文、键盘布局、Shift 状态
- 按键、退格、空格、回车、候选点击
- 数字/T9、符号面板切换
- 剪贴板、编辑光标、选择/全选/复制/剪切/粘贴
- Emoji 和颜文字面板及更新状态
- 候选长按调频/屏蔽入口

另增加了 `publishComposeKeyboardState()`，并调整 `updateCandidates()`：Compose 模式下旧的 `candidatesRow` 可能为空，因此需要在旧 View 早退之前先发布 Compose 状态，否则候选栏不会刷新。

**注意：第一阶段改造当时尚未确认编译通过，也没有确认真机行为。不能把“已接入”误写成“已完成”。**

## CI 状态（需要重新检查）

写入本文时，第一阶段提交对应 GitHub Actions：

- Run ID：`53170662792`
- Run 页面：https://github.com/1352068103/hdbsns11111/actions/runs/53170662792
- 对应 SHA：`a9002a6c6a6f5981f48785cd7104eb204c2b0675`
- 上次观察时状态：`in_progress`，正在 Android SDK setup 阶段。

该 run 后来完成但失败：`Run unit tests` 中的 `:app:compileDebugKotlin` 因 `androidx.compose.ui.platform.setContent` 导入解析到不可访问的内部 API 而失败。已删除 `ZhiJianInputMethodService.kt` 中的 `import androidx.compose.ui.platform.setContent`，因为 `ComposeView` 本身提供 `setContent {}` 成员调用。修复提交：`03a0d3826517c93fc8eebe11b6d9c5aacd342086`。截至本次记录，尚未查到该修复提交对应的 Actions run，必须继续检查分支/PR 的最新 Actions 状态。不能引用旧 run #57（旧 main 版本成功）来证明重构成功。旧 run #58/#59 已被更新提交取消，也不能当作最终结果。

## 下一步执行顺序

1. 检查分支最新 SHA、PR #1 状态和最新 Actions run。
2. 若 CI 失败，打开失败 job 的日志，按实际编译错误修复，不要猜 API。
3. 若 CI 通过，确认 unit tests、lint、Release APK 构建和 artifact 上传均成功。
4. 构建通过后，检查 Compose 键盘回调是否真的工作，尤其是候选更新、候选点击/长按、退格、符号、剪贴板、光标和 Emoji。
5. 再逐步清理旧原生键盘 UI 构建代码和字段，避免误删仍承担输入逻辑的底层服务代码。
6. 检查 IME window 的底部 inset，解决多余横杠/空白；不要粗暴隐藏 Android 系统手势导航区域。
7. 最后再做真机安装验证，确认系统输入法启用后能正常输入、候选显示、切换布局和删除。

## 重点待检查的旧代码

旧原生 UI 构建函数当时仍留在 `ZhiJianInputMethodService.kt`，属于过渡遗留：

- `refreshKeyboardColorsAndKeys()`
- `buildNumpadGrid()`
- `buildSymbolGrid()`
- `buildQwertyGrid()`
- `buildEmojiKaomojiPanel()`
- `buildClipboardPanel()`
- `buildEditCursorPanel()`
- 以及相关旧 View 字段，例如 `rootLayout`、`candidatesRow`、`keyboardBody`、`quickToolRow`

检查 `onStartInputView()` 是否仍调用旧 UI 刷新/构建函数；若会创建无用 View 或造成异常，应拆分纯状态刷新与旧 View 刷新。不要在没有确认底层逻辑已迁移前一刀切删除所有相关方法。

## 编译/API 风险检查清单

如果 CI 报错，按源码真实签名核对：

- `prefsManager.readThemeMode()`
- `ZhiJianTheme(themeMode = ...)`
- `TypingPreferences()`
- `ClipboardHistoryStore` 的 snapshot、pin、delete、clear、system clipboard 同步 API
- `EmojiKaomojiStore` 的 snapshot、revision reload、usage record API
- `CursorDirection` 与 `KeyboardLayoutMode` 的枚举成员
- `sendCursorKeyEvent()` 参数类型
- copy/cut/paste action 方法引用类型
- `syncEmojiKaomojiInIme()`、`clearComposingBuffer()` 等回调签名
- `SmartTypingEngine.resolveFrequencyKeys()`、词频 store 的 pin/suppress 方法签名
- Compose `ViewCompositionStrategy` 与项目依赖版本

以仓库源码和编译器报错为准，不要仅凭这份清单推断方法一定存在。

## 用户此前提出、重构后仍需回归的功能

- 拼音分词必须产出汉字候选，不能只显示拼音（用户举例：`x'c'mmm`）。
- 单打首字母时，应能出现该首字母开头的字/候选。
- 符号面板应包含完整、可用的符号集合。
- 手势删除应能连续删除已经输入的文字。
- 候选栏应能展开更多自选字/候选。
- 分词体验要有效、好点选，不能只把大写字母机械替换成分词。
- 系统键盘与应用内键盘必须保持同一套布局和交互。
- 底部不能出现多余横杠或异常留白。

## 签名安全提醒

历史对话曾暴露过签名材料。不要在代码、日志、Markdown、PR 评论或回复中复述任何 keystore 密码、alias 密码或 Base64 内容。仓库 Secrets 的名称曾包括：

- `SIGNING_KEY_BASE64`
- `SIGNING_KEY_ALIAS`
- `SIGNING_KEY_PASSWORD`
- `SIGNING_STORE_PASSWORD`

因历史曝光，长期发布应考虑生成新的未曝光 release key 并轮换 Secrets。不要把公开仓库 Git 历史中曾出现过的 debug key 当作生产签名。

## 交接原则

- 每次继续工作先读最新分支和 CI，不要假定本文状态仍是最新。
- 只在独立分支提交，保留 PR 审查路径。
- 每次修复后检查构建结果；如果有失败，继续修，不要把失败包装成成功。
- 用户使用手机操作，解释步骤要短、明确；能直接通过 GitHub 工具完成的操作就直接完成。
