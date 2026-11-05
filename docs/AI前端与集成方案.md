# AI 能力服务的前端方案与主系统集成评估

> 评估对象：AI 能力服务（`ai-backend`，Java，独立部署，默认 8100）的**前端形态**与**与主系统的集成方式**。
> 结论先行：**不单独做一套 React 前端**——把它作为主系统前端的一个菜单 + 一个全局悬浮入口，
> AI 服务保持**纯后端**（现有的 `static/index.html` 调试页随之上移/退役）。
> 理由与落地步骤见下。

---

## 1. 需求（要达成的四件事）

| # | 需求 | 说明 |
| --- | --- | --- |
| ① | **知识库后台面板** | 看文档库、解析/索引任务与失败、检索调试（召回 + 精排分数）、后续的评测集与指标 |
| ② | **附件 → 向量化** | 主系统上传附件后**后台自动解析入库**；附件列表要能看到"是否已可检索" |
| ③ | **全局悬浮 AI 图标** | 任意页面右下角一个小图标，点开对话框，随时提问 |
| ④ | **基于知识库 + 业务数据的问答** | 既要能引用附件原文（带出处页码），也要能回答"这个项目预算多少 / 已付多少"这类结构化问题 |

---

## 2. 三条路线对比

| 路线 | 做法 | 优点 | 缺点 | 结论 |
| --- | --- | --- | --- | --- |
| **A. 独立 React 前端** | 给 `ai-backend` 单建一个 Vite 工程，单独部署 | AI 侧完全自治、可独立发版 | ① 第二套构建链与依赖（又一个 node_modules、又一份 nginx）；② **鉴权要重做一套**（主系统已有 JWT/角色）；③ 附件预览、上传队列、antd 主题、markdown 渲染这些**主系统里已经写好的组件全部用不上**；④ 用户要跨两个系统登录 | ❌ 不推荐（成本最高、收益只有"解耦"这个名义） |
| **B. 并入主系统前端（菜单 + 全局悬浮）** ✅ | AI 只提供 API；主系统前端加一个菜单页（知识库面板）+ 一个全局悬浮对话入口 | 复用 React18 + antd5 + 现有鉴权/路由/请求封装/附件预览/上传队列；**一次部署**；用户一个系统里完成全部操作；问答入口贴着业务上下文（在项目详情页提问默认就限定该项目） | 主系统前端体积略增；AI 相关 UI 与主系统同版本发布（前端耦合，但后端仍独立） | ✅ **推荐** |
| **C. 混合** | 用户侧入口并入主系统（菜单 + 悬浮），仅保留 AI 服务自带的单页调试页供运维排障 | 兼顾"用户零切换"与"运维可独立排查" | 多维护一个调试页（但本来就存在，且零成本） | ✅ 作为 B 的补充（把 `static/index.html` 明确降级为**运维调试页**，不再加功能） |

**为什么不是 A**：本项目里 AI 的**用户可见面**其实只有三块（知识库面板、附件状态、对话窗），
而这三块需要的基建（antd 表格/抽屉、上传队列与进度、附件预览按页打开、JWT 与角色、统一错误提示）
**主系统前端全都有**。独立前端等于把这些重写一遍，还会引入"两套登录态"。

---

## 3. 推荐方案（B + C）的界面设计

### 3.1 主导航新增一项

| 菜单 | 谁可见 | 页面内容（页签） |
| --- | --- | --- |
| **AI 与知识库** `/ai` | 管理员 + 项目经理（`ADMIN`/`MANAGER`） | ① **文档库**：已入库文档列表（文件名/来源项目/页数/切片数/解析时间/状态），可搜索、删除、重新解析、查看解析结果（复用附件预览组件）<br>② **任务队列**：解析任务（排队/进行中/完成/失败 + 失败原因），支持取消/重试——**复用主系统既有的上传任务中心交互**<br>③ **解析流水线**（P0-β，`code-1.3`）：RAG 任务流视图——**进行中/历史两段** + "只看失败" + 失败行红底 + 页签**进行中角标**；行内「详情」打开任务流抽屉（五段阶段条 `PARSE→CLEAN→CHUNK→EMBED→INDEX` + 阶段卡片 + 产物抽屉）+ 顶部轻量质量看板；数据源是**用户侧**入口 `GET /api/ai/runs`、`GET /api/ai/runs/{run_id}/pipeline`（`code-1.4` 起；与 §9 #11/#12 的**服务间**前缀 `/api/ai/pipeline/**` 同形状、同字段，但只认用户 JWT——见 §12），**不改**上面的「任务队列」（两者读的是两套契约，理由见 [`RAG流水线设计与并发管理.md`](RAG流水线设计与并发管理.md) §4.9）<br>④ **检索调试**：输入问题 → 显示"召回候选 → 融合 → 精排前后分数"，用来判断"答不出来"是解析问题还是检索问题<br>⑤ **服务自检**：`/health`（网关连通、OCR/向量化/重排是否可用、当前 `VEC_BACKEND`）<br>⑥ **评测与指标**（P2）：recall@5 / MRR / 引用准确率 / 数字幻觉率 |

### 3.2 全局悬浮 AI 图标（任何页面可用）

- 挂在 `layout/MainLayout.tsx`（与左侧菜单同级），右下角固定小图标；点击打开右侧 `Drawer`（不打断当前操作）。
- **上下文感知**：在项目详情页打开时，作用域默认 = 该项目；其他页面默认 = 全部可访问范围，并在窗口顶部显式显示"当前范围：XX 项目（可切换）"。
- 对话窗要素：消息流（markdown 渲染，复用现有依赖）、**答案里的出处可点击**（`[P1]` → 直接打开该附件在第 1 页的预览）、"依据/未找到"分区展示、`👍/👎 + 纠错`（P2，用于攒评测集）。
- 明确提示：涉及**结构化数据**的问题（预算/付款/统计）由"受控查询工具"回答，并标注"来自系统数据"；涉及**文档内容**的问题必须给出处页码；查不到就写"未找到"，不允许猜。

### 3.3 附件页的融合（需求 ②）

- 附件列表/附件中心每个附件增加一列/标签：**未解析 ｜ 解析中（进度）｜ 已可检索 ｜ 解析失败（原因 + 重试）**。
- 上传成功后**自动**触发解析（可配置开关）；失败不阻塞上传本身。
- 解析产物（文本、切片、向量）**只存在 AI 服务侧**，主系统只存"状态 + doc_id"（符合"知识服务只存可重建物、主系统是唯一事实源"的既有边界）。

---

## 4. 集成接口与边界（后端要做的事）

### 4.1 数据与控制流

```
主系统前端 ──(1)上传附件──▶ 主系统后端 ──(2)存存储(local/OBS)+附件记录
                                   │
                                   └─(3)POST /documents(multipart 或 OBS 预签名 URL)──▶ AI 服务
                                                                                    │
主系统前端 ──(4)轮询任务状态──▶ 主系统后端 ──(5)GET /upload-tasks/{id}──────────────▶ AI 服务
                                   │
                                   └─(6)回写 attachment.ai_index_status / 任务表(V13)
主系统前端 ──(7)提问──▶ 主系统后端 ──(8)权限校验 + 作用域解析──▶ POST /chat(doc_ids/项目范围)
                                                                │
主系统前端 ◀──(9)答案 + 出处 ◀── 主系统后端 ◀────────────────────┘
```

**四条必须定死的边界**（与《知识库实施方案与路线》一致）：

1. **AI 服务不直连主系统数据库**：结构化问题一律通过主系统的受控查询接口（P2 的工具），否则权限、口径、审计全部失控；
2. **主系统是唯一事实源**：AI 服务只存切片/向量/OCR 中间产物（可重建）；
3. **权限在主系统收口**：每次问答由主系统解析出**允许的 `doc_ids`/项目范围**再传给 AI 服务，AI 服务不做权限判断；
4. **文件归属主系统**：AI 服务要么收 multipart，要么用**有时效的预签名 URL** 拉取，不长期保存原始附件。

### 4.2 主系统后端要新增的东西

| 项 | 内容 |
| --- | --- |
| 迁移 **V13** | `attachment_ai_task`（task_id/doc_id/状态/进度/失败原因/时间）、`attachment` 加 `ai_index_status`；`ai_ask_log`（问答留痕：谁、何时、问什么、引用哪些附件、耗时）——**这是审计场景的硬要求** |
| `AiServiceClient` | 轻量 HTTP 客户端（`RestClient`），基址 `AI_SERVICE_BASE_URL`（内网，如 `http://pm-ai-backend:8100`），带**服务间令牌**（共享 `JWT_SECRET` 或单独的 `AI_SERVICE_TOKEN`） |
| 接口 | `POST /api/attachments/{id}/ai-parse`（触发解析）、`GET /api/ai/tasks`、`DELETE /api/ai/tasks/{id}`、`POST /api/ai/chat`（**代理 + 权限 + 留痕**）、`GET /api/ai/documents`、`GET /api/ai/health`、`GET /api/ai/retrieval-debug` |
| 审计 | 问答与解析动作写入 `operate_log`（沿用现有留痕机制） |

### 4.3 部署与鉴权

- **同源**：前端只调**主系统后端**的 `/api/ai/*`（nginx 里已有的 `location /api/ → pm-backend:8080` 无需改动）。
  **不加** `location /ai-api/ → pm-ai-backend:8100` 这条反代——那会让浏览器**绕过主系统的权限解析**直接够到 AI 服务，
  与下面第 3 条边界自相矛盾（2026-09-20 修正：原文写作"前端只调 `/ai-api/*`"是错的）。AI 服务的 8100
  **只在内网可达**，仅被主系统后端调用。
- **鉴权**：主系统后端持有服务间令牌调用 AI 服务（`AI_SERVICE_TOKEN`，与用户 JWT 分离）；**浏览器永远不直连 AI 服务**。
- **AI 服务侧的 `/v1` 前缀**：按路线图加版本前缀（`/v1/documents`、`/v1/chat`…），给未来留出契约演进空间。

---

## 5. 分期与工作量（建议顺序）

| 阶段 | 范围 | 交付 | 估计 |
| --- | --- | --- | --- |
| **P0 打通入口** | 主系统代理 + V13（任务表/状态列）+ 附件页状态标签与自动触发 + **全局悬浮对话窗**（引用附件原文、带出处页码、未找到如实说） | 需求 ②③④（文档问答部分）可用 | **3~5 人日** |
| **P1 知识库面板** | `/ai` 菜单页：文档库 / 任务队列 / 检索调试 / 服务自检 + 问答留痕落库 | 需求 ① 可用；运维可自查"答不出来是谁的问题" | **2~3 人日** |
| **P2 结构化问答与质量** | 受控查询工具（预算/付款/统计）+ 指标口径层 + 评测集与 👍/👎 反馈闭环 | 需求 ④ 的"业务数据"部分；质量可量化 | **5~8 人日**（并依赖 OpenSearch 落地） |
| **P3 可选** | Agentic RAG（渐进式检索）、GraphRAG 评估、父块上卷、权限级过滤 | 按需 | 按需 |

> **依赖**：P2 的"业务数据问答"必须等主系统的受控查询接口就绪；检索质量的上限取决于 OpenSearch + 评测集。
> **前置**：AI 服务的 `/v1` 版本前缀与 JWT 共享密钥要先定（属 P0）。

---

## 6. 风险与对策

| 风险 | 影响 | 对策 |
| --- | --- | --- |
| AI 服务不可用（平台网关/服务本身） | 解析与问答直接失败 | 主系统**不降级**：附件页显示"AI 服务不可用"、问答给明确错误；**不让用户以为"没找到"**（这正是删掉本地兜底引擎的同一条理由） |
| 作用域/权限泄漏 | 看到不该看的项目文档 | 权限**只在主系统**判定；AI 服务只接受 `doc_ids`；问答留痕可追溯 |
| 解析成本与耗时 | 大附件拖慢上传体验 | 上传与解析**解耦**（上传立即返回、解析异步 + 进度），失败可重试 |
| OpenSearch 未部署 | 检索仍是进程内余弦，规模受限 | P0/P1 用 `local` 即可（几万切片够用）；P2 前完成集群与适配层实测 |
| 前端与 AI 服务版本错配 | 接口变更导致页面报错 | `/v1` 前缀 + 主系统后端做适配层（前端只认主系统契约，不认 AI 原始契约） |
| 双套问答入口（悬浮 + 菜单）语义重叠 | 用户困惑 | 悬浮窗=随手问（带当前页面上下文）；`/ai` 页=管理与调试；两者共用同一套对话组件 |

---

## 7. 与既有文档的关系

- 三层边界与四层架构、P0~P4 路线：见 [`../ai-backend/docs/知识库实施方案与路线.md`](../ai-backend/docs/知识库实施方案与路线.md)（本文只做**前端形态与集成方式**的取舍与落地清单）；
- AI 服务现有接口与契约：见 [`../ai-backend/docs/迁移方案与对照表.md`](../ai-backend/docs/迁移方案与对照表.md) §3；
- 验收标准（语言无关）与当前实测数字：见 [`附件智能处理-验收标准与现状.md`](附件智能处理-验收标准与现状.md)；
- 本文**不改**任何既定边界，只是把"问答入口并入主系统前端"这条既有结论**展开成可施工的方案**。

---

## 8. 追加决策与答复（2026-09-20）

### 8.1 没有 OpenSearch，现在这条路能通吗？——**能，已经通了**

`VEC_BACKEND=local`（进程内余弦 + `work/vectors/<docId>.json` 缓存）**不是占位实现**，它是可用的检索后端：

| 环节 | 现状 |
| --- | --- |
| 上传附件 → 解析（平台 OCR / 文本层）→ 切片 → 向量化（4096 维） | ✅ 已实测（Java 版，真实内网网关） |
| 混合检索（向量召回 + 关键词召回 → 融合 → Reranker 精排）→ 带出处页码的答案 | ✅ 已实测：`/chat` 10.27s，工具轨迹 `search_documents×2 → read_page`，金额给出并主动存疑、查不到如实说"未找到" |
| 单元测试 | ✅ 81 用例全绿（含"向量不可用降级关键词并写 note"） |

**规模边界**：`local` 后端适合**几万切片**（当前项目是百级附件、千级切片，余量充足）；
OpenSearch 解决的是**十万级以上 + 并发 + 元数据过滤**，那是**规模问题、不是功能前提**。
→ **接入不必等 OpenSearch**：P0（主系统代理 + 附件状态 + 悬浮问答）现在就能做；集群上线后只切一个环境变量
（适配层已接线、未实测，切换前按 `ai-backend/docs/迁移方案与对照表.md` §5 四步验证）。

### 8.2 问答模块访问主系统表数据：**走内部 HTTP RPC（受控查询接口），不用 MCP**

| 方案 | 评价 |
| --- | --- |
| **主系统内部 RPC（采用）** | 主系统已有 JWT/角色/字典/统计口径/审计，**查询必须在它那里收口**；AI 服务与主系统同内网、已是 HTTP 依赖，新增一条契约成本最低；权限、口径、留痕三件事都能天然落位 |
| MCP（暂不采用） | 价值在"**多个异构 AI 客户端**共用同一批工具"；当前只有一个消费方，引入 MCP server/注册/传输只会多一个组件。等真出现多入口（如另一个 Agent/工作流）再把这批 RPC 包一层 MCP —— **不返工**，因为工具定义本来就在主系统侧 |

**渠道定义（定死，避免以后各写各的）**：

1. 主系统暴露 `/api/ai/query/*`（如 `projects` / `contracts` / `payments` / `stats` 四类），
   **只接受结构化参数**（项目 id、年度、类型、聚合方式、分页），**不接受 SQL、表达式或字段名自由拼接**；
2. 返回统一结构：`{data, unit, 口径说明, data_time, scope}` —— 让模型能解释"这个数字是什么口径、什么时候的数据"；
3. AI 服务侧把它包装成**工具**（与 `search_documents` / `read_page` / `calculate` 同一层），
   提示词明确："**结构化问题必须走这些工具，不得自行推算或估算**"；
   ⚠️ **模型侧只暴露 1 个工具** `query_business_data(entity, filters)`，`entity ∈ {projects, contracts, payments, stats}`
   —— 4 个 RPC 不变，但"一个实体一个工具"会让工具数膨胀到 7 个、拉低选择准确率与提示词缓存命中率。
   依据与取舍见 [`AI工具集与检索编排评估.md`](AI工具集与检索编排评估.md)；
4. 每次调用写 `ai_ask_log` + `operate_log`（谁、何时、问什么、查了哪些数据、答了什么）；
5. **三条禁止**：AI 服务直连数据库 ❌ ／ 把主系统库连接串交给 AI 服务 ❌ ／ 让模型生成 SQL（NL2SQL）❌
   —— 审计场景不可控、难复核、有注入与性能风险。

### 8.3 AI 前端设计：参考成熟做法，但只做**最小可用集**

| 场景 | 成熟产品常见做法（可参考） | **本项目采用** | 明确不做（避免冗余） |
| --- | --- | --- | --- |
| 知识库后台 | Dify / RAGFlow / FastGPT 一类：文档列表（状态·切片数·解析时间）+ **检索测试**（输入 query → 命中片段与分数）+ 重新解析/删除 | ✅ 全部采用；检索测试尤其重要（用来定位"答不出来"是解析问题还是检索问题） | 切片在线编辑、可视化流程编排、模型/提示词市场、标注工作台 |
| 问答窗 | Copilot / ChatGPT 一类：右侧栏或抽屉、消息流、**引用可点击跳原文**、工具过程可折叠、复制/重新生成/停止 | ✅ 采用（引用可点击到"附件第 N 页"是本项目最能建立信任的一点） | 多模型切换、插件市场、语音、图片生成 |
| 悬浮入口 | Intercom / Crisp 客服气泡、Copilot 侧栏 | ✅ 右下角小图标 → 右侧抽屉（不打断当前操作） | 主动弹窗式推送、营销文案 |
| 会话管理 | 侧栏多会话历史、重命名/删除 | 🕐 **P2 可选**（先做单会话 + 清空，避免一上来就写一堆状态管理） | 会话分享/协作编辑 |
| 反馈闭环 | 👍/👎 + 纠错进评测集 | 🕐 **P2 采用**（审计场景价值最高的一环：错误答案是最宝贵的评测数据） | 精细标注体系 |
| 范围/权限提示 | 顶部显式显示"当前范围"，可切换 | ✅ **必须**（安全相关，不可省；默认跟着当前页面：项目详情页=该项目） | —— |

> 一句话原则：**这一版只做"能问、能查出处、能知道可不可用、能反馈"四件事**；
> 编排、插件、多模型那些属于"看起来专业、实际增加维护面"的功能，一律不做。

### 8.4 `ai-backend/static/index.html` 的处置：**前端落地后删除**

它是 Python 时代留下的单页调试页（811 行 + vendored `marked.min.js`）。等主系统的 `/ai` 面板与悬浮问答落地后，
它提供的查看/上传/问答能力被完全覆盖，**保留只会形成两套 UI 各自演进**。

- 过渡期：**冻结**（不再加任何功能），仅在排障时使用；
- 删除时机：P0 + P1 验收通过后，随一次清理提交删除 `ai-backend/static/` 整个目录，
  并同步移除 `ai-backend/Dockerfile` 里的 `COPY static/` 与 `README` 中的相关段落（已登记为待办）。

### 8.5 本轮已执行的决策（对应负责人指示）

| 决策 | 执行 |
| --- | --- |
| 开发机脚本转 Windows 原生 | `scripts/make-release.sh`、`dev-reload.sh`、`db-sql.sh` → `.ps1`（删除 `.sh`，避免两套漂移）；当时服务器升级脚本 `pm-upgrade.sh` 保持 `.sh`（它只在 Linux 服务器上跑）——**该脚本已于 v3.6.3 被统一的 `scripts/pm.sh` 取代**（见部署手册 §0.4/§4） |
| 本机配置移出仓库树 | `local/export`（数据库导出、`口令与配置清单.md`、SSH 公钥）→ **`E:\env\pm-local\export`**；仓库内 `local/` 只留两个本机启动助手（已 gitignore） |
| 接入不必等 OpenSearch | 见 §8.1：`VEC_BACKEND=local` 即可打通全链路，P0 现在可开工 |
| 数据访问渠道 | 见 §8.2：主系统受控查询 RPC + 工具化，不用 MCP、不直连库、不生成 SQL |

---

## 9. P0 接口契约（**冻结**：前端与主系统后端各按此实现，不再各自发明）

统一的响应信封沿用主系统既有约定（`{code, message, data}`，成功 `code=0`，前端 `api.get<T>()` 已自动解包到 `data`）；
路径前缀一律 `/api/ai`，**前端不认 AI 服务的原始契约**（AI 服务字段变了只改主系统适配层）。
字段命名：**camelCase**（与主系统既有接口一致）。时间：`yyyy-MM-dd HH:mm:ss`。

| # | 方法与路径 | 入参 | 返回 `data` | 权限 |
| --- | --- | --- | --- | --- |
| 1 | `GET /api/ai/health` | — | `{available, aiServiceBaseUrl, vectorBackend, platformReachable, models:{chat,ocr,embedding,reranker}, documentCount, pendingTaskCount, checkedAt, message}` | 登录 |
| 2 | `GET /api/ai/documents` | `keyword, projectId, page=1, size=20` | `{total, records:[{docId, filename, projectId, projectName, attachmentId, pageCount, chunkCount, sizeBytes, indexedAt, indexStatus, error}]}` | 登录（按可访问项目过滤） |
| 3 | `DELETE /api/ai/documents/{docId}` | — | `{docId, deleted}` | ADMIN/MANAGER |
| 4 | `GET /api/ai/tasks` | `status, projectId, page=1, size=20` | `{total, records:[{taskId, attachmentId, filename, projectId, projectName, status, progress, docId, error, createdAt, updatedAt}]}` | 登录 |
| 5 | `GET /api/ai/tasks/{taskId}` | — | 同上单条 | 登录 |
| 6 | `POST /api/ai/tasks/{taskId}/retry` | — | `{taskId}` | ADMIN/MANAGER |
| 7 | `POST /api/ai/attachments/{attachmentId}/parse` | — | `{taskId, docId}` | ADMIN/MANAGER |
| 8 | `GET /api/ai/attachments/status` | `attachmentIds=1,2,3`（逗号分隔，上限 200） | `[{attachmentId, indexStatus, progress, docId, error}]` | 登录 |
| 9 | `POST /api/ai/chat` | `{question, projectId?, attachmentIds?, conversationId?, topK?}` | `{conversationId, answer, citations:[{index, docId, attachmentId, filename, pageNo, snippet, score}], systemData:[{label,value,unit,caliber,dataTime,scope}], toolTrace:[{name,summary,elapsedMs,hitCount}], degraded, notice, elapsedMs, logId}` | 登录（**作用域在主系统解析**） |
| 10 | `GET /api/ai/ask-logs` | `page, size, userId, from, to` | `{total, records:[{logId, userId, userName, question, projectId, attachmentIds, answerDigest, citedCount, elapsedMs, degraded, createdAt}]}` | ADMIN（P1 使用） |
| 11 | `GET /api/ai/pipeline/runs` | `attachment_id, status, page, size` | `{total, page, size, records:[{run_id, attachment_id, filename?, status, task_type, priority, stage_key?, stage?, stage_done, stage_total, elapsed_ms, error_msg, created_at, updated_at}]}` | **AI 服务令牌**（`X-AI-Service-Token`；服务间读取/对账用） |
| 12 | `GET /api/ai/pipeline/runs/{run_id}` | — | 任务字段 + `stages:[{stage_key, stage_name, seq, status, display_status, stale, elapsed_ms, item_count, item_failed, counters, input_digest, output_digest, error_msg, attempts, started_at, finished_at}]` + `artifacts:[{artifact_type, artifact_rev, content, object_key, char_count, sha1, item_count, created_at}]` + `events:[{stage_key, from_status, to_status, reason, operator, created_at}]` + 可选 `projection_note` | **AI 服务令牌**（同上） |

> **#11/#12 的字段命名例外（P0-β，`code-1.2`/`code-1.4`）**：本表 #1~#10 是 **camelCase**；流水线两接口按
> [`RAG流水线设计与并发管理.md`](RAG流水线设计与并发管理.md) §4.3 的 DDL 与 §4.9 的任务冻结口径用 **snake_case**（`run_id`/`stage_done`/…），
> **并同时给出 camelCase 别名**（后端 `PipelineVo` 统一补），前端两种写法都能读。
> 清单只给**表头**（不含 `stages`/`artifacts`）：打开任务流抽屉时**必须按 `run_id` 再取一次全量**（§4.9.2⑥）。
> 本轮后端**未提供**流水线级重试/取消端点，前端**只读展示**（待接位置见 `src/api/ai.ts` 末尾注释）。
>
> ⚠️ **浏览器要调的是"用户侧同形状入口"**（`code-1.4` 落地，详见下面 §12）：
> `GET /api/ai/pipeline/**` 的前缀只认 `X-AI-Service-Token`（契约要求"用户 JWT 不能调该前缀"），
> 所以前端把两处 path 换成 **`/api/ai/runs`** 与 **`/api/ai/runs/{run_id}/pipeline`** 即可，
> **查询参数、响应字段、分页信封完全一致**（`run_id` 也是原样拿去用）。
> 受影响位置：`frontend/src/api/ai.ts` 的 `pipelineRuns`（第 183 行）与 `pipelineRunDetail`（第 202 行）。

**枚举取值（定死，前端直接映射中文标签）**：

| 字段 | 取值 | 中文标签 |
| --- | --- | --- |
| `indexStatus`（文档/附件） | `NOT_PARSED` / `PARSING` / `READY` / `FAILED` | 未解析 ｜ 解析中 ｜ 已可检索 ｜ 解析失败 |
| 任务 `status` | `QUEUED` / `RUNNING` / `DONE` / `FAILED` | 排队中 ｜ 解析中 ｜ 已完成 ｜ 失败 |
| 流水线 `status`（#11/#12，任务与阶段同枚举） | `PENDING` / `RUNNING` / `DONE` / `PARTIAL` / `SKIPPED` / `FAILED` / `CANCELLED` / `DEAD` | 排队中 ｜ 进行中 ｜ 已完成 ｜ **部分成功** ｜ 已跳过 ｜ 失败 ｜ 已取消 ｜ 死信（**`PARTIAL` 必须与 `DONE` 视觉区分**：橙色而非绿色；`DEAD` 用深红区别于 `FAILED`） |
| 流水线阶段 `stage_key` | `PARSE` / `CLEAN` / `CHUNK` / `EMBED` / `INDEX`（`RETRIEVE`/`GENERATE` 属问答链路，任务流视图折叠展示） | 识别 ｜ 清洗 ｜ 切分 ｜ 向量化 ｜ 入库 |
| `vectorBackend` | `local` / `opensearch` | 进程内向量 ｜ OpenSearch |

**P0 只实现 #1~#9**；`systemData` 在 P0 恒为 `[]`（受控查询工具属 P2）；#10 随 P1 的留痕页一起做。
**AI 服务不可用时的行为**（不许含糊）：`#1` 返回 `available=false` + 中文原因；
`#9` 直接返回业务错误（`code≠0`，message 明确写"AI 服务不可用"），**不允许降级成"未找到"**。

**引用里的 `attachmentId` 由主系统补齐**（AI 服务只认 `doc_id`，它不持有附件语义）：主系统按 `doc_id → attachmentId`
（`attachment.ai_doc_id` / `attachment_ai_task`）回填；映射不到（如文档已删）时为 `null`，前端据此**把该条引用显示为
"文件名 第 N 页（附件已删除）"而不是做成可点击链接**。补充原因：`citations` 是前端"点一下跳到第 N 页"的唯一依据，
若只给 `doc_id`，前端还得再查一次文档列表做映射——那是把主系统的知识漏给前端，不如在主系统一次补齐。

---

## 10. 前端工程规范（AI 模块落地时遵守）

| 项 | 规定 |
| --- | --- |
| 目录 | 页面 `src/pages/ai/*`（`AiPage.tsx` + 各页签子组件，如 `PipelineTab.tsx`）；对话组件 `src/components/ai/*`（**悬浮窗与 `/ai` 页共用**，不许写两份）；任务流与溯源抽屉在 `src/components/ai/PipelineFlowDrawer.tsx` / `PipelineArtifactDrawer.tsx` / `PipelineQualityBoard.tsx` / `CitationTraceDrawer.tsx`，轮询与展示工具在 `useVisiblePolling.ts` / `pipelineFormat.ts`；接口 `src/api/ai.ts`；类型 `src/types/ai.ts` |
| 请求 | 只用 `@/api/http` 的 `api.get/post/put/del/upload`（自动带 token、自动解包 `data`、错误已统一 toast）；**不引 axios 实例**、不手写 fetch |
| 类型 | 契约字段在 `src/types/ai.ts` 里与 §9 一一对应；枚举用字符串字面量联合类型 + 中文标签映射表（同 `tagDict` 的做法） |
| 依赖 | **不新增 npm 依赖**：markdown 用既有 `react-markdown`，高亮/滚动/图标用 antd 与 `@ant-design/icons`，日期用既有 `dayjs` |
| 权限 | 菜单与按钮用 `useAuth()` 的 `user.role` 判定（`ADMIN`/`MANAGER`/`VIEWER`）；**前端隐藏只是顺手**，真正的拦截在主系统后端 |
| 状态 | 列表分页/加载/空态/错误态四态齐全（沿用既有页面写法）；对话流用 `useState` 局部状态，不引状态管理库 |
| 交互底线 | 任何"未找到"必须显示为**未找到**（不得显示为通用错误）；引用必须可点击跳附件原文；解析失败必须能看到原因并可重试 |
| 验收 | `npm run build`（`tsc` + `vite build`）零错误；`npm run dev` 下 `/ai` 页与悬浮窗可用；不改动非 AI 相关页面行为 |

> 与 §8.3 的关系：§8.3 定"做哪些、不做哪些"，本节定"怎么写"。两者冲突时以"最小可用集"为准。

---

## 11. P2 受控查询（结构化问答）契约 —— **冻结，两侧照此实现**

> 起因：问"某项目某阶段有几个附件"这类**事实问题**时，模型只能数出已入库文档（答成 1 个）——因为 AI 侧只有
> `search_documents / read_page / calculate`，**看不到任何业务数据**。按 §8.2 的既定边界补齐：
> **AI 服务不直连库、不生成 SQL**；结构化事实一律走**主系统受控查询接口**，AI 侧只暴露**一个**带枚举的工具。

### 11.1 流向（是"反向回调"，不是 AI 拉数据）

```
用户提问 → 主系统(解析权限/作用域) → AI 服务 /chat ──需要事实时──▶ 回调主系统 /api/ai/query/{entity}
                                                        ◀── {data, unit, caliber, data_time, scope} ──
```
主系统的 `pm-backend` **只在 compose 内网 expose 8080**（对外只有 nginx 的 `WEB_PORT`），所以 AI 服务必须通过
**主系统自己给出的、它可达的地址**回调；地址由主系统配置 `PM_AI_QUERY_CALLBACK_URL`
（例：`http://10.254.212.106:8180/api/ai/query`，即走 nginx 的 `/api/` 反代；8180 是宿主机发布口 `WEB_PORT`，容器内部的 pm-backend 仍是 8080）。

### 11.2 主系统 → AI 的 `/chat` 请求新增字段（可选）

```json
"biz_query": {
  "url": "http://<主系统可达地址>/api/ai/query",
  "scope_token": "<短时效 JWT，claims: sub=userId, typ=ai_scope, jti, projects=[1,2,3], exp≤300s>",
  "entities": ["projects", "contracts", "payments", "stats"]
}
```
- **`scope_token` 是唯一授权凭据**：主系统用 `JWT_SECRET` 签发（与用户 JWT 同一把密钥，靠 `typ=ai_scope` 区分类型、
  `jti` 供排查定位），`projects` 即该用户可访问的项目 id；
  查询接口只认 token 里的范围，**绝不接受 body 里传来的 projectId 去越权查询**（越界一律 403）。
- **有效期上限 300s**（`ScopeTokenService.MAX_TTL_SECONDS = 300`，配大了会被夹回、只能配小），与超时链对齐：
  前端 180s / nginx 300s / 主系统 `AI_CHAT_TIMEOUT` 180s。**必须**大于一轮问答最长耗时，否则问答后段的回调会 401，
  而模型会把"授权过期"说成"无权查看/系统里没有数据"——答案直接错（§11.6 红线）。
- 不传 `biz_query` 时 AI 侧**不注册**该工具（行为与本版本前完全一致，便于分批发版）。

### 11.3 工具（AI 侧只这一个）

| 工具 | 参数 | 说明 |
| --- | --- | --- |
| `query_business_data` | `entity`（枚举 `projects`／`contracts`／`payments`／`stats`）、`filters`（对象，字段由主系统定义）、`limit`（可选，默认 20、上限 100） | 描述里写死："**项目/合同/付款/附件数量/统计口径这类事实必须用它**，不得靠文档推测、不得自行推算"，并列出每个 entity 支持的 filters 字段与示例 |

调用：`POST {biz_query.url}/{entity}`，Header `Authorization: Bearer <scope_token>`，body `{filters, limit}`。

### 11.4 四个 RPC 的入参与返回（主系统实现）

| entity | filters（结构化字段，不收 SQL/表达式/字段名拼接） | 返回要点 |
| --- | --- | --- |
| `projects` | `projectId?`／`name?`／`status?`／`type?`／`year?` | 项目事实：名称/编号/类型/状态/**当前阶段**/进度/预算/已付/合同数，以及**每阶段附件数** `phases:[{phaseName,status,percent,attachmentCount}]` |
| `contracts` | `projectId?`／`vendorName?` | 合同清单：名称/编号/供应商/金额/状态/签订日期/覆盖的子项目 |
| `payments` | `projectId?`／`nodeCode?`／`status?` | 付款记录：节点/计划金额/已付金额/日期/状态/归属合同 |
| `stats` | `projectId?`／`kind`（`phase_attachment_count`／`type_distribution`／`year_amount`） | 聚合值；`phase_attachment_count` 就是"某项目各阶段附件数"这类问题的正解 |

统一返回：
```json
{ "code": 0, "data": { "rows": [], "unit": "个", "caliber": "口径说明（含税/是否含子项目/按立项年度…）",
                       "data_time": "2026-09-23 16:40:00", "scope": "项目 12（含 3 个子项目）" } }
```
**`caliber` / `data_time` / `scope` 是硬要求**：模型必须能原话转述，否则数字无法审计。

### 11.5 提示词路由规则（AI 侧，必须写死）

1. 涉及**项目/合同/付款/附件数量/统计**等事实 → **必须**调用 `query_business_data`；查不到就如实说"系统里没有"，**不得**用文档内容或常识顶上；
2. 涉及**文档内容**（条款、金额条文、验收标准原文）→ 用 `search_documents` / `read_page`，给 `[n]` 出处页码；
3. 引用系统数字必须带**口径与数据时间**；两类信息混用时**分开陈述**（"系统数据：…；文档依据：…[1]"）；
4. **不许用 `calculate` 反推系统已有的数字**（例如用"合同总额 × 比例"倒推某笔付款）：能查到的数字只能查、
   算出来的数字必须标明是估算——两者在审计上完全不同。

### 11.6 留痕与错误

- 主系统：每次查询写 `operate_log`（谁/entity/filters 摘要/返回行数/耗时），并在 `ai_ask_log` 记本次问答用了几次系统查询、查了哪些 entity
  （**迁移 V14** 给 `ai_ask_log` 加 `biz_query_count` / `biz_entities` 两列，表数量仍是 16 张）；
- AI 侧：工具调用照常进 `toolTrace`（名称/参数摘要/耗时/命中数），前端可折叠查看；工具超时 **20s**；
- 错误必须**教会模型**：范围外 → `403 + "该项目不在本次授权范围（scope）内"`；filters 非法 → `400 + 列出该 entity 支持的字段`；空结果 → `200 + rows:[] + "该范围内没有匹配数据"`（**不是 404**，便于模型区分"没数据"与"调用失败"）；
- **口径**：受控查询接口使用**真实 HTTP 状态码**（`401`/`400`/`403`/`500`），**不走本仓库惯用的"HTTP 200 + 信封 code"**。
  理由：这套接口的消费方是**服务间调用**（AI 服务按 `statusCode()` 分流——403=授权范围问题、4xx=参数问题、5xx=调用失败），
  包成 200 会把控制流语义丢掉，AI 侧就只能靠解析 message 猜，错误话术必然漂移。
  越权判断在 **mapper 之前**完成（拒绝时对库的查询次数为 **0**）。

### 11.7 验收口径

1. 问"某项目某阶段有几个附件" → 数字与 `stats?kind=phase_attachment_count` **逐位一致**，且带口径与数据时间；
2. 问"预算多少/已付多少" → 与项目详情页、统计页一致；
3. 越权（token 里没有的项目 id）→ 403 且**不泄漏**任何数据；
4. 不传 `biz_query` → 行为与本版本前完全一致（回归）；
5. `ai_ask_log` 能查到该次问答用了几次系统查询、查了哪些 entity；
6. 冒烟评测集（`eval/smoke-30.json` + `node scripts/eval-ai.mjs`）给出：引用命中率、数字一致率、工具选择正确率、拒答正确率、平均延迟。

---

## 12. 解析流水线回调契约（主系统侧，**冻结**：`code-1.4` 实现，AI 服务按此回调）

> 来源：任务书"冻结的接口契约"与 [`RAG流水线设计与并发管理.md`](RAG流水线设计与并发管理.md) §4.4.3 的**方案 B**（AI 服务回调主系统，AI 不直连库）。
> 实现位置：`backend/src/main/java/com/pmgt/module/ai/pipeline/**`；两侧的字段名核对过一次
> （AI 侧 `ai-backend/.../module/pipeline/PipelineReportClient.java` 的请求体与本表逐字段一致）。

**前缀与鉴权**：`/api/ai/pipeline/**`，**只认**请求头 `X-AI-Service-Token: <AI_SERVICE_TOKEN>`
（主系统配置项 `pm.ai.pipeline.service-token`，与出站给 AI 服务的 `pm.ai.token` **同一个环境变量**）。

- **用户 JWT 在这一前缀上不被接受**（`Authorization: Bearer <用户 JWT>` ⇒ 401）；
- **AI 服务令牌也不能调用户接口**（它不是 `Authorization`，`AuthFilter` 照样 401）；
- 令牌**未配置 ⇒ 该前缀全部 401（fail closed）**：宁可部署时立刻看到 401，也不留无人鉴权的写接口；
- 可选头 `X-AI-Pipeline-Token`（claim 响应里的 `pipeline_token`）：**不带不校验**，带了就必须属于本 run（否则 403）。

**响应体**仍是仓库统一信封 `{code,message,data}`，但**失败一律用真实 HTTP 状态码**（与受控查询 §11.6 同一取舍）：

| 状态码 | 含义（调用方怎么处理） |
| --- | --- |
| 200 | 成功（`data` 见下表） |
| 400 | 报文非法 / 非法状态迁移（**别重试**，按 message 改；迁移非法时 message 里带"允许的目标状态"） |
| 401 | 服务间令牌缺失或不正确（先修配置） |
| 403 | `pipeline_token` 无效或不属于本次 run（拒绝跨 run 写入） |
| 404 | run/task 不存在；**`claim` 时表示"当前没有可领取的任务"**（正常情况，按退避再试） |
| 409 | 租约已失效 / 状态被并发改写（**立即停止本次执行并放回**） |
| 500 | 主系统内部错误 |

**字段命名**：**snake_case 主名**（`run_id`/`stage_key`/`item_failed`…）**并同时给 camelCase 别名**；
入参两种写法都收（`@JsonAlias`），避免"按文档发 snake_case 被静默忽略"那类事故。

| # | 方法与路径 | 入参 | 返回 `data` |
| --- | --- | --- | --- |
| 1 | `POST /claim` | `{task_type?, limit?, claimed_by, lease_seconds?}`；`limit` **只支持 1**（>1 返回 400，不静默夹取） | `{run_id, task_id, attachment_id, task_key, pipeline_token, lease_expires_at, claimed_by, task_type, status, attempts, content_hash, pipeline_rev, clean_rev, priority, stage_key, stage_name, heartbeat_seconds}`；**无任务 ⇒ 404** |
| 2 | `POST /runs/{run_id}/heartbeat` | `{claimed_by?, lease_seconds?}`（**`claimed_by` 可选**：带了必须是当前持有者；不带只校验"仍是 RUNNING 且租约未过期"） | `{run_id, status, lease_expires_at, lease_seconds, claimed_by, heartbeat_seconds}`；**租约失效 ⇒ 409** |
| 3 | `POST /runs/{run_id}/release` | `{claimed_by?, reason?}` | `{run_id, status:"QUEUED", reason, released_by}`；已是 QUEUED 时幂等返回；已结束任务 ⇒ 400 |
| 4 | `POST /runs/{run_id}/stages/{stage_key}` | `{status, item_count?, item_failed?, elapsed_ms?, counters?, input_digest?, output_digest?, error_msg?, doc_id?, stage_name?}`；`stage_key ∈ PARSE/CLEAN/CHUNK/EMBED/INDEX/RETRIEVE/GENERATE` | `{run_id, stage_key, stage_name, seq, status, attempts, item_count, item_failed, elapsed_ms}`；**同 `(run_id,stage_key)` 更新同一行、`attempts+1`** |
| 5 | `POST /runs/{run_id}/artifacts` | `{artifact_type, content?, object_key?, char_count?, sha1?, item_count?, note?}`；五类：`page_digest/clean_diff/chunk_manifest/embed_batch/index_result` | `{id, run_id, stage_key, artifact_type, artifact_rev, object_key, char_count, item_count, sha1}`；**只 INSERT，`artifact_rev` 自增**；`note` 并入 `content_json`（无独立列） |
| 6 | `POST /runs/{run_id}/events` | `{from_status?, to_status, reason?, operator?, stage_key?}` | `{id, run_id, stage_key, from_status, to_status, reason, operator, create_time}`；**只追加审计，不改任务状态** |
| 7 | `POST /runs/{run_id}/finish` | `{status ∈ DONE/PARTIAL/FAILED/CANCELLED/DEAD, error_msg?, pipeline_rev?, clean_rev?, doc_id?}` | `{run_id, task_id, attachment_id, status, doc_id, attachment_index_status, elapsed_ms, note?}`；**任务终态以主系统为准**：非法迁移 400、状态被并发改写 409、同终态重复上报幂等 |
| 8 | `GET /runs/{run_id}` | — | 同 §9 #12（含 `projection_note`/`stale_stage_keys`） |
| 9 | `GET /runs?attachment_id=&status=&page=&size=` | — | `{total, page, size, records:[…]}` |

**两条与 AI 侧直接相关的口径**：

1. **`run_id` 形状 = `run-<taskId>`**（确定性派生，不落库）：claim 拿到的字符串**原样**用于后续所有路径，
   不要试图与 `ai_task_id`（AI 服务自己的 upload-task id）互推——两者都能定位同一行任务，但**不是同一个字符串**。
2. **`task_key` = `sha1(content_hash + pipeline_rev)`**（同样不落库、按需派生）：主系统在提交时按"附件字节 sha1 + 主系统侧 rev"算一次，
   AI 侧若要在 `finish` 里上报自己那份 `pipeline_rev`（含 embed 段），主系统会**原样存下**并用于重建判定——
   但**不会**用它去改 `task_key` 的历史值（幂等键一旦生成就不该变）。

**前端侧路径迁移（已完成：`code-1.3` 的 2 行 + 注释/文案，见下方口径）**：`frontend/src/api/ai.ts` 的
`pipelineRuns` 调 `'/ai/runs'`、`pipelineRunDetail` 调 `'/ai/runs/{run_id}/pipeline'`（用户 JWT）。
`GET /api/ai/pipeline/**` 仍然可用，但它是**服务间**入口（浏览器调会 401，这是契约要求，不是缺陷）；
前端**不要**把这两行改回服务间前缀。**流水线级重试/取消仍未提供**（`api/ai.ts` 末尾登记待接，
未来要接也必须挂在用户侧前缀下）。

---

## 13. 对话工作台重构与引用留痕（2026-11-05 定稿）

> 本节回答三件事：**为什么现在的对话历史"看起来奇怪"**（布局 + 内容 + 出处）、**改成什么样**、
> 以及**会不会打乱 MS2~MS4**（§13.6，结论：MS2/MS3 不改，MS4 需要先定义）。
> **这是可直接照做的定稿**；过程性推导与实施记录见 `ITERATION.md` 的 `code-1.45` 明细。
>
> **实施状态（2026-11-05，与定稿同日）**：已按 §13.7 的顺序落地——`V21`（`answer_payload`）+ `recordAskLog`
> 落库 + `AiAskLogVO` 反序列化 → `AiChatPanel` 拆 `layout`/`openThread` → `AiConversationSidebar` →
> `/ai` 新增「问答」工作台（**默认页签**）与「问答留痕」独立页签。验证：`tsc --noEmit`（含未使用检查）0 错、
> `vite build` exit 0、`backend` offline `compile` exit 0、`check-docs` 0 问题。
> **尚未出包**：v3.7.20 待构建部署，`V21` 未在真库执行（下次启动由 `YashanMigrationRunner` 应用）。

### 13.1 现状：四个问题，三个是同一件事

| # | 现象（用户原话） | 真正的原因（代码坐标） |
| --- | --- | --- |
| 1 | "为什么要有抽屉…左边项目+子问答，右边对话框不行吗" | 「会话」「历史」各是一个 `Drawer`（`AiChatPanel.tsx:378`、`:438`），叠在对话面板上；找会话要开一层弹层，而业界 agent 工具（Claude/ChatGPT/Cursor）都是**常驻左栏**。且两个抽屉职责重叠：`会话` 是"能续聊的线程"，`历史` 是"全部问答留痕"，用户分不清哪个才是"我上次那个对话"。 |
| 2 | "和实际问答的内容对不上，很多内容省略了" | `ai_ask_log` **只存了答案正文 + 引用条数**（`AiAskLog` 全字段：`question/answer/answer_digest/cited_count/...`），**没有 citations 明细、没有 toolTrace、没有 systemData**。所以 `restoreHistory()`（`:188`）与 `loadConversation()`（`:236`）只能塞 `{role:'ai', text}`，`msg.answer` 永远是 `undefined` ⇒ 引用标签、"来自系统数据"、"工具轨迹"三块**整体消失**。 |
| 3 | "出处也不能跳转" | 引用跳原文靠 `openCitation()`（`:157`）→ `preview.open({attachmentId, docId, filename, pageNo})`，**`attachmentId` 与 `pageNo` 只有 `AiCitationVO` 里有**（`AiChatResponse` 才带），历史里这两项没落库 ⇒ 就算想跳也没有参数。 |
| 4 | `88%` 进度缺口 | 已定位为真缺陷并修复（见 §13.8）。 |

一句话：**问题 2、3 是同一个数据结构缺失**（会话内 `AiChatResponse` 齐全，落库时被"拍扁"成文本），
问题 1 是布局决策错误（把"线程导航"做成了弹层）。

### 13.2 目标形态：左栏线程 + 右栏对话

```
┌────────────────────────────── /ai →「问答」页签（默认）──────────────────────────────┐
│ ┌──────────── 左栏 264px ────────────┐ ┌──────────── 右栏（对话主体）──────────┐ │
│ │ [+ 新对话]                         │ │ 范围：项目 A ▸ 全部附件     [清空会话] │ │
│ │ ────────────────────────────────── │ ├──────────────────────────────────────┤ │
│ │ 项目 A · 公共卫生督导系统    (5)   │ │ 你：这个项目的合同金额和付款节点？    │ │
│ │   • 合同金额与付款节点      3 轮 2h │ │ AI：合同总额 ￥37,256,300…            │ │
│ │   • 有哪些未付节点          1 轮 1d │ │     出处 [1] 施工合同 P9  [2] 概算…   │ │
│ │ 项目 B · CDR 平台            (2)   │ │     ▸ 工具轨迹（2 步，1.8s）          │ │
│ │   • 影像系统验收标准        2 轮 3d │ │ 你：第二期付款比例？                  │ │
│ │ 全部范围                     (1)   │ │ AI：40%（合同 4.1 条）…               │ │
│ │   • 跨项目对比预算          1 轮 5d │ │ ┌──────────────────────────────────┐ │ │
│ └────────────────────────────────────┘ │ │ 输入框                    [发送] │ │ │
│                                        │ └──────────────────────────────────┘ │ │
└───────────────────────────────────────────────────────────────────────────────────┘
```

三条硬规则：

1. **左栏是导航不是弹层**：`项目分组 → 线程`，两层；点线程 = 载入该线程并续聊（`conversationId` 接上，history 由主系统组装）。
2. **悬浮窗不跟风**：`AiChatDrawer` 宽度只有 520，塞不下左栏 ⇒ 继续用**只有对话**的形态。
   **对话实现仍然只有一份**（`AiChatPanel`），布局差异用 `layout` 变体表达，**不许写第二份**（§10 的既有约束不变）。
3. **「留痕」从对话里搬走**：`历史` 抽屉升级为 `/ai` 的独立页签「问答留痕」（表格 + 筛选 + 展开看完整答案）。
   它服务的是**审计**（谁问过什么、引用了哪份文件），不是"接着聊"，混在对话面板里正是当初两个抽屉分不清的根源。

### 13.3 前端改动清单

| 文件 | 改法 |
| --- | --- |
| `components/ai/AiChatPanel.tsx` | 新增 `layout?: 'panel' \| 'workbench'`（默认 `panel`）。`workbench` 时：**不渲染**「会话」「历史」两个按钮与两个 `Drawer`，改为顶部显示当前线程标题 + 「新对话」；消息体的空态改为"从这里开始新对话"引导。**删除** `historyOpen/historyLoading/historyRows`、`convOpen/convLoading/convRows` 六个状态与 4 个回调（`openHistory/loadHistory/loadConversations/loadConversation/removeConversation` 中的两个开抽屉动作）。`restoreHistory/loadConversation` 的**能力**保留并下沉成 `openThread(conversationId)`（见下条）。 |
| `components/ai/AiConversationSidebar.tsx`（新增） | 左栏：`GET /api/ai/conversations` 全量（不带 `projectId`）→ 前端按 `projectId` 分组；组头 = 项目名 + 线程数（`projectName` 由后端补，见 §13.5）；项 = 线程标题（首问，超长截断）+ `turns` 轮 + 相对时间；底部固定「全部范围」组。交互：点击 → `onOpenThread(id)`；`Dropdown` 提供「重命名」（P1）与「删除」（调 `DELETE /api/ai/conversations/{id}`，删的是当前线程时清空右侧）。 |
| `pages/ai/AiPage.tsx` | `chat` 页签改用 `<AiChatWorkbench scope={scope} />`（新组合：Sidebar + `AiChatPanel layout="workbench"`）；新增页签 **「问答留痕」**（原 `历史` 抽屉的内容搬成表格：时间 / 用户 / 项目 / 问题 / 引用数 / 降级 / 展开答案）。页签顺序：文档库 · 任务队列 · 解析流水线 · **问答留痕** · 服务自检 · 问答助手。 |
| `types/ai.ts` | `AiAskLogItem` 扩 `citations/toolTrace/systemData`（可空）；`AiConversationItem` 扩 `projectName`。 |
| `api/ai.ts` | 无需新增（`conversations` / `conversationMessages` / `deleteConversation` / `askLogs` 都已存在）。 |

**`openThread(conversationId)` 契约**（替代 `loadConversation`）：`conversationMessages` 拿到轮次 →
按轮次铺 `[{user, text: question}, {ai, text: answer, answer: {citations, toolTrace, systemData, degraded, notice, elapsedMs}}]`
→ `setConversationId(该线程)` ⇒ **引用标签能点、能跳原文第 N 页、能溯源**（复用既有 `openCitation` / `openTrace`，
两者一行都不改）。这是本次重构的验收核心：**历史消息与实时消息渲染必须是同一套代码路径**。

### 13.4 数据面：V21（唯一必须的迁移）

**新增一列，不是三列。** `ai_ask_log` 加 `answer_payload CLOB NULL`，整存
`{"ver":1,"citations":[…],"toolTrace":[…],"systemData":[…],"degraded":false,"notice":null}`。

- **为什么必须加**：引用跳转需要 `attachmentId + pageNo`，`snippet`/`score` 也不能从别的列反推；
  但每轮都存一份近 8 条 × 数百字的明细，**留痕是 append-only、只整存整取、不按引用检索** ⇒
  一列 JSON 足够，且**将来加字段不再迁移**（`ver` 留给演进）。
- **为什么不是三列**：`citations_json` / `tool_trace_json` / `system_data_json` 三者永远同时写、同时读，
  拆开只多两次 parse、多三处 NULL 兼容，没有任何查询收益。
- **为什么不是子表**：子表要为"留痕"引入外键与级联，而留痕的原则是**永不改不删**；子表反而多一条被删的风险。
  （若将来要"按引用反查哪些问答用过某附件"，那是检索需求，那时上 OpenSearch，不回头改留痕表。）
- **DDL 写法照 `V17__ai_ask_log_answer.sql`**（同一张表加 CLOB 的先例）：
  `ALTER TABLE ai_ask_log ADD ( answer_payload CLOB NULL );` + `COMMENT ON COLUMN`。
- **兼容**：`answer_payload IS NULL` 的存量行按老行为回放（纯文本 + 一行灰提示
  「该轮早于 v3.7.20，未记录出处明细」），**不假装有引用**。

### 13.5 接口（只增不改）

| # | 接口 | 改动 |
| --- | --- | --- |
| 1 | `GET /api/ai/conversations?projectId=&size=` | `AiConversationVO` 增 `projectName`（后端用 `ProjectMapper` 批量补名，**不做 N+1**）；`question` 即线程标题（首问）。 |
| 2 | `GET /api/ai/conversations/{id}/messages` | `AiAskLogVO` 增 `citations/toolTrace/systemData`；`from(AiAskLog)` 里反序列化 `answer_payload`，**解析失败按 NULL 处理并记 warn**（留痕不能被一条坏 JSON 打断）。 |
| 3 | `GET /api/ai/ask-logs` | 不动（留痕页签继续用），返回体因 #2 的 VO 扩展而自动带上明细。 |
| 4 | `POST /api/ai/chat` | 不动；`recordAskLog()` 多写一列 `answerPayload`（`AiJson.write` 序列化，失败**不阻断**问答，只 warn）。 |

**不需要新接口**：新建会话不需要 `POST /conversations` —— 线程在**第一问**时由后端生成 `conversationId` 并回传
（现状即如此）；「新对话」= 前端把 `conversationId` 置空。

### 13.6 影响评估：MS2 / MS3 / MS4（用户直接问的那一条）

先说结论：**MS2、MS3 的实施方案一个字都不用改；MS4 现在不存在，需要先定义。**

| 项 | 是否冲突 | 依据 | 处置 |
| --- | --- | --- | --- |
| MS2 缺陷 A/B/C | **不冲突**，但**同文件** | 三者都在 `AiTaskService` / `AiPipelineReportService`；本批的 88% 修复也动了这两个文件的**不同方法**（`toVO` / `applyRemote` 的终态归一 / `finish` 的 UPDATE 追加 `progress`） | **本批先落地并出包**，MS2 在干净基线上改（避免同一文件两套未合并改动）。合并时只需注意 `syncPendingTasks` 扇出改造不要覆盖 `applyRemote` 里的终态 100%。 |
| MS2 §8.7「不新增任何迁移」 | **不冲突** | V21 属**本批**，不属 MS2；MS2 自身仍然零 DDL | 保留 MS2 §8.7 原文，只补一句"V21 已由 code-1.45 占用，MS2 若日后需要 DDL 从 V22 起"。 |
| MS2 M1 / least-loaded / M4 / 15 条验收 | **零接触** | 文件集不重叠（`BizQueryClient` / `AiInstanceRegistry` / `ReindexService` / 主系统 admin 端点），本批只碰 `ai_ask_log` 链路与前端 | 无需重排 |
| MS3（双副本上线） | **不冲突**，反而更好验 | MS3 的"跨实例用例"要人工看引用页码；新 UI 的历史线程能直接点开原文，验证成本更低 | 不变 |
| **MS4** | **无法评估——当前方案只有 MS1~MS3** | 改造方案 §七 里程碑表止于 MS3；`ITERATION.md` 待办第 16 条（RAG 全链路补强 P0 ①~⑦ / P1）没有编号 | **需用户定义**：建议把待办第 16 条正式编号为 **MS4 = RAG 全链路补强**。若成立，本批是它的**前置**——"引用准确率 ≥0.9"这条门槛要能逐题核对页码，就必须先有留痕里的 `attachmentId + pageNo`。 |
| 出包顺序 | — | 本批含唯一一次 DDL（V21），与 MS2 的"零迁移"混在一个包会把两种风险绑在一起 | **本批独立出包 v3.7.20**；MS2 顺延 **v3.7.21 / v1.2.15**（AI 侧本批零改动，v1.2.15 仍按原计划带 MS1 的 `persistToOs` 修复）。 |

### 13.7 实施顺序与工作量

| 顺序 | 项 | 人天 | 为什么排这里 |
| --- | --- | --- | --- |
| 1 | **V21** + `AiAskLog.answerPayload` + `recordAskLog` 落库 + `AiAskLogVO` 回填 + `conversations` 补 `projectName` | 0.5 | 数据面先行，否则前端重构完还是"没出处" |
| 2 | `AiChatPanel` 拆 `layout` 变体 + `openThread` 统一渲染 + 删两个 Drawer 与六个状态 | 0.5~0.75 | 一次性把"两套回放路径"收成一套 |
| 3 | `AiConversationSidebar` + `AiPage` 页签调整（含新「问答留痕」表） | 0.5~0.75 | 纯前端，可独立调试 |
| 4 | 回归：会话首问/续聊/切换线程/删除线程/历史留痕/引用跳转/溯源/降级提示 | 0.25 | 发版门槛 |
| | **合计** | **1.75~2.25 人天** | 出包 **v3.7.20**（不含 AI 侧） |

### 13.8 同批修复：`88%` 进度缺口（已落地，`code-1.45`）

**口径已确认（用户 2026-11-05 澄清）**：`/ai` →「任务队列」里**「施工合同」这条任务状态已完成、进度却显示 88%**。
不是"整体完成度 88%"。根因是三处叠加，**没有一处是前端算错**：

1. `AiPipelineReportService.finish()` 的条件 UPDATE **没有写 `progress`** ⇒ 任务落 `DONE` 后，库里保留最后一次对账到的
   88（`UploadTask.percent()`：`0.20 + 0.75 × 29/32 ≈ 0.8797`，落在 ocr 段，四舍五入到 88.0）；
2. `AiTaskService.syncPendingTasks()` 只对 `QUEUED/RUNNING` 对账 ⇒ **DONE 之后永不刷新**，88 被永久冻结；
3. `AiPage.tsx` 的进度列 `row.status === 'RUNNING' ? <Progress/> : v ? \`${v}%\` : '-'` ⇒ 非 RUNNING 直接把存量 88 当字符串渲染。

修法（三层，都不涉及算法改动）：
`finish()` 在终态 UPDATE 里补 `progress`（DONE/PARTIAL → 100，失败类不写）；
`applyRemote()` 走到成功终态时强制 `progress = 100`（避免 AI 侧没带 percent 时回落到上次中间值）；
`toVO()` 用 `visibleProgress()` 归一（pending 给原值，DONE/PARTIAL 给 100，其余给 null）——
**读取侧归一的意义是存量脏数据不用写刷库脚本**；前端同时按状态渲染（`DONE → '100%'`，失败类 `'-'`）。

### 13.9 验收口径（逐条可测）

| # | 项 | 方法 | 期望 |
| --- | --- | --- | --- |
| 1 | 左栏可见 | 打开 `/ai` →「问答助手」 | 左栏列出项目分组与线程；**不存在**「会话」「历史」两个按钮/抽屉 |
| 2 | 线程即历史 | 点一个 3 轮的旧线程 | 右侧铺开 3 轮问答，**引用标签存在** |
| 3 | 出处可跳 | 点历史消息里的 `[1] 施工合同 P9` | 打开附件原文并停在第 9 页 |
| 4 | 溯源可用 | 点该引用的「溯源」 | 抽屉展开 4 跳链路，缺失环节写"该环节未上报" |
| 5 | 系统数据 | 载入一条含受控查询的旧线程 | 出现「来自系统数据」区块（值 + 口径 + 数据时间） |
| 6 | 续聊不断档 | 载入旧线程 → 继续提问 | 新回答带 `conversationId`，轮数 +1；左栏该线程时间前移 |
| 7 | 新对话 | 点「+ 新对话」→ 提问 | 生成新线程并出现在左栏对应项目组 |
| 8 | 删除 | 删除当前线程 | 右侧清空，左栏消失；`ai_ask_log` 行仍在（`conversation_id` 置 NULL） |
| 9 | 存量兼容 | 载入 V21 之前的旧线程 | 显示纯文本 + 「该轮早于 v3.7.20，未记录出处明细」，**不报错** |
| 10 | 88% 回归 | 解析一份文档至完成 | 任务队列该行进度显示 **100%**，不再出现 88% |
| 11 | 悬浮窗不退化 | 任意页面点悬浮球 | 只有对话、没有左栏；引用仍可点开原文 |

### 13.10 明确不做（划边界，避免又变成"按钮摆着不能用"）

- 不做**流式输出**（要改 `/chat` 契约与 nginx 缓冲，属独立议题）；
- 不做**线程重命名/置顶/搜索**（P1，先看真实使用；重命名需要新列，与本批"一列"原则冲突）；
- 不做**多用户共享会话**（权限模型是"只查本人"，共享要引入参与者表）；
- 不做**消息级 👍/👎**（等 `eval/smoke-30.json` 的反馈回流一起做，见待办第 13 条）；
- 不做**移动端适配**（当前按桌面 1440 宽设计，左栏 264px 是硬宽度）。
