# 隐私政策 — AI 日记本（AiDiary）

生效日期：2026-12-06

「AI 日记本」遵循**纯本地优先、数据最小化与零遥测**原则设计。本隐私政策详细说明本应用如何处理你的照片、日记数据、模型密钥、网络请求与系统权限。

---

## 1. 数据存储与本地加密

1. **全部数据仅存设备本地**：
   - 你创建的日记正文、标题、情绪标签、时间线记录（`diary_entry`，含观测者模式下的视角、留白 `unknowns` 与版本关联 `source_diary_id` 字段）、所选照片的元数据与引用（`source_asset`）、自定义与预设观测者配置（`observer`）、后台 OCR 任务状态（`job`）以及模型服务配置元数据（`api_config`），均**仅保存在你手机应用私有目录下的本地加密数据库中**。
   - 本应用不设自建后端服务器，不提供账号注册或云端同步功能。
2. **SQLCipher 全库加密**：
   - 本地数据库（`aidiary_encrypted.db`）采用 **SQLCipher** 加密存储，并显式开启外键约束（`PRAGMA foreign_keys=ON`），确保关联数据的完整性与级联清理。
   - 打开数据库所需的 32 字节安全随机口令在设备本地生成，并经 **Android Keystore（AES-256-GCM）** 加密后保存于应用私有存储中。
3. **禁止系统云备份**：
   - 应用已在 `AndroidManifest.xml` 中显式配置 `android:allowBackup="false"`，阻止 Android 系统自动备份或通过 `adb backup` 导出本地加密库与密钥配置。
4. **不复制相册原图**：
   - 选中照片后，应用仅保存系统返回的 `content://` URI 引用（并在系统允许时申请只读持久化授权），**不会将相册原图复制到应用私有目录**。
   - 仅在发起日记生成请求前，应用会在内存中将照片按长边 ≤ 1024px、JPEG 质量 80（413 重试时进一步缩小）压缩编码后传输给用户配置的模型服务，随后即释放内存对象。
   - 在**第二人称「观测者」模式**下，应用会先在本地代码层（`FilterFactsUseCase`）按观测者的知识范围对照片、截图、OCR 摘要与人名执行硬过滤和脱敏，并仅对通过过滤的视觉素材进行压缩与编码；超出知识范围的照片、截图和 OCR 文字**既不会进入提示词，也不会被压缩或外发**（数据最小化外发）。

---

## 2. API Key 与敏感信息保护

1. **Android Keystore 加密存储**：
   - 你在设置页填写的 API Key 会通过系统 `AndroidKeyStore` 生成的 **AES-256-GCM** 密钥加密，仅将 `IV + 密文`（Base64 编码）存入 `MODE_PRIVATE` 私有 `SharedPreferences`（`aidiary_secure_vault`）。
   - 数据库表 `api_config` 仅保存密钥别名（`key_alias`），**绝不以明文形式写入数据库、普通配置、日志文件或外部存储**。
2. **日志脱敏红线**：
   - 应用所有日志均经过 `SafeLog` 脱敏过滤，严格禁止记录：日记正文与标题、OCR 提取文本、图片 URI 或本机文件路径、API Key、鉴权请求头以及含 Token 的 URL。
   - Release 构建通过 R8 / ProGuard 规则进一步移除 `android.util.Log.v`、`android.util.Log.d` 及 `isLoggable` 调试日志调用。

---

## 3. 网络行为与第三方 SDK 声明

1. **仅请求你配置的大模型接口**：
   - 本应用发起的所有业务网络请求，**严格且仅限**向你在设置页中自行填写的 `api_config.base_url` 发起 HTTPS（或你显式配置的 HTTP(S)）请求，用于「生成日记」与「测试连接」。
   - 生成日记时发送给该模型接口的数据仅包括：提示词要求、经本地过滤范围筛选后的当天选定照片压缩 JPEG 数据、拍摄时间与保留两位小数的粗略坐标（如有 EXIF）、端侧 OCR 文本摘要（仅当当前模式/观测者允许读图内文字时附带，否则本地清除）及你主动输入的补充说明。
2. **零统计、零广告、零崩溃上报 SDK**：
   - 本应用**不集成**任何第三方数据分析、埋点统计、广告变现、社交分享或崩溃上报 SDK。
   - 本应用**不会**静默检查更新，**不会**从外部 CDN 拉取远程字体、图片或远程脚本，**不会**使用 `WebView` 加载远程网页内容，默认**零遥测**。
   - 应用已在 `AndroidManifest.xml` 中显式移除 Google DataTransport 后台传输服务与广播接收组件（`TransportBackendDiscovery`、`AlarmManagerSchedulerBroadcastReceiver`、`JobInfoSchedulerService`）。
3. **关于端侧 ML Kit 文字识别的特别说明**：
   - 应用使用 `com.google.mlkit:text-recognition-chinese` 在设备本地提取照片中的文字，不会将你的照片或日记上传至 Google 服务器。
   - 若设备首次使用端侧识别且本地尚未缓存离线识别模型，系统层的 Google Play Services 可能会按需在后台拉取该离线语言模型文件；当处于离线状态、无 Google Play Services 或模型未就绪时，应用会自动降级跳过 OCR，不影响选图与日记生成。

---

## 4. 权限使用清单与承诺

### 4.1 按需使用的权限与系统能力

| 权限 / 能力 | 用途说明 | 触发时机与降级策略 |
|---|---|---|
| **系统照片选择器（Photo Picker）** | **首选选图方式**，让用户安全挑选要写入日记的照片 | 无需任何存储权限；Android 11 及以下自动回退到系统文件选择器 `ACTION_OPEN_DOCUMENT` |
| `android.permission.INTERNET` | 仅用于向用户配置的 `base_url` 发送模型推理与连通性测试请求 | 仅在用户点击「生成」或「测试连接」时发起 |
| `android.permission.READ_MEDIA_IMAGES` / `READ_MEDIA_VISUAL_USER_SELECTED` | 可选：仅当用户主动点击「扫描当天照片」时用于查询设备当天拍照记录 | **绝不在启动时弹窗**；支持 Android 14+「仅允许访问部分照片」授权；若拒绝授权，应用给出中文说明并自动降级为无需权限的系统选图器 |

### 4.2 明确永不申请的权限与行为

本应用郑重承诺，**永远不会**申请或使用以下敏感权限与能力：
- 绝不申请读取短信权限（`READ_SMS`）
- 绝不申请读取通话记录权限（`READ_CALL_LOG`）
- 绝不申请通知监听服务（`NotificationListenerService`）
- 绝不申请无障碍服务（`AccessibilityService`）
- 绝不读取剪贴板隐私，绝不收集 IMEI / OAID / Android ID 等设备追踪标识。

---

## 5. 你的数据控制权（删除与清空）

1. **删除单篇日记**：
   - 在日记详情页点击「删除」并确认后，应用会立即删除该篇日记记录，并通过外键级联（`ON DELETE CASCADE`）同步删除关联素材记录与本地缓存文件；**手机系统相册中的原图不会被删除**。
2. **一键删除全部数据**：
   - 在设置页点击「删除全部数据」并二次确认后，应用会在事务内清空所有日记（`diary_entry`）、素材（`source_asset`）、观测者配置（`observer`）、任务（`job`）和 API 配置（`api_config`）记录，彻底销毁 Android Keystore 中保存的用户 API Key 密钥条目与密文，并清理所有本地图片/OCR 临时缓存目录。
3. **删除自定义观测者**：
   - 在观测者管理页删除自定义观测者时，仅软删除该观测者配置并将其关联历史日记的 `observer_id` 置空，已有日记与照片引用完整保留且不触发任何网络请求。
4. **卸载即彻底移除**：
   - 卸载「AI 日记本」后，Android 系统将回收并移除所有应用私有目录中的加密数据库与 Keystore 密钥。
