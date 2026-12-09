# 同声译 · 简洁安卓翻译器

一个 4.7 MB 的安卓 app：**文本翻译 + 语音同声传译（中↔外双向）**，翻译由你自己的大模型 API 完成（DeepSeek / OpenAI / Kimi / 智谱 / 通义 / 硅基流动 / 本地 Ollama / 任意 OpenAI 兼容网关）。

没有广告、没有账号、没有中间服务器——你的文字只发给你填的那家 API。

---

## 一、三步就能用

1. **装 APK**：直接下载 [dist/同声译-1.0.apk](dist/同声译-1.0.apk)，传到手机（微信/数据线/网盘都行），点开安装，允许"安装未知来源应用"。
2. **填 API**：打开 app → 右上角 ⚙️ 设置 → 「接口提供方」选 **DeepSeek**（地址和模型会自动填好）→ 粘贴你的 API Key → 点「测试连接」确认通了 → 「保存」。
3. **开始用**：
   - **文本**页：打字 → 点「翻译」。
   - **同传**页：点某一侧的「说话」，说完自动翻译并朗读。

> 没有 API Key？DeepSeek 开放平台注册后即可申请，按量计费，日常翻译一整天通常几分钱。

## 二、内置的接口预设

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

## 三、同声传译怎么用

**两张卡片 = 两个方向**，因为系统语音识别一次只能听一种语言：

```
┌─────────────────────────────┐
│ 中文 → 英语       正在聆听…  │
│ 原文：今天下午三点开会       │
│ 译文：Meeting at 3 pm today │
│ [       🎤 说话       ]     │
└─────────────────────────────┘
┌─────────────────────────────┐
│ 英语 → 中文                  │
│ ...                         │
└─────────────────────────────┘
```

- **连续聆听**（默认开）：点一次开始循环——聆听 → 翻译 → 朗读 → 再聆听，适合会议/演讲单向同传。再点一次「停止」结束。
- **边说边译**（默认开）：识别引擎吐出的半句话（停顿 0.9 秒以上）先预翻一次，屏幕上更早出现译文；最终结果会再覆盖一次。关掉可以省一半 API 调用。
- **自动朗读**（默认开）：译文用系统 TTS 念出来，语速在设置里调。
- **按住说话**（默认关）：变成"按住说、松手译"，适合嘈杂环境或只说短句。
- **防回声**：朗读期间一定停止聆听，否则麦克风会听到手机扬声器，形成"自己翻译自己"的死循环。
- **方向自纠**：如果你在「中文→英语」卡片里说了英文，app 会按书写系统判断，自动按「英语→中文」处理并朗读中文，卡片上的方向标签会显示真实方向。

## 四、功能清单

**文本翻译**
- 14 种语言（中/英/日/韩/法/德/西/葡/意/俄/阿/泰/越/印地），一键互换
- 流式输出：边生成边显示，不用等整段
- 译文卡片：复制、朗读
- 自定义提示词（支持 `{from}` / `{to}` 占位符）

**语音同传**
- 双向卡片，各用一种识别语言
- 连续聆听 / 边说边译 / 自动朗读 / 按住说话
- 实时显示：聆听中 → 翻译中 → 朗读中

**其他**
- 翻译历史（本地保存最近 200 条，点击回填，长按删除）
- 深色模式跟随系统
- API Key 只存本机应用私有目录，且 `allowBackup=false`，不进云备份

## 五、已知限制（都是系统层面的，不是 bug）

1. **语音识别依赖系统引擎**：用的是 Android `SpeechRecognizer`，需要手机有识别服务（Google 语音服务或厂商自带）。很多引擎需要联网。
2. **不能自动判断语种**：系统识别接口一次只能指定一种语言，所以做成"两个按钮各管一个方向"，而不是单麦全自动。app 会在识别结果明显属于另一种语言时自动纠正方向。
3. **不能录手机内部声音**：会议的对方如果是从扬声器/耳机里出来的声音，只能靠麦克风拾音；系统层面不允许普通 app 抓取内录（需要 AudioPlaybackCapture + 对方 app 配合）。
4. **必须联网**：大模型 API 本身就要联网。想离线可以填本地 Ollama（手机跑得动的小模型，如 `qwen2.5:1.5b`），但要注意手机 IP 和局域网可达性。
5. **API Key 未加密存储**：放在应用私有 SharedPreferences（其他 app 读不到），但没有额外加壳加密。

## 六、技术说明

- **栈**：Kotlin 2.0.21 / AGP 8.11 / Gradle 8.14.3 / compileSdk 36 / minSdk 26（Android 8.0+）
- **零第三方网络库**：`HttpURLConnection` + `org.json`，SSE 流式自己解析，APK 只有 4.7 MB
- **UI**：Material 3（经典 View + ViewBinding，不用 Compose，保证小体积和低内存）

```
app/src/main/java/com/dsh/simultrans/
├── data/      Lang / Provider / AppPrefs / HistoryStore
├── net/       Endpoint（地址归一化）· SseParser（SSE 解析）· LlmClient（HTTP 客户端）
├── translate/ Translator（提示词、结果清洗）· ScriptDetect（双向方向判断）
├── speech/    RecognizerController（识别封装）· TtsSpeaker（朗读）· RecognitionErrors
├── interp/    Interpreter（同传状态机）
└── ui/        MainActivity · SettingsActivity · HistoryActivity · HistoryAdapter
```

同传状态机（`interp/Interpreter.kt`）三条硬约束：

```
IDLE ──start──► LISTENING ──最终识别──► TRANSLATING ──译文──► SPEAKING
  ▲                 │                      │                    │
  │  不可恢复错误    │                      │  接口失败            │ 朗读完成 / 30s 看门狗
  └─────────────────┴──────────────────────┴────────────────────┘
        （连续聆听开启时：回到 LISTENING，而不是停）
```

1. 朗读时绝不聆听（防自激）。
2. 每进入新状态递增 `session` 令牌，迟到的回调据此作废，不会串到下一轮。
3. 朗读有 30 秒看门狗兜底：TTS 引擎不回调 `onDone` 也不会卡死在"朗读中"。

## 七、自己编译 / 改

```powershell
# 需要 JDK 17 + Android SDK（platform 36 + build-tools 35/36），Gradle 用自带 wrapper
./gradlew assembleDebug          # 调试包
./gradlew testDebugUnitTest      # 28 个单元测试
./gradlew assembleRelease        # 正式包（用 keystore.properties 里的密钥签名）
```

- `local.properties` 写 `sdk.dir=`（或让 Gradle 读 `ANDROID_HOME`）；这个文件不入库，需要自己建。
- 签名：项目根目录的 `release.keystore` + `keystore.properties`（口令 `tongshengyi2026`，别名 `tongshengyi`）。换自己的密钥就替换这两个文件；删掉 `keystore.properties` 会退回 debug 签名。
- 改默认提示词：`translate/Translator.kt` 的 `systemPrompt()`。
- 加新语言：`data/Lang.kt` 加一枚枚举（要带 BCP-47 标签）。
- 加新服务商：`data/Provider.kt` 加一枚枚举。

## 八、自测记录

| 项目 | 方式 | 结果 |
|---|---|---|
| 编译（debug + release） | Gradle / AGP 8.11 | 通过 |
| 单元测试 28 个 | JUnit4 + coroutines-test | 全通过 |
| 网络层端到端 | 本地起假 OpenAI 服务，走真实 HttpURLConnection | 流式拼接、非流式、401 文案、空响应、Bearer 头 全部通过 |
| 资源与布局 | AAPT2 链接 + ViewBinding 编译期校验（每个 id 必须存在） | 通过 |
| 签名 | apksigner verify | `Verifies`，单签名，CN=SimulTranslate |
| Manifest | aapt2 dump badging | `com.dsh.simultrans`，targetSdk 36，3 项权限，启动 Activity 正确 |

**没做**：真机/模拟器上的运行验证（本机既没连手机也没有模拟器镜像）。所以麦克风、TTS、连续聆听的实际听感需要你装到手机上试。装完有问题告诉我具体现象，我按日志改。

自测清单里后面这几条都在 `app/src/test/` 里，可以直接 `gradle testDebugUnitTest` 复跑。

Lint（`gradle lintDebug`）：**0 error**，仅剩 2 条无害提示（`allowBackup=false` 已弃用属性、属性文件冒号转义）。

## 九、交付物

| 文件 | 大小 | 说明 |
|---|---|---|
| `dist/同声译-1.0.apk` | 4.74 MB | **正式包**，v2 签名，装这个 |
| `dist/同声译-1.0-debug.apk` | 5.83 MB | 调试包（包名带 `.debug`，可与正式包共存） |
| `app/src/` | — | 全部源码（21 个 Kotlin 文件 + 资源） |
| `app/src/test/` | — | 28 个单元测试 |

```
同声译-1.0.apk  SHA-256
EC91A33A69295620360A0EDACD4E0D9DC2DD49AFEE357C0D4A2D013654256521
```

安装（手机开 USB 调试后）：

```powershell
adb install -r dist\同声译-1.0.apk
```

