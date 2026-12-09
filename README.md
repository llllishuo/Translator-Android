# 同声译 · 一个按键的同声传译

安卓上的极简翻译器：**一个按键做同声传译**，自动识别你说的是哪种语言、翻成另一种、念出来；翻过的每一轮都以「原文 / 译文」对照气泡留在对话流里，随时可导出。

翻译由你自己的大模型 API 完成（DeepSeek / OpenAI / Kimi / 智谱 / 通义 / 硅基流动 / 本地 Ollama / 任意 OpenAI 兼容网关）。没有广告、没有账号、没有中间服务器——文字只发给你填的那家 API。

---

## 一、三步就能用

1. **装 APK**：下载 [dist/同声译-1.3.apk](dist/同声译-1.3.apk)，传到手机（微信/数据线/网盘都行），点开安装，允许"安装未知来源应用"。
2. **填 API**：打开 app → 右上角 ⚙️ → 「接口提供方」选 **DeepSeek**（地址和模型自动填好）→ 粘贴 API Key → 「测试连接」→ 保存。
3. **开始用**：
   - **翻译**页：直接打字，**停顿一下就自动翻译**（不用点按钮）；也可以点麦克风说话，或点「翻译」立即翻。
   - **同传**页：点一下中间那个大圆按钮，然后正常说话（中文或越南语都行），说完自动翻译 + 朗读，再点一下停止。

## 二、同声传译怎么用（参考 DeepL 对话翻译）

```
┌──────────────────────────────────────┐
│ 中文 ⇄ 英语                    正在听：中文 │
├──────────────────────────────────────┤
│ ● 英语 → 中文                     14:32 │
│   Let's meet at three tomorrow.      │
│   ────────────────────────────       │
│   我们明天三点见面吧。                 │
├──────────────────────────────────────┤
│ ● 中文 → 英语                     14:33 │
│   会议改到下午了                        │
│   ────────────────────────────       │
│   The meeting has been moved to the   │
│   afternoon.                          │
└──────────────────────────────────────┘
   [ 自动朗读 ]        [ 边说边译 ]
            正在聆听…
        ┌──────────────┐
        │      🎤       │   ← 唯一按键：点一下开始 / 再点停止
        └──────────────┘
```

- **只有一个按键**：点一下开始，之后一直循环「聆听 → 识别 → 判断语种 → 翻译 → 朗读」，再点一下停。
- **语言对两个页面共用**：顶部那两个下拉（源语言 / 目标语言 + 中间的 ⇄）在「翻译」和「同传」里是同一份设置，改哪边都一样，同传方向永远跟着它走。源语言可以选「自动检测」。
- **自动判断方向**：你说中文就翻成英文，说英文就翻成中文，**不需要选方向、不需要换按钮**。系统识别引擎一次只能听一种语言，所以做了三件事：
  1. **先听我的语言**（源语言），结果不可信才换对方语言重听一次；
  2. **结果必须过可信度校验**才拿去翻译——长度够、书写系统和引擎语言一致、置信度不太低；「对方语言」的要求更严（要更长、置信度更高）。
     这条就是修 v1.1 那个 bug 的地方：用错语言的引擎**不会报错**，而是吐一串另一种语言的乱码（越南语引擎听中文 → 一串拉丁字母），以前会被当成"识别成功"直接翻；
  3. **语言惯性**：对方语言连续两句识别成功，才把"优先听哪种语言"切过去；听到我的语言立刻切回。这样误判一次不会把后面全带偏。
- **边说边译**（默认开）：识别到半句就先预译一次，屏幕上更早出现译文；最终结果会再覆盖一次。关掉可以省一半 API 调用。
- **自动朗读**（默认开）：译文用系统 TTS 念出来，语速在设置里调。
- **防回声**：朗读期间一定停止聆听，否则麦克风会听到扬声器，形成"自己翻译自己"的死循环。
- 失败兜底：一句话两种语言都听不出可信结果就重来；连续 3 次没听清会自动停下并提示，不会无限空转。

## 三、原文与译文放在同一个气泡里

每一轮对话就是一个卡片，上面原文（灰色小字）、下面译文（大字），中间一条分隔线——**对照着看，不是两个分开的栏**。

这个列表同时就是历史记录：

- 边同传边往里追加，自动滚到最新一条；
- 「历史」页用同一个列表展示全部记录，点一条复制译文，长按删除；
- 顶部菜单 **导出**（存成 txt，用系统文件选择器选位置）/ **分享**（发到微信、邮件、记事本等）/ **清空**。

导出的文本长这样，可直接再处理：

```
同声译 · 对话记录
导出时间：2026-12-09 15:40
共 12 轮
────────────────────────

[1] 2026-12-09 15:32  中文 → 英语
原文：会议改到下午了
译文：The meeting has been moved to the afternoon.
```

## 四、内置的接口预设

| 提供方 | 自动填入的 Base URL | 默认模型 |
|---|---|---|
| DeepSeek | `https://api.deepseek.com/v1` | `deepseek-chat` |
| OpenAI | `https://api.openai.com/v1` | `gpt-4o-mini` |
| Kimi 月之暗面 | `https://api.moonshot.cn/v1` | `moonshot-v1-8k` |
| 智谱 GLM | `https://open.bigmodel.cn/api/paas/v4` | `glm-4-flash` |
| 硅基流动 | `https://api.siliconflow.cn/v1` | `Qwen/Qwen2.5-7B-Instruct` |
| 通义千问 | `https://dashscope.aliyuncs.com/compatible-mode/v1` | `qwen-plus` |
| 本地 Ollama | `http://127.0.0.1:11434/v1` | `qwen2.5:7b` |
| 自定义 | 手填 | 手填 |

地址栏很宽容：只写域名会自动补 `/v1/chat/completions`；已经带了 `/v1` 或 `/api/paas/v4` 就只补 `/chat/completions`；写完整端点则原样使用。

## 五、功能清单

**翻译页**
- **输入即翻译**：打字停顿约 0.7 秒自动翻译（「边打边译」开关，默认开），不用点按钮；点「翻译」可立即触发
- 源语言默认 **自动检测**（成段文字交给模型判断语种），也可指定具体语言；一键 ⇄ 互换
- 译文卡片标题会显示实际方向：`自动 → 越南语` → 翻完变成 `中文 → 越南语`
- 语音输入：点麦克风说话，识别完自动翻译（识别语言自动切换重试）
- 流式输出，边生成边显示；译文可复制、朗读
- 自定义提示词（支持 `{from}` / `{to}` 占位符）

**同传页**
- 单按键启停、自动语种、自动方向、自动朗读
- 原文 / 译文同气泡对照，边听边追加
- 边说边译、自动朗读两个开关
- 实时状态：正在聆听 → 翻译中 → 朗读中

**历史**
- 对话流展示，点复制、长按删除、一键清空
- 导出为 txt / 分享出去
- 本地保存最近 300 轮

**其他**
- 深色模式跟随系统
- API Key 只存本机应用私有目录，`allowBackup=false`，不进云备份

## 六、已知限制（都是系统层面的，不是 bug）

1. **语音识别依赖系统引擎**：用的是 Android `SpeechRecognizer`，需要手机有识别服务（Google 语音服务或厂商自带），多数引擎需要联网。
2. **"自动识别语种"是凑出来的，不可能 100% 准**：引擎一次只听一种语言，靠「先听我的语言 → 不可信再换对方语言 → 结果过可信度校验 + 语言惯性」实现。中文、日文、韩文、俄文、阿拉伯文这类非拉丁文字判断可靠；**两个拉丁字母语言之间（英语/越南语/法语…）字形无法区分**，判断只能靠长度和置信度这些间接信号。真到"越南语引擎听中文吐拉丁垃圾"这种情况，会按不可信丢弃并重听，代价是那一句可能要多等一次。
3. 想更稳的话：把顶部源语言从「自动检测」改成**明确的中文**，就只会用中文引擎听，绝不会把你的中文往越南语上认。
3. **不能录手机内部声音**：会议对方若从扬声器出声，只能靠麦克风拾音；系统不允许普通 app 抓内录。
4. **必须联网**：大模型 API 本身要联网。想离线可填本地 Ollama（手机跑得动的小模型），注意手机与电脑在同一局域网且地址可达。
5. **API Key 未加密存储**：放在应用私有 SharedPreferences（其他 app 读不到），但没有额外加密。

## 七、技术说明

- **栈**：Kotlin 2.0.21 / AGP 8.11 / Gradle 8.14.3 / compileSdk 36 / minSdk 26（Android 8.0+）
- **零第三方网络库**：`HttpURLConnection` + `org.json`，SSE 流式自己解析，APK 只有 4.7 MB
- **UI**：Material 3（经典 View + ViewBinding + RecyclerView，不用 Compose，保证小体积和低内存）

```
app/src/main/java/com/dsh/simultrans/
├── data/      Lang / Provider / AppPrefs / HistoryStore（含导出）
├── net/       Endpoint（地址归一化）· SseParser（SSE 解析）· LlmClient（HTTP 客户端）
├── translate/ Translator（提示词、结果清洗）· ScriptDetect（书写系统判断）· DirectionPlanner（自动方向）· AutoTranslateGate（边打边译触发条件）
├── speech/    RecognizerController（识别封装）· RecognitionPolicy（语种可信度/语言惯性）· TtsSpeaker · RecognitionErrors
├── interp/    Interpreter（单键同传状态机）
└── ui/        MainActivity · SettingsActivity · HistoryActivity · TurnAdapter
```

同传状态机（`interp/Interpreter.kt`）：

```
点一下 ──► LISTENING ──听到内容──► TRANSLATING ──译文──► SPEAKING ──┐
             │  ↑                  │                     │         │
             │  └─ 没听清 → 换语言重听一次（只一次）      │         │
             │                     └─ 接口失败 → IDLE     └─ 读完 ──┘
             └──────────────── 循环直到再点一下 ──────────────────┘
```

三条硬约束：

1. 朗读时绝不聆听（防自激）。
2. 每轮递增 `session` 令牌，迟到的回调据此作废，不会串到下一句。
3. 朗读有 30 秒看门狗兜底：TTS 引擎不回调 `onDone` 也不会卡死在"朗读中"。

## 八、自己编译 / 改

```powershell
# 需要 JDK 17 + Android SDK（platform 36 + build-tools 35/36），Gradle 用自带 wrapper
./gradlew assembleDebug          # 调试包
./gradlew testDebugUnitTest      # 57 个单元测试
./gradlew assembleRelease        # 正式包（用 keystore.properties 里的密钥签名）
```

- `local.properties` 写 `sdk.dir=`（或让 Gradle 读 `ANDROID_HOME`）；这个文件不入库，需要自己建。
- 签名：项目根目录的 `release.keystore` + `keystore.properties`（口令 `tongshengyi2026`，别名 `tongshengyi`）。换自己的密钥就替换这两个文件；删掉 `keystore.properties` 会退回 debug 签名。
- 改默认提示词：`translate/Translator.kt` 的 `systemPrompt()` / `systemPromptAuto()`。
- 加新语言：`data/Lang.kt` 加一枚枚举（要带 BCP-47 标签）。
- 加新服务商：`data/Provider.kt` 加一枚枚举。

## 九、自测记录

| 项目 | 方式 | 结果 |
|---|---|---|
| 编译（debug + release） | Gradle / AGP 8.11 | 通过 |
| 单元测试 57 个 | JUnit4 + coroutines-test | 全通过 |
| 语言/方向判断 | DirectionPlannerTest（中↔英、假名、空文本、纯数字、重试） | 通过 |
| 识别可信度/语言惯性 | RecognitionPolicyTest（12 例：拉丁碎片拒收、置信度、长度门槛、连击切换） | 通过 |
| 边打边译触发条件 | AutoTranslateGateTest（6 例：开关、最短长度、去重、在途不叠加） | 通过 |
| 网络层端到端 | 本地假 OpenAI 服务 + 真实 HttpURLConnection | 流式拼接、非流式、401 文案、空响应、Bearer 头 全通过 |
| 资源与布局 | AAPT2 链接 + ViewBinding 编译期校验（每个 id 必须存在） | 通过 |
| Lint | `gradle lintDebug` | 0 error，仅 1 条无害提示（`allowBackup` 已弃用属性） |
| 签名 | apksigner verify | 通过，单签名，CN=SimulTranslate |
| Manifest | aapt2 dump badging | `com.dsh.simultrans` v1.2(3)，minSdk 26 / targetSdk 36 |

**没做**：真机/模拟器运行验证（本机既没连手机也没有模拟器镜像）。麦克风、TTS、连续聆听的实际听感需要装到手机上试，有问题告诉我具体现象。

## 十、交付物

| 文件 | 大小 | 说明 |
|---|---|---|
| `dist/同声译-1.3.apk` | 4.75 MB | **正式包**，v2 签名，装这个 |
| `dist/同声译-1.3-debug.apk` | 5.85 MB | 调试包（包名带 `.debug`，可与正式包共存） |
| `app/src/` | — | 全部源码 |
| `app/src/test/` | — | 57 个单元测试 |

```
同声译-1.3.apk  SHA-256
2444BE3CF7F41127F5572E91FAA161CC3A0106AC728A679B07BCBE22BF10E88E
```

安装（手机开 USB 调试后）：

```powershell
adb install -r dist\同声译-1.3.apk
```
