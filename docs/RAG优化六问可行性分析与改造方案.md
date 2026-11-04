# RAG 优化六问：可行性分析与改造方案

> 日期：2026-11-04 ｜ 范围：P1 评估体系、切分基线、bbox 布局分析、RRF 融合、引用核验与置信度、biz_query 优化
> 方法：先对照 2025 企业级 RAG 主流方案，再逐条对本仓库代码/服务器 env 实测核验，最后给改造点与工作量
> 关联文档：`docs/向量知识库架构评估与优化路线.md`（总体路线 P1~P7）

---

## Q1 评估体系 = 预设常见问答？工作量大吗？企业怎么做？

**可以做这个类比，但不完整。** 评估体系 = `测试集（golden dataset）+ 自动跑批脚本 + 指标口径 + 回归门槛` 四件套。"预设问答"只是第一件。

### 企业级方案示例（主流做法）

| 组成 | 具体内容 | 企业工具 |
| --- | --- | --- |
| 测试集 | 50~200 条真实问题 + 参考答案 + **引用来源标注**（哪个文件第几页） | 人工标注 + 从日志捞真实提问 |
| 指标（检索侧） | recall@5（正确页面在召回前 5 的比例）、MRR@10、context precision | ragas / deepeval / LangSmith |
| 指标（生成侧） | **faithfulness**（答案是否只基于 retrieved context）、answer relevance、**引用准确率**、**拒答正确率** | ragas 的 faithfulness 用 LLM 当裁判 |
| 回归门槛 | 每次改切分/清洗/模型先跑批，指标跌破阈值（如 recall@5 掉 5%）即阻断发版 | CI 集成（LangSmith/自研脚本） |
| 线上反馈 | 用户点"回答有误"→ 进评测集下一轮 | 前端埋点 |

典型企业指标红线（来自生产实践）：recall@5 ≥ 0.85、faithfulness ≥ 0.9、拒答正确率单独测、引用准确率 ≥ 0.9。

### 对本项目：工作量与建议

- **规格**：30 条起步（够做回归判断），从现有附件（概算批复/施工合同）出题并标注"答案在第几页"；
- **工作量**：标注 0.5~1 人天（30 条 × 5 分钟）；跑批脚本 1~1.5 人天（调 `/api/ai` 检索+问答、算 recall@k/faithfulness、输出报告）；CI 接入 0.5 人天；
- **收益**：切分改进（P4）、清洗规则调整、模型更换从此**有客观依据**——这也是当前 P4 开不起来的唯一原因；
- **成本提醒**：faithfulness 用 LLM 当裁判，30 条 × 2 次调用 ≈ 60 次 chat，每次几秒——可接受。

**结论**：工作量小（2~3 人天一次性），是后续所有调优的前置。**建议第一批就做。**

---

## Q2 切分现状（实测）与基线

### 实测（87 服务器 `ai/.env`）

```
AI_CHUNK_IMPROVED=false     ← 未开启（legacy 固定字数切分生效中）
AI_CHUNK_CHARS=500
AI_CHUNK_MAX_CHAR_LEN=2000
AI_CHUNK_OVERLAP_RATIO=0.12
AI_CHUNK_STRUCTURE_AWARE=true
AI_CHUNK_TABLES_WHOLE=true
AI_CHUNK_PARENT_SUMMARY_CHARS=200
AI_CLEAN_ENABLED=true / AI_PIPELINE_CLEAN_REV=1   ← 清洗已开
```

**结论**：切分改进未开启（`IMPROVED=false`），下面 5 项参数当前**不生效**，只有 `AI_CHUNK_CHARS` 在 legacy 下生效（500 字断开）。这也是合同表格会被切断的原因（46 切片的合同里表格被 500 字截断）。

### 基线具体做什么、怎么算达标

1. **建基线数据集**（Q1 的 30 条：问题 + 正确页码标注）；
2. **跑当前配置**，记录三个数：`recall@5`、`MRR@10`、`faithfulness`；
3. **切到 improved 后 force reindex，再跑同一批**；
4. **达标判据**：recall@5 **只升不降**（或降 ≤2 个百分点）且 faithfulness 不降；表格类问题（"合同付款节点金额"）的 recall@5 应**显著提升**（表格整块后应能从"召回失败"变"召回成功"）；
5. 若达标 → 保持 improved + 更新基线；不达标 → 回退 `IMPROVED=false` + `CHUNK_REV` 递增 + 再 reindex（rev 隔离，不会混存）。

---

## Q3 bbox 级布局分析是什么？现状有没有？

**是什么**：PDF 页面先做版面检测（layout analysis），给每个区域一个 `label + bbox`（坐标框）——`title / paragraph / table / figure / header / footer / seal`。OCR 在这个框内识别文字。有了框就能做三件事：
1. **阅读顺序重建**（双栏 PDF 先左栏后右栏，不会左右交错）；
2. **表格结构还原**（表头/表体/合并单元格归属，按行切分时每片重复表头）；
3. **按位置精确剔除**（页眉/页脚是"位于页首/页末固定 y 区间且跨页重复"的块，比 c1 的"跨页重复行"更精确，不会误删正文里的重复句）。

**现状（重要发现）**：**平台 OCR 已经返回 blocks（label + bbox），我们存进了 `work/docs` 的 `PageInfo.blocks`，但清洗/切分从未使用**——因为 `BlockRef` 只有 label+bbox、没有"行号/行文本"，无法把"某一行"映射到"某个块"。所以：
- c5（表格分离）只能靠 markdown 竖线结构识别表格，**无竖线的表格（平台 OCR 常见的框线丢失）会被当正文切碎**；
- c1（页眉页脚）靠"跨页重复行"判定，合同里每页重复的表头行有被误删的理论风险；
- 双栏公文（少见）会乱序。

**要做的处理**（工作量 3~5 人天，含测试）：
1. `BlockRef` 增加 `text` 或"行区间"字段（解析平台响应时把块内文本落地）；
2. 按 bbox 的 y 坐标把"行"归属到块（行 y 落在块的 y 区间内）；
3. c1 增加"块级判定"：label=header/footer 的块整块剔除（比重复行更准）；
4. c5 增加"块级表格"：label=table 的块整块标记为 table_range（而不是依赖竖线）；
5. 切分时 label=table 的块整块成片（现有 `TABLES_WHOLE` 已支持"表格整块"，只差把块喂进去）。

**对问答的直观提升**：
- 表格数值问答（合同付款节点、概算汇总）**从"读不懂"到"读得懂"**——目前 46 切片的合同表格被 500 字截断，模型看到"有表头没表体"；
- 引用页码更准（块级页码归属）；
- 页眉/页脚/水印剔除更干净（块级位置判定），减少噪声召回。

**优先级**：P3~P4 之间，**与切分改进同批做**（都依赖"结构"信息，一起改一次 reindex 就够）。

---

## Q4 RRF 融合权重：是不是加配置就行？

**不是，需要改代码。** 实测 `RetrievalService` 的融合是**应用层硬编码的串行拼接**：

```java
// 现状：向量榜全部 + 关键词榜前 recall/2，LinkedHashSet 去重（不是加权融合）
Set<String> candidates = new LinkedHashSet<>(topKeys(vecScore, effectiveRecall));
candidates.addAll(topKeys(kw, Math.max(1, effectiveRecall / 2)));
```

- 语义分与字面分**量纲不同**（余弦 ∈[-1,1] vs BM25/字面分无界），直接并列会"向量永远优先"；
- OpenSearch 侧的 `isHybrid()` 只控制 OS 是否用 BM25+kNN 混合查询——但当前**检索候选来自本地 work/docs 的切片**（`loadChunks`），OS 只做召回，融合发生在应用层。所以纯改 OS 配置无效。

**改造点**（1~1.5 人天，含回归）：
```java
// RRF：score(d) = Σ 1/(k + rank_i(d))，k 经验值 60
// 配置项：AI_RETRIEVAL_RRF_K=60、AI_RETRIEVAL_HYBRID_VECTOR_WEIGHT=1.0、AI_RETRIEVAL_HYBRID_KW_WEIGHT=1.0
Map<String, Double> fused = new HashMap<>();
for (int i = 0; i < vecRanked.size(); i++)
    fused.merge(vecRanked.get(i), VECTOR_WEIGHT / (k + i + 1), Double::sum);
for (int i = 0; i < kwRanked.size(); i++)
    fused.merge(kwRanked.get(i), KW_WEIGHT / (k + i + 1), Double::sum);
```
配套：`AiSettings.Retrieval` 加三个配置字段（`.env` 可调），融合后按 fused 排序取 recall，再做 rerank。**改动集中在一个方法 + 一个配置类**，回归靠 Q1 基线。

---

## Q5 引用核验与置信度：复杂吗？有性能损耗吗？

### 方案（复用现有 rerank，不引入新模型）

- **引用核验**：对每条引用 `[n]`，把"该引用所在的答案句子"当 query、"引用切片文本"当候选，调 `vec.rerank()` 打分 → 得到"支撑度"。低于阈值（如 0.3）标为"弱引用"（前端黄标提示"引用可能未直接支撑该结论"），**不做硬拒答**（避免误伤）。
- **置信度阈值**：`置信度 = f(rerank_top1 分数, 引用数, 弱引用占比)`；低于阈值时在答案前置"仅供参考"提示，或对"检索为空/全弱引用"直接返回既定拒答话术（现在已有"没有可检索文档"的拒答分支，扩展即可）。
- **可选**：答案生成后让 LLM 自评（"每条结论是否能在引用中找到依据"）——准确率更高但成本翻倍（多一次 chat），建议仅对高风险问答（合同金额类）开启。

### 复杂度与性能

| 项 | 评估 |
| --- | --- |
| 代码改动 | 1~1.5 人天：`AiChatService` 生成后加校验步骤；`RerankHit` 复用；前端引用标签加"弱引用"状态 |
| 性能损耗 | 每条引用 1 次 rerank；引用通常 2~5 条 → rerank 批量一次调用（现有 batcher 支持批量），实测 rerank 单次 200~500ms → **一次问答 +0.2~0.5s**；可异步（先返回答案、校验结果随后补充标记） |
| 失败兜底 | rerank 不可用 → 跳过核验（不阻断答案，标注"未校验"） |

**结论**：复杂度低（复用现成 rerank 通道），性能可接受；建议作为 P6 的"低成本高感知"项，先做"弱引用黄色标记"，置信度阈值后置。

---

## Q6 biz_query 现状与优化

### 现状（代码事实）

- **通道**：主系统 `/api/ai/query/{entity}`，AI 侧工具名 `query_business_data`，**只在主系统下发了 biz_query 通道时才注册给模型**（不传就不注册，避免模型调空工具）；
- **安全模型**：AI **不直连库、不生成 SQL**；只传 `entity + filters + limit`，主系统侧白名单校验（filters 先过白名单，防拼接）；scope_token 短时效（300s）鉴权 + 项目范围收敛；
- **entity 只有 4 个**：`projects`（按名称/状态/类型/年份过滤）、`contracts`（按供应商等）、`payments`（按付款节点等）、`stats`（**预定义统计口径**，如 `phase_attachment_count`）；
- **能力边界**：过滤 + limit（≤100）+ 预定义聚合；**不支持任意聚合**（"今年合同总额环比"这类要新增 stats.kind）；
- **留痕**：每次问答的 bizQueryCount / bizEntities 进 `ai_ask_log`（审计可倒查）。

### 优化路线（按投入产出排序）

| 序号 | 内容 | 工作量 | 效果 |
| --- | --- | --- | --- |
| 1 | **扩充 stats 统计口径**（合同总额/已付/执行率环比同比、项目按状态/年度计数、逾期阶段统计等）——纯主系统侧加 case，AI 侧零改动 | 每个口径 0.5 人天 | 覆盖 80% 的"数字类"提问，问答从"查不到"到"能算" |
| 2 | **扩充 entity**（attachments 找附件、phases 进度、divisions 分工） | 1~2 人天 | 覆盖"哪些附件/哪个阶段/谁负责"类问题 |
| 3 | **工具描述语义层**（entity 的可用 filters 与字段含义写进 tool schema 的 description） | 0.5 人天 | 模型少幻觉、少无效调用（现在模型不知道能按什么维度筛） |
| 4 | **检索自校验**（模型看到检索结果后自问"是否回答了问题"，不满足则换关键词/改调工具） | 1~2 人天 | 减少"答非所问"，对齐主流 Agentic RAG 的自校正循环 |
| 5 | **受限 NL2SQL**（可选、最后一档） | 5~8 人天 | 自由聚合，但需：仅 SELECT、表/列白名单、只读从库、SQL 超时熔断、结果行数上限。**政府库合规风险高，建议仅在设计评审通过后做** |

**结论**：现状 = "受控查询雏形，安全模型正确，覆盖有限"。先做 1~3（低成本、无合规风险），第 5 项最后评估。

---

## 汇总：改造清单与建议顺序

| 优先级 | 项 | 工作量 | 前置 |
| --- | --- | --- | --- |
| **A（先做）** | Q1 评估体系（30 条 golden set + 跑批脚本 + 回归门槛） | 2~3 人天 | 无 |
| **B** | Q2 切分改进 + Q3 bbox 布局分析（同批，一次 reindex） | 切分 0.5 人天（参数+重建）；bbox 3~5 人天 | A |
| **C** | Q4 RRF 融合（代码改造 + 配置化） | 1~1.5 人天 | A |
| **D** | Q6-① 扩 stats 统计口径 + Q6-②③ 扩 entity/语义层 | 3~4 人天 | 无 |
| **E** | Q5 引用核验（弱引用标记） + 置信度阈值 | 1~1.5 人天 | A（需要 faithfulness 基线） |
| **F** | Q6-④ 检索自校验 | 1~2 人天 | E |
| **G（最后评估）** | Q6-⑤ 受限 NL2SQL | 5~8 人天 | 设计评审 |

---

## 决策点（2026-11-04 用户已确认）

| # | 决策点 | 结论 |
| --- | --- | --- |
| 1 | recall@5 验收门槛 | **0.8**（MRR@10 0.7 / faithfulness 0.9 / 拒答 0.8 / 引用准确率 0.9） |
| 2 | bbox 布局分析 | **本期先试点验证效果**，提升不明显则不启用（附件多为文本类 PDF）；试点方式：对同一批 QA 对比开/关 recall 与表格题表现 |
| 3 | 弱引用提示 | **标黄显示**，不影响主流程 |
| 4 | 受限 NL2SQL | **内网环境 + 本地千问模型，可开放数据库读取**——但仍坚持「只读 + SELECT-only + 白名单 + 超时熔断」，不做写操作 |

## 已生成的评估资产（待确认后启用）

- `ai-backend/eval/qa-checklist.md`：**30 条问答清单草案**（人读版，含页码标注与参考要点），覆盖 fact 8 / table 10 / clause 8 / cross_page 3 / refusal 3 + 2 条结构化题（待定）；
- `ai-backend/eval/smoke-30.json`：同内容的机器可读版本（`status=draft-pending-user-confirmation`）；
- 确认后：改 status=confirmed → 写跑批脚本（检索 + 问答 + 指标计算）→ 跑现有基线 → 开切分改进做对照。
