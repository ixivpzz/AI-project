# AGENTS.md — AI 日记本（Android MVP）项目说明

> 本文件是给 AI 编码助手看的**唯一事实来源**。
> 放在仓库根目录；也可以复制成 `CLAUDE.md`、`.cursorrules`、`.github/copilot-instructions.md`。
> 规则冲突时优先级：本文件 > 代码注释 > 你的默认习惯。

---

## 0. 怎么用这份文件

1. 每次开新对话，先让 AI 读一遍本文件。
2. 需求变更时，先改本文件，再改代码。
3. 每完成一个 Phase，把实际版本号、踩到的坑回写到本文件。
4. 不要删「隐私红线」和「非目标」两节。

---

## 1. 项目一句话

一个**纯本地**的 Android 日记 App：用户授权后从相册读取照片，用**用户自己配置**的模型 API 生成一篇第一人称日记，数据只存在设备上。

---

## 2. 目标与非目标

### MVP 必须有

- 从相册选照片（Photo Picker 优先）
- 读取 EXIF 时间与 GPS，按日期归组
- 用户配置 OpenAI 兼容的 API（base_url / model / key）
- 一键生成一篇日记
- 查看、编辑、删除日记
- 本地加密存储

### 明确不做（本版）

- 不读短信、不读通知、不用无障碍服务
- 不做备忘录自动导入（未来用分享扩展）
- 不做云同步、不做账号体系
- 不做本地大模型推理
- 不做社交分享、不做任何统计埋点
- 不做多语言，先中文

**范围外的需求一律先问，不要自行实现。**

---

## 3. 用户与主流程

主流程五步：

1. 打开 App → 时间线（空状态有引导）
2. 点「写今天」→ 选照片（或默认取当天照片）
3. 确认素材 → 点「生成」
4. 展示生成的日记 → 可编辑、保存
5. 时间线里能看到，点开可读、可删

失败路径：没配 API → 引导去设置；网络失败 → 保留草稿可重试；解析失败 → 展示原始文本让用户决定。

---

## 4. 技术栈（锁定）

| 项 | 选择 |
|---|---|
| 语言 | Kotlin |
| UI | Jetpack Compose + Material 3 |
| 架构 | MVVM + Repository，单向数据流 |
| 本地库 | Room + SQLCipher |
| 后台 | WorkManager（仅用于扫描/OCR，不用于准点任务） |
| 网络 | OkHttp + kotlinx.serialization |
| 图片 | Coil |
| OCR | ML Kit Text Recognition（端侧） |
| 依赖注入 | 先手写，Phase 4 再考虑 Hilt |
| 最低版本 | minSdk 26 / targetSdk 35 / compileSdk 35 |

### 版本规则

- 所有版本写进 `gradle/libs.versions.toml`，**禁止在模块里写死版本号**。
- Phase 0 由你实际解析成功后，把最终版本回写到本节。
- 不得擅自升级 Kotlin / AGP / Compose BOM。
- 新增任何依赖，必须在计划里说明理由并等确认。

### 实际锁定版本（已通过全量编译、ktlintCheck、detekt、165 项单测与 Release R8 打包验证）

| 库 / 工具 | 实际锁定版本 | 备注 |
|---|---|---|
| JDK / Gradle | OpenJDK 25 / Gradle 9.2.1 | 适配 Android Studio 2026.2.2 内置 JBR 25 |
| AGP | 9.0.1 | AGP 9 内置 Kotlin，不再 apply `org.jetbrains.kotlin.android` |
| Kotlin | 2.3.10 | 通过根工程 `kotlin-jvm` + `kotlin-compose` + `kotlin-serialization` 插件托管 |
| KSP | 2.3.6 | 用于 Room 注解生成 |
| Compose BOM | 2025.12.01 | 配合 Material 3、Icons Extended `1.7.8`、Navigation Compose `2.8.9` |
| Room | 2.8.4 | 导出 Schema 至 `app/schemas`，统一使用 `@Upsert` |
| SQLCipher | 4.13.0 | `net.zetetic:sqlcipher-android` + `androidx.sqlite:sqlite:2.6.0` |
| WorkManager | 2.10.5 | 仅用于一次性 OCR 后台任务 |
| OkHttp | 4.12.0 | 配合 `mockwebserver:4.12.0` 做协议单测 |
| kotlinx.serialization | 1.9.0 | 配合 `kotlinx-coroutines:1.10.2` |
| Coil | 2.7.0 | `coil-compose`，组件层阻断外部网络 URL，仅加载本地 URI |
| ML Kit text-recognition | 16.0.1 | `com.google.mlkit:text-recognition-chinese`，离线失败优雅降级 |
| ExifInterface | 1.4.2 | 读取 EXIF 拍摄时间、时区偏移与 GPS |
| ktlint / detekt | 14.2.0 / 2.0.0-alpha.7 | `org.jlleitschuh.gradle.ktlint` + `dev.detekt` |
| 单测框架 | JUnit 4.13.2 / Robolectric 4.17 | 共 28 组 165 项单测全部通过（含观测者模式全套单测与验收测试） |

> 所有版本均集中声明于 `gradle/libs.versions.toml`，模块 `build.gradle.kts` 中零硬编码版本号。

---

## 5. 架构与目录

分层规则：

- `ui` 只依赖 `domain`，**不许**直接碰 Room、OkHttp、Keystore。
- `domain` 是纯 Kotlin，不依赖 Android SDK（除少量注解）。
- `data` 实现 `domain` 定义的接口。
- 所有跨层调用走接口，方便测试。

```
app/src/main/java/io/github/ixivpzz/aidiary/
├── App.kt
├── MainActivity.kt
├── core/
│   ├── crypto/KeyStoreHelper.kt
│   ├── time/DateUtils.kt
│   ├── image/ImageCompressor.kt
│   └── log/SafeLog.kt
├── data/
│   ├── local/
│   │   ├── AppDatabase.kt
│   │   ├── entity/
│   │   ├── dao/
│   │   └── converter/
│   ├── remote/
│   │   ├── OpenAiCompatibleClient.kt
│   │   └── dto/
│   └── repository/
│       ├── DiaryRepositoryImpl.kt
│       ├── AssetRepositoryImpl.kt
│       └── SettingsRepositoryImpl.kt
├── domain/
│   ├── model/
│   ├── repository/          # 接口
│   └── usecase/
│       ├── ScanPhotosUseCase.kt
│       ├── BuildPromptUseCase.kt
│       └── GenerateDiaryUseCase.kt
└── ui/
    ├── theme/
    ├── timeline/
    ├── generate/
    ├── detail/
    └── settings/
```

当前包名已由占位 `com.yourname.aidiary` 正式替换为 `io.github.ixivpzz.aidiary`。

---

## 6. 数据模型

```sql
CREATE TABLE diary_entry (
  id TEXT PRIMARY KEY NOT NULL,
  local_date TEXT NOT NULL,        -- yyyy-MM-dd，按设备时区
  title TEXT,
  body_md TEXT NOT NULL,
  mood TEXT,                       -- calm|happy|tired|sad|excited|neutral
  status TEXT NOT NULL,            -- draft|generated|edited
  model TEXT,
  prompt_version INTEGER NOT NULL,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL,
  deleted_at INTEGER
);

CREATE TABLE source_asset (
  id TEXT PRIMARY KEY NOT NULL,
  diary_id TEXT NOT NULL,
  kind TEXT NOT NULL,              -- photo|screenshot
  uri TEXT NOT NULL,               -- 优先 content://，不要复制原图
  taken_at INTEGER,
  lat REAL,
  lng REAL,
  ocr_text TEXT,
  caption TEXT,
  importance INTEGER NOT NULL DEFAULT 0,
  hash TEXT,                       -- SHA-256，去重
  FOREIGN KEY (diary_id) REFERENCES diary_entry(id) ON DELETE CASCADE
);

CREATE TABLE api_config (
  id TEXT PRIMARY KEY NOT NULL,
  provider TEXT NOT NULL,          -- deepseek|kimi|siliconflow|openrouter|custom
  base_url TEXT NOT NULL,
  model TEXT NOT NULL,
  key_alias TEXT NOT NULL,         -- Keystore 别名，禁止存明文 key
  created_at INTEGER NOT NULL
);

CREATE TABLE job (
  id TEXT PRIMARY KEY NOT NULL,
  type TEXT NOT NULL,              -- scan|ocr|generate
  status TEXT NOT NULL,            -- pending|running|done|failed
  payload TEXT,
  attempts INTEGER NOT NULL DEFAULT 0,
  last_error TEXT,
  created_at INTEGER NOT NULL
);
```

规则：

- 所有时间存 epoch millis，展示时再转时区。
- `local_date` 用于按天归组，**不要**用 `created_at` 算日期。
- 删除日记必须级联删除 `source_asset` 和本地缓存文件。

---

## 7. 接口契约

只支持 **OpenAI 兼容**协议，不写厂商专用 SDK。

### 请求

```
POST {base_url}/chat/completions
Authorization: Bearer {apiKey}
Content-Type: application/json

{
  "model": "{model}",
  "messages": [
    {"role": "system", "content": "<系统提示词>"},
    {"role": "user", "content": [
      {"type": "text", "text": "<照片元数据与要求>"},
      {"type": "image_url", "image_url": {"url": "data:image/jpeg;base64,<...>"}}
    ]}
  ],
  "temperature": 0.8,
  "max_tokens": 1200,
  "response_format": {"type": "json_object"}
}
```

`base_url` 是根地址（如 `https://api.deepseek.com/v1`），拼 `/chat/completions`。要处理用户粘贴了带或不带 `/v1` 的两种情况。

### 输出格式（要求模型返回的 JSON）

```json
{
  "title": "不超过 20 字",
  "body_md": "300–800 字，第一人称",
  "mood": "calm|happy|tired|sad|excited|neutral",
  "highlights": ["一句话亮点"],
  "sources": [{"asset_id": "字符串", "why": "为什么用它"}]
}
```

### 解析规则

- `response_format` 不是所有厂商都支持，失败要 fallback 到纯文本解析。
- 先去掉可能的 ```json 围栏，再解析。
- 解析失败：保留原始文本进草稿，允许用户手动整理，**不要静默丢弃**。
- `sources.asset_id` 必须能对应上 `source_asset.id`，对不上的丢掉。

### 图片规则

- 长边 ≤ 1024px，JPEG 质量 80，先采样再编码。
- 单次最多 6 张，请求体总大小控制在 4MB 以内。
- 不把原图复制到应用私有目录，只存 `content://` URI。

---

## 8. 权限策略

- **首选 Photo Picker**（`PickMultipleVisualMedia`），不需要任何存储权限。
- Android 13+ 若需要全库读取，用 `READ_MEDIA_IMAGES`；Android 14+ 可能只给「部分照片」，**不要假设能遍历全库**。
- 拒绝权限后的降级：仍可用 Photo Picker 选图，并给出说明文案。
- **禁止**申请 `READ_SMS`、`READ_CALL_LOG`、`NotificationListenerService`、`AccessibilityService`。
- 权限申请必须在用户触发对应功能时发起，不能启动即弹。

---

## 9. 隐私红线（不可协商）

1. 除 `api_config.base_url` 外，**不得发起任何网络请求**（包括崩溃上报、更新检查、字体、图片 CDN）。
2. 不得集成任何第三方统计、广告、崩溃 SDK。
3. 日志（Logcat、文件、崩溃）不得包含：日记正文、OCR 文本、图片 URI/路径、API Key、带 token 的 URL。
4. API Key 只以 Keystore 加密形式存在，禁止明文写入 SharedPreferences、数据库、日志、备份。
5. 不上传原图给除用户配置的模型厂商以外的任何地方。
6. 默认零遥测；未来若加入，必须 opt-in 且明示。
7. 删除日记时必须级联删除素材与缓存文件。
8. 任何新增依赖都要检查：它会不会联网？会不会读剪贴板？会不会收集设备 ID？

违反以上任一条的代码，即使能跑，也算不通过。

---

## 10. 错误处理

| 类型 | 判定 | 用户文案 | 重试 |
|---|---|---|---|
| 网络不可达 | UnknownHost / Timeout | 网络不可用，请检查连接 | 手动 |
| 鉴权失败 | 401 / 403 | API Key 无效或已过期 | 不重试 |
| 限流 | 429 | 请求太频繁，稍后再试 | 指数退避 1 次 |
| 额度不足 | 402 或文案含 quota | 账户余额不足 | 不重试 |
| 服务端错误 | 5xx | 服务暂时不可用 | 重试 2 次 |
| 格式异常 | JSON 解析失败 | 模型返回格式异常，可重试 | 重试 1 次，换 prompt |
| 图片过大 | 413 | 自动压缩后重试 | 1 次 |
| 未配置 | 无 api_config | 先去设置里连接你的 AI | 不重试 |

文案要求：说人话，不暴露堆栈，不出现英文技术词。

---

## 11. 代码规范

- ktlint + detekt，Phase 0 配好，CI 里跑。
- 协程：UI 用 `viewModelScope`，全局用注入的 `CoroutineScope`。**禁用 `GlobalScope`**。
- 新代码用 `Flow` / `StateFlow`，不要新写 `LiveData`。
- 新文件用 Kotlin，不要新增 Java 文件。
- 禁止 `AsyncTask`、`runBlocking` 于主线程、动态加载 dex、`WebView` 加载远程内容。
- 禁止硬编码 key、URL、包名。
- 不写「TODO 留坑」；确实做不了就在计划里说明。

---

## 12. 界面清单

1. **时间线**：按日期倒序，卡片显示标题、摘要、缩略图；空状态引导。
2. **生成页**：素材网格、生成按钮、加载态、失败态。
3. **详情页**：标题、正文、来源照片、编辑、删除。
4. **设置页**：provider 选择、base_url、model、key 输入、连通性测试、删除全部数据。

风格：Material 3，浅色为主，留白多，不要花哨动效。

---

## 13. 分阶段任务与验收

### Phase 0 · 骨架（0.5 天）

- 新建 Compose 项目，配 `libs.versions.toml`
- 配 ktlint / detekt
- 建好目录结构
- 一个显示 "Hello" 的页面

验收：`./gradlew assembleDebug` 通过，真机可运行。

### Phase 1 · 数据层（1 天）

- Room 实体、DAO、数据库
- SQLCipher 接入，密钥存 Keystore
- Repository 接口 + 实现
- 单测：DAO CRUD、日期工具

验收：单测通过，能插入并读出一条日记。

### Phase 2 · 相册与权限（1–2 天）

- Photo Picker 接入，旧版本回退
- 读 EXIF 时间 / GPS
- 时间线列表按日期分组
- 权限拒绝的降级 UI

验收：真机选 10 张图，时间线正确分组。

### Phase 3 · 生成（2 天）

- 设置页与 key 加密存储
- OkHttp 客户端 + OpenAI 兼容请求
- 图片压缩 + base64
- Prompt 构造（含 JSON schema）
- 解析与容错
- 生成页三态

验收：用真实 key 生成一篇；抓包确认只请求了 base_url。

### Phase 4 · 打磨（1–2 天）

- 详情、编辑、删除
- 情绪标签
- 空状态与错误文案

验收：完整走通五步主流程。

### Phase 5 · 打包（0.5 天）

- keystore + signingConfig
- GitHub Actions 出 APK
- README + 隐私政策

验收：Release APK 能装能用。

---

## 14. 给 AI 的工作协议

1. **先计划后写码**：先输出 3–6 步计划，说明要改哪些文件，等确认。
2. **一次只做一片**：不跨 Phase，不顺手重构无关代码。
3. **不擅自扩容**：不加依赖、不升版本、不改目录；需要时在计划里说明理由。
4. **必须能编译**：改完 `./gradlew assembleDebug` 要过，不过就自己修到过。
5. **核心逻辑配单测**：不要求全覆盖，但分支要有。
6. **提交规范**：Conventional Commits，一次提交一件事。
7. **不确定就查**：API 记不清就查官方文档或写最小验证，不要凭记忆编。
8. **每次汇报三件事**：改了什么、怎么验证、遗留什么风险。

---

## 15. 已知坑

- Compose Compiler 在 Kotlin 2.0+ 用 `org.jetbrains.kotlin.plugin.compose` 插件，不再手配 `compilerExtensionVersion`。
- Photo Picker 在 Android 11 及以下要回退到 `ACTION_OPEN_DOCUMENT`。
- Android 14 部分授权：用户可能只给选中照片，别假设能遍历全库。
- ML Kit OCR 首次调用会下载模型，离线时失败要降级。
- WorkManager 周期任务最小 15 分钟，且受 Doze 影响，不要用它做准点。
- 大图必须 `inSampleSize` 采样，否则 OOM。
- base64 会让图片体积涨约 33%，注意请求体上限。
- 国产 ROM 后台限制严格，需引导用户加白名单，不要静默失败。
- `response_format: json_object` 不是所有厂商都支持，必须有 fallback。
- 数据库加密后不能用 `adb backup` 直接读，调试时注意。
- 多个厂商的 `base_url` 是否需要 `/v1` 不一致，要兼容两种写法。
- **本机 JDK 25 / AGP 9.0 实测坑**：JDK 25 必须搭配 Gradle 9.1+（本仓库 9.2.1）与 AGP 9.0+；AGP 9 内置 Kotlin 支持，模块不可再 apply `org.jetbrains.kotlin.android`；且根 `build.gradle.kts` 不可在 `buildscript {}` 中读取 `VersionCatalogsExtension`，改由 `plugins {}` 的 `kotlin-jvm` (`apply false`) 声明版本。
- **SQLCipher 级联删除与更新坑**：SQLCipher 打开数据库时须在 `RoomDatabase.Callback.onOpen` 显式执行 `PRAGMA foreign_keys=ON`；实体更新必须用 `@Upsert` 而非 `OnConflictStrategy.REPLACE`，否则更新日记时会误触发外键 `ON DELETE CASCADE` 清空关联素材。
- **ML Kit 隐式遥测服务**：`text-recognition-chinese` 会传递引入 `com.google.android.datatransport`，须在 `AndroidManifest.xml` 中使用 `tools:node="remove"` 移除其 `TransportBackendDiscovery` / `AlarmManagerSchedulerBroadcastReceiver` / `JobInfoSchedulerService` 以严守零遥测红线。
- **Detekt 2.0 配置变更**：Detekt 2.0（`dev.detekt`）移除顶层 `build:` 键，并将 `LongMethod.threshold`、`TooManyFunctions.thresholdIn*` 分别更名为 `allowedLines` 与 `allowedFunctionsPer*`。
- **WorkManager 与 Robolectric 测试坑**：调度 OCR 任务时须先记录 `JobStatus.PENDING` 再调用 `WorkManager.enqueueUniqueWork`，避免同步执行器或高并发下跳过 `PENDING` 状态；Robolectric 下 `Bitmap.compress` 默认输出非标准 JPEG 且手建 `ContentProvider` 需调用 `attachInfo` 并覆写 `openAssetFile`，单测改用 `javax.imageio.ImageIO` 生成真实 JPEG 供 `ExifInterface` 写入校验。

---

## 16. 术语

- **BYOK**：Bring Your Own Key，用户自己提供 API Key。
- **Photo Picker**：Android 13+ 的系统选图器，无需存储权限。
- **DoD**：Definition of Done，完成定义。
