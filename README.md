# AI 日记本（AiDiary）

一个**纯本地优先**的 Android 日记应用：用户授权选择相册照片后，读取 EXIF 时间/地点与端侧 OCR 文本，通过**用户自己配置（BYOK）**的 OpenAI 兼容大模型 API 生成第一人称（默认）或第二人称「观测者」视角的简体中文日记，所有日记与密钥数据仅保存在设备本地。

> 隐私说明请阅读：[PRIVACY.md](./PRIVACY.md)

---

## 核心特性

- **纯本地存储**：日记、素材元数据、任务记录均存于设备私有目录，无自建后端服务器、无账号体系。
- **BYOK（自带模型密钥）**：仅使用标准 OpenAI 兼容 `/chat/completions` 接口，自由接入 DeepSeek、Kimi、硅基流动、OpenRouter 或自定义网关。
- **Photo Picker 优先**：优先调用系统照片选择器（无需存储权限；Android 11 及以下自动回退系统文档选图器 `ACTION_OPEN_DOCUMENT`），仅引用 `content://` URI，不复制原图。
- **SQLCipher + Android Keystore 双重加密**：
  - 本地 Room 数据库使用 SQLCipher 全库加密（`aidiary_encrypted.db`），开启外键级联删除（`PRAGMA foreign_keys=ON`）并关闭 Android 云备份（`android:allowBackup="false"`）。
  - 数据库 32 字节随机口令与用户 API Key 均经 Android Keystore（AES-256-GCM）加密后存储在私有 `SharedPreferences`（`aidiary_secure_vault`），明文密钥不入库、不落日志。
- **端侧 OCR 与离线降级**：使用 ML Kit 中文/拉丁端侧文字识别提取图片文本；离线或模型未就绪时自动降级跳过，不影响选图与日记生成。

---

## 明确非目标（本版不做）

- 不读取短信（`READ_SMS`）、通话记录（`READ_CALL_LOG`）、系统通知（`NotificationListenerService`），不使用无障碍服务（`AccessibilityService`）。
- 不做备忘录自动导入。
- 不做云同步、不做账号体系。
- 不做端侧/本地大模型推理。
- 不做社交分享、不集成任何第三方统计埋点、广告或崩溃上报 SDK。
- 当前 MVP 仅提供简体中文，不做多语言。

---

## 第二人称「观测者」模式

在完整保留原有第一人称默认路径的前提下，应用支持可选的「观测者」写作模式：用户可以选用内置预设或自定义观测者，让模型以第二人称「你」把当天观察到的片段讲给你听。

- **第一人称默认路径零回归**：打开生成页默认仍为「我自己（第一人称）」，原有 `GenerateDiaryUseCase`、`BuildPromptUseCase` 与 `DiaryResponseParser` 流程保持不变。
- **三大正交维度**：
  - **人称（`Perspective`）**：枚举控制语法视角（第一人称「我」、第二人称「你」、第三人称「他/她」）。
  - **人设（`Observer`）**：结构化人设卡字段（名字、身份、关系 `旁观 / 陪伴 / 调侃 / 记录`、称呼、自称、语气、关注点、禁忌与 `sampleText` 语气示例）。
  - **知识范围（`KnowScope`）**：控制数据源（照片/截图/位置/笔记/日历）、时段（全天/上午/下午/傍晚/深夜）、粗粒度地点（家/通勤/公司/全部）、是否读图内文字（`canReadText`）、是否识别人名（`canIdentifyPeople`）及记忆跨度（仅今天/近七天/全部历史）。
- **三大内置预设（不可删除，可复制衍生）**：
  - **守夜人**（旁观）：仅看「照片 · 傍晚 · 家 · 今天」，不读图内文字、不认人名（脱敏为「一个人」）。
  - **阿刺**（调侃）：可看「照片与截图 · 全天 · 全部地点 · 近七天」，可读 OCR 摘要，不认具体人名。
  - **编号 07**（记录）：可看「照片与位置 · 全天 · 全部地点 · 全部历史」，省略自称、可认人名，不读截图与 OCR。
- **纯代码硬过滤与视觉上传隔离**：
  - 构造 Prompt 前由纯 Kotlin 用例 `ExtractFactsUseCase` 与 `FilterFactsUseCase` 在代码层执行硬过滤，直接丢弃超范围事实、清空禁用者的 OCR 摘要并对未授权人名脱敏为「一个人」。
  - `GenerateObserverDiaryUseCase` 同步裁剪待编码上传的视觉素材（超范围照片不会被压缩或发送），强制要求非空留白 `unknowns` 与 `PerspectiveSelfChecker` 人称自检；全量过滤为空时直接返回分原因中文引导，0 次调用编码器与模型。
- **敏感日降级与一键换回**：
  - 当观测者日记情绪为 `sad` 时，详情页顶部提供温和切换横幅，支持一键以「编号 07」记录模式重写；设置页支持对调侃类观测者永久开启「关闭调侃」（自动降级为「陪伴」关系并追加禁调侃约束）。
  - 详情页支持「用我自己的语气重写」一键换回第一人称，并完整保留原观测者版本，通过 `sourceDiaryId` 关联同版本组自由切换查看。

---

## 五步主流程与核心页面

### 五步主流程

1. **打开应用**：进入「时间线」页面（空状态引导用户配置 AI 并开始记录）。
2. **写今天**：点击「写今天」，优先通过系统 Photo Picker 挑选照片（或按需授权后扫描当天照片）。
3. **确认素材并生成**：查看按日期分组去重后的照片列表，可选填写补充说明，点击「一键生成」。
4. **预览与编辑**：展示生成的标题、情绪标签与第一人称 Markdown 正文，支持编辑后保存。
5. **回看与管理**：在时间线按日期倒序浏览，点开详情可阅读来源照片说明、继续编辑或级联删除。

**异常兜底路径**：
- 未配置 API → 引导前往「设置页」完成配置；
- 网络不可用 / 超时 / 服务端错误 → 保留草稿并支持重试；
- 模型未返回规范 JSON → 自动回退并保留原始输出文本进入草稿，允许用户手动整理后保存。

### 六大页面

| 页面 | 主要职责 |
|---|---|
| **时间线页（Timeline）** | 按 `local_date`（设备时区 `yyyy-MM-dd`）倒序展示日记卡片（标题、摘要、缩略图、情绪标签、观测者归属徽标）及空状态引导 |
| **生成页（Generate）** | 选图与当日扫描、日期分组切换、去重提示、顶部观测者视角切换与粗粒度场景选择、补充说明输入、生成中/空事实引导/兜底草稿/失败重试状态 |
| **详情页（Detail）** | 阅读 Markdown 排版正文与情绪标签、观测者归属横幅与人设卡弹窗、`unknowns` 留白卡片、敏感日记录模式引导、一键换回第一人称与同源版本切换、编辑与级联删除 |
| **设置页（Settings）** | 选择 Provider 预设、配置 `base_url` / `model` / `API Key`、连通性测试、调侃型观测者永久关闭调侃开关、进入观测者管理与一键删除全部数据 |
| **观测者管理页（ObserverList）** | 展示三大内置预设与自定义观测者列表，支持查看人设卡、复制预设衍生、新建/编辑与删除自定义观测者（删除时保留历史日记） |
| **观测者编辑页（ObserverEditor）** | 按结构化人设卡表单与多选开关配置 `KnowScope`，无需手写 JSON，保存前校验必填字段 |

---

## 分层架构与目录概览

遵循单向依赖与接口隔离原则（`ui -> domain <- data / core`）：

- `ui`：Jetpack Compose + Material 3 页面与 ViewModel，仅依赖 `domain` 接口、时间/脱敏日志工具及照片选择/权限辅助类，**不直接访问** Room、OkHttp 或 Keystore。
- `domain`：纯 Kotlin 领域模型、仓储接口与用例（含第一人称 `ScanPhotosUseCase`、`BuildPromptUseCase`、`DiaryResponseParser`、`GenerateDiaryUseCase`，以及观测者模式 `ExtractFactsUseCase`、`FilterFactsUseCase`、`BuildObserverPromptUseCase`、`ObserverResponseParser`、`PerspectiveSelfChecker`、`GenerateObserverDiaryUseCase`、`EnsurePresetObserversUseCase`、`RewriteDiaryVersionUseCase`）。
- `data`：实现 `domain` 定义的仓储接口（Room + SQLCipher 加密数据库、OkHttp OpenAI 兼容客户端、WorkManager 后台 OCR 任务与本地缓存清理）。
- `core`：Keystore AES-256-GCM 加密、采样与 Base64 压缩、EXIF/GPS/SHA-256 读取、端侧 ML Kit OCR、日期工具与脱敏日志 `SafeLog`。
- `di`：手写依赖注入容器（`AppContainer`），在 `App.kt` 中统一装配各层实例。

```text
app/src/main/java/io/github/ixivpzz/aidiary/
├── App.kt
├── MainActivity.kt
├── di/                      # 手写 DI 容器装配
├── core/
│   ├── crypto/              # Android Keystore AES-256-GCM 密钥与口令管理
│   ├── image/               # 采样缩放与 Base64 负载预算压缩
│   ├── log/                 # SafeLog 脱敏日志（禁止记录正文/URI/Key）
│   ├── media/               # Photo Picker 契约、分版本权限、EXIF/GPS/OCR
│   └── time/                # 设备时区与 yyyy-MM-dd 日期工具
├── data/
│   ├── local/               # Room + SQLCipher AppDatabase (v2)、DatabaseMigrations、Entity、DAO、Mapper
│   ├── remote/              # OpenAiCompatibleClient 与 kotlinx.serialization DTO
│   ├── repository/          # Diary / Asset / Settings / Job / Observer 仓储与缓存清理
│   └── worker/              # ScanAndOcrWorker（仅用于端侧 OCR 补全）
├── domain/
│   ├── model/               # 纯 Kotlin 业务模型、Provider/观测者预设（PresetObservers）、KnowScope 与错误枚举
│   ├── repository/          # 跨层接口定义
│   └── usecase/             # 照片归组、事实抽取与过滤、Prompt 构造、人称自检、多版本重写与生成编排
└── ui/
    ├── theme/               # Material 3 浅色主题与排版
    ├── components/          # 公共 UI 组件
    ├── navigation/          # Navigation Compose 路由图
    ├── timeline/            # 时间线页
    ├── generate/            # 生成页
    ├── detail/              # 详情与编辑页
    ├── observer/            # 观测者管理页与结构化人设/知识范围编辑页
    └── settings/            # 设置页
```

> **包名说明**：当前应用包名与命名空间为 `io.github.ixivpzz.aidiary`。如二次分发或独立上架，请在 `app/build.gradle.kts` 中修改 `namespace` 与 `applicationId`，并同步调整源码包名与 `app/proguard-rules.pro` 中的包路径规则。

---

## 技术栈摘要（与 `gradle/libs.versions.toml` 同步）

| 类别 | 组件 / 库 | 当前锁定版本 |
|---|---|---|
| 构建工具 | Gradle Wrapper / AGP / Kotlin / KSP | Gradle `9.2.1` / AGP `9.0.1` / Kotlin `2.3.10` / KSP `2.3.6` |
| SDK 与 JVM | Android SDK / JVM Target / CI JDK | `minSdk 26` / `targetSdk 35` / `compileSdk 35` / `JVM 17`（CI `JDK 25`） |
| UI 与导航 | Compose BOM / Material 3 / Navigation / Lifecycle / Activity | BOM `2025.12.01` / Nav `2.8.9` / Lifecycle `2.9.0` / Activity `1.10.1` |
| 本地加密存储 | Room / AndroidX SQLite / SQLCipher | Room `2.8.4` / SQLite `2.6.0` / SQLCipher `4.13.0` |
| 网络与序列化 | OkHttp / kotlinx.serialization JSON / Coroutines | OkHttp `4.12.0` / Serialization `1.9.0` / Coroutines `1.10.2` |
| 图片与媒体 | Coil / ExifInterface / WorkManager / ML Kit 中文 OCR | Coil `2.7.0` / Exif `1.4.2` / Work `2.10.5` / ML Kit `16.0.1` |
| 代码质量 | ktlint Gradle Plugin / detekt | ktlint `14.2.0` / detekt `2.0.0-alpha.7` |
| 单元测试 | JUnit4 / Robolectric / MockWebServer / Room & Work Testing | JUnit `4.13.2` / Robolectric `4.17` / MockWebServer `4.12.0` |

---

## OpenAI 兼容 API 配置指南

应用仅向用户配置的 `base_url` 发起标准的 `POST {base_url}/chat/completions` 请求，并兼容以下预设与写法：

| Provider | 默认 `base_url` | 默认推荐模型 |
|---|---|---|
| **DeepSeek** | `https://api.deepseek.com/v1` | `deepseek-chat` |
| **Kimi (月之暗面)** | `https://api.moonshot.cn/v1` | `moonshot-v1-8k-vision-preview` |
| **硅基流动 SiliconFlow** | `https://api.siliconflow.cn/v1` | `Qwen/Qwen2.5-VL-72B-Instruct` |
| **OpenRouter** | `https://openrouter.ai/api/v1` | `google/gemini-2.5-flash` |
| **自定义 OpenAI 兼容** | 用户自行填写 | 用户自行填写 |

**URL 与兼容性说明**：
- **带或不带 `/v1` 均兼容**：无论填写 `https://api.deepseek.com`、`https://api.deepseek.com/v1`、带自定义版本号的路径（如 `/api/v1`）还是完整 `/chat/completions` 地址，客户端都会自动规范化为正确的请求地址。
- **视觉模型建议**：生成日记默认会将最多 6 张照片压缩（长边 ≤ 1024px、JPEG 质量 80、总请求体控制在 4MB 内，若遇 `413` 会自动进一步压缩重试）后以多模态形式发送；如果你选择了支持图像输入的视觉模型，可获得更丰富的画面细节；若所用接口不支持 `response_format: json_object`，客户端会自动回退到纯文本提示并容错解析。

---

## 本地构建、检查与 Release 打包

### 前置准备

1. 安装 **JDK 25** 与 **Android SDK**（需包含 Android API 35 平台工具与构建工具）。
2. 在仓库根目录创建 `local.properties`（已被 `.gitignore` 忽略），写入本机 Android SDK 路径：
   ```properties
   sdk.dir=C:\\Users\\<你的用户名>\\AppData\\Local\\Android\\Sdk
   ```
3. （可选）如需本地打正式签名 Release 包，参考 [keystore.properties.example](./keystore.properties.example) 创建根目录 `keystore.properties`，或直接通过环境变量 `ANDROID_KEYSTORE_PATH`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD` 注入签名凭据。

### 常用命令（Windows PowerShell）

```powershell
# 1. 如尚未设置环境变量，先指定 JDK 25 与 Android SDK
$env:JAVA_HOME = "D:\ads\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"

# 2. 静态检查（ktlint + detekt）
.\gradlew.bat ktlintCheck detekt

# 3. 运行本地 JVM / Robolectric 单元测试
.\gradlew.bat testDebugUnitTest

# 4. 构建 Debug APK
.\gradlew.bat assembleDebug

# 5. 使用环境变量注入签名参数并构建 Release APK（R8 混淆与压缩）
$env:ANDROID_KEYSTORE_PATH = "D:\path\to\release-key.jks"
$env:KEYSTORE_PASSWORD = "your_store_password"
$env:KEY_ALIAS = "your_key_alias"
$env:KEY_PASSWORD = "your_key_password"
.\gradlew.bat assembleRelease
```

### 常用命令（macOS / Linux）

```bash
# 1. 静态检查（ktlint + detekt）
./gradlew ktlintCheck detekt

# 2. 运行本地 JVM / Robolectric 单元测试
./gradlew testDebugUnitTest

# 3. 构建 Debug APK
./gradlew assembleDebug

# 4. 使用环境变量注入签名参数并构建 Release APK（R8 混淆与压缩）
export ANDROID_KEYSTORE_PATH="/path/to/release-key.jks"
export KEYSTORE_PASSWORD="your_store_password"
export KEY_ALIAS="your_key_alias"
export KEY_PASSWORD="your_key_password"
./gradlew assembleRelease
```

CI 工作流定义在 [.github/workflows/android-ci.yml](./.github/workflows/android-ci.yml)：每次向 `main` 推送或提交 Pull Request 时自动运行 `ktlintCheck`、`detekt`、`testDebugUnitTest` 与 `assembleDebug`；仅当仓库配置齐备 4 个签名 Secrets（`ANDROID_KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`）时才执行签名 `assembleRelease`，未配置时自动跳过且不阻塞 PR 检查。

自动发版工作流定义在 [.github/workflows/release.yml](./.github/workflows/release.yml)：推送 `v*` 标签（如 `v0.2.0`）或在 Actions 页面手动触发后，会自动跑完全量检查与单测、创建 GitHub Release，并上传可直接安装的 APK 与 `SHA256SUMS.txt`（配置签名 Secrets 后同步附加正式签名 Release APK）。

---

## 已知注意事项

- **国产 ROM 后台限制**：部分国产定制系统对后台省电策略限制较严，可能延迟 WorkManager 的后台端侧 OCR 任务。可在系统电池设置中将「AI 日记本」加入省电白名单；即使未完成 OCR，也不影响正常生成日记。
- **ML Kit 首次离线降级**：中文端侧文字识别依赖设备端识别模型，首次在无网络或缺少 Google Play Services 的环境下调用时可能无法拉取模型，应用会自动跳过 OCR 并继续正常生成流程。
- **加密数据库不可 `adb backup`**：应用已配置 `android:allowBackup="false"` 且使用 SQLCipher + Keystore 加密存储，无法通过 `adb backup` 导出或直接读取明文数据库文件。
- **Android 14+ 部分照片授权**：在 Android 14 及以上系统选择「仅允许访问部分照片」时，应用仅能读取用户勾选的照片范围；你随时可以通过系统 Photo Picker 补充挑选任意照片。

---

## 开源协议

本项目基于 [Apache License 2.0](./LICENSE) 开源。
