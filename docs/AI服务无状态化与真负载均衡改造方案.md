# AI 服务无状态化与真负载均衡改造方案

> 日期：2026-11-04 ｜ 目标：AI 服务可多副本、任意路由，不再出现"数据隔离"（文档在 A 副本、问答在 B 副本查不到）  
> 结论：**可行，但不是加配置能解决的——必须把三份本地状态迁到共享层**（约 3~5 人天 + 一次基线回归）
>
> **状态（2026-11-05 二次审计）**：A/B/C/D 四项与 M1/M2/M4 均已落地；审计另发现**方案未写的两处本地状态**  
> |  |  |  
> | --- | --- |  
> （`work/doc-meta.json` 元数据链、`work/tmp|pages` 残留）一并补齐，见 §十。§1.1 的表述已按部署事实更正  
> （`work/` 是**每机 bind mount**，不是共享卷）。



---

## 一、问题重述：现在为什么只能单实例

### 1.1 四份"实例本地状态"

> **更正（2026-11-05）**：本节原写"三份"，漏了 `work/doc-meta.json`；且原描述"两个副本写同一份目录会互相覆盖"  
> 与部署事实不符——`ai-backend/docker-compose.deploy.yml` 里 `AI_WORK_DIR=./work` 是**每台机器各自的  
> bind mount**，两台各有一份**只含本机**的目录。所以真实症状不是"互相覆盖"，而是**局部冒充全局**：  
> 每台都以为自己看到的是全部。

| 本地状态                                         | 谁在用                                                                                            | 多副本后果                                                                                                                |
| -------------------------------------------- | ---------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------- |
| `work/docs/<docId>.json`（解析全文 + 页文本）         | **检索候选加载**（`RetrievalService.loadChunks` → `docStore.allDocs()`）、`read_page` 工具、引用溯源、`reindex` | **检索候选只含本机文档**——B 机解析的文档在 A 机检索不到（这就是"数据隔离"的根因）                                                                      |
| `work/tasks.json`（上传任务状态）                    | 上传任务查询/轮询                                                                                      | 任务在 A 机登记，B 机查不到（主系统 `attachment_ai_task` 已是事实源，但 AI 侧仍以本地文件为准）。**已删（C 项）**                                          |
| `work/doc-meta.json`（检索过滤元数据：项目/阶段/密级/资料类型）  | `DocIndexer` 写切片时取 `project_id`；`SearchScope` 做作用域过滤                                           | **在 B 机跑 reindex 会拿空元数据写切片** → `project_id` 全空 → `SearchScope`「缺失即越界」整份排除；更糟的是 `persistToOs` 会把空值**持久化**进 OS，错误再也回不来 |
| `work/vectors/`、`work/clean/`、`work/chunks/` | 向量缓存、清洗对照、切片清单                                                                                 | 可重建物，影响小（重算即可）                                                                                                       |

### 1.2 随机 doc_id 放大问题

`doc_id` 每次解析随机生成；"同内容幂等复用"查的是**本地** `DocStore`。于是同一附件落到不同副本会各解析一次 → 两个 doc_id → OS 里两份切片、主系统只记一个（另一个成孤儿）。

|   |   |   |
| - | - | - |

> **已修（D 项，2026-11-05）**：改为 `sha1("att:"+attachmentId+"|"+contentSha1+"|"+pipelineRev)` 取前 16 位。  
> 注意**不能只哈希内容**：同一份文件挂到两个附件/两个项目上会撞同一个 doc_id，删其中一个附件会把  
> 另一份的索引一起删掉（引用错挂 + 数据丢失）。所以三段里必须有**归属维度**。

### 1.3 为什么"网关粘性路由"不是解

即使按 `project_id` 做一致性哈希，问答请求仍可能落到**未解析该文档的副本**：

- 检索候选来自本机 `work/docs`，**本机没有这份文档就不会进候选**；
- OS 索引是共享的，但当前实现是"本地切片 → 用 OS 召回 → 回填本地文本"，本地没有 → 召回的 key 也被丢弃。

所以：**粘性路由只能让"同一附件总是同一副本解析"，但用户换个浏览器/换台机器仍会撞上缺失**。真正的解只有一条——**让检索与回读都不依赖实例本地文件**。

---

## 二、目标架构

```
共享事实源层（多副本共用）
  ├─ 原始附件          → 对象存储（已有）
  ├─ 业务/审计/任务     → 主系统库（已有：attachment、attachment_ai_task、ai_pipeline_*、ai_ask_log）
  └─ 解析产物（页文本） → 【新增】OS 索引 pm-ai-docs（或对象存储），随附件生命周期
检索层
  └─ OS pm-ai-chunks   → 切片 + 向量（已共享）
实例本地（可丢弃）
  └─ work/tmp          → 上传暂存（请求期间）
```

**判定标准**：任意副本都能对同一批文档完成检索、引用回读、任务查询——本地 `work/` 清空不影响任何功能。

---

## 三、四个改造项（按依赖排序）

### A. 解析产物持久化（前置，否则 B 无从读）

| 项    | 内容                                                                                                                                     |
| ---- | -------------------------------------------------------------------------------------------------------------------------------------- |
| 改动   | `DocumentReader` 解析完成后，把 `StoredDoc` 的页文本 + 元信息（页数/provider/total_pages）写入 OS 索引 `pm-ai-docs`（\_id = docId）；`DocStore.save` 保留本地副本作为缓存 |
| 读路径  | `read_page` 工具、引用溯源、`reindex` 的文档来源改为**先查 OS**，本地缺失时从 OS 取                                                                             |
| 生命周期 | 主系统删附件 → 级联删 `pm-ai-docs` + `pm-ai-chunks`（删除级联已实现，扩展一处）                                                                               |
| 工作量  | **1.5 人天**（新增索引 + 读写改造 + 删除级联）                                                                                                         |
| 风险   | 中：页文本体积（一份 30 页扫描件约 60KB，几百份 = 几十 MB，OS 无压力）；需处理"存量文档补写"（一次性 reindex 时回填）                                                              |

### B. 检索候选改为 OS 驱动（核心）

| 项   | 内容                                                                                                                                                    |
| --- | ----------------------------------------------------------------------------------------------------------------------------------------------------- |
| 现状  | `loadChunks(scope)`：`docStore.allDocs()` → 现算切片 → 作为候选 → OS 召回 → `byKey` 回填本地文本                                                                       |
| 目标  | 候选直接来自 OS：按 `doc_ids`/`project_id` 过滤查切片（`_source` 已含 text）→ 召回 → **不再回填本地**                                                                          |
| 改动  | `RetrievalService.loadChunks` 换成 `openSearchIndex.chunksOfScope(scope, limit)`（新增方法：term filter + 分页取 text/page_no/chunk_key）；local 后端的路径保留（无 OS 时降级） |
| 收益  | 任意副本检索结果一致；本地 `work/docs` 清空不影响检索                                                                                                                     |
| 工作量 | **1~1.5 人天**（含检索质量回归）                                                                                                                                 |
| 风险  | 中高：候选集规模（一次问答要取范围内全部切片做关键词分？当前实现是"先取全部再算"；改 OS 后要明确 **候选上界**——用 recall 参数限制 + 服务端 `size` 上限），需用 39 题基线回归 recall@5/MRR                                 |

### C. 任务状态去本地（小）

| 项                  | 内容                                                                                                                                           |
| ------------------ | -------------------------------------------------------------------------------------------------------------------------------------------- |
| 现状                 | `work/tasks.json` 持久化任务；主系统 `attachment_ai_task` 已是事实源                                                                                       |
| 目标                 | AI 侧任务状态**只存内存**；重启或跨副本时按 `run_id` 从主系统对账恢复（对账机制已存在）                                                                                         |
| 工作量                | **0.5 人天**                                                                                                                                   |
| 风险                 | 低：需确认"AI 重启后 pending 任务"的恢复路径（主系统已有 `syncPendingTasks` 兜底）                                                                                   |
| **落地（2026-11-05）** | 删除 `load()`/`persist()`/`markInterrupted()` 与整个 `tasks.json`；`trim()` 改为**内存淘汰**（超 `MAX_TASKS_KEPT=100` 时淘汰最旧的**已结束**任务，QUEUED/PARSING 一律不碰） |

> **"重启后任务列表为空"是正确语义，不是缺陷**：主系统 `attachment_ai_task` 是事实源，AI 侧这份  
> `Map` 只是"本进程正在跑什么"的实时视图。重启后为空 → 主系统查不到 → 判失败并允许重试；  
> 反之（读回崩溃前的陈旧快照）会让前端冒出"永远 88% 的幽灵任务"。跨副本同理：A 机跑的任务  
> 在 B 机查不到 → 由主系统对账补，而不是靠每个副本各存一份"半份真相"。

### D. doc_id 确定性（防重复解析）

| 项                  | 内容                                                                                                                              |
| ------------------ | ------------------------------------------------------------------------------------------------------------------------------- |
| 现状                 | `doc_id` 随机 UUID，幂等只查本地                                                                                                         |
| 目标                 | `doc_id = sha1("att:"+attachmentId+"\|"+contentSha1+"\|"+pipelineRev)[0:16]`（**三段哈希**：归属 + 内容 + 版本）；同附件同内容同版本 → 同 id → 重复解析幂等覆盖 |
| 兼容                 | 存量 doc_id 不改（主系统 `attachment.ai_doc_id` 已存旧值）；新解析走新规则                                                                           |
| 工作量                | **0.5~1 人天**                                                                                                                    |
| 风险                 | 中：与"同文件不同版本"（合同更新）语义要区分开——哈希只对**内容完全相同**生效，天然满足                                                                                 |
| **落地（2026-11-05）** | `PipelineRev.docIdOf(attachmentId, contentSha1)`；无附件维度另有一个重载（前缀 `doc`），保证两种来源不会撞车                                               |

> **为什么必须带归属维度**（原方案只写 `sha1(content_hash + pipeline_rev)`，是个缺陷）：  
> 同一份合同文件挂到两个项目/两个附件下，只按内容哈希会算出**同一个 doc_id** ⇒  
> ① 检索引用会错挂到另一个项目上；② 删掉其中一个附件时，级联删除把另一份的切片一起清了。  
> 内容相同**不等于**同一份文档——"谁挂着它"是文档身份的一部分。

---

## 四、实施顺序与验收

### 顺序（依赖关系）

```
A 解析产物持久化 → B 检索 OS 驱动 → C 任务去本地 → D doc_id 确定性
   （A 是 B 的前置；C/D 可并行；每步都要基线回归）
```

### 验收口径（做完才算"真双活"）

1. **跨实例可见**：在 87 解析的文档，停掉 87 的 AI、只用 86 的 AI 副本提问 → 命中与引用正常（当前必然失败，这是核心验收）；
2. **无状态**：清空某副本的 `work/`（保留 tmp）后重启，检索/问答/引用全部正常；
3. **基线不退化**：39 题 recall@5 / 答案命中 / 引用准确率 与当前基线（recall 1.0、命中 1.0、引用 1.0）持平；
4. **重复解析幂等**：同一附件重复上传 → OS 切片数不增长（D 生效）；
5. **任务跨副本可见**：A 触发解析、立即请求 B 查任务 → 状态一致（C 生效）。

### 总工期与建议

| 项      | 工作量                      | 可否分开发布                                       |
| ------ | ------------------------ | -------------------------------------------- |
| A      | 1.5 人天                   | 可（只写不读，向后兼容）                                 |
| B      | 1~1.5 人天                 | 可（加开关 `AI_RETRIEVAL_SOURCE=os 或 local`，便于回退） |
| C      | 0.5 人天                   | 可                                            |
| D      | 0.5~1 人天                 | 可                                            |
| **合计** | **3.5~4.5 人天 + 2 次基线回归** | 建议 A→B 一批、C→D 一批                             |

**结论**：

- **能实现真负载均衡**，但前提是 A+B 完成——只做"多副本 + 粘性路由"解决不了数据隔离；
- 建议在**当前单实例稳定运行**的前提下，先做 A+B（一批，带 `AI_RETRIEVAL_SOURCE` 开关可回退），验证"跨实例可见"后，再做 C+D 并开启第二副本；
- 在此之前，**双机部署的正确形态是"AI 单实例 + 主系统双实例"**（现状已如此），不要开第二副本。

---

## 五、与其它路线的关系

- 本文档是 `docs/向量知识库架构评估与优化路线.md` 中 **P3（解析产物持久化）+ 多副本化**的细化；
- 与 L1~~L4/S1~~S5 无冲突（问答链路不变，只是数据源换成共享层）；
- 与配置治理 C1（策略集中）独立，可并行。

---

## 六、main 多实例下的重估（2026-11-04 追加，回答「能否稳定实现」）

前提事实：main 本身多实例（网关层已做 LB），且**共享同一个数据库**。这改变了两个设计点：

### 6.1 会话/历史放 main 是否有 main 多实例问题

没有。关键区别：**AI 无状态化的正确姿势不是「状态搬到 main 实例」，而是「状态搬到 main 的共享库」**。

- 会话历史落库（ai_ask_log + conversation_id），任何 main 实例都能从库里组装出相同的 history——  
  实例只是「无状态处理节点」，与附件/任务同理；
- 需要补的契约：V20 迁移（ai_ask_log 加 conversation_id）；/chat 请求增加 history 参数（main 从库组装最近 6 轮传入）。

### 6.2 重新逐路径审查后，新增/修正的四个必须项

| #  | 项                          | 说明                                                                                                 |
| -- | -------------------------- | -------------------------------------------------------------------------------------------------- |
| M1 | **biz_query 回调地址改为网关稳定地址** | 当前 main 下发自身地址（host.docker.internal:8180）；多 main 实例下 AI 回调必须打网关 VIP（稳定），不能绑定发起实例——否则该实例重启/摘除时回调全失败 |
| M2 | **文档元数据接口全部改 OS 驱动**       | 不只检索：/api/ai/documents（文档清单）、reindex 的数据源都要从 OS 读；否则某实例重启后清单为空                                     |
| M3 | **原始附件必须先落对象存储再指派解析**      | 解析实例挂掉后重指派，重跑要从 OBS 拉原文件（当前 filePath 即 OBS，确认保持）                                                   |
| M4 | **reindex 单写者**            | force reindex 由 main 指派给单实例串行执行，避免多实例同时重建互相覆盖                                                      |

### 6.3 重估结论

**能稳定实现**，条件是五件事全部到位（缺一不可）：

1. 解析产物持久化（OS pm-ai-docs）——数据共享
2. 检索/文档清单/reindex 全部 OS 驱动——不再读实例本地
3. 会话历史落 main 库并随请求传递——会话共享
4. 任务指派 + 租约 + 重指派——任务与实例解耦
5. biz_query 回调走网关 VIP——回调与实例解耦

其中 1/2 是主工程（约 3 天），3/4/5 各 0.5~1 天。全部完成后，AI 层是真正的无状态 worker：  
任何实例可服务任何请求、可随时增减副本、单实例故障零数据影响（重跑幂等）。

### 6.4 仍保留在实例本地的（明确不是问题）

- PipelineGate 并发闸门（每实例独立限流，全局总量由 main 分发控制）；
- 上传临时文件 work/tmp（请求生命周期内）；
- 向量缓存 work/vectors（重启丢失后重算，一次 embed 调用的成本）。

---

## 七、实施里程碑（2026-11-04 定案，含对话系统改造）

| 里程碑           | 内容                                                                                                                                | 构建部署时机                                           |
| ------------- | --------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------ |
| **MS1**       | 批 1（解析产物 OS 持久化 + 检索/清单 OS 驱动，M2 含候选上界）+ 批 2（V20 会话表 + 会话 CRUD + history 传参 + AI history 支持）                                      | **MS1 完成后统一构建 v3.7.19/v1.2.14 部署测试**（一次重启验证两个大项） |
| **MS2**       | 批 3（M1 回调改域名 app.lhim.com:8180 + M4 reindex 单写者 + 任务指派/租约 + main 端 least-loaded LB）——~~88% 进度缺口~~ **已提前到 code-1.45 单独修完**（见 §8.5） | MS2 完成后构建部署                                      |
| **MS3**       | 双副本上线（第二 AI 实例 + main 端实例列表）+ 40 题回归 + 跨实例验证（86 解析、87 副本能答）                                                                       | 最终验收                                             |
| **MS3.5**（补漏） | C/D 两项收尾 + **元数据写入链**（解析自证 / 补空不覆盖 / 删除级联 / 显式 replace）+ `work/` 残留回收（`WorkDirJanitor`）+ 单测护栏                                     | 随 v1.2.16 / v3.7.23 出包（零迁移、零配置项）                 |

**出包顺序已调整（2026-11-05）**：`code-1.45`（§8.5 的 88% 修复 + 对话工作台重构，含唯一一次 DDL `V21`）  
作为**独立一包 v3.7.20** 先出；MS2 顺延为 **v3.7.21 / v1.2.15**。理由见 §8.7 与  
`docs/AI前端与集成方案.md` §13.6：把"含迁移"的一批和"零迁移"的一批混在同一包里，  
出问题时分不清是 DDL 还是 LB 引起的，回退也没法只退一半。

验证口径沿用既有体系：40 题（recall/命中/拒答/陷阱/引用）+ 跨实例用例。

> **MS4 在哪**：本文档的里程碑**止于 MS3**，没有 MS4。用户提到的"MS2-MS4"里的 MS4  
> 目前对应 `ITERATION.md` 待办第 16 条（RAG 全链路补强 ①~⑦ + P1），**尚未正式编号**。  
> 本方案的 MS3 完成后即达"可双副本稳定运行"；MS4 是"能力补强"性质，与本方案的架构前提正交。  
> `code-1.45`（对话工作台重构）属 MS4 的前置（把回答的 citations/toolTrace 留痕，RAG 评估才有数据可看），  
> 详细影响判断见 `docs/AI前端与集成方案.md` §13.6。

> **MS1 实施状态：✅ 已上线验收（2026-11-05，code-1.43 实现 + code-1.44 部署）**
>
> 代码（2026-11-04，code-1.43）：
>
> - 批 1A：`pm-ai-docs` 产物索引已实现（`OpenSearchIndex` 新增 docs 索引段：mapping 无向量字段、  
>   `payload` 整存整取；写 = `DocRepository.persistToOs` best-effort，接解析入库/同步上传/元数据回填/reindex 四处；  
>   读 = `DocRepository.get()` 本地优先 + OS 回源，接 `read_page`/文档详情/reindex；删除级联已扩展）。
> - 批 1B：`chunksOfScope`（作用域下推 + 候选上界 `RETRIEVAL_OS_CANDIDATE_LIMIT=20000` + `search_after` 分页）  
>   接入 `RetrievalService.searchInScope` OS 分支（命中键 = 存储切片键、只 embed 查询本身）；  
>   回退开关 **`AI_RETRIEVAL_SOURCE`**（local=改造前行为 / os / auto）；清单与 reindex 枚举 OS 驱动（M2）。
> - 批 2：**V20**（`ai_ask_log.conversation_id` + 索引）+ 主端从共享库组装最近 6 轮 history 传 `/chat`  
>   （会话 id 只生成一次、失败轮次不进历史、只查本人会话）+ 会话列表/明细/删除三接口  
>   （删除 = conversation_id 置 NULL 撤归属、审计留痕保留）+ 前端「会话」抽屉（载入续聊/删除）。  
>   AI 侧 history 支持既有，无需改动。
>
> 部署与验收（2026-11-05，code-1.44）：
>
> - 上线版本：86/87 主系统 **v3.7.19**、87 AI **v1.2.14**（86 按设计不跑 AI，其 `deploy` 报告的  
>   `[FAIL] AI 能力服务不可用` 是**诊断噪音**）；V20 两台均 `完成并登记`（共 20 个脚本）；  
>   `pm.sh upgrade ai` 的 env-merge 自动补齐 `AI_RETRIEVAL_SOURCE=os` / `RETRIEVAL_OS_CANDIDATE_LIMIT` / `OPENSEARCH_DOCS_INDEX`。
> - 实测 4/4：① `POST /admin/search` → `note=候选与召回均由 OpenSearch 驱动（无状态检索：不依赖实例本地文档）`、  
>   `retrieval=hybrid`，命中合同 P9「第二期 40%」；② `POST /admin/reindex?force=true` → 2 文档、**48 切片**、  
>   `pm-ai-docs` count=2；③ 会话列表/明细/删除（`{"clearedTurns":1}`）；④ **跨实例端到端**：在 86 提问  
>   （86 无本地文档，AI 在 87）→ 正确答复「第二期 40%、￥14,902,520.00」并带 `[1][施工合同(水印).pdf P9]`。
> - ⚠️ **验收中发现并修复的真实缺陷**：`ReindexService.processDoc` 的 `persistToOs` 原本在  
>   `skipExisting && fullyIndexed` 判断之后 → `?force=false` 时文档被整份跳过、**`pm-ai-docs` 索引根本建不出来**  
>   （日志 `OS 文档枚举失败… HTTP 404（POST /pm-ai-docs/_search）`），OS 驱动检索查空。  
>   **语义纠正：`skipExisting` 只表示"切片已齐、不必重算"，不代表"OS 产物已存在"**。已前移补写并加回归测试  
>   （ai-backend **305 例全绿**）；**待随 v1.2.15 出包**（现网存量已由 `?force=true` 补齐，不影响检索）。
> - **回退口径**：`AI_RETRIEVAL_SOURCE=local` 即恢复改造前行为（索引与本地副本都在，无需重建）。

---

## 八、MS2 实施方案（批 3：多副本前置）— 2026-11-05 调研定稿

> **✅ 已实施并部署验收（2026-11-05，`v3.7.21` / `v1.2.15`）**：8.1 的三个缺陷、8.2 回调改 https  
> （含 AI 侧 trust-all）、8.4 least-loaded、8.3 重建单写者 + `/admin` 鉴权全部落地；  
> 86/87 双实例已生效，实测见 `ITERATION.md` 的 `v3.7.21` 明细（8.8 的 15 条里，第 5/7/13 条  
> 需要登录界面做一次解析/连发问答才能真机确认，其余已逐条验过）。  
> 本节保留为**设计依据与实施清单**，不再是"待办"。


> 本节是**可直接照做的定稿**。调研中核对代码与线上环境，改了原计划的三个判断：
> ① 任务租约**不需要新建列**（V15 已有，只是"登记了但无人续约"）；
> ② M1 改域名**不只是改 URL**（网关 `:8180` 是 HTTPS + 自签证书，AI 侧不改 TLS 会全挂）；
> ③ 多副本真正的阻塞点不是"缺指派"，而是**任务对账只问一个实例**（双副本下会把另一台的正常任务判死）。
> 过程性推导见 §8.10 之后的「调研记录」。

### 8.0 前提核对：计划假设 vs 实际现状

| 项 | 原计划假设 | 实测/核对结果 | 对方案的影响 |
| --- | --- | --- | --- |
| 任务指派 / 租约 | 需新建 `assigned_instance` / `lease_expire_time` / `heartbeat`（V21） | **V15 已建** `claimed_by` / `claim_expires_at` + 索引 `idx_att_ai_task_claim`；`AiPipelineClaimService` 已有 `claim` / `heartbeat` / `release` / `reclaimStaleClaims` / `registerPushedClaim`，提交时按"推送模式"登记租约 | **不新建列**，改为"接通"：续约 + 启动清理 + 对账三处补齐 |
| M1 回调改域名 | 改个地址即可 | `app.lhim.com` → **10.254.208.80 / 10.254.208.60**（网关池）；`:8180` **只收 HTTPS**（明文 → `400 The plain HTTP request was sent to HTTPS port`）；证书**自签** `CN=lhim.com`（2026-05-12 ~ 2046-05-07）；`curl -k https://app.lhim.com:8180/api/health` = 200 `db:up`；`POST /api/ai/query/projects`（假 token）= **401 + 主系统原文**（路由通） | URL 必须是 **https**，且 AI 侧要**放过自签证书**（否则一改就全挂） |
| M4 reindex 单写者 | 主系统指派单实例串行 | 主系统 **`grep reindex` 零命中**（根本没有入口）；AI 侧 `ReindexService` 的并发保护是**进程内 `jobs` Map** → 两台各自判"没人跑"；AI `/admin/**` **无入站鉴权** | 要建主系统代理端点 + **跨实例锁**，并把 `/admin/**` 鉴权列为必做 |
| 双副本的读一致性 | MS1 已解决 | 检索/文档清单/reindex 枚举都已 OS 驱动 ✅；但**任务对账**仍单实例（见 8.1 A） | 新增一项**必修缺陷**，优先于所有新能力 |

### 8.1 三个必须先修的缺陷（双副本一开就写坏数据）

按「错误代价 × 触发频率」排序，**这三条与是否上双副本无关，先修**。

#### 缺陷 A（最严重）：任务对账只问一个实例 → 另一台的正常任务被判死

- 代码：`AiTaskService.syncPendingTasks()`（304~330）只调一次 `ai.listTasks()`；`applyRemote(task, null)`（346~354）直接置 `FAILED` + `"AI 服务已无该任务记录（可能已重启或记录被清理），请重试解析"`，并把 `attachment.ai_index_status` 一并改成 `FAILED`。
- 双副本后果：87 上的任务在 88 的对账里查不到 → **解析其实成功了却被标失败**，用户看到"解析失败"会重传/重解析 → 产生重复文档、重复向量。这是会污染数据的缺陷，不是显示问题。
- 修复：
  1. `AiServiceClient` 新增 `listTasksAcross()`：**扇出所有实例**并按 `task_id` 合并去重（优先级 `DONE > FAILED > RUNNING > QUEUED`，且记下来自哪台）；
  2. `getTask()` 逐台尝试，任一台有即返回；
  3. `applyRemote(null)` 改成**三态**：`全部实例都应答且都没有` → 才判死；`有实例不可达` → **本轮跳过、保持原状**（原实现把"有一台没答"当"不存在"，是把不可达当事实）。
- 影响面：`syncPendingTasks` / `syncOne` / 任务详情接口。

#### 缺陷 B：启动即全量判死 → 滚动重启把别的实例正在跑的任务杀了

- 代码：`markInterruptedAsFailed()`（472~484）无条件把 `QUEUED/RUNNING` 全改 `FAILED`，文案 `"主系统重启，解析任务状态无法确认，请重试"`。
- 后果：主系统滚动发版（一台一台重启）时，**先重启的那台会把另一台正在跑的任务全部判死**；AI 侧其实还在跑，随后 finish 上报又把它改回来 —— 状态在 `FAILED ↔ DONE` 之间反复横跳，操作日志和用户看到的都不可信。
- 修复（不加列）：只处理 `claimed_by = 本节点（AiPipelineClaimService.nodeId）`**或** `claimed_by IS NULL`（V15 之前的历史行）的记录；别的节点持有的一律不动。日志打印本节点标识与实际清理条数，便于事后核对。

#### 缺陷 C：租约只登记、不续约 → 无法判断"任务是死了还是在跑"

- 现状链：`registerPushedClaim` 提交时写一次 `claim_expires_at` → AI 侧只上报 stage/artifact/event/finish（`PipelineReporter` 从不调 `/pipeline/runs/{id}/heartbeat`）→ `reclaimStaleClaims` 只由 `claim()` 驱动，而 `claim()` 目前没有任何调用方（AI 侧仍是纯推送模式）→ **租约到期后没有任何机制回收**，`claimed_by`/`claim_expires_at` 目前是"装饰性"字段。
- 修复（"事件即心跳"，零新线程）：在 `AiPipelineReportService` 的 `stages` / `artifacts` / `events` 三个入口处理完后 renew 一次（`claim_expires_at = now + lease`）；`finish` 则清空租约。租约时长取 `AiPipelineProperties.effectiveLeaseSeconds()`，但必须覆盖"整份扫描件一次 OCR 上报"的最长间隔 —— **建议默认提到 600s** 并按实测阶段间隔校准。
- 为什么不用定时器：`reclaimStaleClaims` 的注释已明确"不要给回收加定时任务"（会把仍在解析但租约到期的行提前放回 → 二次解析同一份文件）。事件驱动续约天然满足这条纪律。
- 回收时机（不新增调度）：放进 `syncPendingTasks()` 的入口 —— 它已经在"用户打开任务列表/详情"时被调用，是天然的巡检点。回收后状态回 `QUEUED` 并记一条 `STALE_CLAIM` 事件（复用既有事件表）。

### 8.2 M1：回调改稳定域名（https + 自签证书）

**改什么**

| 位置 | 改动 |
| --- | --- |
| `backend/.../application.yml:90` | `query-callback-url` 默认值 → `https://app.lhim.com:8180/api/ai/query` |
| `AiProperties`（75 行） | 字段默认值同步为 https 域名，注释补"网关 `:8180` 只收 HTTPS" |
| `deploy/docker/.env.example` + 两台 `main/.env` | `PM_AI_QUERY_CALLBACK_URL=https://app.lhim.com:8180/api/ai/query` |
| `ai-backend/.../BizQueryClient`（72~79 行） | `HttpClient.newBuilder()` 增加 `sslContext(trustAll)`；开关 `AI_CALLBACK_INSECURE_TLS`（**默认 true**） |

**为什么必须 trust-all（两条独立的理由，缺一不可）**

1. 证书**自签**（issuer = subject = `CN=lhim.com`），任何默认 truststore 都会 `PKIX path building failed`；
2. 证书 **`CN=lhim.com` ≠ `app.lhim.com`**，即使把证书导入信任库，hostname 校验仍会失败（证书没有 SAN 扩展）。

→ 结论：**先 trust-all + 默认仅内网可达**（与 OBS 客户端"忽略证书校验"的既有做法一致，同一套风险口径），中期再换一张带 `SAN=DNS:app.lhim.com` 的证书并把开关关掉。这条必须写进部署手册，不能让下一个人以为是配错了。

**错误文案要能区分证书问题**：`BizQueryClient` 现在把所有异常压成 `{"error": ...}` 交给模型，最终用户看到的是"系统数据没查到"。要在 error 文案里带 `SSLHandshakeException` / `certificate` 关键字（模型会照着说"HTTPS 证书校验失败"），否则又是"证书问题被说成没数据"——这个坑在 4xx 被当"服务不可用"时已经踩过一次。

### 8.3 M4：reindex 单写者（三层）

**第 1 层 · AI 侧跨实例锁（OpenSearch 原子创建）**

- 锁 = `PUT /{AI_REINDEX_LOCK_INDEX}/_doc/reindex?op_type=create`，body `{owner: <hostname+pid>, started_at, expires_at}`。
- `op_type=create` 在 OS 上是**原子**的：已存在返回 **409** → 直接映射成现有 `IllegalStateException`（Controller 已把 409 映射好，前端/curl 拿到的语义不变）。
- `finally` 删锁（完成/取消/失败都要删）；锁自带 `expires_at`（`AI_REINDEX_LOCK_TTL`，默认 3600s），进程被 `kill -9` 时靠过期自愈，**不需要人工删锁**。
- 索引名 `AI_REINDEX_LOCK_INDEX`（默认 `pm-ai-locks`），复用 `OpenSearchIndex.configured()` 的"按需建索引"。
- **为什么不建 `ai_reindex_job` 表**：那要求 AI 侧连主库，破坏"AI 不碰主库、只认主系统 HTTP 契约"的边界；而 OS 本来就是两端共享的存储，用它做锁零新增依赖。DB 侧只做**审计**（可选，见第 3 层）。

**第 2 层 · 主系统代理端点（当前完全没有入口）**

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `POST` | `/api/ai/admin/reindex?force=` | `@RequireRole(ADMIN)`；选**固定一个实例**（`PM_AI_REINDEX_INSTANCE`，空则按 LB 选中后**粘住到 job 结束**）→ 转发 `POST /admin/reindex` |
| `GET` | `/api/ai/admin/reindex` | 任务列表（转发到同一实例） |
| `GET` | `/api/ai/admin/reindex/{jobId}` | 任务进度 |
| `POST` | `/api/ai/admin/reindex/{jobId}/cancel` | 取消 |

配套：`AiServiceClient` 新增 4 个方法（`reindex` / `listReindexJobs` / `getReindexJob` / `cancelReindex`），复用现有信封解包与异常翻译；写操作留痕 `OperationLogService.log("SYSTEM", null, "AI_REINDEX", …)`。

**第 3 层 · AI `/admin/**` 入站鉴权（MS2 必做，不是可选）**

AI 侧目前**没有任何入站鉴权**（Backlog 第 8 条已登记为"最该补的安全项"）。一旦有双副本，`/admin/reindex` 在内部网可被任何人 curl，锁本身就被绕过了。MS2 最低要求：`/admin/**` 校验 `Authorization: Bearer ${AI_TOKEN}`（主系统已经在发 token，只是对方不校验），空 token = 不校验（保持现状，**上线双副本前必须配**）。

### 8.4 main 端 least-loaded 负载均衡

**现状**：`AiProperties.baseUrl` 单值；`AiHttpClientConfig` 用 `baseUrl(props.getBaseUrl())` 建两个固定 `RestClient`；`AiServiceClient` 的 15 个方法全用这两个 → **代码里没有"实例"这个概念**。

**设计（最小改动面）**

1. `AiProperties` 新增 `baseUrls`（`AI_SERVICE_BASE_URLS`，逗号分隔）；**缺省回落 `AI_SERVICE_BASE_URL`**，单实例零配置仍可用。
2. 新增 `AiInstanceRegistry`（`module/ai/client/`）：
   - `Instance(url, inFlight: AtomicInteger, downUntilMillis, failures, lastPicked: 单调序号)`
   - `acquire()`：过滤 `now ≥ downUntil`，取 `inFlight` 最小；**in-flight 并列时取"最久没被选中"的那台**
     （`lastPicked` 用**单调序号**而不是时间戳——同毫秒连发会让时间戳相等，平手裁决失效），`inFlight++`
   - `markDown(url)`：`downUntil = now + AI_INSTANCE_DOWN_SECONDS`（默认 30）→ **被动健康**：一次失败即摘除、30s 后自动半开，不新增探活定时器
3. `AiHttpClientConfig`：按实例建 `Map<String, RestClient>`（chat / fast 各一套）；保留原两个 Bean 作为"默认实例"，避免改动既有单实例路径与测试。
4. `AiServiceClient`：每个方法包一层 `withInstance(action, fn)`：acquire → 调用 → 失败摘除 → release（`try/finally`）。
   - **可换实例重试一次**：`health` / `listDocuments` / `getDocument` / `deleteDocument` / `listTasks` / `getTask` / `chat`（都是幂等的读或单次写）
   - **不可重试**：`submitParse` —— multipart 的 `InputStream` 已被消费，重发会传空文件；要重试必须由 `AiTaskService` 重新 `attachmentStorage.open`，那是它的作用域，客户端不做
5. 观测：每实例计数 `ai.instance.requests` / `failures` / `down`；`GET /api/ai/health` 返回体加 `instances:[{url, in_flight, down}]` → 前端"服务自检"页可直接看到"这次是哪台在答、有没有被摘除"，不用再猜。
|  |  |
| --- | --- |
6. `AI_LB_STRATEGY=least-loaded|round-robin`（默认 `least-loaded`，`round-robin` 留作对照与退路）。

**为什么是 least-loaded 而不是 nginx 上游**：AI 的瓶颈是**每实例的模型信号量 + 解析队列**（`PipelineGate`），不是 TCP 连接数，nginx 的 `least_conn` 看不到这个。in-flight 是这里唯一可得且足够相关的负载信号。

**已知局限（如实登记）**：in-flight 是"本 main 实例视角"，两台 main 各自统计 → 是**局部最少**而非全局最少。前提是"AI 处理时长 ≫ 请求分发时长"且 main 侧本身有网关 LB，这个近似足够避免"全压一台"。做全局最少得上共享计数器（DB/OS 计数），收益不抵成本，不做。

> **真机回归补记（2026-11-05，`v3.7.23`）**：原设计"并列按 URL 字典序"在**低并发**下会退化成"永远压第一台"——
> 本系统真实形态就是"几个经办人零星提几次问"，in-flight 几乎恒为 0，没有区分度。86 上实测顺序 20 次
> `GET /api/ai/documents`，`instances[].requests` 为 **87:22 / 86:0**；20 次并发也只到 **35:9（3.9:1，超 §8.8 第 13 条的 3:1）**。
> 已改为"in-flight 并列时取最久没被选中者"（`lastPicked` 用单调序号），低频自然轮流、高频仍由 in-flight 主导。
> 这条不在原方案里，是**真机才暴露**的设计缺口——单测与并发场景都盖住了它。

### 8.5 "88% 进度缺口"：**已确认为真缺陷，并已修复（`code-1.45`）**

**口径确认（2026-11-05，用户原话）**："施工合同已经解析完成，但是解析进度是 88%"
—— 指的是 `/ai` →「任务队列」里那一行：**状态已是「已完成」，进度列却显示 88%**，
不是"AI 改造整体完成度 88%"。原文里"整体完成度"的猜测作废。

**根因是三层叠加，没有一层是"前端算错"**（都在主系统侧，与 AI 服务无关）：

| # | 层 | 缺陷 | 代码坐标 |
| --- | --- | --- | --- |
| 1 | 写侧 | 终态条件 UPDATE **不写 `progress`** ⇒ 落 `DONE` 时库里保留最后一次对账到的中间值 | `AiPipelineReportService.finish()` |
| 2 | 对账侧 | `syncPendingTasks()` 只查 `QUEUED/RUNNING` ⇒ **DONE 之后永不刷新**；且 `applyRemote()` 的 `percent` 缺省回落是"上一次的值"，终态变了但值不跟着变 | `AiTaskService` |
| 3 | 读侧 | 前端进度列判断 `status === 'RUNNING' ? <Progress/> : v ? \`${v}%\` : '-'` ⇒ 非 RUNNING 直接把存量脏值渲染成字符串 | `AiPage.tsx`（进度列） |

**88 这个数字是怎么来的**（可复算）：`UploadTask.percent()` 分段
`render 5~20% / ocr 20~95% / check 95~96% / embed 96~99% / store 99~100%`，
反解 `0.88 = 0.20 + 0.75 × frac` ⇒ `frac ≈ 0.9067`；施工合同 **32 页、对账到 29 页** 时
`29/32 = 0.90625 → 0.8797 → 四舍五入 88.0`，正落在 **ocr 段**。所以它不是"卡在 88%"，
而是"**最后一份报告发生在 88% 那一刻，之后再没人写它**"。

**修法（四层，写侧根治 + 读取侧归一，存量脏数据不需要刷库脚本）**

1. 写侧：`finish()` 的终态 UPDATE 补 `.set(progress)` —— `DONE/PARTIAL → 100`，
   失败类**不编百分比**（诊断看 `stage` + `stage_done` + `error_msg`，一个停在 37% 的数字既不准确也无意义）。
2. 对账侧：`applyRemote()` 里终态强制 `progress = 100`，防止"终态变了值不跟着变"。
3. 读侧：`toVO()` 改用 `visibleProgress()` —— pending 给原值、`DONE/PARTIAL` 给 100、其余 `null`。
   **一次性把历史存量行也归一到正确口径**，因此不用写数据订正脚本。
4. 前端：按状态渲染（`RUNNING → <Progress/>`、`DONE → '100%'`、其余 `v ? v% : '-'`），
   旧缓存里的 88 也不会再被直接显示。

**不动的地方（重要，别顺手"优化"）**：`UploadTask.percent()` 的分段算法**一个字没改** ——
它没错，错的是"终态没人收口"。另：附件徽标用的 `attachmentStatus()` 非 pending 一律返回 `null`，
与任务队列的 `DONE → 100` **口径不同是故意的**（徽标给 100 会让人以为还在跑）；
两处消费者各自的注释已写明，**不要互相改成一致**。

**当前状态**：代码已落地（`code-1.45`），`AiPage.tsx` tsc 通过、backend `compile` 通过。
验收方法（不依赖前端截图）：解析一份文档至完成，`GET /api/ai/tasks` 里该行
`status=DONE` 且 `progress=100`；界面进度列显示 `100%`。

### 8.6 新增配置（全部可选，缺省 = 现状）

| 键 | 缺省 | 作用 | 归属 |
| --- | --- | --- | --- |
| `AI_SERVICE_BASE_URLS` | 空（回落 `AI_SERVICE_BASE_URL`） | 实例列表，逗号分隔 | main |
| `AI_LB_STRATEGY` | `least-loaded` | 选实例策略（`round-robin` 备选） | main |
| `AI_INSTANCE_DOWN_SECONDS` | `30` | 失败实例摘除时长 | main |
| `PM_AI_QUERY_CALLBACK_URL` | `https://app.lhim.com:8180/api/ai/query` | 回调入口（**改默认值**） | main |
| `PM_AI_REINDEX_INSTANCE` | 空 | 固定重建实例（空 = LB 选中并粘住） | main |
| `AI_CALLBACK_INSECURE_TLS` | `true` | 放过自签证书（换 SAN 证书后置 false） | ai |
| `AI_REINDEX_LOCK_INDEX` | `pm-ai-locks` | 重建锁索引 | ai |
| `AI_REINDEX_LOCK_TTL` | `3600` | 锁过期秒数 | ai |
| `AI_TOKEN` | 空 | `/admin/**` 入站鉴权（**上线双副本前必须配**） | ai |

按配置分层纪律：`AI_TOKEN` 属 L1 凭据；`AI_SERVICE_BASE_URLS` / `PM_AI_QUERY_CALLBACK_URL` 是部署事实（env）；`AI_LB_STRATEGY` / `AI_INSTANCE_DOWN_SECONDS` / 锁 TTL 属 L2 策略，**下一轮收敛时进 `tuning.yml`**，本轮先 env 以免同时引入新机制。

### 8.7 不需要新迁移（但 V21 已被占用）

MS2 **不新增表/列**（租约在 V15、会话在 V20 都已就绪）。只有当采纳"reindex 任务审计表"时才需要新迁移——当前**不建**，审计先落 `operate_log`（已有表，零迁移）。


⚠️ **迁移号占用**：`V21__ai_ask_log_answer_payload.sql` 已被 `code-1.45`（对话工作台重构，见
`docs/AI前端与集成方案.md` §13.4）占用。MS2 日后若确实需要 DDL，**从 V22 起编号**，不要复用 V21。

### 8.8 验收口径（逐条可测）

| # | 项 | 命令 / 方法 | 期望 |
| --- | --- | --- | --- |
| 1 | 网关入口稳定 | `curl -k https://app.lhim.com:8180/api/health` | `200` + `db:"up"` |
| 2 | 回调走网关 | 一次问答后看 AI 日志的 `biz_query` 地址 | `https://app.lhim.com:8180/api/ai/query/<entity>`，且 `ask-logs` 的 `biz_query_count > 0` |
| 3 | 回调不依赖本机 | 在 87 停掉本机 nginx 端口 → 再问一次业务题 | 仍能查到系统数据（证明走网关而非 `host.docker.internal`） |
| 4 | 自签证书不再中断 | 同上，AI 日志无 `SSLHandshakeException` | 无证书异常，且错误文案不会说成"没数据" |
| 5 | 对账不误判（缺陷 A 回归） | 双实例下解析一份文档，轮询 `GET /api/ai/tasks` | **不出现** `"AI 服务已无该任务记录"` 的 FAILED；任务终态为 DONE |
| 6 | 滚动重启不误杀（缺陷 B 回归） | A 实例解析中，重启 B 实例的 `pm-backend` | A 的任务状态不变（不得变 FAILED） |
| 7 | 租约真续约（缺陷 C 回归） | 解析中每 30s 查库 `claim_expires_at` | 随时间前移；`finish` 后清空 |
| 8 | 租约自愈 | `kill -9` 解析中的 AI 进程 → 用户打开任务列表 | 租约到期后被放回 `QUEUED` 并记 `STALE_CLAIM` 事件，可重新领取 |
| 9 | 重建单写者（AI 侧） | 两台同时 `curl -XPOST :8100/admin/reindex` | 一台 200、另一台 **409 + 已有重建任务在跑** |
| 10 | 重建单写者（main 侧） | 连点两次 `POST /api/ai/admin/reindex?force=true` | 第二次 409 |
| 11 | 锁自愈 | `kill -9` 重建中的 AI 进程 → 等 TTL 后再发起 | 能起来，无需人工删锁 |
| 12 | `/admin` 鉴权 | 不带 token `curl -XPOST :8100/admin/reindex` | 401（配了 `AI_TOKEN` 之后） |
| 13 | 负载分布 | 双实例连发 20 次问答 | 两台都收到请求（`/api/ai/health` 的 `instances[].requests` 均非 0，偏差 ≤ 3:1） |
| 14 | 实例摘除 | 停掉一台 → 30s 内再问 5 次 | 全部成功，`instances[].down=true` |
| 15 | 质量不退化 | 40 题回归 + 跨实例用例 | 门槛沿用基线：recall@5 ≥ 0.8、答案命中 ≥ 0.9、拒答/陷阱 ≥ 0.8、引用准确率 ≥ 0.9 |

### 8.9 工作量与顺序

| 顺序 | 项 | 人天 | 依赖 | 为什么排这里 |
| --- | --- | --- | --- | --- |
| 1 | 缺陷 A / B / C（8.1） | 1.5~2 | 无 | **已经在写坏数据**，且与"要不要上双副本"无关；纯 bug 修复，不动架构，风险最低 |
| 2 | M1 回调改域名（8.2） | 0.5 | 网关已就绪（已实测） | 半小时能验完、收益立刻（摆脱 `host.docker.internal` 单机绑定） |
| 3 | main 端 LB（8.4） | 1.5~2 | 无 | 是 MS3 的前提，但属**新能力**，风险高于前两项 |
| 4 | M4 reindex 单写者 + `/admin` 鉴权（8.3） | 1~1.5 | 第 3 项（要按实例转发） | 低频运维动作，最后做不影响日常问答 |
| 5 | 新增用例 + 40 题回归 | 0.5~1 | 全部 | 回归是发版门槛 |
| | **合计** | **5~6.5 人天（≈5 个工作日）** | | 出包 **v3.7.21 / v1.2.15**（v1.2.15 **顺带带上 MS1 的 `persistToOs` 修复**） |

> ⚠️ 出包号已顺延：原计划 MS2 = v3.7.20，现被 `code-1.45`（88% 修复 + 对话工作台重构，含 `V21`）占用，
> MS2 改为 **v3.7.21 / v1.2.15**。**AI 侧在 `code-1.45` 里零改动**，所以 v1.2.15 的语义不变。

### 8.10 风险与回退

| 风险 | 触发条件 | 回退 |
| --- | --- | --- |
| LB 把请求发到坏实例 | 实例假死（端口在、进程不干活） | 只摘除连接失败；假死靠 `chat` 超时（180s）兜底 → 记失败并摘除。必要时 `AI_LB_STRATEGY=round-robin` + 手工只配一个实例 |
| trust-all 范围外溢 | 配错开关 | 开关只作用于 `BizQueryClient` 的 `HttpClient`，不影响 LLM/OCR 客户端；关掉即回到默认 truststore |
| 租约调到 600s 后"死任务"回收变慢 | 解析实例被 kill | 回收仍有"对账即可见"的入口；可临时把 `leaseSeconds` 调小（配置项已有） |
| 双副本读到不同 `pm-ai-docs` 快照 | OS refresh 延迟（1s） | 检索是最终一致，可接受；`/admin/reindex` 结束后 `_refresh` 一次 |
| 重建把线上检索打空 | 重建期间清空索引 | 沿用现状（reindex 是运维动作，须在低峰执行）；主系统 `POST /api/ai/admin/reindex` 前先返回当前 job 状态供确认 |

---

## 九、MS3：双副本上线（✅ 已完成，2026-11-05）

> **已按本节落地**：86 起了第二个 AI 实例（`pm-ai-backend:v1.2.15`，该机"只跑主系统"的约定自此正式改变）；
> 两台 `main/.env` 的 `AI_SERVICE_BASE_URLS` 均为 `http://10.254.208.87:8100,http://10.254.208.86:8100`
> （含自己那台，避免邻居优先）；两台日志均已输出 `多实例负载均衡已启用（least-loaded，2 台）`。
> 跨实例用例（86 解析 → 87 作答）与"杀一台不中断"仍需登录界面操作，未在本次自动化验证范围内。

MS2 完成后 MS3 只是"部署 + 验收"，不再改架构：

1. **第二 AI 实例放 86**（该机已有 Docker 与资源，按设计"86 只跑主系统不跑 AI"这条要正式改掉）——比在同机起第二个容器更有意义：**主机级故障隔离**才叫副本。
2. `main/.env`（86 与 87 都要改）：
   `AI_SERVICE_BASE_URLS=http://10.254.208.87:8100,http://10.254.208.86:8100`（86 把自己也列进去，避免"邻居优先"的隐性偏斜）。
3. 实例共用同一套共享层（已就绪）：OpenSearch `10.254.212.110:9200`、OBS、崖山库（会话/任务/审计）。
4. 验收：
   - 40 题回归（两实例各跑一半，结果一致）；
   - **跨实例用例**：86 上传解析 → 87 副本能答且引用对页（MS1 已在单副本上验过同一条，这里验"另一台从 OS 回源"）；
   - 杀一台 → 问答与解析不中断（解析中的任务由租约回收后重跑，幂等）；
   - `AI_SERVICE_BASE_URLS` 只配一台 → 行为与 MS2 前完全一致（降级路径可用）。

---

## 十、无状态化收尾：审计出的三处缺口（2026-11-05，MS3.5）

> 方法：不看文档自称，按"**每份本地状态在双副本下的读 / 写 / 删三面行为**"逐路径核对代码。
> 结论：A/B/C/D 与 M1/M2/M4 均已落地；但还有三处缺口方案**没写到**，且都不会报错、只在数据里慢慢体现。

### 10.1 缺口一：元数据写入链三面皆漏（最危险）

`work/doc-meta.json` 是**检索过滤**（项目作用域、密级）的唯一来源，而它三面都是漏的：

| 面 | 缺陷 | 后果 |
| --- | --- | --- |
| **写** | 全仓唯一的写入入口是 `PUT /documents/{docId}/meta`，而主系统 `AiServiceClient` 只调 `GET /documents`、`GET /documents/{id}`、`DELETE /documents/{id}`，**从不推 meta** | `project_id` 恒为空 → 一旦走四维作用域（`/admin/search` 传 `project_ids`，或主系统将来启用项目级过滤），`SearchScope` 按「缺失即越界」把**全部文档**排除。生产问答目前下发的是 `docIds`，所以症状还没暴露——这是"运气"，不是设计 |
| **合并** | 重解析时若整体覆盖，会把主系统补录的 `phase_code`/`doc_type`/`security_level` 抹成空串 | 一次重解析让文档从问答里消失，**且没有任何报错** |
| **删** | `DocumentController.delete` 只清 docs/chunks/os-doc/vectors，不清 side-car | 键只增不减（泄漏），`doc_meta_entries` 指标一直涨，运维看不出真实文档数 |

**处置**（三个动作，都落在同一处纪律上）：

1. **解析时自证**：`UploadTaskService` 在 `persistToOs` / `indexPrepared` **之前**写入它确定知道的事实
   （`attachment_id`、`project_id`、`source`、`created_at`）。顺序是硬约束——后面两处都要读 doc-meta 才有
   `project_id` 可写。`POST /documents` 直传同样自证（无归属维度，按"无归属文档"处理）。
2. **补空不覆盖**：`DocMeta.fillMissing(incoming)` 是**唯一实现点**，三处调用（解析自证 / 直传 / `PUT meta`）共用。
   七个字段的**知情人不同**——四个 AI 侧自证、三个只有主系统知道，所以只能是"补"。需要整体重置时显式传
   `{"replace": true}`（把"覆盖"变成**显式意图**，而不是默认行为）。
3. **删除级联 + 回源**：`delete` 清 side-car 并回报 `meta_removed`；`DocMetaStore` 加 `RemoteMetaSource`
   （只声明 `get`/`getAll` 两个动作的窄接口，不把 `OpenSearchIndex` 整个面暴露进来），
   `resolveAll` 批量回源 + 写回本地缓存。**`all()` 刻意不回源**——全库 `_search` 挂在每次检索的热路径上不划算。

> 设计模式：这里复用的是 `DocRepository` 已有的**缓存穿透**纪律（本地优先 → 远端回源 → 写回缓存），
> 而不是另发明一套；"合并语义"收在一个 `fillMissing` 里，而不是在每个调用点各写一遍 if 判断。

### 10.2 缺口二：`work/tmp`、`work/pages` 的残留从不回收

这两处是"请求期间用完即删"的中间物，正常路径由 `finally` 兜住；但**进程被 kill / 容器被重建**时兜不住。
一次 500MB 附件解析被打断就留 500MB 死文件，`pages/` 更狠（300 页扫描件按 150 DPI 能到 GB 级）。
服务器无外网、磁盘稀缺，最终表现是"磁盘满了 → 所有解析失败"，且报错指向不了真凶。

**处置**：`WorkDirJanitor`（`@PostConstruct`）启动时按**年龄**清理 `tmp/`、`pages/` 中超过 12 小时的残留。
三个刻意的选择：① **按年龄而非清空**，不误伤在跑的解析；② **幂等**，不需要额外定时器（也就不会引入新的活体探针）；
③ **只清这两个目录**——`docs/`、`chunks/`、`vectors/`、`clean/`、`doc-meta.json` 是可回源/可重建产物，删了要重跑一次全量 OCR。

### 10.3 缺口三：`work/` 的性质被写错，导致排查方向错

原文档把 `work/` 当作共享卷描述（"两个副本写同一份"）。实际 `AI_WORK_DIR=./work` 是**每机 bind mount**，
两台各有一份。这个错误会把人引向"锁/覆盖"方向，而真正的问题是"局部冒充全局"。
已更正 §1.1，并把"重启后任务列表为空是**正确**语义"写进 §3.C（否则下一个接手的人会去"修复"它）。

### 10.4 护栏与验收

新增 **26 例**单测，钉住四处最容易被后续改动悄悄破坏的不变式：

| 测试 | 钉住什么 |
| --- | --- |
| `PipelineRevTest`（+4，共 10） | doc_id 三态：同附件同内容同版本 ⇒ 同 id；不同附件 ⇒ 不同 id；版本变 ⇒ 变；无指纹 ⇒ `null` |
| `DocMetaTest`（6） | 补空不覆盖、合并顺序无关、null/空串补入 no-op、结果永不产生 null、`toMap↔fromMap` 往返 |
| `DocMetaStoreRemoteTest`（6） | 批量回源一次、命中不回源、远端故障降级、`EMPTY` 不编造、local-only 行为不变、删除级联落盘 |
| `WorkDirJanitorTest`（4） | 只清超龄、fresh 保留、`docs/` 与 `doc-meta.json` 不动、缺目录/null workDir 不抛错、幂等 |

**链路级回归（同轮补的，跑的不是 mock 而是真实 HTTP / 真实解析管线）**

| 测试 | 侧 | 钉住什么 |
| --- | --- | --- |
| `AiLoadBalanceIntegrationTest`（9） | main | 真 socket 双实例：并发按在飞分流、5xx 换台并摘除、`submitParse` **不跨实例重发**、4xx 不摘不换、半开恢复、round-robin 2:1、**顺序调用也轮流**（真机事故的等价现场）、扇出对账三态（合并取高 rank / `_instance` / `unreachable`）、单条任务 4xx 继续问下一台 |
| `UploadTaskRetrievalE2ETest`（1） | ai | 解析完就能**查得到、引得到**：切片入库含关键词 → `EMBED/INDEX` 终态 → doc-meta 自证 → `work/vectors/<docId>.json` 已生成 → 作用域检索命中 → `chunk_key` 可回查到原切片且页号一致 → `ai.vector.lazy_backfill == 0`（向量是入库时算好的）→ 换项目作用域 `found==0` 且 `scope.filtered` 增长（确实被硬过滤） |
| `AiInstanceRegistryTest`（+1，共 6） | main | 顺序调用两台各半（修复前这里是 6:0——低并发退化成单机） |

全量：main **295 例**、ai **325 例**，均 **0 失败 0 错误**（ai 侧 1 例为既有跳过，`mvn -o test`）。

**真机验收（2026-11-05，两台主系统均已升 `v3.7.23`，AI 侧 `v1.2.15`）**

单测与真 socket 桩都盖住了"顺序调用压一台"这个缺口，但**是先把缺陷发到真机上才发现的**——所以验收结论以真机数字为准：

| 项 | 修复前（v3.7.22） | 修复后（v3.7.23） | 判定 |
| --- | --- | --- | --- |
| 顺序 20 次 `GET /api/ai/documents`（86 主系统） | 87:22 / 86:0 | 87:11 / 86:11 | ✅ 1:1 |
| 并发 20 次（86 主系统） | 87:35 / 86:9（3.9:1） | 87:22 / 86:22 | ✅ 1:1（§8.8 第 13 条门槛 3:1） |
| 顺序 20 次（87 主系统，升级后） | — | `requests` 20:20 | ✅ 1:1 |
| 并发 20 次（87 主系统，升级后） | — | 增量 10:12 | ✅ 1.2:1 |

摘除与半开（86 主系统）：`docker stop pm-ai-backend` → 连续 5 次问答请求**全部 200**（业务不中断），
快照 `86.down=true` 且 `requests` 不再增长（29 vs 25）；`docker start` 后**等 35s**（摘除窗口 30s）再发 6 次 → 全部 200、`down=false`（41 vs 28）。
主系统日志两行佐证：`WARN [ai] 实例被摘除 30s`（11:46:27）→ `INFO [ai] 实例已恢复`（11:47:15）。

**附件解析全流程真机回归**（新增脚本 `scripts/ai-flow-e2e.mjs`，走真实上传 + 真实 AI 服务，12 项断言）：

| 场景 | 素材 | 结果 |
| --- | --- | --- |
| 文本层 PDF | `合成样本1-资金批复(电子版).pdf`（2.8KB） | 五阶段 `PARSE→CLEAN→CHUNK(1)→EMBED→INDEX` 全 DONE；问答 4.7s 答出「8,645,500.00 元」，引用回指本附件 P1，snippet 与原文原句一致 |
| 扫描件表格（平台 OCR） | `合成样本3-支付报销单(扫描件表格).pdf`（85KB） | 解析 6.1s、2 切片；答出合计 7,982,300.00 并逐节点拆分（30% 2,394,690 / 40% 3,192,920，与合同金额自洽）；引用 P1 |
| 作用域隔离（附件维度） | 同项目两份文档 | 限定 `attachmentIds=[本附件]` 后引用 1 条，**未串**到同项目另一份文档 |
| 跨实例一致性 | 87 主系统问 86 解析的文档 | 同一 `docId`、同一页、同一组数字（两台共用 DB 与 OS 索引，正是无状态化该有的结果） |

⚠️ 踩到一个**枚举混淆**（脚本第一版）：附件索引状态的终态是 `READY`（`NOT_PARSED/PARSING/READY/FAILED`），
不是任务级的 `DONE`。按 `DONE` 轮询会空转到超时——明明已经 `READY + docId`。两个枚举一个是"这次运行成功"、
一个是"现在可检索"，用户侧看到的是后者。

⚠️ **未验**：项目维度隔离（`projectId` 换项目）在真机上无法构造对照——两台共用库，全库只有 1 个项目；
已改测更严格的**附件维度**（同项目内不串才是真事故）。

验收口径在 §四 的 5 条之外补 3 条：

6. **带作用域能命中**：`POST /admin/search` 带 `project_ids` 命中该项目文档（改造前必然 0 命中）；
7. **删除不泄漏**：`DELETE /documents/{docId}` 后 `doc_meta_entries` 回落、`doc-meta.json` 少一条；
8. **残留可回收**：造一个 13 小时前的 `work/tmp/*.pdf` 重启 → 被清掉，且 `work/docs/` 不受影响。

### 10.5 明确不做的两件事（取舍，而不是遗漏）

| 不做 | 为什么 | 什么时候做 |
| --- | --- | --- |
| 主系统主动推 `phase_code` / `doc_type` | 这两个字段目前**没有任何生产查询在用**（`AiScopeResolver` 只下发 `docIds`，`/admin/search` 只用 `project_ids`），而 `attachment_id`/`project_id` 已由解析时自证。为一组没人查的字段加一次跨服务调用 = 纯风险 | 真正需要"按阶段/资料类型过滤"时：落点是 `AiPipelineReportService.finish()` 里 `docId != null` 那一支（附件行在手、docId 刚拿到），加一个 `AiServiceClient.putDocMeta` + 10 行调用即可；`PUT /documents/{docId}/meta` 与 `fillMissing` 已就位，不必再改 AI 侧 |
| 存量文档的元数据回填 | 改造前根本没人写 meta，已解析完的文档在 OS 里就没有 `project_id`；重解析一次要跑全量 OCR，代价不成比例 | 只需运维动作、不改代码：按 `attachment.ai_doc_id` 逐条 `PUT /documents/{docId}/meta`（补录语义，可重复执行）。与 `POST /admin/reindex?force=true` 配套做效果最好——**先补 meta 再重建**，切片即带正确 `project_id` |

---

## 附录 · 调研记录（2026-11-05，MS2 定稿依据）

**线上实测（在 86 上执行）**

```
$ getent hosts app.lhim.com
10.254.208.80   app.lhim.com
10.254.208.60   app.lhim.com

$ curl -s -o /dev/null -w '%{http_code}' http://app.lhim.com:8180/api/health      → 400
   # body: 400 The plain HTTP request was sent to HTTPS port   （nginx）
$ curl -sk -o /dev/null -w '%{http_code}' https://app.lhim.com:8180/api/health    → 200
$ curl -sk https://app.lhim.com:8180/api/health
   {"code":0,"message":"ok","data":{"service":"project-manager-backend",...,"db":"up"}}
$ echo | openssl s_client -connect app.lhim.com:8180 -servername app.lhim.com | openssl x509 -noout -subject -issuer -dates
   subject=C=CN, ST=Guangdong, L=Shenzhen, O=Longhua, OU=Health Bureau, CN=lhim.com
   issuer =（同上，自签）
   notBefore=May 12 08:15:56 2026 GMT   notAfter=May  7 08:15:56 2046 GMT
$ curl -sk -X POST https://app.lhim.com:8180/api/ai/query/projects \
       -H 'Authorization: Bearer dummy' -d '{"limit":1}'
   {"code":401,"message":"作用域令牌无效（签名不符或格式损坏）：…","data":null}
   # 401 且是主系统原文 ⇒ 网关 /api/ai/query/* 路由正常，只差一个真 token
```

`curl -sk` 返回 `tls_verify_result=18`（self-signed certificate）——这就是 AI 侧必须 trust-all 的直接证据。

**代码核对（用于确认"已有底子"与"真实缺口"）**

| 结论 | 证据 |
| --- | --- |
| 租约列已存在 | `V15__ai_pipeline_flow.sql:48-49` `claimed_by` / `claim_expires_at`，`:67` 索引 `(status, priority, claim_expires_at)` |
| 领取/续约/回收已实现 | `AiPipelineClaimService` 的 `claim`(137) / `heartbeat`(248) / `release`(309) / `reclaimStaleClaims`(376) / `registerPushedClaim`(435) |
| 租约无人续约 | AI 侧 `grep heartbeat` 无命中；`PipelineReporter` 只做 stage/artifact/event/finish；`reclaimStaleClaims` 唯一调用点是 `claim()`，而 `claim()` 无调用方 |
| 无主系统 reindex 入口 | `grep -rn reindex backend/src/main/java` → **0 命中** |
| reindex 保护是进程内 | `ReindexService.start()` 遍历 `jobs`（实例内 `Map`）判 `RUNNING` |
| AI `/admin` 无鉴权 | AI 侧 `grep Interceptor\|Filter\|@Aspect` 仅命中 `RetrievalService`（非 Web 鉴权） |
| 单 baseUrl、无实例概念 | `AiHttpClientConfig` `.baseUrl(props.getBaseUrl())`；`AiServiceClient` 只有 `chatClient` / `fastClient` 两个字段 |
| 对账只问一台 | `AiTaskService.syncPendingTasks()`(317) 单次 `ai.listTasks()`；`applyRemote`(346) 对"查不到"直接判死 |

