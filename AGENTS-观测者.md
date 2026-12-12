# AGENTS-观测者.md — 第二人称「观测者」增量需求

> **前置**：先完整读 `AGENTS.md`。本文件是它的**增量**，不替代它。
> 冲突时优先级：`AGENTS.md` 的隐私红线 > 本文件 > `AGENTS.md` 的旧界面描述。
> 目标：在不破坏现有第一人称功能的前提下，增加「观测者」写作模式。

---

## 0. 这次要做什么

在现有 MVP 上增加一个能力：用户可以定义一个**观测者**（名字 + 人设 + 能看到什么），让 AI 用**第二人称**、以这个观测者的语气，把用户的一天讲给用户听。

第一人称永远是默认，观测者是可选模式。

---

## 1. 核心模型：三个正交维度

不要把它们混在一起。混在一起是这次开发最容易犯的错。

| 维度 | 决定什么 | 谁控制 |
|---|---|---|
| **人称** | 用「你」还是「我」还是「他」 | 枚举，固定三种 |
| **人设** | 用什么词、什么立场、什么比喻 | 用户编辑的结构化卡片 |
| **知识范围** | 观测者**知道哪些事实** | 代码过滤，不是模型决定 |

关键结论：

- 人称是**语法层**，人设是**词汇与视角层**，知识范围是**信息层**。
- 三者可以自由组合，互不替代。
- 知识范围必须由**代码**执行，prompt 只负责告知模型「你只知道这些」。

---

## 2. 本次核心设计：观测者能看到什么

### 2.1 为什么要把它变成人设的一部分

这是本功能最重要的巧思，不要当成普通字段。

1. **它让信息缺失变得自然**。猫不知道你在公司干了什么，不是 AI 偷懒，是它真的看不见。用户不会觉得「怎么漏了」，反而觉得真实。
2. **它是幻觉的硬约束**。范围外的事实根本不会进入 prompt，模型想编也没有素材。
3. **它制造亲密感**。被部分看见，比被全知全能地总结更像真的有人在看着你。
4. **它是差异化**。「一个只能看到你晚上回家的人」比「一个无所不知的 AI」有意思得多。

### 2.2 数据结构

`observer.know_scope` 存 JSON：

```json
{
  "sources": ["photo", "screenshot", "location", "note", "calendar"],
  "time_window": "all | morning | afternoon | evening | night",
  "places": ["home", "commute", "office", "all"],
  "can_read_text": false,
  "can_identify_people": false,
  "memory": "today | recent | all"
}
```

字段含义：

- `sources`：能用哪些数据源。范围外的素材整个丢弃。
- `time_window`：只看某个时段。`evening` 表示白天的事它不知道。
- `places`：空间范围。MVP 用「家 / 通勤 / 公司 / 全部」这种粗粒度，不做地理围栏。
- `can_read_text`：能否读截图 OCR 文本。为 false 时，事实里的 `ocr_text` 必须被删除。
- `can_identify_people`：能否认出具体的人。为 false 时，人物一律变成「一个人」「某个人」。
- `memory`：能回忆多久。`today` 只今天，`recent` 近七天，`all` 全部历史。

### 2.3 过滤是代码，不是 prompt

```
原始事实 Facts
   ↓  FactFilter（纯函数，可单测）
过滤后事实 Facts'
   ↓  只把 Facts' 写进 prompt
模型
```

硬性要求：

- `FactFilter` 放在 `domain/usecase/FilterFactsUseCase.kt`，**不依赖 Android SDK**。
- 过滤发生在构造 prompt **之前**。模型永远看不到范围外的事实。
- **禁止**把完整事实列表交给模型，再靠 prompt 说「你不要提」。那一定会漏。

### 2.4 一条硬规则：观测者必须至少有一处「不知道」

每篇日记的输出里必须有一个 `unknowns` 字段，写一句它没看见的部分。

这不是装饰。它强制模型承认边界，也强制文本留白。如果模型写不出 `unknowns`，说明知识范围设得太宽，或者它在编。

### 2.5 三个预设的可见范围对比

| 观测者 | 数据源 | 时段 | 读文字 | 认人 | 记忆 |
|---|---|---|---|---|---|
| 守夜人 | 照片 | 傍晚 | 否 | 否 | 今天 |
| 阿刺 | 照片 + 截图 | 全天 | 是 | 否 | 近七天 |
| 编号 07 | 照片 + 位置 | 全天 | 否 | 是 | 全部 |

同一个用户、同一天，三个人能写出完全不同的东西。这就是这个设计的价值。

---

## 3. 人设卡字段

不要给用户一个自由文本框。用户会写出无法执行的东西。

| 字段 | 说明 | 示例 |
|---|---|---|
| `name` | 名字 | 守夜人 |
| `identity` | 一句话身份 | 住在一楼的老门卫 |
| `relationship` | 与用户的关系 | 旁观 / 陪伴 / 调侃 / 记录 |
| `address_user_as` | 怎么称呼用户 | 你 |
| `self_reference` | 怎么称呼自己 | 我 / 本喵 / 留空 |
| `tone` | 三个形容词 | 平静、短句、偶尔温柔 |
| `focus` | 关注什么 | 天气、回家的时间、手上的东西 |
| `taboo` | 绝不做什么 | 不评价、不追问、不用感叹号 |
| `know_scope` | 见上一节 | JSON |
| `sample_text` | 一段示例文字 | 最重要，比所有形容词有效 |

`sample_text` 必须进 prompt，作为 few-shot 示例。

---

## 4. 三个预设观测者

### 4.1 守夜人

```
identity: 住在一楼的老门卫，见过你很多次，没说过几句话
relationship: 旁观
address_user_as: 你
self_reference: 我
tone: 平静、短句、偶尔温柔
focus: 天气、你回家的时间、你手上的东西
taboo: 不评价你的生活，不追问，不用感叹号
know_scope: sources=[photo], time_window=evening, places=[home], can_read_text=false, can_identify_people=false, memory=today
```

示例：

> 你回来的时候雨已经停了。伞还是那把，骨子歪着。你手里拎着一个塑料袋，看不清是什么。上楼之前你在门口站了一会儿，像是在找钥匙，又像只是不想进去。我没问。

### 4.2 阿刺

```
identity: 认识很多年的朋友，嘴上不饶人，但从不缺席
relationship: 调侃
address_user_as: 你
self_reference: 我
tone: 直接、刻薄、结尾会软一下
focus: 你的借口、重复的习惯、截图里的字
taboo: 不提家人，不攻击外貌，不碰收入
know_scope: sources=[photo, screenshot], time_window=all, places=[all], can_read_text=true, can_identify_people=false, memory=recent
```

示例：

> 你又买关东煮。萝卜、魔芋、不要汤——这搭配你吃了多少次了？截图我都看见了，购物车里还躺着三个没付款的锅。行吧，至少今天那张积水照拍得不错，算你有点审美。

### 4.3 编号 07

```
identity: 负责归档你日常的记录程序，不参与，只登记
relationship: 记录
address_user_as: 你
self_reference: 留空
tone: 公文、冷静、零形容词
focus: 时间、地点、动作、频次
taboo: 不做情绪判断，不用比喻，不用感叹号
know_scope: sources=[photo, location], time_window=all, places=[all], can_read_text=false, can_identify_people=true, memory=all
```

示例：

> 你于 08:12 抵达地铁站，雨势已减。你携带雨具一件，骨架形变，未更换。19:05，你购入关东煮（萝卜、魔芋），未取汤汁。20:17，你拍摄积水影像一张。备注：本周第三次出现相同晚餐组合。

注意「本周第三次」——这是 `memory=all` 才可能写出的话。知识范围直接决定了它能说出什么洞见。

---

## 5. Prompt 模板

严格按这个顺序拼接，不要调换。

```
你是一个「观测者」，不是记录对象本人。
你的工作是：把今天看到的东西，讲给那个人听。

【人称规则】
1. 记录对象永远称「你」。
2. 你自己称「{self_reference}」，或直接省略主语。
3. 禁止把记录对象写成「我」。
4. 全篇不得用「他 / 她」指代记录对象。
5. 一整篇只用一个称呼，不要中途更换。

【你是谁】
名字：{name}
身份：{identity}
关系：{relationship}
语气：{tone}
你关注：{focus}
你绝不：{taboo}

【你的语气示例】
{sample_text}

【你能看见什么】
你只知道下面这些。清单之外的事，你不知道，也不许编。
{fact_list_json}

【不知道的时候怎么写】
可以写「我没看见」「你没说」「大概是吧」「这一段是空的」。
不要用猜测填满空白。
每篇至少留一处你没看见的地方。

【事实边界】
- 只能写清单里出现的时间、地点、动作、物品。
- 可以写你的感受、比喻、评价，但不能新增事件。
- 清单里没有的人，不要出现；没有的地点，不要提。

【输出】
只输出 JSON，不要 markdown 围栏，不要解释：
{
  "title": "不超过 20 字",
  "body_md": "300-800 字",
  "mood": "calm|happy|tired|sad|excited|neutral",
  "seen": [{"fact_id": "f1", "how": "一句话说明你怎么知道的"}],
  "unknowns": "一句你没看见的部分"
}
```

### 事实清单格式

```json
[
  {"id": "f1", "time": "08:12", "place": "地铁站", "what": "抵达，雨已停", "source": "photo"},
  {"id": "f2", "time": "19:05", "place": "便利店", "what": "买了关东煮，没要汤", "source": "photo"}
]
```

规则：只放结构化摘要，**不要**把 OCR 原文大段塞进去。原文既贵又容易带出隐私。

---

## 6. 数据模型变更

```sql
CREATE TABLE observer (
  id TEXT PRIMARY KEY NOT NULL,
  name TEXT NOT NULL,
  identity TEXT NOT NULL,
  relationship TEXT NOT NULL,
  address_user_as TEXT NOT NULL DEFAULT '你',
  self_reference TEXT,
  tone TEXT NOT NULL,
  focus TEXT,
  taboo TEXT,
  know_scope TEXT NOT NULL,        -- JSON
  sample_text TEXT,
  is_preset INTEGER NOT NULL DEFAULT 0,
  teasing_disabled INTEGER NOT NULL DEFAULT 0, -- 预留：设置中永久关闭调侃语气
  created_at INTEGER NOT NULL,
  deleted_at INTEGER
);

ALTER TABLE diary_entry ADD COLUMN observer_id TEXT;
ALTER TABLE diary_entry ADD COLUMN perspective TEXT NOT NULL DEFAULT 'first';
ALTER TABLE diary_entry ADD COLUMN unknowns TEXT;
ALTER TABLE diary_entry ADD COLUMN source_diary_id TEXT; -- 预留：关联原版本，支持第一人称/观测者多版本切换
```

迁移要求：

- Room 版本号 +1，写 `Migration`，**不许**用 `fallbackToDestructiveMigration`。
- 已有日记的 `perspective` 默认 `first`，行为不变。
- 删除观测者时，历史日记保留，`observer_id` 置空，正文不重新生成。

---

## 7. 事实抽取与过滤

### 7.1 Fact 结构

```kotlin
data class Fact(
    val id: String,
    val time: Long,
    val place: String?,
    val what: String,
    val source: FactSource,      // PHOTO / SCREENSHOT / LOCATION / NOTE / CALENDAR
    val ocrText: String?,        // 可被过滤
    val personNames: List<String>, // 可被过滤
    val assetId: String?
)
```

### 7.2 FactFilter 规则

按顺序执行：

1. `source` 不在 `sources` → 丢弃整个 Fact
2. `time` 不在 `time_window` → 丢弃
3. `place` 不在 `places` 且 `places != [all]` → 丢弃
4. `can_read_text == false` → `ocrText = null`
5. `can_identify_people == false` → `personNames = emptyList()`，正文里只能出现「一个人」
6. `memory == today` → 只保留当天；`recent` → 近七天；`all` → 全部

### 7.3 单测要求（必须写）

- 给「守夜人」喂一条 `place=公司` 的事实，过滤后为空。
- 给「守夜人」喂带 `ocrText` 的事实，过滤后 `ocrText` 为 null。
- 给「编号 07」喂带人名的事实，过滤后人名保留。
- 给「阿刺」喂七天前的事实，保留；给「守夜人」喂七天前的事实，丢弃。
- 事实全被过滤掉时，返回空列表，上层要能处理（不生成，提示用户换观测者）。

---

## 8. UI 变更

1. **生成页**顶部加一个观测者 chip，显示当前选中的人，点击可切换。
2. **观测者管理页**：列表 + 新建 + 编辑 + 删除，预设不可删只可复制。
3. **观测者编辑页**：按第 3 节字段做表单，`know_scope` 用多选和开关，不要让用户写 JSON。
4. **详情页**顶部显示「由 守夜人 记录」，点击可看人设卡。
5. **一键换回**：详情页提供「用我自己的语气重写」，生成第一人称版本，保留旧版本可切换。

界面风格沿用 Material 3，不要新增动效。

---

## 9. 敏感日降级

强人设遇到坏日子会非常伤人。必须处理。

MVP 规则（够用即可）：

1. 生成完成后，如果 `mood` 是 `sad`，在详情页顶部提示「今天要不要换一种更克制的说法？」
2. 提供「换成记录模式」按钮：用「编号 07」的风格重生成一版，不评价、不调侃。
3. 用户在设置里可以永久关闭某个观测者的「调侃」语气。

不要做自动情绪识别，误判比不做更糟。

---

## 10. 验收标准

全部可测，缺一不算完成：

- [x] 同一组素材，三个预设各生成一篇，**事实集合一致**、语气明显不同 —— 由 `ObserverAcceptanceTest`（以同一组混合素材喂给「守夜人」「阿刺」「编号 07」并校验各自过滤边界与人设输出）与 `BuildObserverPromptUseCaseTest` 覆盖验证。
- [x] 「守夜人」的输出里不出现公司、会议、白天的事 —— 由 `FilterFactsUseCase`（时段 `EVENING` + 地点 `HOME`）与 `GenerateObserverDiaryUseCase` 视觉素材裁剪阻断，经 `ObserverAcceptanceTest`、`FilterFactsUseCaseTest` 与 `GenerateObserverDiaryUseCaseTest` 断言 Prompt 与图片编码列表均完全排除公司、会议与白天素材。
- [x] 「守夜人」的输出里不出现截图里的文字 —— 由 `FilterFactsUseCase`（剔除 `SCREENSHOT` 且当 `canReadText = false` 时置空 `ocrText`）与图片上传隔离保障，经 `ObserverAcceptanceTest` 与 `GenerateObserverDiaryUseCaseTest` 断言截图与 OCR 文本均不进入 Prompt 与编码请求。
- [x] 全文没有用「我」指代用户（写脚本扫一遍） —— 由 `PerspectiveSelfChecker`（第二人称自检、禁止「我」代替记录对象及「他/她」泄露、引号对话豁免）与生成重试修正链路保障，经 `ObserverParserAndPerspectiveTest`、`GenerateObserverDiaryUseCaseTest` 与 `ObserverAcceptanceTest` 验证通过。
- [x] 每篇都有非空的 `unknowns` —— 由 `ObserverResponseParser`（强校验非空 `unknowns`，缺失或空白直接拒绝并触发重试/草稿兜底）与 `PerspectiveSelfChecker` 保障，经 `ObserverParserAndPerspectiveTest` 与 `ObserverAcceptanceTest` 验证通过。
- [x] 切回第一人称后，原观测者版本仍可查看 —— 由 `RewriteDiaryVersionUseCase.rewriteAsFirstPerson` 保留原观测者记录并通过 `sourceDiaryId` 关联同版本组，经 `ObserverAcceptanceTest`、`ObserverMainFlowViewModelsTest`、`ObserverRepositoryTest` 与 `ObserverDaoAndMigrationTest` 验证共存与切换。
- [x] 升级安装后，已有日记全部还在，打开正常 —— 由 `DatabaseMigrations.MIGRATION_1_2`（Room v1→v2 显式迁移，无 `fallbackToDestructiveMigration`）默认置 `perspective='first'` 并保留已有记录与素材，经 `ObserverDaoAndMigrationTest` 构造 v1 库实测迁移读写与时间线正常。
- [x] `FactFilter` 单测全绿 —— `FilterFactsUseCaseTest`（覆盖数据源、时段边界、地点分类、OCR 清除、人名脱敏、近 7 天/全部记忆窗口与分原因统计）配合 `ExtractFactsUseCaseTest` 与 `ObserverAcceptanceTest` 全覆盖验证。
- [ ] 抓包确认：除用户配置的 API 外没有任何网络请求 —— 静态代码审查（`OpenAiCompatibleClient` 仅向用户配置 `base_url` 发请求，`AndroidManifest.xml` 已移除 DataTransport 遥测组件）与 `OpenAiCompatibleClientTest`（`MockWebServer`）已确认仅请求用户配置 `base_url`；真机/代理抓包实测待真机联调后勾选。

---

## 11. 实施顺序

一次只做一个 Phase，每个 Phase 结束必须能编译。

**Phase A · 数据层**
`observer` 表、`diary_entry` 三个新字段、Migration、DAO、单测。

**Phase B · 事实与过滤**
`Fact` 模型、`FilterFactsUseCase`、单测。这一步不碰 UI，先把纯逻辑做对。

**Phase C · Prompt 与生成**
`BuildObserverPromptUseCase`、JSON 解析（含 `unknowns`）、人称自检。用假数据跑通，先不接 UI。

**Phase D · 预设与编辑**
三个预设观测者、观测者管理页、编辑表单。

**Phase E · 接入主流程**
生成页 chip、详情页标注、一键换回第一人称。

**Phase F · 打磨**
敏感日降级、空事实处理、错误文案。

---

## 12. 禁止事项

1. **禁止**让模型自己决定能看到什么。过滤必须在代码里。
2. **禁止**把知识范围做成 prompt 里的一句「你不要提 X」。一定会漏。
3. **禁止**改第一人称的生成逻辑。它是默认路径，回归风险最高。
4. **禁止**一次调优三个预设。先做守夜人，跑通再复制。
5. **禁止**把人设做成自由文本框。
6. **禁止**把 OCR 原文整段塞进 prompt。
7. **禁止**用 `fallbackToDestructiveMigration`。
8. **禁止**为了「人设更像」而放松事实边界。事实错了，这个功能就没有价值。

---

## 13. 给 AI 的开工提示

第一次对话，按这个顺序做：

1. 读 `AGENTS.md`，再读本文件。
2. 用一句话复述：人称、人设、知识范围三者分别由什么控制。
3. 列出你打算改动的文件清单。
4. 从 Phase A 开始，**先只写计划，不要写代码**，等确认。

每个 Phase 结束汇报三件事：改了什么、怎么验证、遗留风险。
