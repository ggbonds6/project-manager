# 迭代记录（开发进度日志）

> 本文件记录本系统从设计到前后端实现各迭代的进度、交付内容与验证情况，随每次迭代更新。

## 项目速览

| 项 | 内容 |
| --- | --- |
| 定位 | 单位内部政府信息化项目全生命周期管理（硬件 / 软件两类项目） |
| 前端 | React 18 + TypeScript + Vite + Ant Design 5（`frontend/`） |
| 后端 | Java 17 + Spring Boot 3.3.5 + MyBatis-Plus + 自研迁移 Runner（`backend/`） |
| 数据库 | 崖山 YashanDB（Oracle 模式）主备集群（主 10.254.212.106 / 备 10.254.212.107:1688，库/schema `PM`，业务账号 `pm`；v3.0 起，替代 MySQL 8 + Flyway）；迁移脚本 `db/migration-yashan/` **V1~V20**（**V21** 已由 `code-1.45` 预留：`ai_ask_log.answer_payload`，尚未落地） |
| 认证 | JWT + BCrypt，角色 ADMIN / MANAGER / VIEWER（v3.7.x 起五角色体系，开放厂商 / 监理） |
| 附件存储 | 抽象 `AttachmentStorage`：默认本地盘，可切**华为 OBS**（`app.storage.type`）；归属分四类 `PROJECT` / `PROJECT_PHASE` / `CONTRACT` / `PAYMENT`；**AI 解析产物另存 OBS `pm-ai-docs`**（`code-1.43` 起，检索以 OS 为事实源） |
| 需求基线 | `docs/政府信息化项目管理系统-设计方案.md`（设计与实现同步稿，Q1–Q15 处置状态见 §11） |
| 脚本清单 | `scripts/README.md`（发版打包 / 演示数据 / 开发机数据库工具 / 文档体检 `check-docs.mjs`） |
| 当前版本 | **v3.7.19**（2026-11-05，`code-1.43/1.44`）：AI 无状态化 **MS1 上线**——解析产物 OBS 持久化（`pm-ai-docs`）+ 检索/清单 OS 驱动 + 会话系统（**V20**），86/87 已部署验收。下一包 **v3.7.20**（`code-1.45`：88% 进度缺口修复 + 对话工作台重构，含唯一一次 DDL **V21**，**尚未实施**） |
| ai-backend | **`ai-1.2.14`**（2026-11-05）：Java 版 AI 能力服务（Spring Boot 3.3.5 / Java 17，**与主系统同栈**），**独立构建与部署**（默认 8100、独立镜像与发版，不动主系统）；附件解析 + 平台 OCR + 文档库/问答 + **检索链路（Embedding 召回 + Reranker 精排，向量后端可切 `local`/`opensearch`）** + **结构化引用 `citations`**（答案按 `[n]` 标注、可跳附件第 N 页）；接口 `/analyze`、`/documents`、`/upload-tasks`、`/chat`、`/admin/reindex`、`/admin/search`；**发版链路与主系统对齐**（`make-release.ps1 -Project ai`，见 v3.6.2）；见 `ai-backend/README.md`。原 Python 版 `ai-service/` **已删除**（知识资产迁入 `ai-backend/docs/`） |
| 仓库 | GitHub `ggbonds6/project-manager`（main 分支，全程 git 管理） |

## 迭代总表

> **「工程」列＝这一轮影响哪些交付物**（按 `git show --name-only` 的实际改动文件判定，不是编号）：`main` 主系统镜像 / `ai` AI 能力服务镜像 / `main+ai` 两侧都改 / `tooling` 部署与脚本工具链（不出镜像）/ `docs` 纯文档。
> 「交付摘要」只写结论（做了什么 + 关键数字 + 出包版本，控制在 150 字内）；过程、根因、踩坑与未验证项一律放「各迭代明细」。编号规则见文末「变更记录说明」。

| 迭代 | 日期 | 工程 | 主题 | 交付摘要 | 提交 |
| --- | --- | --- | --- | --- | --- |
| v0.1 | 2026-09-02 | docs | 需求与设计 | 设计方案评审稿 + 静态 Demo（Mock 20 项目，9 张逻辑表） | `1e3d95d` |
| v0.2 | 2026-09-02 | main | 前后端骨架 + 认证 | Spring Boot + MyBatis-Plus + Flyway；前端骨架/登录/主布局；健康/字典接口 | `cc30866`、`0926947` |
| v0.3 | 2026-09-02 | main | 项目核心（M3/M4） | 项目 CRUD/筛选分页/自动编号/阶段推进/附件/付款/日志；前端列表卡片与详情五页签 | `abfd7f6`、`c4e4578`、`f9e8780` |
| v0.4 | 2026-09-02 | main | 演示数据与环境 | 本机环境配套 + seed-demo（10 项目）；修复自动编号撞唯一索引 | `d8aec3c` |
| v0.5 | 2026-09-02 | main | UI 优化与缺陷修复 | Hooks 崩溃修复；附件中心按归属分组/过滤/直达上传；迭代记录机制 | `2fd16fd`、`23f511c` |
| v0.6 | 2026-09-02 | main | 瀑布流 UI + 附件 Mock | 详情页瀑布流还原；seed-attachments 为各阶段补齐 255 附件（pdf 可预览） | `4fcf1fb` |
| v0.7 | 2026-09-02 | main | 工作台 + 统计（M5） | /api/dashboard 与 /api/stats/*；工作台页与统计页（ECharts，筛选联动） | `9c9e120`、`896e920` |
| v0.8 | 2026-09-02 | main | 系统管理（M6） | 管理接口（仅 ADMIN）：用户/部门/字典/阶段模板/操作日志；前端系统管理页 | `4f9e2b9`、`221c31d` |
| v0.9 | 2026-09-02 | main | 界面与交互评审调整 | 移除部门维度；搜索按钮化；付款节点可设置/清除；附件折叠分组+在线预览；日志评论样式 | `a65dc2a` |
| v1.0 | 2026-09-02 | main | 清理部门 + 标签/付款/预览升级 | 数据库/后端彻底移除部门（V3）；付款收敛管理员；付款节点横幅；标签字典 tagDict；筛选草稿化 | `c0dce44` |
| v1.1 | 2026-09-02 | docs | 文档实时性机制 | 设计稿升级"设计与实现同步稿"（§0/§13/§14）；README/ITERATION 同步约定 | `59d440d` |
| v1.2 | 2026-09-02 | main | 一键启动 + 附件全屏 | start-dev.cmd/stop-dev.cmd；附件预览全屏（Esc/按钮退出，保留下载） | `9c7d4f8` |
| v1.3 | 2026-09-02 | main | 父子项目 + 合同模型 | Flyway V4：parent_id、contract 表、contract_id；合同可覆盖多子项目；统计口径=核算单元；前端折叠树/合同面板；种子 v2 | `4727858`、`7f625ef`、`7d0f56f`、`88385a0` |
| v1.4 | 2026-09-02 | main | 独立合同口径 + 容器化 UI | 合同一律独立（多覆盖拒绝）；顶层=汇总容器（隐藏流程/资金，展示子项目汇总）；二级列表分组卡片；seed v3 | `969f9c2` |
| v1.5 | 2026-09-07 | main | 评审迭代整理（本机） | 子项目/子项目页签卡片网格；资金情况"合同-付款"折叠父子结构+金额实时同步；合同附件与附件中心互通；列表/附件筛选多选；移除甲方单位筛选；部署按平台分类+Docker 一体化；SSH 指引；文档维护硬化 | `9a8e387`、`6f02c99` |
| v1.6 | 2026-09-07 | main | 附件类型字典/白名单 + 在线预览扩展 | FILE_TYPE 字典（V5）+ 上传白名单 + 类型配色；docx/xlsx/md 在线预览，doc/ppt/ofd 明确提示下载 | `9f8c7bc` |
| v1.7 | 2026-09-07 | main | 附件预览试扩展（OFD / .doc） | 试集成 `@sharp9/ofdjs`（OFD 首页 Canvas）与 `.doc` 内容嗅探（实为 docx 才渲染）；不稳定/失败自动回落"请下载查看"，不影响其他格式 | `1609b79` |
| v1.8 | 2026-09-08 | main | 项目概览：README 式介绍 + 功能模块清单 | 新表 `project_overview`（V6：intro_md + modules_json）；详情接口带 overview；项目信息页新增"项目介绍(Markdown 渲染)/功能模块(两级)"展示与编辑；提供演示概览 mock SQL | `cc7a0c4` |
| v1.9 | 2026-09-08 | main | 流程模板线性化完善（看效果版） | 模板页按类型(HW/SW)线性维护增强：阶段上移/下移调序、复制阶段、权重合计提示、列表按顺序号排序；后端同类型阶段重名校验与项目类型校验 | `0069485` |
| v2.0 | 2026-09-08 | main | 流程模板设计器（Tab 多模板 + 画布/列表） | V7 多套模板 `phase_tpl` + `tpl_id` 归属；模板 CRUD/复制/设默认/阶段批量保存；设计器支持 Tabs + 画布拖拽 + 列表双视图 | `d0289b4` |
| v2.1 | 2026-09-08 | main | 阶段说明/关键材料/画布坐标（数据层） | V8：模板加阶段说明 `guide`、关键材料 `key_materials`，`project_phase` 同字段快照；`phase_tpl.flow_json` 存节点坐标与连线 | `ec38485` |
| v2.2 | 2026-09-08 | main | X6 画布编辑器 + 展示/列表折叠视图 | 画布改 AntV X6（拖放/连线/节点配置，按拓扑定阶段顺序）；新增竖向「展示」视图与折叠列表；详情阶段加说明/材料折叠区 | `0f3aa67` |
| v2.3 | 2026-09-08 | main | 去除画布，回归折叠阶段列表 | 移除 X6 画布与依赖；流程模板只留 Tab 多模板 + 折叠阶段列表（说明/工作/材料/附件/操作）；补 20 个内置阶段演示数据 | `741de1c` |
| v2.4 | 2026-09-08 | main | 阶段表单弹窗修复 + 冗余清理 | useFormModal 默认宽度加大、阶段表单标签改短并把提示说明放到输入框下方（不再被输入框遮挡）；阶段列表去掉"有说明"标签；移除画布遗留代码/接口与 `phase_tpl.flow_json` 字段引用（含 GET/{id}、saveFlow） | `0739c77` |
| v3.0 | 2026-09-09 | main | 数据库国产化：MySQL → 崖山 YashanDB | V1~V8 崖山迁移脚本 + 自研 Runner 替代 Flyway；依赖/方言/7 处手写 SQL 全量改造，主备 TAF；11 张表数据核验一致，本机 MySQL 下线 | `295d1b0` |
| v3.1 | 2026-09-09 | main | 附件存储对象化（华为 OBS） | 新增 `AttachmentStorage` 抽象（local / OBS 可切），对象置于桶内 `uploads/` 前缀；存储无关化 + 流式下载；存量附件已上传桶，元数据零迁移、前端零改动 | `8374e54`、`75877a7` |
| v3.1.1 | 2026-09-10 | main | 部署资产整理 + 库名口径修正 | 定稿「服务器不存源码」：deploy compose（无 build、`pull_policy: never`），运行目录只需 compose + `.env`；清理 `demo/` 与 `deploy/linux/` 共 1779 行；库名统一为 `PM` | `e7f9754` |
| v3.2.0 | 2026-09-10 | main | 附件后台上传 + 大文件超时根治 | 三层超时（axios 30s / nginx 60s / OBS 60s）→ 改两段式后台上传：暂存 + 登记任务即返回，线程池推存储并回写进度（V9）；超时放宽到 10min / 300s | `4c5153a` |
| v3.3.0 | 2026-09-10 | main | 上传上限 500MB + 上传入口独立化 | 单文件上限 100MB→500MB（nginx 600m）+ 超限友好提示；上传与弹窗解耦（全局 `UploadTaskProvider` + `UploadTaskCenter`）；`pm-upgrade.sh` 自动切 `IMAGE_TAG` | `bf1cc96` |
| v3.3.1 | 2026-09-11 | main | 修表单弹窗回显错位 + 开发机一键重建 | 修 `useFormModal` 回显错位（`resetFields` 移入 `useEffect`，4 处复用一并修好）；新增 `scripts/dev-reload.sh` | `2b36154` |
| v3.4.0 | 2026-09-17 | main | 合同管理 tab + 项目分工 tab | V10 扩合同字段（类型/甲方/日期/状态/收款账户/质保/结算）+ 2 个字典；新增 `project_division`（父子模块/负责方/计划/进度）；详情页加两个 tab | `5ce3467` |
| v3.5.0 | 2026-09-17 | main | 资金/合同职责重划分 + 多合同结构修复 | 资金情况改为「一笔付款一行」+ 展开行（V11 补付款留痕与收款账户快照），合同管理只管登记与附件；V12 新建 `project_contract`，修掉「一个项目只能一份合同」的单指针缺陷 | `9b43b60` |
| v3.5.1 | 2026-09-17 | main | 修 React #310 + 演示数据补全 + 死代码清理 | 修 #310（6 个 hook 误放在提前 return 之后）；补演示合同含 4 份待签订；新增 `demo-reset.sql` / `db-sql.sh`；前后端死代码清零；定「不做浏览器端到端验证、不主动重建镜像」两条约定 | `e76a183`、`7e65171` |
| ai-0.4.0 | 2026-09-18 | ai | 移除本地 OCR + P0 规范化 | 实测平台 OCR 金额与大写全对、本地 RapidOCR 金额全丢 → 删本地 OCR 与降级，平台不可用直接报错；补 ruff + pytest + 结构化日志；`calculate` 改 `Decimal` 返回字符串 | `9e7ea27`（四份文档归档）、`0440563`（v0.4.0）；v0.3 基线 `4240363` |
| ai-0.5.0 | 2026-09-18 | ai | 检索链路接通（Embedding 召回 + Reranker 精排） | 接入 Embedding（4096 维，平台不支持 MRL 降维）+ Reranker，实现「向量 + 2-gram 关键词 → 去重融合 → 精排」；向量不可用降级关键词并写 `note`；55 例全绿，真实网关未验证 | `2e729e9` |
| ai-1.0.0 | 2026-09-20 | ai | AI 服务全量 Java 化（ai-service → ai-backend） | Python/FastAPI 全量移植为 Spring Boot 3.3.5：平台 OCR、PDFBox 解析、BigDecimal 校验、LLM 工具循环、检索链路；接口与响应逐字段一致；真实网关实测通过，74 例全绿 | `7f232c9` |
| ai-1.0.1 | 2026-09-20 | ai | 删除 Python 侧，知识资产迁入 ai-backend | `ai-service/` 50 个受控文件删除，2 份接口手册 + 4 份规划文档 + 实测结论迁入 `ai-backend/docs`；修正 PDFBox 换行归一，与 PyMuPDF 逐字节一致 | `4301cf6` |
| docs-1.0 | 2026-09-20 | docs | 文档与脚本集约化重整 | 修 ITERATION 总表内空行断表；新增 `docs/README.md` 文档地图 + 重写 `scripts/README.md` 脚本清单；核减 7 份过程性文档；维护约定写入 README | `fc179f5` |
| docs-1.1 | 2026-09-20 | docs | 文档同步性审计 + 目录整理 + AI 前端方案 | 审计修 2 处口径不一致（当前版本、详情页签 5→8）；确认全仓无 Python 残留；仓库上移至 `Desktop/project-manager`；新增《AI前端与集成方案》（否决独立前端，并入主系统） | `cc73509`（§⑤ 为 `a4cb785`） |
| v3.6.0 | 2026-09-20 | main+ai | AI 与知识库 P0：并入前端 + 代理层（V13） | 新增 `/ai` 菜单与全局悬浮问答（共用同一对话组件）；引用可跳原文第 N 页；V13 建三表 + `module/ai`（作用域与权限在主系统收口）；上传后自动触发解析；`mvn test` 66 例全绿 | `7299404` |
| ai-1.1.0 | 2026-09-20 | main+ai | /chat 结构化引用 + 请求字段名对齐 | 新增 `CitationRegistry`，响应追加 `citations`（页码/片段/分数）；修 `doc_ids` 与 `docIds` 不一致导致的静默丢参；94 例全绿，真实网关 e2e 通过 | `7299404` |
| docs-1.2 | 2026-09-20 | docs | 开发机脚本 PowerShell 化 + 文档收口 | make-release / dev-reload / db-sql 转原生 `.ps1` 并删 `.sh`；定 UTF-8 带 BOM + CRLF；三脚本 × 2 版本解析校验 6/6；修正「nginx 直连 AI」的矛盾结论 | `7299404` |
| docs-1.3 | 2026-09-20 | docs | 专项论证：不引入 LangChain4j | 逐环节对照（解析/切片/检索/重排）+ 会话记录三条硬伤（只有 memory 无 history、淘汰即删、状态进 AI 服务）→ 不引入；给出三条接缝与量化重估触发条件 | `26072ad` |
| v3.6.1 | 2026-09-20 | tooling | 部署补全 AI 接入参数 | 两个 compose 给 backend 补 6 个 `AI_*` 变量 + `host-gateway` 映射（原先默认 `127.0.0.1` 必然不可用）；新增 ai-backend 服务器专用编排；四个编排 `config` 校验 exit 0 | `5cff88f` |
| v3.6.2 | 2026-09-23 | tooling | 构建提速 222s→24s + AI 发版链路对齐 | Dockerfile 编译阶段改 `$BUILDPLATFORM` + cache mount：后端 mvn 222s→24s、前端 218s→103s；发版脚本支持选 main 或 ai；两包 load 验证通过 | `c13a054` |
| v3.6.3 | 2026-09-23 | tooling | 服务器「一个根 + 两个隔离项目 + 统一入口」 | 布局定为 `/home/lhim/pm/{pm.sh, main/, ai/}`；新增 `pm.sh`（启停/升级，自动 load + 切 `IMAGE_TAG` + 健康检查含 `db:up`）；一键启动含 AI；迁移见手册 §0.4 | `abbb0bb` |
| v3.6.4 | 2026-09-23 | tooling | 部署流程一页纸重排 + 容器名冲突提示 | 手册 §0 改为照抄即用的线性清单（主系统 6 步 / AI 5 步 / 日常 / 迁移 / 报错速查），解释性内容后移；补滚动升级与 AI 自检口径；`pm.sh` 失败分支直接打印补救命令 | `fa4c426` |
| v3.6.6 | 2026-09-23 | main | 修生产 500（缺 reactive-streams）+ 深度自检 | 解析报 500 的根因是运行期缺 `reactive-streams`（`RestClient` multipart 引用），补依赖 + 新增真 socket 回归；自检改三态 + 深度自检 | `5c0bcc4` |
| v3.7.0 | 2026-09-23 | main+ai | P2 受控查询 + 口径同源 + 评测集 | 新增工具 `query_business_data`，结构化事实反向回调主系统受控查询（4 个 RPC + 300s `scope_token`，越权在 mapper 前拒绝）；口径抽公共 Service；V14 留痕；35 题评测集 | `0b49917` |
| docs-1.5 | 2026-09-23 | docs | AI 模型调用配置评估 + 并发上限推导 | 逐调用点给真实配置与量化推导：问答上限 ≈0.16 QPS 由重排单点决定（recall 50→20 可 2.5×）、向量化只跑出平台 12%；结论「队列要做薄」——主系统 DB 唯一事实源 + 抢占领取，不在 AI 侧再建队列 | `81ff293` |
| docs-1.6 | 2026-09-23 | tooling | OpenSearch 部署手册与部署资产 | 定稿单节点（8 核/16G、1 分片 0 副本）；2 节点 quorum=2 挂一台即不可写，明确不推荐；路线由 Docker 改为 tar.gz + systemd，部署根 `/home/opensearch/`；含容量口径与秒级回滚到 `local` | `58ef5cb`、`814f2e7`、`f0b410a`、`018c3bf`、`c875660`、`fa8975b`、`69c074c`、`81ec178`、`2c3fbca`、`b4de707`、`403662b`、`85a8ff8` |
| ai-1.2.0 | 2026-09-23 | ai | 接入 OpenSearch 向量后端 + P0 参数优化 | 原生 REST 接 OpenSearch（`_bulk` 幂等 / kNN 作用域硬 filter / reindex 断点续跑，集群不可达 503 不回退）；P0 七条含分级超时、每模型信号量、队列满 429 诚实失败；180 例全绿 | `d72f608`（应用代码）、`bf2ccb1`（文档） |
| docs-1.8 | 2026-09-23 | docs | 全链路 RAG 完整性评估（只评估） | 五环节评级（解析 B / 清洗 D / 切分 C / 召回 B- / 生成 B）+ 22 条缺口清单 + 9 个量化触发点；首次登记「每次检索把作用域切片全量 `_bulk` 重写」等问题 | `793846c`（文档本体）、`6d29946`（哈希回填）、`71ee908`（口径收紧） |
| docs-1.9 | 2026-09-23 | docs | RAG 流水线设计与并发管理（只设计） | 七阶段契约（含幂等键/超时预算）、V15 DDL 草案（任务扩 13 列 + 新建 3 表）、任务 7 状态与 11 条合法迁移；L1 业务闸门 + L2 模型并发两级单向；参考 data-classification 给 8 条否决清单 | `8155cb6`（文档本体）、`4b2490d`（哈希回填）、`007857c`（口径收紧：§1.2 的 V15 扩列数 12→13 列） |
| code-1.0 | 2026-10-13 | ai | RAG 流水线 P0-α（AI 侧三项修正） | 删掉查询侧每次检索的全量 `_bulk` 重写（原估算 575MB/问）、作用域改请求级硬下推（含密级，越界返回 `scope_violation`）、OpenSearch `HttpClient` 改单例；189 例全绿 | `3de0621`（应用代码）+ `767d328`（文档同步） |
| code-1.1 | 2026-10-13 | main | 迁移 V15（流水线任务流三表） | `attachment_ai_task` 扩 13 列（幂等指纹/版本/阶段/租约），新建 `ai_pipeline_stage` / `artifact` / `event` 三表；只加列加表，表数 16→19，迁移推进到 V15 | `b251ee7` |
| code-1.3 | 2026-10-13 | main | 前端解析流水线视图 + 引用溯源 + 质量看板 | `/ai` 新增「解析流水线」签 + `PipelineFlowDrawer`（五段阶段条/统计卡/产物抽屉）；引用加「溯源」四跳（引用→chunk_key→产物→原文页）；轮询 1.5~3s 且页面不可见即停；build 0 错 | `c7a4fec`（应用代码）+ `093b3c0`（文档同步） |
| code-1.4 | 2026-10-13 | main | RAG 流水线主系统侧落地（V15 回调写库） | 10 个 `/api/ai/pipeline` 端点（claim 404 / 心跳 409 / 阶段幂等 upsert / finish 以主系统为准）+ 抢占式条件 UPDATE 领取 + T1~T11 校验 + 服务间令牌隔离；245 例全绿 | `1573d7b`（应用代码）+ `c65b487`（文档同步） |
| code-1.2 | 2026-10-13 | ai | AI 侧五阶段上报 + L1 业务并发闸门 | 新增 `module/pipeline` 上报五阶段（失败不影响主流程、CLEAN 报 SKIPPED）；`pipeline_rev`/`clean_rev` 进切片键与向量缓存；`PipelineGate` 五通道准入 + 诚实失败；239 例全绿 | `d01b60e`（应用代码，34 files / +4021 −213）、`8c4a0e6`（文档同步，4 files / +155 −6） |
| code-1.5 | 2026-10-13 | ai | 独立清洗阶段 + 切片改进 + 检索评测入口 | 新增 `module/clean`（C1~C8 可配规则，默认关闭时文本逐字不变）；切片改结构感知 + 表格整块 + 0.12 重叠，原切法保留回退；新增只读 `/admin/reindex/plan` 与 `RetrievalEval`；292 例全绿 | `a25b3c0`（应用代码，35 files / +5624 −92）、`7f3fe71`（文档同步，4 files / +137 −5） |
| code-1.6 | 2026-10-26 | main+ai | 发版门槛：端口 8180 全联动 + 两个保守默认值 | 对外发布口统一为 8180（容器内 8080 不动），回调/脚本/文档全联动；默认关切片改进、租约 90→1800 秒；新增 `pipeline-demo.mjs` 真跑通过；出包 v3.7.1 / v1.2.1 | `9ecbfca` |
| code-1.7 | 2026-10-26 | main | 跨存储附件可用性探测 + 界面降级标识 | 共享库 + local 存储致服务器上附件不可读（历史 412 条孤儿），新增批量可用性探测接口（≤50/次、60s 缓存），前端标「当前存储不可读」并拦下下载/预览；260 例全绿 | `e5d7dcc`→`17f7151`（状态筛选修复）、`d1523a1`（附件可用性 + 文档/脚本） |
| code-1.8 | 2026-10-26 | main+ai | 两个真机缺陷（文档库 500 / 镜像自带 work） | 孤儿文档使 `projectNames` 返回不可变 Map，NPE 致文档库必 500 → 改 null 守卫并审计全仓 24 处；镜像自带 work 因构建上下文在仓库根、`.dockerignore` 未生效；265 例全绿 | `b99acb9` |
| code-1.9 | 2026-11-03 | ai | H1 守卫跨线程缺陷（解析全量失败） | 守卫判据是线程内 ThreadLocal，池线程看不到 L1 上下文 → 合法解析被判违规；新增准入/旁路两态 `GateContext`，三个池提交点接入；298 例全绿，出包 v1.2.3 | `0ccb7e6` |
| code-1.10 | 2026-11-03 | main+ai | 流水线上报链路打通 | 主系统提交解析时带 `run_id` 与 `project_id`，AI 按给定 run_id 上报（没给就不报并 WARN）；开关置 true 并写清令牌双向语义；两侧 300/265 例全绿，桩端到端收到 5 阶段 + 5 产物 | `ca10c36` |
| code-1.11 | 2026-11-03 | tooling | 部署自动化（.env 三态合并 + 一键发布） | `pm.sh` 新增 `env-merge`：补新增键、默认值跟随、密钥与自定义值永不覆盖、改写前备份；新增 `deploy.ps1`（scp → upgrade → status → 日志）；出包 v3.7.5 / v1.2.5 | `390fb2a` |
| code-1.12 | 2026-11-03 | tooling | 部署入口重构（原子动作 + 双端菜单 + 回滚） | 拆 `Pm.Tools` / `Pm.Actions`，新增 `pm.ps1` 统一入口（PS7、9 项菜单）；`pm.sh` 增 `history`/`rollback`，回滚 = 切镜像 + 恢复当时 `.env` 快照 + 重启 + 健康检查 | `e2d3d9e` |
| code-1.13 | 2026-11-03 | tooling | 部署工具与应用包解耦（pm.sh 独立成包） | `make-release -Project tools` 产出固定目录 `dist/pm-tools/`，应用包不再携带 `pm.sh`；新增 `PM_TOOL_VERSION` 与 `version` 子命令；约定「先工具、后应用」 | `051da29` |
| code-1.14 | 2026-11-03 | tooling | 工具包补齐 Windows 端 + 脱离仓库可运行 | tools 产物增加 `win/{pm.ps1, deploy.ps1, lib}`；发布包目录按 `-DistDir` / `PM_DIST_DIR` / 上次配置推断；工具包内拒绝构建并提示回仓库 | `087d067` |
| code-1.15 | 2026-11-03 | tooling | 双击入口 pm.cmd / deploy.cmd | 修「双击 .ps1 闪退」：`.cmd` 自动找 `pwsh`、`chcp 65001`、无参时 `pause`；`.cmd` 保持 ASCII 避免 OEM 码页乱码，中文界面留在 ps1 | `00729d3` |
| code-1.16 | 2026-11-03 | tooling | 自检升级为真连通性检查 | `doctor` 未配服务器只做本机检查并给四步提示；配了则实测 SSH → SCP 探针可写 → 远端 compose/pm.sh/目录可写；`make-release` 删不掉旧目录改为警告覆盖 | `a078488` |
| code-1.17 | 2026-11-03 | tooling | 多服务器 + SSH 522 + pm.sh 执行位自愈 | 支持每台 `user@host:端口` 覆盖、多台串行操作；默认端口改 522；上传后自动 `chmod 755`；`pm.sh` 升 1.1.0 带权限自检与修法提示 | `33e70e8` |
| code-1.18 | 2026-11-03 | tooling | 发布菜单版本自动检测 | 扫 `dist/` 取最新 main/ai 版本并自动填入（可输 `auto` 恢复），语义比较保证 `v3.7.10 > v3.7.9`；工具包内菜单 1 改为提示回仓库执行；修 `rollback` 残留调用 | `61e5a91` |
| code-1.19 | 2026-11-03 | tooling | 工具包内也能构建 + 空服务器自检崩溃修复 | `Get-PmRepoRoot` 增「上溯三级」分支（判据＝根下有 `make-release.ps1`），工具包内跳过自刷新只出应用包；修空数组被展开成 `$null` 导致未配服务器时 doctor 崩溃 | `6d9a25d` |
| code-1.20 | 2026-11-03 | main | 空库 dashboard 修复 + 用户-项目数据权限（V16） | 空项目表导致 `project_id IN ()` 被崖山拒绝（YAS-04213）→ 空集合兜底；V16 新增用户-项目分配，MANAGER/VIEWER 仅在被分配项目及子孙内读写 | `14df4ce` |
| code-1.21 | 2026-11-03 | main | 五角色体系（开放厂商/监理） | 角色三档扩五档（ADMIN/MANAGER/VIEWER/VENDOR/SUPERVISOR，纯枚举扩展零迁移）；厂商/监理可在分配范围内推进阶段、上传交付物、触发解析，不可碰合同/付款/删除；领导未分配即可见全量只读 | `49a6ce6` |
| code-1.22 | 2026-11-03 | main+ai | 修子项目建错 / 悬浮窗报错 / chunks 查不到 | 「所属总项目」字段条件渲染 + 详情弹窗漏传候选；`main.tsx` 缺 antd `<App>` 包裹致 `App.useApp()` 报错；索引 `refresh_interval=-1` 使写入永不刷新、终态上报缺 `doc_id` | `0e09e5c` |
| code-1.23 | 2026-11-03 | tooling | pm.sh 1.2.0 升级免手输 | 菜单 8 自动扫描 main+ai 的 `releases/*.tar.gz` 按时间列出（回车=最新），工程由包名判定；保留 `m` 手动输入与 CLI 两条口子；五个输入场景模拟验证 | `360dd48` |
| code-1.24 | 2026-11-03 | tooling | pm.sh 1.3.0 服务隔离 + 启停工程选择 | 修 v1.2.0「两工程混排、回车误升级」：菜单 8 先选工程（回车=全部按 main→ai 串行），单工程只列自己的包，跨工程包直接拒绝；启动/停止/重启加工程选择 | `1cb9eca` |
| code-1.25 | 2026-11-03 | main | 问答历史回看（V17）+ 双机数据分裂清理 | `ai_ask_log` 加 `answer` CLOB（V17）存完整答案，新增 `GET /ai/ask-logs`（当前用户、倒序 30 条），悬浮窗加「历史」抽屉；清理双机 AI 造成的孤儿切片 16 条 | `9914a24` |
| code-1.26 | 2026-11-03 | main+ai | 附件删除级联清理 AI 产物 | 删文档时级联删 OS 切片与向量缓存；主系统删附件时级联调 AI 删文档（best-effort，反查不到走孤儿清理）；另产出全表删除策略盘点 | `b3b1677` |
| code-1.27 | 2026-11-04 | docs | 删除链路测试 + 向量知识库架构评估（调研） | 附件删除三层级联自动化测试 26/26 通过；对照 2025 企业级 RAG 实践产出《向量知识库架构评估与优化路线》，定义 P1~P7（评估体系最优先） | `cfc9ea5` |
| code-1.28 | 2026-11-04 | docs | RAG 优化六问可行性分析（调研） | 逐条评估：评估体系 2~3 人天、bbox 已存在但清洗未用（3~5 人天）、RRF 需改代码非纯配置、引用核验复用 rerank 打分、biz_query 优先扩 stats 与 entity，NL2SQL 最后做 | `24d46b4` |
| code-1.29 | 2026-11-04 | ai | 评估体系落地（30 条测试集草案） | 基于两份已解析附件生成 34 条问答，每条带预期文件与页码；产出 `qa-checklist.md` + `smoke-30.json`；门槛定稿 recall@5 0.8 / MRR@10 0.7 / faithfulness 0.9 | `9176801` |
| code-1.30 | 2026-11-04 | ai | 测试集定稿 36 条 + 附件与数据库融合方案 | 核对合同原文修正题面（「10% 质保金」实为履约保函 → 改陷阱题，新增保函/质保期题）；项目 66 灌演示数据；新增《附件与数据库融合问答方案》（语义路由/混合引用/跨源以库为准/S1~S5）；发现 26 处 LaTeX 噪声 | `c29fb0f` |
| code-1.31 | 2026-11-04 | ai | 清洗规则 c9~c11 + 评估链路 | 新增 c9 LaTeX 剥离（实测 26 处）、c10 软连字符与连字归一、c11 装饰分隔行；默认规则清单改按 `defaultEnabled` 自动启用；新增 `POST /admin/search` 与 `eval-run.mjs` 跑批 | `ed0d330` |
| code-1.32 | 2026-11-04 | docs | 配置治理与环境变量收敛方案 | 结论：规则清单是代码契约应回 `defaultEnabled`，装饰器不适用；env 实测 AI 91 项 / 主系统 24 项，四层模型目标 ~25 项，给逐项迁移清单与 C0~C4 计划 | `13a12e8` |
| code-1.33 | 2026-11-04 | ai | 清洗规则语义化命名 + env 契约类收敛 | 11 个规则类与 rule id 全部语义化（c1→`header-footer` 等）；env 91→79 项，删契约类与内部细节占位符；全量 303 通过 | `7915136` |
| code-1.34 | 2026-11-04 | ai | 部署 v3.7.9 / v1.2.10，评估基线达标 | force reindex（`clean_rev=2`）后 48 切片；基线 recall@5 1.000 / MRR@10 0.901 / 命中·拒答·陷阱·引用均 1.000，0 失败题；跑批脚本加并发池、`--rejudge`、存全文 | `3072a7a` |
| code-1.35 | 2026-11-04 | ai | 切分改进对照实验：维持 legacy | 开改进切分重建（48→186 切片），39 题 recall 全 1.000 但 MRR 0.901→0.893 略降，3 道难题两种切法都答对 → 无质量收益、成本 ×3.9，回退 legacy；结论：测试集已饱和，只能防回归 | 见下方明细 |
| code-1.36 | 2026-11-04 | main+ai | L1 语义路由 + 扩 stats 口径 | 新增合同金额合计 / 付款进度（含执行率）/ 项目状态计数三个口径；AI 侧补「可精确计算的值先用 stats」；39 题回归全绿 | `1ba7556` |
| code-1.37 | 2026-11-04 | main+ai | L2 混合引用接通 + AI 无状态化方案 | `systemData` 由空实现改为逐字段拆 label-value（中文名 + 口径 + 数据时间）；线上回传 7 条系统数据与附件引用互证；另产出无状态化改造方案（粘性路由解决不了数据隔离） | `32550a2` |
| code-1.38 | 2026-11-04 | main+ai | L3 冲突规则 + 扩 entity 到 6 个 | 新增「系统数据与文档冲突以系统为准并说明差异」；受控查询实体 4→6（`phases` 含逾期、`attachments` 含解析状态）；测试集加跨源题共 40 条；本批未部署 | `346334d` |
| code-1.39 | 2026-11-04 | main+ai | L4 受限 NL2SQL + 问答历史升级 | 新增 SQL 安全壳（只读/单语句/表白名单/范围内字面量/ROWNUM≤200/5s/审计）+ 工具 `query_by_sql`（违规只许修正一次）；历史支持载入对话继续追问、答案可复制；出包 v3.7.13 / v1.2.13 | `f3769cc` |
| code-1.41/1.42 | 2026-11-04 | main | 附件归属治理（V18/V19）+ 检索恢复 | 新增 `project_id` 冗余列，归属判定收敛为单一事实源（V18/V19）；40 题回归恢复（recall 1.0 / 命中 0.946） | `7b91af6`、`626b1e1`、`05a5f4b` |
| code-1.43 | 2026-11-04 | main+ai | AI 无状态化 MS1（OS 持久化 + 会话） | 解析产物落 OBS `pm-ai-docs`（含删除级联与 reindex 回填）、检索与清单改 OS 驱动（`AI_RETRIEVAL_SOURCE` 开关、只 embed 查询）、会话系统 V20；303 例全绿 | `691af20` |
| code-1.44 | 2026-11-05 | main+ai | MS1 上线部署与实测验收 | 86/87 部署 v3.7.19、87 部署 v1.2.14，V20 两台登记（共 20 脚本）；4 项实测全过（OS 驱动检索 / 48 切片 / 会话 CRUD / 86→87 问答）；修 `persistToOs` 被绕过 | `1eea26b` |
| docs-1.10 | 2026-11-05 | docs | MS2/MS3 实施方案定稿（只写方案） | §八 11 小节：三个必修缺陷（对账只问一台 / 启动全量判死 / 租约不续约）、M1 回调改 https、M4 reindex 单写者、main 端 least-loaded、验收 15 条；5~6.5 人天，出包 v3.7.21 / v1.2.15 | `166fdd9` |
| code-1.45 | 2026-11-05 | main | 88% 进度缺口修复 + 对话工作台落地 | 88% 是三层叠加的真缺陷（终态不写 progress、DONE 后不再对账、前端直渲存量值），四层修法后免刷库；对话工作台已落地（V21 一列 `answer_payload`、左栏会话 + 留痕页签、零新接口） | — |
| v3.7.21 | 2026-11-05 | main+ai | MS2 多副本前置 + MS3 双副本上线 | 修三个会写坏数据的缺陷（对账只问一台／启动全量判死／租约不续约）；回调改 https 域名 + AI 侧 trust-all；main 端 least-loaded（2 台实测生效）；重建单写者（OS 原子锁，跨实例 409）+ `/admin` 鉴权；86 起第二个 AI 实例，两包同发 | — |
| v3.7.22 | 2026-11-05 | main | AI 入口改跳转 + 范围回显 + 问答界面改版 | 悬浮图标改为直接进 `/ai` 工作台（带 `?projectId=` 自动选中当前项目，子项目不再显示裸 id）；图标换自绘机器人；输入区改圆角 + 圆形发送钮；引用缺标识时不再误报“附件已删除” | — |
| ai-1.2.16 | 2026-11-05 | ai | 无状态化收尾：元数据链 + work/ 残留回收 | 解析时自证元数据（补 `project_id` 恒空缺口的写入链）+ `fillMissing` 补空不覆盖 + 删除级联 + `WorkDirJanitor` 清 12h 以上 tmp/pages；新增 26 例护栏，全量 324 例全绿；零迁移零配置 | — |
| v3.7.23 | 2026-11-05 | main | least-loaded 平手裁决修复 + 链路级与真机全流程回归 | 真机暴露"低并发永远压第一台"（顺序 20 次 87:22/86:0、并发 3.9:1 超 3:1 门槛）→ in-flight 并列改按"最久未被选中"裁决（单调序号，不用时间戳）；补 2 例链路级用例（main 295 例全绿）；86/87 双升；新增 `scripts/ai-flow-e2e.mjs` 真机跑通上传→五阶段→检索→问答→引用 12 项断言 | — |
| v3.7.24 | 2026-11-06 | main | 修复"引用无可定位附件标识"每次进项目详情页误报 | 根因与引用无关：项目详情页 URL 参数 effect 无条件执行，无参数时 `Number(null)=0`、`0 ?? null` 仍为 0、`!0` 为真 → 三标识判定全空 → 每进一次详情页弹一次；先判空 + 非法 id 归一化 + 文案纠正；仅前端改动，后端二进制同 v3.7.23；86/87 双升并核对线上 bundle | — |
| v3.7.25 | 2026-11-06 | main | 可见范围收敛 + 附件中心去重 + 附件链路重置 | ① 子项目不再展示父项目合同/付款（合同列表、付款列表、合同数指标改按自身）；② 附件中心同一文件重复出现在「项目附件」与「总项目公用」（主查询含祖先 + 追加分支叠加，7 行 vs 4 份）→ 主查询只取本项目；③ 阶段匹配不到改显示「未匹配（阶段可能已删除）」；④ 新增 `reset-attachments.sql`，按用户要求清空附件链路（含 AI 文档/OS 索引/work 产物），保留项目与合同；后端 295 例全绿，86/87 双升 v3.7.25 | — |
| v3.8.0 | 2026-11-06 | main | 附件/项目删除全链路收口 + 合同要素抽取（人工确认） | ① 删除统一走 `AttachmentPurgeService`（DB/存储/AI 索引/向量/解析历史/上传记录），**顺带补上"删项目不碰附件"这个漏层**；② V22 新增 `contract_extract_suggestion`，解析完成后按**文档类型**（不看到上传入口）异步抽取合同要素 → 落成 PENDING 建议，合同页「待确认 N 项」勾选后才写入；③ 抽取值**复用解析结果**（传 docId，不重传不重 OCR）；④ e2e 脚本改为**默认清理**测试数据 | — |
| v3.8.4 | 2026-11-06 | main | 合同抽取真机三处缺陷 + 「从 AI 解析加载」按钮 | 真机首跑抽不到数据，逐层定位到三个问题：① 触发点只挂了 `finish`，漏掉「靠对账写 READY」这条主路径 → 改挂唯一写入点 `AiAttachmentIndexWriter` 并加幂等；② AI 侧闸门要求持 L1 permit；③ 复用了审计报告的系统提示词，模型自拟字段名。修完后实测抽到「合同金额 7,982,300 / 质保金 798,230 / 质保期 12 / 签订日期 2025-06-20」；新增 `GET /contracts/{id}/extract-preview` + 合同编辑弹窗「从 AI 解析加载」按钮（同步填表，与自动建议共用同一套字段白名单）；86/87 同升 v3.8.4 + ai 1.2.19，测试数据全部清理 | — |
| ai-1.2.19 | 2026-11-06 | ai | 按 docId 抽取（含 1.2.17~1.2.19 三次真机修正） | ① 新增 `POST /documents/{docId}/extract`：读已存分页全文抽取，**不重传不重 OCR**（30 页扫描件省 45s+）；② 补删 `work/chunks`、`work/clean`；③ 补 **L1 交互式准入**（不拿 permit 直接调模型会被 PipelineGate 判违规）；④ 该接口改用**专用严格提示词**（复用审计报告提示词会让模型自拟字段名，抽不到 contractAmount 等）；AI 侧 325 例全绿 | — |
| v3.8.5 | 2026-11-06 | main | 修「解析已完成、清洗/切分仍显示进行中」 | 真因：`ai_pipeline_stage.output_digest` 是 VARCHAR2(500)，CLEAN 逐页拼 sha1（30 页≈600 字符）、CHUNK 拼 chunk_key（≈1200 字符）→ 崖山 `YAS-02359` → 阶段上报 500 整条回滚 → 状态停在 RUNNING（产物是另一条请求，所以「产物(5)」是齐的）。三层修法：AI 摘要改定长哈希、主系统按列长截断、**任务终态时把未收尾阶段收口为 SKIPPED**；历史残留已用 SQL 收口；后端 298 例全绿 | — |
| ai-1.2.20 | 2026-11-06 | ai | CLEAN/CHUNK 摘要改为定长哈希 | `cleanOutputDigest` 逐页拼 sha1、`outputDigestOf` 拼 20 个 chunk_key，长度随页数/切片数线性增长，超 500 字符后主系统写库失败（YAS-02359）→ 阶段卡在「进行中」。改为「概要 + 整体哈希（16 位）」，长度恒定；具体内容仍在 `clean_diff` / `chunk_manifest` 产物里；AI 侧 325 例全绿 | — |
| v3.9.0 | 2026-11-06 | main | 上传合同文件即自动建合同（V23）+ 合同表单分组 | 真实断点：① 子项目一份合同都没有时，抽取判定"找不到可归属的合同"直接跳过（用户上传了、解析了，却什么都没发生）；② 判定只认「合同/协议」，中标通知书/中标结果公告被判"不像合同"；③ 「从 AI 解析加载」只在编辑已有合同时出现（没合同就永远看不到）。改为：项目下无合同 → **用抽取结果直接创建合同并关联项目**（名称/编号/金额/日期/质保，名称兜底用文件名）；已有合同 → 生成待确认/待归属建议，合同页顶部提示并可指定归属。V23 让 `contract_id` 可空 + 加 `project_id`；新增三个项目维度接口；前端表单按「基本信息/金额/工期/质保与验收/收款与备注」分组，新建合同也能一键拉取。真机实测：子项目 67 上传施工合同 → 自动生成合同 106（金额 37,256,300 / 签订 2025-12-29 / 质保 36 月） | — |
| docs-1.11 | 2026-11-06 | ITERATION.md docs-1.11 | **AI Agent 能力设计与落地路线（只写方案，不改源码）**：新增 [`docs/AI-Agent能力设计与落地路线.md`](docs/AI-Agent能力设计与落地路线.md)。 | ① **结论**：地基已够（解析 / 按 docId 抽取 / 建议-确认 / 问答 / 受控查询），缺的是把抽取从「合同一个场景」泛化为「通用能力」，以及写操作通道与工具编排；② **附件→信息映射表**（批复 / 中标 / 合同 / 支付凭证 / 验收报告 / 工期表 / 纪要 / 招标文件 / 台账 → 目标表字段 + 价值 + 风险），并给出实现顺序（付款优先）；③ **架构**：模型不直连库，工具层放主系统（权限 / 审计 / 事务收口），AI 服务保持无状态；原子工具含读 7 个 + 写草稿 4 个；④ **抽取管道抽象**：ExtractSchema（代码常量）+ 独立归一化 + 建议 + 确认，幂等键 `attachment_id+schema_key+schema_rev`；⑤ **写操作三段式 Plan→Confirm→Apply**（Diff 必须给出「附件第 N 页」依据）；⑥ **多 Agent 注册表**（agent_key / 工具白名单 / write_policy / 提示词版本），新增 Agent 不改运行时；⑦ **数据模型**：V24 三张表（通用建议 / 草稿 / 审计）+ `ai_ask_log` 加 `agent_key` 与 `draft_id`；⑧ **路线**：P0 通用抽取 6~8 人天（按钮入口，不碰对话）→ P1 工具层 + 项目管理 Agent（只读 + 草稿）8~10 → P2 写执行与扩展 6~8；含验收口径与风险对策。文档地图已同步 | — |
| v3.9.1 | 2026-11-06 | main | 问答四项修复（会话粘性/发票号投影/GFM 表格/引用兜底）+ Agent 方案补充 | ① 会话 id 只存组件内存，关面板即新会话 → 按范围落 localStorage 并恢复消息；② 问答答不出发票号/乙方：`payments` 投影根本没有这些列 → 补 invoiceNo/voucherNo/payMethod/handler/payee\*/vendorName，并在实体描述里写清返回列；③ 答案表格不渲染：只装了 react-markdown 未配 remark-gfm → 补插件与 `.md-body` 表格样式（三处渲染点统一）；④ 引用有时不可点：adapter 只用本次作用域附件建 docId→附件映射 → 按 `ai_doc_id` 反查兜底。另把「多轮+反问协议」「受控查询权限评估」「对话面板 UI 方案」写入 `docs/AI-Agent能力设计与落地路线.md` §12~§15；**本期落地 UI 第一版**：左栏可折叠 + 项目分组可收起、顶部状态条（范围/轮数/模型/上下文占用环）、AI 服务 `/health` 自述模型名与输入预算。**未发包**（用户要求合并后再发） | — |
| v3.10.0 | 2026-11-06 | main+ai | 反问（选项式澄清）+ 协议层 V24 + 能力边界 + Tailwind 面板美化（已上线） | ① **反问**：AI 侧 `clarify` 输出协议（信息不足只输出结构化问题，不猜）→ 主系统落 `ai_agent_turn` 并回 `status=NEED_INPUT + turnId` → 前端选项卡片 → `POST /ai/chat/resume` 继续同一轮（30 分钟过期、防重复消费）；② **V24**：`ai_agent_turn`/`ai_agent_draft` 两表 + `ai_ask_log` 加 `agent_key`/`turn_id`；③ **能力边界**：表级白名单 + 列级默认全量 + 敏感列 + 动作白名单（写只起草、必须确认）；④ **UI**：引入 Tailwind（关 preflight）并把消息区改成 ChatGPT/DeepSeek 版式（用户浅色气泡、AI 无气泡带头像、疏朗留白）+ 左栏折叠 + 顶部状态条（模型/上下文占用）。86/87 同升 v3.10.0 + ai 1.2.21，V24 两台登记（共 24 脚本），真机验证通过。**流式输出未做**（需 AI 侧 LLM SSE，单列下一批） | — |
| v3.10.1 | 2026-11-06 | main+ai | 修「问答查不到子项目发票」：系统数据范围与检索范围对齐 + 反问解析健壮性 | 真因：`issueScope` 里写死 `List.of(scope.projectId())`，而文档检索用 `scopeProjectIds`（自身+祖先+子项目）——在总项目页问发票号，付款只查了总项目自己的 4 条计划付款（未付、无发票），真实发票在子项目 67 的付款 275 上，模型只能答「字段为空」。改为同一套集合后，付款记录 4→5 条。顺带修两个反问问题：① 模型先吐空 ```clarify 再吐 JSON，解析器只认第一个 → 改为扫全部围栏块 + 整段兜底；② 规则过激（能列举也反问）→ 改为「能列举就直接答，只有必须唯一确定一个值时才问」。真机复测：答出 `26347000000037577444` 并按四期列表。86/87 = main v3.10.1 + ai 1.2.22；后端 302 / AI 325 例全绿 | — |
| v3.10.2 | 2026-11-06 | main | 上传排查能力：入口日志 + 120MB 实测（仅后端） | 问题：用户传 ~100MB 附件，进度到 100% 后失败，但**库里 0 条任务行、后端 0 条日志**——上传被拒（参数/权限/扩展名）走 BizException，既不建任务也不打 ERROR，排障无迹可循。改为：入口记录「收到上传（文件名/大小/项目/归属/用户）」、每类拒绝打 WARN（无权限/空文件/归属非法/项目不存在/扩展名不支持）、受理后记录 taskId。同时实测 120MB PDF 走 nginx 正常（31s，任务 865 → 附件 1360，已删）：**不是大小问题**。86/87 已上线 | — |
| v3.10.3 | 2026-11-06 | main | 定位并兜住「入口网关 100MB 上限」导致的 413 | 实测：直连 `127.0.0.1:8180` 传 120MB = **200**；走 `https://app.lhim.com:8180`（网关 10.254.208.80/.60）传 120MB = **413**；二分测网关阈值：50/80/100MB 通过、110MB 被拒 ⇒ **≈100MB**。所以 413 来自外层网关，我们的 nginx(600m)/后端(500MB) 都没参与，请求根本没到后端（任务表与日志双双为空）。前端改为**按入口自适应上限**（`.lhim.com` 走 100MB，直连 500MB）并对 413 给专属文案（提示改直连地址）。根治需网关管理员把 `client_max_body_size` 调到 ≥600m | — |
| v3.11.0 | 2026-11-09 | main | 重复上传去重（V25 内容指纹 + 前端预检）（未部署） | 问题：同一文件重复上传 = 两个附件 → 两个 doc_id → 两套切片与向量（检索重复命中、存储翻倍）。① 迁移 V25：`attachment.content_sha1` + `(project_id, content_sha1)` 索引；② 上传受理时**单趟**边复制边算 SHA-1（不额外读一遍 100MB），命中同项目同指纹则**不建任务、不解析**，返回 `reused=true`；③ 新增 `GET /attachments/check-duplicate`，前端上传前用 WebCrypto 算 SHA-1 预检 → 命中弹「复用已有 / 仍然上传」；④ `dedupe=new` 可强制再存一份。**只做项目内去重**（跨项目同文件合法；共享 doc_id 会导致删一个连带清掉另一个的索引）。后端 305 例全绿、前端 tsc/build 通过。**按用户要求本轮不部署** | — |
| v3.12.0 | 2026-11-09 | main | Agent 工具层骨架 + 完整工具目录（未部署） | ① 骨架：`AiTool`（名字/说明/kind/tables/参数 JSON Schema/action）、`AiToolRegistry`（重名启动即失败 + 按 Agent 白名单过滤）、`AiToolPolicy`（读工具逐表校验可读白名单；写工具校验动作白名单 + 角色）、`AiToolExecutor`（NOT_FOUND/DENIED/ERROR 结构化返回，拒绝也留痕）、`AiAgentCatalog`（qa 只读 / pm 读+起草，具名白名单）；② 实现 3 个读工具：`get_project`（基本信息+阶段/合同/付款/附件计数）、`list_attachments`、`list_payments`（含发票号/凭证/经办/收款户名，不含账号）；③ 文档新增 §16 工具目录：**读 19 个 / 写草稿 9 个 / 动作 2 个 / 草稿操作接口 4 个**，逐项列出涉及表、过滤条件、需确认与角色；④ 刻意的渐进策略：未实现的工具已在 Agent 白名单登记，启动 warn、调用返回 NOT_FOUND——先把边界与名字定死，再逐个补实现。后端 310 例全绿（新增 5 例）。**按用户要求本轮不部署** | — |
| v3.13.0 | 2026-11-09 | main | 草稿服务 + 首个写工具 + 2 个读工具（未部署） | ① 读工具扩到 5 个：新增 `list_projects`、`list_phases`；② 草稿服务 `AiAgentDraftService`：起草/列表/详情/确认/拒绝；`DraftActionHandler` + 注册表按动作分发，`payment.create` 已实现；**确认用条件更新（WHERE status='DRAFT'）保证幂等**，重复点不会写两条；已确认/已拒绝的状态再点返回 409；③ 首个写工具 `draft_payment`：金额/日期/依据必填，只产草稿不落库；④ 前端 `AiDraftDrawer`（760px 双栏：待办列表 + Diff 详情），AI 面板顶部加「待确认草稿」徽标；字段三列对照、依据灰块、二次确认弹窗、可填拒绝原因；⑤ 文档新增 §17 草稿交互设计（对齐 Copilot/Cursor 的 diff+confirm 共识）。后端 316 例全绿（新增 6 例草稿状态机）、前端 tsc/build 通过 | — |
| v3.13.1 | 2026-11-09 | main | 补齐 8 个写动作处理器 + 草稿过期（未部署） | ① 动作处理器从 1 个补到 **9 个**：`payment.update`、`phase.update`、`contract.create`、`contract.update`、`division.update`、`project.update`、`contract_suggestion.apply`、`attachment.link`（+ 既有 `payment.create`）；统一用 `DraftPayload` 做宽松解析（金额千分位/「元」、日期带时间、id 传字符串）；改前一律给 before 快照供 diff；② 能力边界补登记 3 个动作（project.update / contract_suggestion.apply / attachment.link）+ `operation_log` 进可读白名单；③ 草稿**懒过期**：`ai.draft.expire-days`（默认 7 天），list/get 入口单条 SQL 批量置 EXPIRED 并写备注；④ **未完成**：把工具注册进 `/chat` 的 function calling（需扩展 `BizQuerySpec` + 主系统工具网关 + 真机验证），已在文档 §16.7 写明原因与两套方案。后端 316 例全绿 | — |
| v3.13.2 | 2026-12-18 | main | 修「附件多的项目 AI 问答一直失败」：doc_ids 超列宽 | 真因：`ai_ask_log.doc_ids` 是 VARCHAR(2000 CHAR)，114 项目附件多 → `scope.docIds()` 逗号拼接超 2000 → 崖山 `YAS-02359` → 写留痕 INSERT 失败 → **AI 已答完却整单 500**（线上 11-23~12-10 持续复现，86=25 次/87=5 次）。崖山不支持 VARCHAR→CLOB 的 MODIFY（YAS-04379）、不支持加长（YAS-02395），故**不改原列类型**：新增 **V26** 加 `doc_ids_full`/`attachment_ids_full` 两个 CLOB 列存**完整值（唯一审计事实源）**；原 VARCHAR 列按**逗号边界**截断只作预览（不留半截 ID）；payload 保持 V21 原结构不塞作用域数据，避免双事实源；VO 优先读 full 列、存量 NULL 回退旧列。后端 **327 例全绿**（新增 1 例超长回归） | V26 |

## 各迭代明细

### v0.1 — 需求与设计（评审稿 + 静态 Demo）
- 产出 `docs/政府信息化项目管理系统-设计方案.md`（初始为评审稿 v0.1，后升级为设计与实现同步稿）：
  - 硬件 9 阶段 / 软件 11 阶段默认流程模板（可配置，权重 + 里程碑付款节点）
  - 项目全字段、阶段记录、附件、付款记录设计
  - 9 张逻辑表（sys_user / sys_dept / dict_item / phase_template / project / project_phase / attachment / payment / operate_log）
  - 统计口径定义与 15 条待确认问题（Q1–Q15）
- 产出 `demo/`：双击可开的静态交互原型（登录 → 工作台 → 列表/卡片 → 详情五页签 → 统计），数据内置 Mock，不作定稿。

### v0.2 — 前后端骨架 + 登录认证
- 后端：`/api/health`、Flyway 建表（V1 全量表结构）、统一响应 `R{code,message,data}`、全局异常、MyBatis-Plus 分页、CORS/附件目录。
- 认证：JWT（HS256）+ BCrypt；角色注解 + 拦截器；`/api/auth/login`、`/api/auth/me`；预置账号 admin/jingban01/lingdao01（密码 123456）。
- 基础数据种子（Flyway V2）：部门、甲方单位/资金来源/招标方式/文档类别/付款节点/项目来源字典、HW/SW 阶段模板。
- 前端：登录页、路由守卫、Axios 拦截（自动带 token、统一错误提示）、AntD 主布局与菜单。

### v0.3 — 项目核心闭环
- 项目：新建时按所选类型从模板生成阶段实例；自动编号（YJ/RJ-年-序）；列表筛选（关键字/类型/状态/甲方/年度/负责人）分页；列表计算当前阶段与整体进度、累计实付。
- 阶段：开始/完成/跳过、进度百分比、计划与实际时间、经办记录、阶段关键结果（JSON 字段快照），操作全程写日志。
- 附件：本地磁盘存储（`backend/uploads/`）+ 元数据入库；上传/下载/预览/逻辑删除；阶段卡片直达上传。
- 付款：里程碑记录 CRUD（预付/到货/初验/终验/质保），资金汇总卡（预算/合同/已付/待付）。
- 前端详情页：概览条 + 流程进展（时间线瀑布，每阶段展示记录与附件）/ 项目信息 / 资金情况 / 附件中心 / 操作日志。

### v0.4 — 演示数据与环境
- 本机开发环境：MySQL 8.0.29（`E:\work\env\mysql`，库 `project_manager`，启动脚本 `start-mysql.cmd`）、Maven 3.9.9 + 华为云镜像、git 全局 OpenSSL 后端。
- `scripts/seed-demo.mjs`：走真实 API 灌入 10 个演示项目（5 硬件 + 5 软件，含阶段推进、20 条付款、附件样例）。
- 缺陷修复：项目自动编号改为物理计数（含逻辑删除行）以避免与已删除记录撞唯一索引（原 `RJ-2026-001` 500 错误）。

### v0.5 — UI 优化与缺陷修复（本次）
- 详情页崩溃修复：ProjectDetailPage 的 2 个 Hook 原先位于条件 `return` 之后导致 Hooks 顺序变化，已上移至顶部。
- 附件中心改版：
  - 保留"流程进展"中每个阶段的附件展示与"该阶段直达上传"（不再要求先选阶段）；
  - 附件 Tab 按归属自动分组（按项目阶段顺序 → 项目级 → 付款凭证），各组标题旁提供"上传到此阶段"；
  - 新增按"文档类别 / 归属"过滤，便于按批复、合同、验收报告等类别查看。
- 新增本迭代记录（`ITERATION.md`）。

### v0.6 — 瀑布流 UI 还原 + 全阶段附件 Mock
- 详情页"流程进展"还原 demo 瀑布流样式：时间轴状态圆点/脉冲、阶段卡片、计划/实际/负责人/完成比例、附件 chips、逾期标红提示。
- `scripts/seed-attachments.mjs`：为所有演示项目**每个阶段**补齐典型文档附件（约 255 个 txt/pdf/csv，PDF 可在线预览）；附件扩展名白名单增加 csv。

### v0.7 — 工作台 + 项目统计（M5）
- 后端：`/api/dashboard`（汇总卡/我的待办/60 天内验收/逾期预警/最近更新）、`/api/stats/*`（概览/状态·类型构成/流程阶段分布/年度预算 vs 合同 vs 实付/部门资金排名，支持筛选）。
- 前端：工作台页与统计页（ECharts，筛选联动）；登录默认落地页改为工作台。

### v0.8 — 系统管理（M6）
- 后端管理接口（仅 ADMIN）：用户 CRUD/重置密码/启停、部门、字典、阶段模板维护、操作日志分页查询。
- 前端系统管理页五个页签；非管理员访问拦截提示。

### v0.9 — 界面与交互评审调整
- ① 移除部门维度（表单/详情/统计/系统管理的部门内容与入口）；② 项目管理搜索改为输入框+"搜索"按钮；③ 详情：瀑布流隐藏权重；阶段"记录/推进"弹窗支持手动设置/清除付款节点；付款凭证上传固定类别免再选择、付款行直接预览凭证；④ 附件中心改为折叠分组（Collapse）并新增"在线预览"；⑤ 操作日志改为评论列表样式并支持分页。

### v1.0 — 清理部门 + 标签/付款/预览升级
- 后端与数据库彻底移除部门（Flyway V3 删 sys_dept、删相关列，实体/接口/初始化器全清理）。
- 付款记录新增/编辑/删除收敛为管理员；流程进展显示"付款节点"横幅（节点/计划/已付/状态）并支持直接登记/编辑该笔付款。
- 附件中心"付款凭证"按款项二级分组；新增 `frontend/src/config/tagDict.ts` 项目级标签字典颜色组并复用；项目筛选改为草稿模式（仅"搜 索"生效）。

### v1.1 — 文档实时性机制
- 设计文档升级为"设计与实现同步稿"：新增 §0 版本与迭代同步记录、§13 实现同步说明与差异清单、§14 文档维护约定（每迭代必更新文档）；正文同步部门移除、角色与数据范围、8 表模型、Q1–Q15 处置状态；README/ITERATION 约定同步。

### v1.2 — 一键启动 + 附件全屏
- 根目录 `start-dev.cmd`/`stop-dev.cmd`（一键拉起 MySQL→后端→前端→开浏览器，带状态探测/重试）。
- 附件预览弹窗支持全屏（Esc/按钮退出，图片/pdf/文本均可用，保留下载）。

### v1.3 — 父子项目 + 合同模型（大改）
- Flyway V4：`project.parent_id`（顶层=null）、新增 `contract` 表、`project.contract_id`/`payment.contract_id`，历史数据自动回填；合同可覆盖任意多个子项目。
- 后端：列表默认顶层 + `parentId` 子查询、合同 CRUD/覆盖分配、付款按合同链解析、项目删除级联（子项目递归+付款+孤儿合同清理）；统计/工作台口径=核算单元（叶子）、金额按合同去重。
- 前端：列表可折叠树、新建支持所属总项目、总项目详情新增子项目、资金页合同面板、子项目显示所属总项目导航。
- 种子：seed-demo v2（父子+三种合同形态）、seed-attachments 覆盖各核算单元阶段。

### v1.4 — 独立合同口径 + 容器化 UI 优化
- 口径收敛：合同一律**独立签订**（同一承包商也分别登记），后端仅允许单项目关联；顶层=纯汇总容器（创建子项目时清空其自身阶段，详情隐藏流程/资金页签、展示"子项目"汇总，子项目可共览父级公用附件）。
- 二级列表 UI 重构：顶层行"总项目·N"标签、展开子项为分组卡片样式；ContractPanel 改单项目合同登记；seed v3 每子项目一份合同；演示库重建（11 项目/9 合同/9 付款/226 附件/容器 0 阶段）。

### v1.5 — 评审迭代整理（本机）
- 前端：子项目与容器「子项目」页签统一**卡片网格**；资金情况页重构为**合同（父）-付款（子）折叠结构** + 顶部汇总实时计算；新增**合同附件区**（合同扫描件）与附件中心互通；**流程付款节点横幅**与付款明细同源联动，金额缺失仅显示标签；修复付款弹窗 `name="nodeName"` 冲突；列表/附件中心/统计筛选优化（列表与附件中心改为**多选**，全局移除甲方单位筛选）；精简大量说明性文案。
- 后端：ProjectService 金额口径改为**查询时实时汇总**（叶子=所挂合同金额+变更/实际付款；容器=子项目求和），修复"登记合同/付款后列表与详情不同步"；分页查询 type/status/year 支持**多值**（逗号分隔 → IN）。
- 部署与文档：新增 `deploy/`（windows/linux 分类启停脚本 + Docker 一体化 docker-compose、Dockerfile、nginx 反代、.dockerignore）、`deploy/README.md`、`docs/GITHUB-SSH-setup.md`；根目录启停脚本改为通用入口；README 补充部署/SSH/Docker 指引；本文档与设计稿按维护约定同步。
- 环境：本机开发环境迁移至 `E:\env`（JDK17 / Maven 3.9.9 / MySQL 8.0.29），前后端本地运行验证通过（MySQL:3306 + 后端:8080 + 前端:5173 --host）。

### v1.6 — 附件：文件类型字典/白名单 + 在线预览扩展
- **文件类型字典与上传限制**：Flyway `V5__file_type_dict.sql` 新增 `FILE_TYPE` 字典（24 项，与白名单一致）；后端上传白名单扩展（新增 md/ofd/log/json/xml/html/bmp 等），非白名单 400 并列出允许清单；`tagDict` 新增 `FILE_TYPE_TAGS` 全局颜色组（预览弹窗头部展示彩色类型标签）。
- **在线预览扩展（主流开源集成）**：docx → `docx-preview`、xls/xlsx → SheetJS 表格、md → `react-markdown`；pdf/图片/文本保持内嵌；以上均带加载等待态（Spin/onLoad），动态 import 分包避免主包膨胀。
- **暂不支持类型策略**：doc(97-2003)/ppt/pptx/ofd/压缩包等统一提示"当前文件类型暂不支持在线预览，请下载后查看"。
- **v1.7 试扩展**：OFD 试渲染（`@sharp9/ofdjs` 首页 Canvas，jszip 注入全局）；`.doc` 内容嗅探（zip 头 → docx-preview 渲染，真二进制 doc 提示下载）；均 try/catch 回落，PPT/PPTX 维持提示下载。

### v1.7 — 附件预览试扩展（OFD / .doc）
- 试集成 `@sharp9/ofdjs`：OFD 无浏览器原生支持，只能把首页渲染为 Canvas 充当前台预览；同时对 `.doc` 做**内容嗅探**（实为 docx 时才交给 docx-preview 渲染）。
- 定位为**体验探索**：解析失败或不稳定时一律回落"请下载查看"，不影响其他格式的预览路径，本期不承诺 OFD 在线预览。
- 结论：OFD 服务端提取生态远弱于 PDF；后续若要正式支持，建议单独评估（转图片 + OCR 作为保底）。

### v1.8 — 项目概览（README 式介绍 + 二级功能模块清单）
- 新表 `project_overview`（Flyway V6，一项目一行）：`intro_md`（Markdown）、`modules_json`（两级清单 JSON）。
- 后端：详情接口返回 `overview`；新增 `PUT /api/projects/{id}/overview`（ADMIN/MANAGER，操作留日志）。
- 前端：项目信息页新增「项目介绍」（react-markdown 渲染，空态）与「功能模块清单（一级→子模块）」展示；「编辑项目介绍/功能模块」弹窗（Markdown 文本框 + 一级/子模块动态表单）。
- 演示数据：`scripts/demo-project-overviews.sql`（6 个演示项目已灌入，贴近真实背景/模块）。

### v1.9 — 流程模板线性化完善（看效果版）
- 前端系统管理「流程模板」：按 HW/SW 切换，线性维护阶段；新增**上移/下移**调整顺序、**复制阶段**（副本排到末尾）、权重合计提示（建议 100）、表格按顺序号排序。
- 后端：`PhaseTemplateController` 增加同类型下**阶段重名校验**、创建时项目类型必填校验；更新时未传字段沿用原值。

### v2.0 — 流程模板设计器（Tab 多模板 + 画布/列表双视图）
- 数据模型：Flyway V7 新增 `phase_tpl`（模板：类型/名称/内置/默认/启用/排序/备注），`phase_template` 增加 `tpl_id` 并回填（HW/SW 各生成一套内置默认模板）。
- 后端接口 `/api/phase-tpls`：模板列表、新建（可 `copyTplId` 复制阶段为起点）、更新（含"设为默认"互斥）、删除（内置禁删）、获取模板阶段、**整模板阶段批量保存**（数组顺序=阶段顺序，自动增删改）。
- 项目创建改为取**该类型启用的默认模板**生成阶段（无默认则取首个启用模板）。
- 前端：系统管理「流程模板」改为 **FlowTemplateDesigner** —— Tabs 展示多套模板（内置/默认/停用标记）、"+"新增模板；内容区「画布 / 列表」双视图切换：
  - 画布视图：节点横向排布、HTML5 拖拽调整顺序、节点上悬停删除、**点击节点打开配置**（名称/权重/付款节点/常用附件/说明/可跳过）；
  - 列表视图：表格化维护（上移/下移/复制/编辑/删除）；
  - 顶部：新增阶段、保存（批量保存整模板）、重命名、设为默认。
- 说明：当前画布为**线性流程**（满足"拖节点编排顺序+节点配置"）；**并行/分支**留待 X6/LogicFlow 图形化 B/C 期（见 `docs/流程模板图形化评估.md`）。
- **存储与加载评估**：本地 `backend/uploads`（UPLOAD_DIR 可改）；Docker 独立卷 `pm_uploads`；不入镜像/源码；内网规模"数据目录 vs 文件服务器"差异不大，已用等待态覆盖大文件加载，未来可切对象存储/CDN 仅改地址前缀。详见 `docs/附件与预览方案.md`。

### v2.1 — 阶段说明 / 关键材料 / 画布布局（数据层）
- 迁移 **V8**：`phase_template` 增 `guide`（阶段说明）与 `key_materials`（关键材料）；`project_phase` 同名字段做**创建项目时的快照**（与模板解耦，模板后续改动不影响已在跑的项目），项目详情阶段 VO 一并透出。
- `phase_tpl` 增 `flow_json`（draw.io 式节点坐标 + 连线），为画布编辑预留；模板保存/复制同步这些字段；新增模板 `GET/{id}` 与 `PUT flow` 接口。

### v2.2 — X6 画布编辑器 + 展示/折叠双视图
- 流程模板画布改用 **AntV X6**：节点自由拖放、连线、点击节点配置（配置项新增 guide / key_materials），保存时按**连线拓扑与坐标**推定阶段顺序。
- 新增「展示」视图（竖向排列 + 折叠查看说明/材料）；「列表」改为折叠卡片同显描述；项目详情「流程进展」的阶段卡片新增「阶段说明·关键材料」折叠区。

### v2.3 — 去除画布，回归折叠阶段列表
- **移除 X6 画布**及其代码与依赖：画布的复杂度（坐标/连线维护、小屏不可用、与阶段顺序双份真相）大于收益。
- 流程模板只保留「Tab 多模板 + **折叠阶段列表**」：面板默认收起，展开显示 说明 / 做什么 / 关键材料 / 常用附件 / 操作；同时清理 SystemPage 里的旧模板遗留代码。
- 新增 `scripts/demo-phase-guides.sql`：为内置 HW/SW 共 **20 个阶段**补齐「目的 / 主要工作 / 要点 / 完成标准 / 注意 / 关键材料」演示数据。

### v2.4 — 阶段表单弹窗修复 + 画布遗留清理
- 修复阶段表单弹窗布局：`useFormModal` 默认宽度加大、表单标签改短，并把提示说明移到输入框**下方**（原先被输入框遮挡）。
- 阶段列表去掉"有说明"标签（信息冗余）；清理画布遗留代码/接口与 `phase_tpl.flow_json` 字段引用（含 `GET/{id}`、`saveFlow`）。

### v3.0 — 数据库国产化：MySQL → 崖山 YashanDB（Oracle 模式）
- **背景**：按信创要求迁移至崖山（主备已部署 10.254.212.106/.107:1688）。方案见 `docs/崖山oracle模式迁移实施方案.md`、可行性分析见 `docs/数据库迁移可行性分析-崖山oracle模式.md`。
- **代码改造**：pom 移除 `mysql-connector-j`/`flyway-core`/`flyway-mysql`，system scope 引入 `backend/lib/yashandb-jdbc-1.9.3.jar`（+ Spring Boot 插件 `includeSystemScope`）；`application.yml` 数据源换崖山主备（驱动级 primary + TAF，YASHAN_* 环境变量注入）；`MybatisPlusConfig` `DbType.MYSQL → ORACLE`；7 处手写 SQL 改造（`YEAR()`×4 → `EXTRACT(YEAR FROM ...)`、`limit 1`×2 → `FETCH FIRST 1 ROW ONLY`、`CONCAT` 保留）。
- **迁移脚本**：新建 `backend/src/main/resources/db/migration-yashan/` V1~V8（yashan 方言转换：`VARCHAR(n CHAR)`、`CLOB`、`TIMESTAMP`、`NUMBER`、`GENERATED BY DEFAULT AS IDENTITY`、`COMMENT ON`、普通 KEY 拆表外 CREATE INDEX 并全局唯一命名、多行 VALUES/`UPDATE...JOIN` 改写）；旧 `db/migration/`（MySQL 方言）删除（Git 历史保留）。
- **Flyway 替代**：`YashanMigrationRunner`（约 130 行，`@Order(1)`）——版本表 `schema_version` + 扫描 `db/migration-yashan/*.sql` 按 `V{n}` 排序 + 只执行未登记版本 + 拆句逐条执行 + fail-fast。
- **PoC 实库验证（崖山 23.4.13）**：主备 URL（primary+TAF）连通与 `DATABASE_ROLE` 识别 ✓；`identity` + `getGeneratedKeys` 回填 ✓（IDENTITY 方案成立，实体 `IdType.AUTO` 保持）；`VARCHAR(32 CHAR)` 存 32 汉字无截断 ✓；显式插 id 不同步 identity 计数（坑确认），`ALTER TABLE ... MODIFY (... START WITH n)` **校准生效** ✓；CLOB 2 万字往返 ✓；`EXTRACT`/`CONCAT`/`FETCH FIRST` ✓；空串按 NULL 存储（回归关注）。
- **deploy/README/docs 清理**：docker-compose 移除 mysql 服务与 pm_db 卷、backend 环境变量改 YASHAN_*；Windows/Linux 启停脚本由 MySQL(3306) 检查改崖山(1688)；deploy/README、根 README、ITERATION、设计方案 §8/§14、附件与预览方案同步更新。
- **实施落地（2026-09-09）**：业务账号 `pm`（CONNECT/RESOURCE）主库建立并执行 V1~V8 建表/种子（`schema_version` 登记）；本机 MySQL 11 张表全量迁移并逐表核验一致（identity 每表校准 `START WITH max+1`，金额聚合双端一致）；后端 :8080 / 前端 :5173 接口回归通过；一次性迁移工具已清除（源文件备份本机临时目录）；配置/文档默认应用账号统一为 `pm`；本机 MySQL 已优雅下线。
- **剩余待办**：① 主从切换演练（kill 主观察 TAF 重连，低峰执行）；② 空串/长文本前端回归（崖山空串按 NULL 存储）；③ 业务侧全流程手测一轮。

### v3.1 — 附件存储对象化（华为 OBS）
- **背景**：双机独立部署 + 负载均衡，附件若留本地盘需共享存储；用户环境提供华为 OBS（通用 S3 协议、忽略证书校验）。经代码核实：前端附件 IO 全部收口于 `/api/attachments/{id}/download`（不使用 `/uploads` 静态直链）→ 存储切换为**后端内部替换**，前端 0 改动、元数据 0 迁移（`file_path` 即对象相对 key）。
- **代码**：新增 `com.pmgt.common.storage`：`AttachmentStorage` 接口 + `LocalAttachmentStorage`（默认，行为不变）+ `ObsAttachmentStorage`（esdk-obs-java 3.24.3：path-style、`validateCertificate=false` 忽略证书、连接/读超时）；`AttachmentController` 存储无关化（上传 `storage.save`、下载改 `StreamingResponseBody` 流式、对象缺失 404）；对象 key 带桶内前缀 `uploads/`（可配 `APP_STORAGE_OBS_PREFIX`，默认 uploads，与本地相对结构/已上传存量一致）；`WebConfig` 的 `/uploads` 静态映射仅 local 模式注册；清理 controller 冗余 import。
- **配置**：`app.storage.type=local|obs` + `app.storage.obs.*`（`APP_STORAGE_*` 环境变量注入）；docker-compose/.env.example 透传（默认 local，部署切 obs 只需填 endpoint/bucket/ak/sk/prefix）。
- **存量附件**：本地 `backend/uploads`（495 个）已由人工上传至桶 `pdmsbucket/uploads/2026/...`；另备一次性工具 `UploadExistingToObs`（test scope，不进生产 jar）供需要时重跑。
- **回归**：编译通过；local 模式全回归（上传→下载字节一致→inline 预览→逻辑删除 404）；存量 pdf 在 8080 下载正常。**obs 模式实库验证**在服务器部署首启时执行（下载存量附件字节比对）。

### v3.1.1 — 部署资产整理与库名口径修正
- **服务器不存源码（模型定稿）**：核实两个 Dockerfile 均为多阶段构建——后端 jar（含建库迁移 SQL）、前端 `dist`、`frontend-nginx.conf` 全部 `COPY` 进镜像，compose 除附件卷外无任何指向源码的 bind mount → 服务器运行目录只需 `docker-compose.yml` + `.env`。新增 `deploy/docker/docker-compose.deploy.yml`（**无 `build:` 段** + `pull_policy: never`：镜像缺失时快速失败，不会误联网拉取或构建），由 `make-release.sh` 以 `docker-compose.yml` 之名打进发布包。
  - 实测：裸运行目录（仅 2 个文件）启动成功（`db:up`、前端 HTTP 200）；用发布包实际文件复测同样通过；`IMAGE_TAG` 指向不存在镜像时报 `No such image` 快速失败。
- **清理僵尸资产（净删 1779 行）**：删除 `demo/`（4 文件早期静态交互原型，真实前端 `frontend/` 已完全覆盖，全仓库零引用）、`deploy/linux/`（Linux 源码直跑脚本；本项目唯一开发机为 Windows、服务器不存源码，无任何执行场景）；`.dockerignore` 去掉失效的 `deploy/linux/.pids`。
- **修正崖山库名口径**：`project_manager` → **`PM`**（Oracle 模式下即 schema 名，大写）。覆盖 `application.yml` 默认值、`docker-compose.yml`/`docker-compose.deploy.yml` 默认值、`.env.example`、`README`、`deploy/README`、两本部署手册、迁移实施方案、ITERATION 速查——原默认值与实库不符，漏配 `YASHAN_DB` 即连错库。
- **发版脚本**：`make-release.sh` 产出 5 件（镜像包 + 服务器编排 + `.env` 模板含预填 `IMAGE_TAG` + `pm-upgrade.sh` + 服务器步骤说明），产出前清空旧目录防上一版残留；`pm-upgrade.sh` 默认运行目录 `~/pm/app`。
- **文档**：`deploy/README` 重构为「生产 Docker（服务器）/ 本地 Docker 试跑 / Windows 源码模式」三段；《部署与发布全流程手册》与《双机ARM服务器独立部署方案》同步为"服务器不存源码"口径。
- **产物**：arm64 镜像包（后端 + 前端）由开发机 buildx 产出，两台 aarch64 服务器通用。

### v3.2.0 — 附件后台上传 + 大文件超时根治
- **超时根因（三层默认值叠加）**：axios 全局 `timeout` 30s（**最先触发**）+ nginx `proxy_read_timeout` 60s + OBS 客户端 `socketTimeout` 60s → 大文件同步写对象存储必然超时。
- **改为两段式（迁移 V9）**：`POST /attachments/upload` 先把文件暂存服务端（`app.upload-tmp-dir`）并登记任务后**立即返回**，后台线程池（2~4）再推存储并回写进度；新表 `attachment_upload_task` 即"上传记录"，新增 `GET /attachments/upload-tasks[/{id}]`；`AttachmentStorage.save` 增 `ProgressCallback`（OBS 用带 `ProgressListener` 的重载，本地按流计数）；服务启动把残留 `PENDING/UPLOADING` 任务标为失败（防前端无限轮询）。
- **超时放宽**：上传 axios 10 分钟、nginx `client_body_timeout` / `proxy_*_timeout` 300s、OBS `socketTimeout` 300s。
- **前端**：上传弹窗显示"传输进度 → 后台进度"两段并内置上传记录列表，可关闭不中断；预览 >10MB 先提示"较大、可能较慢"并给「下载 / 仍要预览」二选一，各加载态显示文件大小。
- ⚠️ 上传响应结构由 `AttachmentItem` 变为 `UploadTaskItem`，**前后端必须同版本发布**。
- **本机 local 模式"附件读不到"**：Docker 用的是独立命名卷 `docker_pm_uploads`，而历史 498 个附件在宿主机 `backend/uploads` → 用 `docker cp` 迁入卷。教训：先比对**容器内实际目录**与**数据实际所在**，别只盯配置文件。

### v3.3.0 — 上传体验修复：上限提高 + 入口独立化 + 升级脚本切版本
- **上限是"三处联动"**：`application.yml` `max-file-size` 100MB→**500MB**（请求 600MB）；nginx `client_max_body_size` 200m→**600m**（**必须 ≥ 后端 max-request-size**，否则 nginx 先 413）；前端预校验同步 500MB，避免大文件白传一趟。
- `GlobalExceptionHandler` 补超限友好提示（原先落到通用 500「系统繁忙」），并在兜底分支识别异常链里的超限特征（Tomcat 会把 `FileSizeLimitExceeded` 包成 `IllegalStateException`，只写专用分支会漏）。
- **入口独立化**：上传不再要求保持弹窗打开——新增全局 `UploadTaskProvider`（`store/uploadTask.tsx`）持有任务状态与轮询；`UploadTaskCenter`（按钮 + 弹窗，置于附件中心「上传附件」同级，带进行中角标）统一展示进度与历史，含**所属阶段标签**（后端 `upload-tasks` 批量补齐 `phaseName`）与**文件类型标签**、状态/进度/失败原因；`AttachmentUploadModal` 精简为"选文件 + 类别"即关窗。
- **升级脚本**：`pm-upgrade.sh` 原先只 `load` + `up -d` 而不改 `.env` 的 `IMAGE_TAG` → 启动的还是旧镜像（**等于没升级，且不易察觉**）；改为从镜像包名解析版本、备份 `.env` → `.env.bak` 后写入。

### v3.3.1 — 修复表单弹窗编辑回显错位 + 开发机一键重建脚本
- **回显 bug（真实缺陷）**：`useFormModal.open()` 在 `setState` **之后同步**调 `form.resetFields()`——此刻 React 还没重渲染、Form 的 `initialValues` 仍是上一次的 → 重置回旧值；而 rc-field-form 在 `initialValues` 变化时**只更新内部记录、不自动填充已有字段** → 编辑时永远显示第一次点开的数据。
  修复：把「`resetFields()` + `setFieldsValue(initial)`」移入 **`useEffect`（依赖 state）**，等 Form 以新 `initialValues` 渲染完再执行。**该 hook 有 4 处复用**（SystemPage 用户管理/基础字典、FlowTemplateDesigner、ProjectDetailPage 合同弹窗）一并修好。
- **新增 `scripts/dev-reload.sh`**：开发机一键重建镜像 + 重启 + 轮询健康检查，支持 `all | backend | frontend`（只改一端时省一半时间）；与 `make-release.sh`（产发布包）/ `pm-upgrade.sh`（服务器升级）职责分离。

### v3.4.0 — 合同管理 tab + 项目分工 tab
- **合同管理**（一个（子）项目可签多份合同：施工主合同 / 第三方测评 / 方案评估 / 监理服务 / 项目设计 / 预算编制）
  - 迁移 **V10**：`contract` 扩政府合同常见字段——合同类型、甲方、签订/生效/工期起止日期、合同状态、收款户名/开户行/账号、验收标准、质保期/质保金、结算金额（**乙方沿用 `vendor_name`**，不再另设 `party_b` 以免字段冗余）；新增字典 `CONTRACT_TYPE`(7 项)、`CONTRACT_STATUS`(5 项)。
  - 前端用**折叠列表**：收起只露"一眼能判断"的信息（类型标签 / 状态标签 / 编号 / 合同金额 / 已付占比 / 乙方）；展开依次为 ①合同双方（甲乙方字号加大）②**付款账户**（黄底高亮、账号等宽字体，付款前必须核对）③金额·质保·验收标准 ④该合同的付款节点。
- **项目分工**（模块 → 子模块）
  - 迁移 V10 新建 `project_division`：`parent_id` 支持层级、负责方（甲/乙/双方）、甲乙负责人、计划开发/调试/上线日期、进度 0–100、状态、备注、排序号；新增字典 `DIVISION_STATUS`(4 项)。
  - 前端用**树形表格**（负责方标签、甲乙负责人两行、三阶段计划、进度条、状态标签），操作列支持「编辑 / **加子模块** / 删除（级联）」；顶部统计 总数·已完成·进行中·风险。
  - 后端 `ProjectDivision` 实体 + Mapper + Controller：列表返回**扁平结构**由前端组树（一次性拿全，展开无请求）；删除级联子模块并记日志；校验上级同项目且**防循环引用**。
- 配色统一在 `frontend/src/config/tagDict.ts` 的 `*_TAGS`（与字典 code 一一对应，不落库）：`CONTRACT_TYPE_TAGS`（**施工合同给红色**，主合同视觉最突出）/ `CONTRACT_STATUS_TAGS` / `DIVISION_STATUS_TAGS` / `OWNER_SIDE_TAGS`。
- 实测：V10 迁移执行成功（共 10 个脚本）；两个新字典就位；「数据采集模块 + 数据校验子模块」层级正确返回；合同新字段映射正常。

### v3.5.0 — 资金/合同职责重划分 + 多合同结构修复（V11/V12）
- **职责重划分**（原先两个 tab 都在讲合同：资金情况以合同为父节点折叠、合同管理也挂付款明细 → 重叠且各自不完整）：
  **资金情况 = 以「付款」为主线**（一条记录 = 一笔付款）；**合同管理 = 合同登记 + 合同附件**。
- **迁移 V11**：`payment` 补付款过程字段（`pay_method` 付款方式 / `handler` 经办人 / `invoice_no` 发票号 / `voucher_no` 记账凭证号 / `payee_name`·`payee_bank`·`payee_account` **收款账户快照**——合同账户可能中途变更，事后核对以付款当时为准）；新增字典 `PAY_METHOD`(5 项) 与 `PAY_REQUIRED_ATTACH`（报销所需附件清单，界面据此做**缺件提醒**，可在基础字典自行调整）；`ATTACH_TYPE` 扩 8 项（发票/付款审批单/法务意见书/合同会签表/授权委托书/履约保函/合同变更协议/供应商资质）；**历史合同附件归位**（`attach_type=CONTRACT` 且挂在项目/阶段上的统一改挂 `biz_type=CONTRACT` + `biz_id=合同id`）。
- **🔴 修掉一个结构性缺陷（迁移 V12）**：原先"项目挂合同"靠 `project.contract_id` **单个指针** → **一个项目实际只能有一份合同**（再登记第二份会覆盖指针、把上一份变成孤儿，随后被 `cleanupOrphanContracts` **悄悄逻辑删除**，数据会丢）。V10 的"一个项目多合同"其实只做了一半（灌数据时暴露：9 个项目只留下 9 份合同）。
  修复：新建 `project_contract` **关联表**作为权威关联（一个项目 N 份合同，一份合同 1 个项目），回填历史并**排除已逻辑删除的项目**；`project.contract_id` 保留但语义收窄为「主合同」指针，由新增的 `ContractLinkService.syncPrimaryContract` 自动指向 MAIN 类型合同（无 MAIN 取最早一份），使项目卡片/统计里既有的"合同金额"口径继续表示主合同；新增 `ContractLinkService` 统一承载「某项目可见哪些合同 / 某合同覆盖哪些项目 / 重建与解除关联 / 清孤儿合同」，并改造合同、付款、附件、项目、统计五处调用方（付款归属校验：多合同时**不允许"猜"**归属）。
- **前端**：资金情况改为 **Table + 可展开行**（横向对比多笔付款需要列对齐；折叠项只承载关联信息，不与列里已展示的信息重复）；列含 **报销凭证 `n/4`**（未付灰 / 齐备绿 / 部分黄 / 全缺红 + Tooltip 列出缺哪几项），展开行为 付款明细与留痕（含"与计划差额"）+ **本次付款的收款账户快照** + **报销所需附件清单（缺件红标、逐项可直接上传）** + 已上传凭证；顶部加筛选（状态/合同/关键词）与**风险提示条**（未关联合同的付款、已付款但报销缺件）。合同管理把付款明细表换成**付款进度结论**（指向资金情况，去掉重复），新增**合同附件区**（按 合同正本 / 法务与审批 / 招标与投标 / 担保与保证 / 其他 分组展示 + 上传）；附件中心新增「合同：xxx」分组；付款登记表单补付款方式/经办人/发票号/凭证号/收款账户（**新增时默认从合同带入**）。
- **演示数据**：`seed-demo.mjs` 重写为 v4——每核算单元 2~4 份合同（主合同 88% + 监理 2.5% + 测评 3.5% + 预算编制 1.2%）、主合同 **5 个付款里程碑**（30/40/20/7/3，含部分付款差额场景）、项目分工按 HW/SW 模板生成（含风险阻塞项）；`seed-attachments.mjs` 扩为三类附件并**故意让约 2/5 的已付款少传一类凭证**，用于验证缺件提醒。
- ⚠️ **迁移踩坑（重要）**：V11 首跑失败在最后一行 `CREATE INDEX`——该索引 V1 已建（报 `YAS-02043 columns have been indexed`）；而 **Oracle/崖山 DDL 隐式提交、无回滚**，前面的 ALTER 与字典 INSERT 已落库但版本未登记，容器 `restart: unless-stopped` 又不断重试 → 后续每次都撞 `duplicate column`。
  处置：**先 `docker compose stop` 止血** → 手工把已执行语句**回滚干净** → 重跑（等于顺便验证了每条语句）。
- 实测：V11 / V12 均成功（共 12 个脚本）；同一核算单元返回 3~4 份合同（主合同排最前）；主合同指针与关联表一致（有效关联 25 条 = 合同 25 份）。

### v3.5.1 — 修复 React #310 + 演示数据补全 + 死代码清理
- **🔴 React #310（hook 顺序）**：v3.5.0 新加的 6 个 hook（`payNodeOrder`/`contractById` 两个 `useMemo`、三个筛选 `useState`、`filteredPayments` 的 `useMemo`）被放在组件里 `if (!detail) return …` **之后** → 首屏（loading）走提前 return 少调这些 hook，数据回来后多调 → 数量不一致，抛 `Rendered more hooks than during the previous render`。
  修复：全部**前移到提前 return 之前**，并就地注释说明原因。自查口径：**"提前 return 之后"的 hook 数必须为 0**（该组件 34 个 hook 全在其前）。
- **"数据库里合同缺字段"的排查结论**：`contract` 表 69 行中 `deleted = 0` 仅 25 行，缺字段的是 **V10 之前批次**留下的**逻辑删除旧行**。根因链：本系统删除一律是逻辑删除（审计留痕），而 `seed-demo.mjs` 走 API 删项目 → 旧行只被标记 `deleted=1` 不消失 → 反复重跑 seed 就越堆越多。
  → 排查数据先按 `deleted = 0` 过滤；想从干净基线开始用新增的 `scripts/demo-reset.sql` **物理清空**后再重灌。
- **演示数据补全**：合同补 `contractStatus`（按推进度自动给 DONE / CHANGED / ACTIVE）、`settleAmount`（结算后才有）、`remark` 与服务类合同的验收标准；新增 4 份「方案评估 · **待签订** · 无付款记录」合同（用于演示状态标签与"零付款节点"的合同）；核算单元合同数 2~4 → **2~5 份**。
- **新增开发机工具**：`scripts/demo-reset.sql`（物理清空演示数据）；`scripts/db-sql.sh` + `scripts/jdbc/RunSql.java`（开发机无 yasql 客户端时手工查/改库，连接信息自动从容器环境变量或 `.env` 取，**口令不打印不落盘**）；`scripts/README.md`（11 个脚本的清单、用途与用法）。
- **死代码清理**：前端显式跑 `tsc --noUnusedLocals --noUnusedParameters`（项目默认关着这两个检查）→ **16 处清零**；后端未使用导入 **8 处清零** + 删除死方法 `ContractController.normalize`；`seed-attachments.mjs` 删除只写不读的 `nameCache`。
  ⚠️ 注意：机器扫描报出的另外 3 个"疑似死方法"（`versionOf`/`paymentBrief`/`toPhaseVO`）实为 **`this::method` 方法引用**，核对后保留——**删之前必须 grep 确认**。
- **约定**：前端改动不再由 AI 起浏览器做端到端验证（做到 类型检查 + 构建 + 数据/接口核对 即收尾，交互效果由用户刷新页面确认）；不主动重建镜像，需要时先问。
- 实测：清库重灌后 **29 份合同 / 77 笔付款 / 128 条项目分工 / 412 个附件**（阶段 217 · 合同 114 · 付款凭证 81）；`contract` 表 `deleted=1` 行数 0、在用合同字段缺失 0（仅 `settle_amount` 21 份为空——未结算，符合业务）；合同状态 ACTIVE 16 / DONE 6 / DRAFT 4 / CHANGED 3。
- **文档补齐（同一轮收尾，用户指出「ITERATION.md 根本没更新完，严谨一点」）**：README 的维护约定写着「迭代总表新增一行 **+ 各迭代明细补充要点**」，而此前只加了总表行 → 明细段停在 v3.1.1，缺 **11 个版本**。现已补齐（历史遗留：v1.7 / v2.1 / v2.2 / v2.3 / v2.4；本轮相关：v3.2.0 / v3.3.0 / v3.3.1 / v3.4.0 / v3.5.0 / v3.5.1），并加了**集合级校验**：总表版本集合 == 明细版本集合（33 == 33）。
  《设计方案》逐章同步：§5.3 附件归属**三类→四类**（新增 `CONTRACT`）、§5.4 补 V11 付款留痕与收款账户快照 +「报销所需附件清单」小节、**新增 §5.5 合同字段**（政府合同字段分组 + 一对多/多对多规则演进）、§6.2 页签 **五→八个**、§8 表数 **11→14**（补录 `attachment_upload_task`）、§13 差异清单 **截至 v3.0 → v3.5.1** 并新增 21~32 条、§14 维护约定补「总表与明细两处版本必须一一对应 / 演示数据为固定交付项 / 收尾清死代码」；`README.md` 维护约定同步细化；修正设计方案目录 **4 条失效锚点**（§8/§11/§12/§13 与实际标题不符，现目录 15 条与标题全部匹配）。
  → 教训：本项目文档是「总表 + 明细 + 功能完成度 + 版本表 + 差异清单」多层结构，一处改动往往要同步 5~7 个位置，改完必须做**集合级校验**而不是目测。

### ai-0.4.0 — ai-service v0.4.0：移除本地 OCR 引擎 + P0 规范化

> 独立服务（原 `ai-service/`，**现为 `ai-backend`**）的迭代，**与主系统版本号分开编号**（`ai-` 前缀）。
> 此前已有 4 个提交：骨架 → Docker 化 + 首次端到端自测 → 文档分析前端 + 文档库/问答框架 → **接入平台 OCR + 上传任务队列（v0.3）**；
> 也就是说它在功能完成度表里"暂缓开发"的标注**早已与事实不符**，本轮一并纠正为「🚧 进行中」。

- **🔴 移除本地 OCR 引擎，只走内网平台 OCR**：同一页真实合同（《数据库一体机补充协议》）实测——
  平台 `PaddleOCR-VL-1.6-0.9B` 把 `7,780,000.00` / `5,446,000.00` / `2,334,000.00` 与大写「**柒**佰柒拾捌万元整」**全部识别正确**、印章独立成 `seal` 块；
  本地 RapidOCR **金额一个都没读到**（只认出合同编号）、印章文字串进正文、版面顺序混乱。**质量差距是量级性的**。
  决策依据还有一条审计场景的判断：**"给出低质量结果比明确报错更危险"**——自动回落会把"平台挂了"掩盖成"结果差一点"。
  → 删除 `src/pm_ai/ocr_engine.py`、`scripts/selfcheck_ocr.py`；`pyproject.toml` 删除 `rapidocr-onnxruntime` / `pillow` / `[paddle]` extra；
  `OCR_PROVIDER` / `OCR_DPI` / `OCR_WORKERS` 三个环境变量**不再存在**；`/ocr/file` 不再"固定走本地引擎做对照"，改走平台；
  **平台不可用时报错并提示人工复核，不降级**；Docker 镜像去掉 `libgl1` / `libglib2.0-0` / `libgomp1`（OpenCV/onnxruntime 的依赖），
  构建期不再跑本地 OCR 冒烟自检（改为**只校验包能 import**，识别能力改由运行时自检判定）。
- **🔴 对 Java 迁移的影响（本轮最重要的架构结论）**：主系统那两台国产 ARM 服务器**没有 GPU**，
  所以 AI 能力**无论如何都要独立部署**——"迁 Java"省下的始终只是技术栈统一，**不是少一个服务**；
  而原先"全迁 Java"最大的技术障碍"**本地 OCR 没有 Java 等价物**"**已随本次移除消失**，
  只剩 PyMuPDF 一项，且实测 `pdf_utils.py` **并未使用** `find_tables()`（只用了 `fitz.open` / `page_count` / `page.get_text` / `page.get_pixmap`，
  表格只是按文本里的 `<table` 或平台返回的 blocks 标签计数）→ **可用 PDFBox 1:1 替代，代价由"高"下调为"中低"**。
  → 已写入 `ai-service/docs/架构评估与规范化方案.md`（§2.1 事实修正 + 文末「2026-09-18 更新」），
  但**迁移时机不变**：仍建议等检索层落地与接口冻结后再评估，先迁纯 HTTP 那 70%。
- **P0 规范化落地**（对应评估文档 §3.2 的 P0）：`ruff`（lint + format，规则集 `E/W/F/I/UP/B/SIM`，行宽 100）
  + `pytest`（**4 条**：大写金额解析 / 平台 OCR 响应解析 / 任务状态机 / `calculate` 白名单）；
  依赖**全部加上下界**（不再"每次装出来都不一样"）；日志 `print` → `logging`；
  新增 **`[dev]` extra**（pytest + ruff）与 **`scripts/check.sh` / `check.cmd`**（**本机优先、Docker 兜底**：
  本机 Python 装于 `E:\env\python-3.11.9`、venv 在 `E:\env\venvs\pm-ai`，非必要不再用容器——容器一轮十几秒，
  本机 `ruff check + format --check + pytest` **0.2 秒**，实测 50 passed）；
  `pandas` / `openpyxl` 移入 **`[scripts]` extra**（只有一次性摸底脚本用），`pillow` 删除。
  **CI 仍未做**（属 P1）。
- **工具集 4 → 3**：删掉 `list_documents`——文档清单已由 **system 提示词直接注入**，模型再调一次属重复劳动；
  `calculate` 改为**全程 `Decimal` 精确计算**并收紧运算符：**去掉 `**` / `//` / `%`**，只放开 `+ - * /` 与括号（`9**9**9` 能瞬间打满 CPU）；
  **返回值是字符串**（`result` / `rounded_2`，Java 侧对应 `BigDecimal` + 字符串返回），避免 JSON 浮点丢分位精度。
- **版本**：`0.1.0` → **`0.4.0`**（`pyproject.toml`；README §8 同步改为"实际版本口径"）。
- **配套文档同步**：`ai-service/README.md`（§13 改写为"只走平台 OCR"+ 两条理由 + 不降级行为；环境变量表、目录结构、§8 版本现状重写；新增 **§15 质量门**）、
  `ai-service/.env.example`（删本地引擎变量、补 `OCR_SEAL_MIN_PIXELS` 等平台参数注释）、
  `ai-service/docs/架构评估与规范化方案.md`、`ai-service/docs/知识库总体架构与演进路线.md`（§9.3 本地 OCR 三步现状标注）、
  `docs/附件智能处理能力-自测方案.md`（历史对比数据保留 + 时点说明），以及本文档。
- **下一步**：P0 落实 embedding 来源 → P1 表驱动异步任务（主系统迁移 V13 `attachment_ai_task`）→ P2 混合检索 + 评测集，
  施工图见 [`ai-backend/docs/知识库实施方案与路线.md`](ai-backend/docs/知识库实施方案与路线.md)（原 `ai-service/docs/知识库落地实施方案.md`，随 Python 侧清理由 `docs-1.0` 合并至此）。
- **文档一致性**：本文档「总表行数 == 明细段数」的集合级校验随之由 **33 == 33** 变为 **34 == 34**（新增 `ai-0.4.0` 一行 + 对应明细一段）。

### ai-0.5.0 — ai-service v0.5.0：检索链路接通（Embedding 召回 + Reranker 精排）

> 独立服务（原 `ai-service/`，**现为 `ai-backend`**）的迭代，**与主系统版本号分开编号**（`ai-` 前缀）。
> 上一轮 `ai-0.4.0` 做的是**质量与收敛**（P0 规范化 + 移除本地 OCR 引擎），本轮把**检索层**接上——
> 也就是《知识库总体架构与演进路线》§0.2 里那三类"缺的东西"中的**检索层**。

- **本轮前提：平台能力已就位**。网关 `http://10.254.208.35:8090/v1` 已部署
  **`Qwen3-VL-Embedding-8B`**（**固定 4096 维**；⚠️ 平台实际部署**不支持 MRL 降维**——
  传 `dimensions` 实测 **HTTP 400**（`does not support matryoshka representation`），
  手册写的"64~4096"与**实际部署不符**，故 `VEC_EMBED_DIMENSIONS=0` 表示**不传**）与 **`Qwen3-VL-Reranker-8B`**，
  与千问对话、平台 OCR **共用同一把 sk**（配置默认复用 `LLM_BASE_URL` / `LLM_API_KEY`，不新增密钥）。
  → 这推翻了此前"平台网关不提供 embedding（`POST /v1/embeddings` 返回 404）"的判断，
  也让"本地自建 TEI embedding 端点"那条路线不再必要（文档里作为历史推演保留，口径已改）。
- **新增 `src/pm_ai/vec_client.py`（Embedding / Reranker 客户端，纯 `urllib`，不引新依赖）**：
  `embed_texts(texts, instruction=None, dimensions=None)` → `POST /embeddings`，**返回顺序与入参一致**；
  带 `instruction` 时走 `messages`（system 角色）形式，此时**不传 `dimensions`**（手册只给了这两种组合）；
  `rerank(query, documents, top_k=None)` → `POST /rerank`（Jina 风格），返回 `[(原始下标, 分数)]` 降序——
  ⚠️ **上游按原顺序返回 `results`，下标是入参下标，不能当排名用**；
  `health(timeout=10)` → `GET /models` 探活（**不消耗配额**）；另有 `cosine(a,b)` 工具函数。
- **新增 `src/pm_ai/retrieval.py`（三步链路）**：
  ① **召回**：向量召回（`Qwen3-VL-Embedding-8B`）+ 关键词召回（字符 2-gram + IDF，原实现在 `tools.py`，本轮**搬迁**到这里）；
  ② **融合**：按 `(doc_id, page_no, 文本 sha1)` 去重（向量命中优先，关键词补齐）；
  ③ **精排**：Reranker 逐对打分，取 `top_k`。
  向量缓存在 **`work/vectors/<doc_id>.json`**（含 `model` / `dimensions`，**切片内容变了自动失效**）——
  向量与索引都是**可重建物**，删掉重算即可，**不进主系统**。
- **降级行为（与 OCR 降级性质不同，刻意区分）**：向量服务不可用时**降级为关键词检索**，
  并在结果 `note` 里写明原因（如"向量服务不可用（…），本次仅用关键词召回"）。
  理由：答案**仍然带页码来源**、召回变少是**可见的**（"没找到"看得见），
  不会像 OCR 静默降级那样产出"看起来正常、实际内容全丢"的结果。
- **索引后端可切（但只实现了一个）**：`VEC_BACKEND=local`（默认，进程内余弦、零部署）→ `opensearch`（**正式选型**）。
  ⚠️ **`opensearch` 适配层尚未实现、集群也尚未部署**：配置成 `opensearch` 时 `retrieval._check_backend()`
  **显式抛错**（由 `tests/test_retrieval.py::test_unimplemented_backend_fails_fast` 钉住），
  **不静默退回进程内检索**——静默降级会把"以为在用集群"和"实际在进程内算"混在一起，属最难排查的一类问题。
  切片键已按内容指纹生成，**可直接当索引 `_id` 做幂等 upsert**。
  **下一步：OpenSearch 集群部署后实测 kNN 在线路由**（选型与字段见 `ai-backend/docs/知识库实施方案与路线.md`；适配层已实现、路由已接但**未实测**，集群不可达/配错时**显式报错**、不静默退回进程内检索）。
- **`src/pm_ai/tools.py` 改为委托**：`search_documents` 现在只做"参数容错 + 结果整形"并调用 `retrieval.search()`，
  **工具签名不变**（`search_documents(query, top_k, doc_id)`），返回体新增 `retrieval`（hybrid/keyword）、
  `reranked`、`note` 三个键；关键词实现已从该文件移出。→ 提示词与问答编排**零改动**，
  这正是当初把检索单独分层留下的替换位。
- **新增 `scripts/vec_try.py`（链路验证脚本）**：`--health` / `--selftest`（对应调用手册 §7.1 的三项功能验收：
  向量化维度、语义判别、重排排序）/ `--ingest <PDF>`（解析→切片→入库）/ `--search "<查询>"` /
  `--top-k` / `--doc-id`；另有 **`--offline`**：用**确定性伪向量 / 伪重排**跑通接线（网关不可达时用，
  **结果无语义**，只看"有没有结果、顺序是否由重排决定、缓存是否命中"）。
- **新增配置项**（`config.py`，`.env` / `.env.example` 由用户另行维护）：`VEC_BASE_URL`（默认复用 `LLM_BASE_URL`）、
  `VEC_API_KEY`（默认复用 `LLM_API_KEY`）、`VEC_TIMEOUT`(300)、`VEC_EMBED_MODEL`、`VEC_RERANK_MODEL`、
  `VEC_EMBED_DIMENSIONS`(**0**，＝不传 dimensions；平台不支持 MRL 降维，实际 4096 维)、`RETRIEVAL_RECALL`(50)、`RETRIEVAL_TOP_K`(5)、`VEC_BACKEND`(local)、
  `OPENSEARCH_URL` / `OPENSEARCH_INDEX`(`pm-ai-chunks`) / `OPENSEARCH_USER` / `OPENSEARCH_PASSWORD`。
- **HTTP 自检**：`GET /health?with_vec=true` 返回 `vec` 块（`ok` / `detail` / `models` / `backend` /
  `embed_model` / `rerank_model` / `dimensions`），走 `GET /models` 探活，不消耗配额。
- **测试**：新增 `tests/test_retrieval.py` **5 条纯离线用例**（精排顺序确实生效 / 向量不可用时降级为关键词且 `note` 写明 /
  切片向量走缓存（第二次只为 query 编码）/ 切片键随内容变化 / `VEC_BACKEND=opensearch` 显式报错）。
  质量门现为 **55 个用例全绿**，`ruff check` 与 `ruff format --check` 均通过。
- **实测（如实写，不夸大）**：
  - ✅ **已跑通**：开发机**离线接线演练**（`--offline`）——解析一个文本型 PDF → **1 个切片** →
    混合检索命中、结果**带页码与分数**；质量门 55 用例全绿。
  - ❌ **未验证**：开发机**连不上内网网关**（`URLError: timed out`；`10.254.208.35` 是政务内网地址），
    所以**真实模型的向量化 / 重排 / 语义判别尚未在开发机验证**——需在有内网访问的机器上跑
    `python scripts/vec_try.py`（默认自检）确认，见 `ai-service/README.md` §13。
- **检索层存储选型统一为 OpenSearch**（项目负责人明确决定）：**以 OpenSearch 为准**；
  **崖山 YashanDB 自带的向量能力（v23.5.4.100 AI Edition 的 `VECTOR` + HNSW + `SEARCH INDEX`）
  只作为备选，不作为选型基线**（把选型从"待确认的崖山版本号"上摘下来）。
  **OpenSearch 目前尚未部署**；过渡期用 `VEC_BACKEND=local`。
- **文档同步**：`ai-service/README.md`（新增 **§13 检索链路：Embedding 召回 + Reranker 精排**，
  §14/§15/§16 顺延并修正全部交叉引用；§5 目录结构与 §6 接口表补齐；§7 与 §12.6 改为"已接通"+OpenSearch 口径；
  §16.1 测试要点四条→**五条**、用例数 **55**）、
  `ai-service/docs/知识库落地实施方案.md`（选型改为 OpenSearch 为准、崖山降为备选、补 `retrieval.py` 对接位置）、
  `ai-service/docs/知识库总体架构与演进路线.md`（§7 P2 统一为 OpenSearch；附表工具数 4→3；
  检索层两处更新为"已由 `retrieval.py` 实现"）、
  `ai-service/docs/架构评估与规范化方案.md`（文末追加本轮更新节）。
- **文档一致性**：本文档「总表行数 == 明细段数」的集合级校验随之由 **34 == 34** 变为 **35 == 35**
  （新增 `ai-0.5.0` 一行 + 对应明细一段）。

### ai-1.0.0 — AI 能力服务 Java 化：与主系统同栈、独立部署（2026-09-20）

- **为什么迁**：一套工具链/一套发布脚本/一套人；Python 侧剩下的都是过渡件（本地向量缓存、单页调试前端）。
  **为什么仍独立部署**：平台 OCR、大模型、向量化都在 GPU 机上，AI 能力无论如何都要单独发版——合并进主系统只会把"AI 发版"绑死"业务发版"。
- **模块结构**：`ai-backend/`（Maven 独立模块，`com.pmgt.ai`）：
  `common/{config,web,util}`（配置 / 统一响应与异常 / 进度回调）、
  `module/{ocr,doc,check,store,retrieval,llm,task,system}`（每个模块 service + controller + 单测）。
- **必须保留的踩坑结论（写进代码注释，并有测试钉住）**：批量 OCR 响应 `blocks` 在 `results[i]`；
  平台不返回置信度（不许编）；150 DPI/JPEG 足够（体积差 17 倍）；印章默认关（会编造文字）；
  Embedding 不支持 MRL 降维（传 `dimensions` → 400）；Rerank 返回的是**入参下标**；
  `calculate` 只放行 `+ - * / ( )` 且全程 `BigDecimal`、返回字符串；思维链默认关；system 消息只能一条且在最前。
- **我负责的接线层**：`UploadTask`/`UploadTaskService`（阶段加权进度、取消/移除、重启标失败、落盘只留 100 条）、
  6 个 controller、`ApiResponse`/`ApiException`/`GlobalExceptionHandler`（对齐 FastAPI 的 `{"detail"}`，含上传超限 413）、
  `TempUploads`（300MB 上限 + 路径穿越防护）、`BeansConfig`（`DocStore` 显式装配）、`AsyncConfig`。
- **验收证据（真实网关）**：
  | 项 | 结果 |
  | --- | --- |
  | 自检 `/health?with_ocr=true&with_vec=true` | 网关可达、两个向量模型在列、OCR 探针 ok |
  | 平台 OCR（扫描件 1 页） | `engine=platform`，识别出《中标通知书》正文（项目负责人/中标日期等） |
  | 抽取 `/analyze`（文本型 PDF） | `llm.ok=true`、tokens 1375+779、8.73s、带 `[P1]` 来源与置信度 |
  | 上传任务 `/upload-tasks` | `QUEUED → DONE`、percent 100、1.47s、doc_id 正常 |
  | 问答 `/chat` | 10.27s；轨迹 `search_documents×2 → read_page`；金额正确并**主动存疑**；未找到项如实说明 |
  | 单元测试 | `mvn test` → **81 passed**（迁移期间逐步补齐：换行归一 1 条、检索路由与标点折叠 7 条；口径以 `mvn test` 打印为准） |
  | 与 Python 差分 | `Checks` 35 个用例逐字段一致（含 detail 文案、页码、status） |
- **运行方式**：`mvn -B -DskipTests package` → `java -jar target/pm-ai-backend-1.0.0-SNAPSHOT.jar`；
  质量门 `bash ai-backend/scripts/check.sh`（或 `scripts\check.cmd`）；端到端验收 `pwsh -File ai-backend/scripts/verify-e2e.ps1`；
  凭据放 `ai-backend/.env`（变量名与 Python 版一致，运维无需改脚本）。
- **下一步（本轮未做，属清理与收口）**：删除 Python 侧 `ai-service/`（代码/脚本/文档），
  把两份只读手册（平台 OCR、Embedding/Reranker）迁到 `ai-backend/docs/`，
  统一 ITERATION/README/设计文档与部署资产到 `ai-backend` 这一条主线；
  OpenSearch 集群部署后补适配层实测并切 `VEC_BACKEND=opensearch`。

### ai-1.0.1 — 清理与回归单一主线（2026-09-20）

- **删除**：`ai-service/`（Python 侧 50 个受控文件：`src/pm_ai` 15 个模块、`scripts` 7 个脚本、`tests` 5 个用例文件、
  811 行单页调试前端与其 vendored `marked.min.js`、`Dockerfile`/`docker-compose.yml`/`pyproject.toml`/
  `.env.example`/`.dockerignore` 等），以及它的本地 `.env`、缓存与 `work/` 残留。
  **为什么敢删**：行为规格已由 Java 侧承接并有证据——`Checks` 与 Python **35 用例逐字段差分一致**、
  提示词 **11 项 SHA-256 零差异**、平台 OCR 与向量化都在真实网关上对过基线（§ai-1.0.0）。
- **迁移（保知识、不保代码）**：
  - 两份只读接口手册 → `ai-backend/docs/`（`平台OCR调用使用手册.md`、`Qwen3-VL-Embedding-Reranker调用手册.md`）；
  - 四份规划文档 → `ai-backend/docs/`（架构评估与规范化、知识库总体架构与演进路线、知识库落地实施方案、embedding 端点部署方案），
    每份顶部注明"实现已迁移到 Java 版"，正文里的 Python 实现路径改为对应 Java 类或标注为历史；
  - **新增《平台能力实测结论》**：把原先散在 Python README（64KB）里的实测数字与踩坑结论固化到主线——
    平台 OCR 渲染参数（150 DPI/JPEG q85，实测 120~300 DPI 结果一致但体积差 17 倍）、批量/并发（≤16 页、并发 12）、
    印章默认关（低 DPI 会编造文字）、平台不返回置信度、批量响应 blocks 在 `results[i]`、
    确定性校验的四条规则与两处已知缺口、思维链默认关（会吃光 max_tokens 导致 content 为空）、单条 system 必须在最前、
    Embedding 固定 4096 维（平台不支持 MRL 降维，传 `dimensions` 实测 400）、Rerank 返回入参下标、
    检索降级与 OCR 降级性质不同、质量门用例数（Java 81 / Python 55）。
  - 合成样本 4 份 → `ai-backend/work/samples`（`work/` 不入库），`verify-e2e.ps1` 默认路径同步。
- **保真修正**：`PdfReader.stripPage` 把 PDFBox 的 `\r\n` 归一为 `\n`、整页空白回空串——
  归一前 Java 与 PyMuPDF 差 9 字（191 vs 182）、空白页差 1 字（1 vs 0），归一后**逐字节一致**（182==182、0==0，实测四份样本）。
- **容器退役**：旧 Python 服务容器 `pm-ai-service` 停止并移除（把 8100 让给 Java 版；镜像保留以便回溯），
  Java 版发布走 `ai-backend/docker-compose.yml`（多阶段镜像，不含测试与本地 OCR）。
- **引用同步**：`PlatformOcrClient`/`VecClient` 注释里的手册位置、迁移对照表的 curl 示例（样本改为 `work/samples`）、
  根 README 目录树（`ai-service` 行删除、`ai-backend` 为唯一 AI 服务）；代码注释中残留的 `ai-service/src/pm_ai/*.py`
  统一说明为"历史出处标注"（便于回溯"这段逻辑当初为什么这么写"）。
- **检索侧收口（同轮内完成）**：① **消除 OpenSearch 死代码**——原先 `RetrievalService` 只调 `health()` 做守卫，
  写入与 kNN 查询**无调用点**，于是"配 `opensearch` 且集群可达"时会**静默走进程内检索**（属最危险的一类）；
  现接线为 探活 → 复用同一份向量缓存 → `ensureIndexOnce`（`HEAD`，404 才建）→ `_id`=切片键**幂等 upsert**
  → kNN 召回 → 与关键词榜同一套融合 → Reranker 精排；失败**显式抛错不降级**（集群里可能已有几十万切片，
  关键词那一路召回不全，给部分结果比报错更误导）。② **修全/半角标点折叠**：文档写 `7，982，300.00`（全角）、
  查询 `7,982,300.00`（半角）时原先互相漏召回（本轮验收里模型因此把金额标为"格式存疑"）；
  现匹配前折叠、**原文与返回的 `text` 一律不动**（有意偏离 Python，注释已写明"别改回去对齐 Python"）。
  ③ **自查修掉一个严重 bug**：索引写入原按 `Map.values()` 与切片**下标** zip，而 `Map` 迭代顺序无保证——
  一旦错位，向量会挂到**别的切片文本**上（向量仍 4096 维、检索照样出结果但**全是错的**）；改为按 `chunkKey`
  逐切片取向量，并加回归用例 `indexedVectorStaysPairedWithItsOwnChunkText` 钉住。④ `/chat` 契约纠错：
  `rounds` / `prompt_tokens` / `completion_tokens` / `elapsed` 在 **`data.llm`** 内（对照表 §3 原先写错，
  按顶层取数会静默拿到空值）。
- **配置鲁棒性（实测复现后修）**：`.env` 改为**双路径导入**（`./.env` 与 `./ai-backend/.env`）并新增
  `StartupDiagnostics`——`.env` 按**进程工作目录**解析，从仓库根起 jar 时原先会静默丢凭据
  （服务照常启动、`/health` 也 200，直到调平台才 401 missing api key）。
- **部署资产实测**：`docker build -f ai-backend/Dockerfile`（上下文=仓库根）→ `pm-ai-backend:local`（474MB）
  → 起容器 → `/health` 三探测全 OK、容器内跑平台 OCR 扫描件 1.49s 文本正确。
- **遗留**：OpenSearch 集群仍未部署（9200 探测不通）→ kNN 在线路由标注"**已接线、未实测**"，
  `VEC_BACKEND` 保持 `local`；配错/不可达时**显式报错**、绝不静默退回进程内检索。

### docs-1.0 — 文档与脚本集约化重整（2026-09-20）

- **起因**：多轮迭代后文档积累出三类问题——① ITERATION 表格被空行打断，最新两行渲染成普通段落；
  ② 过程性/已作废文档堆积（Python 时代的操作步骤、已完成的迁移计划、已移除功能的评估），制造歧义与阅读负担；
  ③ 脚本散落在 `scripts/`、`deploy/windows/`、`deploy/docker/`、`ai-backend/scripts/` 四处，没有统一清单。
- **表格修复**：用一次性脚本对全仓 Markdown 做体检（两类病：**表格内空行**、**单元格裸竖线**），
  修掉 ITERATION 的 2 处空行（`ai-1.0.0`/`ai-1.0.1` 回到表格内）与厂商手册 1 处竖线；
  两条禁忌写入 `README.md` 硬性维护约定，避免复发。
- **两张地图**：
  - [`docs/README.md`](docs/README.md)：**唯一文档地图**——按角色的导读路径、权威文档清单（主系统 9 份 + AI 6 份）、
    **已核减文档登记表**（写明去向，避免以后再去仓库里翻）、文档维护约定；
  - [`scripts/README.md`](scripts/README.md)：重写为**脚本与操作唯一清单**——§0 环境与三条硬约定
    （含 **Shell 要求**：`.cmd` 可用、`.ps1` 需 pwsh 7、`.sh` 需要 Git Bash 而**本机没有**）、
    §1 场景速查（开发/停止/AI 本地跑/质量门/端到端验收/演示数据/查库/本地镜像部署/迭代重建/发版/
    服务器部署/升级/重启/回滚共 17 项）、§2~§4 分组明细、§5 新增脚本约定（优先 Windows 原生入口）。
- **核减清单**（原文件 → 去向，详见 `docs/README.md` §2）：崖山 2 合 1（新《崖山数据库与迁移约定》）、
  知识库 2 合 1（新《知识库实施方案与路线》）、附件自测方案压缩（新《附件智能处理-验收标准与现状》）、
  双机 ARM 与 Gitea 并入《部署与发布全流程手册》附录 A/B、删除《embedding 端点部署方案》
  《架构评估与规范化方案》《流程模板图形化评估》三份已作废/已移除的文档。
- **同步机制**：主系统与 AI 能力服务文档改动**双向登记** `docs/README.md`；一个主题只留一份权威文档；
  过程性文档完成后核减，决策与实测数字进 ITERATION。
- **可持续性（别再靠临时脚本发现）**：新增 [`scripts/check-docs.mjs`](scripts/check-docs.mjs)——文档体检：① 表格内空行断表；② 单元格裸竖线；③ 本地链接失效；④ ITERATION 总表与明细不一致；有问题退出码 1（可接 CI）。同时写入维护约定：**改完文档提交前跑一次 `node scripts/check-docs.mjs`**。
- **未做（待确认）**：① 把 `scripts/*.sh` 改写/新增为 Windows 原生 `.cmd`/`.ps1` 等价实现
  （本机无 Git Bash，`make-release.sh` / `dev-reload.sh` / `db-sql.sh` 目前只能装 Git Bash 或走 WSL）
  —— **已于 `docs-1.2` 完成**：三者改写为 Windows 原生 `.ps1`（`pm-upgrade.sh` 例外，它只在 Linux 服务器上跑）；
  ② `.workbuddy/memory/` 下 7 份助手工作日志（约 1900 行，**未被 git 跟踪**）是否清理。

---

### docs-1.1 — 重要文档同步性审计 + 目录整理（仓库上移）+ AI 前端方案评估（2026-09-20）

- **同步性审计**（根 README / ITERATION / 设计方案 逐项对现状）：**发现并修 2 处不一致**——
  ① 根 README「当前版本」仍写 **v3.5** → 改为 `主系统 v3.5.1 ｜ AI 能力服务 ai-1.0.1 ｜ 文档与脚本 docs-1.0`；
  ② 设计方案 §7「页面结构」里项目详情页签仍列 **5 个**（与 §6.2 的"v3.5 起最多 8 个"矛盾）→ 统一为 8 个
  （流程进展/项目信息/子项目（仅容器）/资金情况/合同管理/项目分工/附件中心/操作日志）。
- **核对无误的项**（避免"以为不同步"）：数据模型 **14 张表**——V1 建 9 张（含后被 V3 删除的 `sys_dept`）、
  后续 V4/V6/V7/V9/V10/V12 各增表，实存 14 张，与设计稿 §8 标题一致；MySQL 相关表述均已是历史口径（v3.0 已下线）；
  端口与脚本用法与 `scripts/README.md` 一致；AI 能力服务已在设计稿 §0/§10/§13 登记。
- **Python 残留排查**：全仓**无** `.py` / `pyproject.toml` / `requirements*` / `__pycache__` / `.venv` /
  `.pytest_cache` / `.ruff_cache` / `.mypy_cache`；Dockerfile 与 compose 里**无 Python 基础镜像**。
  仅剩两类**合法的历史提及**：Java 类注释里的溯源（"移植自 `checks.py`"等）与文档中的历史记录/厂商手册里的 Python 示例。
  顺带把 Dockerfile 里一句措辞不清的编码注释改为不依赖 Python 语境。
- **目录整理**：删除 `project/` 下确认无用的内容（最初静态原型 `demo/`、已被现设计稿 §11 覆盖的 `设计方案-v0.1`、
  npm 缓存 `.devtools/` 共 1660 项、跑服务留下的空壳 `work/`、0 字节文件 `打开浏览器`）；
  把**本机专用资产**（数据库导出、口令清单、SSH 公钥 + 两个本机启动助手）收进仓库内 **`local/`（已 gitignore，不入库）**；
  仓库由 `Desktop\project\project-manager` **上移到 `Desktop\project-manager`**，旧 `project\` 目录已删除；
  启动助手的 `ROOT` 改为相对路径 `%~dp0..`（以后搬移无需再改）。
  验证：新位置 HEAD 与旧一致、27 个提交仍在、工作区干净、`local/` 确认被忽略、文档体检 18 份 0 问题。
- **AI 前端方案评估**：新增 [`docs/AI前端与集成方案.md`](docs/AI前端与集成方案.md)——
  路线 A（独立 React 前端）/ B（并入主系统：菜单 + 全局悬浮）/ C（B + 保留调试页）三条对比后**否决 A**、推荐 **B+C**；
  含知识库面板五页签（文档库/任务队列/检索调试/服务自检/评测指标）、附件"是否已可检索"状态与自动触发、
  全局悬浮对话（上下文感知作用域、出处可点击到附件页码）、主系统侧 V13（`attachment_ai_task` / `ai_index_status` / `ai_ask_log`）、
  nginx 同源代理与"浏览器永不直连 AI 服务"的鉴权边界、P0~P3 分期（P0 3~5 人日）与六条风险对策。
- **未做（待你决策）**：① `scripts/*.sh` 是否改写为 Windows 原生 `.cmd`/`.ps1`；② `local/export`（含口令清单）是否移出仓库树。
  —— **两项均已于 `docs-1.2` 落地**（脚本转 `.ps1`；`local/export` → `E:\env\pm-local\export`）。

---

### v3.6.0 — AI 与知识库 P0：并入主系统前端 + 主系统代理层（V13）+ AI 服务结构化引用（2026-09-20）

> 本文与 `docs-1.2` 是**同一轮工作**的两面：本文记"做出了什么、怎么验的"，`docs-1.2` 记"文档与脚本怎么收口的"。
> 方案依据见 [`docs/AI前端与集成方案.md`](docs/AI前端与集成方案.md)（§9 接口契约**冻结**、§10 前端工程规范）与
> [`docs/AI工具集与检索编排评估.md`](docs/AI工具集与检索编排评估.md)。

**① 前端：AI 能力并入主系统（不单独做一套前端）**
- 新增「AI 与知识库」菜单 `/ai`（`ADMIN`/`MANAGER` 可见）：**① 文档库**（分页/搜索/删除/重新解析）、
  **② 任务队列**（状态筛选、失败原因、重试）、**③ 服务自检**（AI 服务/平台网关/向量后端/四个模型/文档数/待处理任务数）
  —— 三个页签都是**真正可用**的四态页面，**不放 P1/P2 占位页签**（检索调试与评测指标属 P1/P2，本轮不建）。
- **全局悬浮问答**：右下角常驻图标 → 右侧 `Drawer`（不打断当前操作），**与 `/ai` 页共用同一份对话组件**
  （不写两份）；顶部显式显示"当前范围"并默认**跟随页面**（项目详情页 = 该项目）；答案用既有 `react-markdown` 渲染，
  `toolTrace` 折叠展示，`degraded`/`notice` 用 `Alert` 明示；**"未找到"如实显示为未找到**，不显示成通用错误。
- **引用可点击跳原文**（本轮最能建立信任的一点）：答案里的 `[n]` 对应结构化 `citations`，点击直接打开该附件并
  **定位到第 N 页**——为此给既有预览组件 `AttachmentPreviewModal` 加了**纯增量**的可选参数 `pageNo`（仅 PDF 分支拼
  `#page=N`，不传时行为完全不变）。`attachmentId` 由主系统在 `citations` 里回填；映射不到（附件已删）则该条
  明确显示"附件已删除"而**不做成坏链接**。
- 附件中心：每个附件显示 AI 索引状态标签（未解析｜解析中+进度｜已可检索｜解析失败+原因）＋「重新解析」，
  并提供"解析未入库附件（N）"批量入口；**AI 服务不可用时明确提示"状态读不到"，不假装已知**。
- 🔴 **自查发现并修掉一个严重回归**：批量解析用的 `useMemo` 被写在页面中段 `if (!detail) return …` **之后**，
  首屏不执行、详情到达后才执行 → `Rendered more hooks than during the previous render`（**React #310**，
  v3.5.1 踩过的同型缺陷，整个项目详情页会崩）。已前移到 hook 区并加注释钉住；**`tsc`/`vite build` 都发现不了这类问题**
  （只有真跑页面才炸），故保留"提前 return 之后 hook 数必须为 0"这条结构性自查。
  同时修掉 `useLocation` 只 import 未使用（违反 §14.7 的 `--noUnusedLocals` 清零要求）——改用路由的 `useLocation()`
  也顺带修好了真问题：引用跳转链路的 `useEffect` 依赖 `location.search`，用全局 `window.location` 不会随路由变化触发。
- 验证：`npm run build`（`tsc && vite build`）**EXIT=0**（4188 modules / 12.34s）、
  `tsc --noEmit --noUnusedLocals --noUnusedParameters` **清零**；**未做浏览器级验证**（需同时起主系统与内网 AI 服务），
  故 `/ai` 与悬浮窗目前只有"编译 + 契约"层面的保证。

**② 主系统后端：代理层 + 迁移 V13**
- **V13**（`db/migration-yashan/V13__ai_integration.sql`）：`attachment_ai_task`（谁触发/进度/doc_id/失败原因，
  冗余 `project_id`+`filename` 便于按项目过滤与附件删除后追溯）、`attachment` 增 `ai_index_status`/`ai_doc_id`/`ai_indexed_at`
  （**全可空、无默认值 → 存量数据零影响**，NULL 由 `Attachment.getAiIndexStatus()` 统一归一为 `NOT_PARSED`）、
  `ai_ask_log`（审计：谁/何时/问什么/作用域 requested 与**实际 docIds**/引用数/耗时/degraded/notice/答案摘要）。
- 新增 `backend/src/main/java/com/pmgt/module/ai/`：`AiServiceClient`（唯一知道 AI 原始契约的适配层，问答 60s / 其它 10s 双超时）、
  `AiScopeResolver`（**权限与作用域在主系统收口**：把前端给的附件/项目校验并换算成 `docIds`，越权明确拒绝）、
  `AiAnswerAdapter`（纯函数适配 §9 契约，含 `citations` 回填 `attachmentId`）、`AiChatService`（问答 + 留痕）、
  `AiDocumentService`（文档库：`keyword` 同时匹配文件名与 docId）、`AiTaskService`（触发/重试/列表/状态回写）、
  `AiTaskRecoveryRunner`（启动把残留的排队/解析中任务标失败，避免前端永远转圈）、`AiHealthService`（永远给结论不抛异常）。
- 边界与取舍：`/chat` 在 AI 服务不可用时**严格报 503 且不降级成"未找到"**；任务/文档**读接口**在 AI 不可用时用主系统
  自己的记录作答（写动作仍报错）；`citations` 缺失一律空数组，**绝不从 `trace.brief` 抠页码伪造引用**。
- **验证**：`mvn -o test` **66 例全绿**（自动触发解析补完后：触发器 8 例 + 上传链路集成 6 例 + 服务层 2 例 + 原 50 例），
  全部 mock/stub，不依赖真实 AI 服务；其中"**AI 服务不可用 → 上传仍然 SUCCESS**（status / attachmentId / progress 三项断言、
  且上传结果不被改写）"与"开关关闭时连事件都不发"各自单独成例。
- **自动触发解析的取舍（值得记住）**：① **失败置 `FAILED` 而非 `NOT_PARSED`**——解析确实尝试过且原因可读；
  置 `NOT_PARSED` 会被界面显示成"未解析"，默认判断是"还没轮到"，于是没人去查为什么没解析成，
  而"AI 服务挂了"恰恰最需要被立刻看到；上传本身仍是 SUCCESS。② **三层失败隔离**：监听者 catch → 事件单向 →
  发布方再包一层 try（防"监听者抛异常被 `store()` 的 catch 误写成上传失败"）。③ **不复用上传线程池**：
  只把工作转交给独立的单线程执行器（有界队列 + CallerRunsPolicy），避免一次大文件解析挤掉后续上传的吞吐。
  ④ 顺带修掉一个真问题——**后台线程没有 `AuthContext`**，自动解析的留痕会记成"操作人为空"，
  故给 `OperationLogService` 加"显式传操作人"的重载（原 4 参方法行为不变，改为读登录态后转调）。
- **演示路径（设计稿 §14.6）**：`node scripts/seed-attachments.mjs` 上传即自动解析 → `/ai` 看文档库与任务队列 →
  悬浮窗提问 → 点引用跳附件第 N 页；**边界场景**用开关演示：停掉 `ai-backend`（或 `AI_AUTO_PARSE=false`）后，
  附件显示"解析失败（AI 服务不可用）+ 重试"而**上传依旧成功**，恢复服务后点重试即入库。

**③ AI 能力服务：结构化引用（`ai-1.1.0`，本轮的前置条件）**
- 前端"引用可点击跳原文"要求 `/chat` 返回**结构化出处**，而原实现只有人读摘要 —— 该改造**独立成一行迭代**记录，
  见下方明细段 `### ai-1.1.0 — /chat 结构化引用 + 请求字段名对齐`。
  **依赖关系**：`v3.6.0` 的引用功能依赖 `ai-1.1.0` —— 若部署的 AI 服务还没有 `citations` 字段，
  前端会拿到**空引用列表（不报错、不伪造）**，页签与自检一切正常。

**④ 工具集评估（回答"平台四件套就位后还要不要自写工具"）**
- 结论：**3 个工具一个都不能删**——平台给的是"无状态能力"（文本→向量/生成），工具解决的是"有状态编排 + 本地数据"
  （语料从哪来、切片怎么存、召回怎么融合、精确算术谁算、审计怎么留痕），**平台没有"语料库"这个概念**。
  但要重排分工：检索默认改**服务端预取**（工具保留用于追问）、诊断字段只落日志不下发模型、未来 4 个业务查询 RPC
  在模型侧**合并成 1 个** `query_business_data(entity, filters)`。明确**不引入** LangChain4j/Spring AI
  （会把"检索了几次、检索到什么"藏进框架日志，与审计要求的可复现冲突）。对照企业成熟方案（Dify/RAGFlow 的
  "检索是流程节点而非模型工具"、Anthropic 工具设计指南的"少而整合/高信号返回/错误要教会模型"）逐条落地。

**未做 / 边界（不美化）**：① **V13 未在真实崖山库执行**——将在下次 `pm-backend` 启动/部署时由 `YashanMigrationRunner`
应用（`ALTER TABLE … ADD (…)` 与 V1~V12 已成功应用的 V8/V10/V11 写法一致，但**方言未实测**）；
② `GET /api/ai/ask-logs`（#10）属 P1 未做（表与写入已就绪）；③ 前端未做浏览器级验证；
④ 范围选择器只拉前 500 个项目；无"全部重解析"入口；⑤ 分页是"取全量再切片"、`chunkCount` 是估算值；
⑥ `make-release.ps1` 的 gzip 产物**未经 `docker load` 实机验证**（本机 Docker 引擎未启动、无 gzip.exe）。

---

### ai-1.1.0 — /chat 结构化引用 + 请求字段名对齐（AI 服务，2026-09-20）

- **为什么必须做（评估时发现的真缺口）**：`/chat` 原先只返回 `{answer,trace,scope,llm,stopped_reason,error}`，
  **页码/片段/分数全被丢掉**——`trace.brief` 只是人读摘要，前端"引用可点击跳原文第 N 页"根本做不了。
  这也正好印证了工具集评估的结论：**"文档在第几页"这层语义平台不会替我们做**（见 [`docs/AI工具集与检索编排评估.md`](docs/AI工具集与检索编排评估.md)）。
- **引用编号怎么保证稳定**：新增请求级 `CitationRegistry`，`search_documents` 的每条命中与 `read_page` 取回的页
  都登记；**编号在模型看到命中时就已经带上**（`cite` 字段），故模型写出的 `[1][3]` 与响应里的 `citations` 一一对应，
  不会因为后续再检索而错位。去重键 `doc_id + page_no`，编号按首次命中顺序分配、**只增不改**；同一页再次命中只刷新分数/片段。
  注册表**按参数传递**（`ToolAgent`/`Tools` 是单例，绝不能用 ThreadLocal/静态态——否则并发问答会串号）。
  `/chat` 追加 `citations:[{index,doc_id,filename,page_no,snippet,score}]`：既有键的顺序与语义**一字未动**，
  键顺序**不作契约**（JSON 对象无序）；提示词同步要求句末按 `[cite]` 标注。
- **顺带修掉一处"静默丢参"的真 bug**：老契约写 `doc_ids`，而 Java 字段实为 `docIds`（服务没有配 SNAKE_CASE），
  于是**按文档发 `doc_ids` 会被静默忽略、检索范围退化成"答全库"**——不报错的那种最危险。
  已改为 `@JsonProperty("doc_ids") + @JsonAlias("docIds")` 两种都收，注释改为事实描述，并把这条坑写进
  `ai-backend/docs/迁移方案与对照表.md` 的契约表。同时清掉提示词里仍在推荐**已删除工具** `list_documents` 的旧文案。
- **验证**：`mvn -o test` **94 例全绿**（既有 81 例未改一字 + 新增 13 例：编号稳定性/去重/无命中为空/两种字段名反序列化）；
  **真实内网网关 e2e**：`doc_ids`（5.24s）与 `docIds`（3.50s）两种写法都真的被解析（用不存在的 docId 反证：
  若被忽略会退化成答全库，实测返回"没有可用文档"、`citations=[]`、不调模型），答案带 `[1]` 角标，
  `citations` 的 `page_no` 与 snippet 与原文**逐字核对一致**。
  `ai-backend/scripts/verify-e2e.ps1` 一并修掉"字段搬家后仍读 `data.rounds`（静默取到空值）"这个既有缺陷，
  并**新增 citations 断言**（`index` 从 1 连续、`page_no ≥ 1`、snippet 非空；失败逐条列问题 + 打印原始返回 + 非 0 退出），
  整脚本真跑 **EXIT=0**：`rounds=2 / tokens=4285+382 / 9.24s / 引用 1 条（P1, score=0.2608）`；
  该脚本原本是 no-BOM + LF，与仓库约定不符（PS 5.1 会按 ANSI 解码导致中文乱码），已转为 UTF-8 带 BOM + CRLF。
- **遗留（重要）**：**AI 服务当前没有任何入站鉴权**（无 Filter/Interceptor、无 Spring Security 依赖）。
  主系统已按 `Authorization: Bearer <pm.ai.token>` 发送，但**对方不校验**，token 为空时连头都不发；
  安全性目前**完全依赖网络隔离**。这是独立待办（登记于 `AiProperties` 配置注释与本文件 Backlog），
  **不在主系统侧"单方面假装修好"**。

---

### docs-1.2 — 开发机脚本 PowerShell 化 + 文档收口（2026-09-20）

- **`scripts/*.sh` → Windows 原生 `.ps1`**（`docs-1.0` 遗留项 ①，本机**无 Git Bash** 一直跑不了）：
  `make-release.ps1` / `dev-reload.ps1` / `db-sql.ps1`，**删除对应 `.sh`**（避免两套漂移）；
  `pm-upgrade.sh` 保持 `.sh`（它只在 Linux 服务器上跑）；`ai-backend/scripts/check.sh` 保留（Linux/CI 质量门）。
- **必须偏离原脚本的地方**（都是本机事实逼出来的，已写进脚本头部注释）：① 用 .NET `GZipStream` 取代
  `docker save | gzip`（本机**没有 gzip.exe**，且 PowerShell 管道会把二进制当文本解码）；② `java -D…` 参数**必须加引号**
  （裸写在 `.` 处被拆成 `-Dfile` + `.encoding=UTF-8`，实测报"找不到主类"）；③ PS 5.1 在 `$ErrorActionPreference='Stop'`
  下对原生命令做 `2>$null` 会抛**终止性**错误（照抄会让 db-sql 在容器未起时直接崩、走不到 `.env` 兜底），
  故加 `Invoke-NativeQuiet` 帮助函数；④ 健康检查用 `curl.exe`（PS 5.1 里 `curl` 是 `Invoke-WebRequest` 别名）。
- **编码决策（重要，别再"顺手"改）**：三个 `.ps1` 一律 **UTF-8 带 BOM + CRLF**。实测 PS 5.1 对**无 BOM** 的 UTF-8
  脚本按 ANSI(GBK) 解析，中文字面量**在解析期就坏掉**（`中文：已就绪` → `涓枃锛氬凡灏辩华`）；
  即"无 BOM + 中文 + 5.1 可跑"三者不可兼得。该结论已写入 `scripts/README.md` §0.2 约定。
- **验证**：三个脚本 × (PS 5.1 + PS 7) 解析校验 **6/6 通过**；`db-sql.ps1` **真实执行**（只读 `SELECT COUNT(*) FROM project`
  → 11 行，第 3 档连接来源 `deploy/docker/.env`，口令只打印长度、不打印不落盘，退出码 0）。
  **`make-release.ps1` / `dev-reload.ps1` 未实际执行**（本机 Docker 引擎未启动）：只做了逐段人工比对 + 隔离探针
  （GZipStream 往返字节一致、正则替换含 CR 行为、switch 作用域、here-string 插值等，两壳全过）。
- **文档收口**：`scripts/README.md`（§0.1 `local/` 行、§0.2 整节重写含 BOM 约定、§1 场景速查 + 用法、§2、§5 约定）、
  `README.md`、`deploy/README.md`、`docs/部署与发布全流程手册.md`（L86 只认 PowerShell、**§2.3「手工打包」整段重写**为
  "等价说明、不可照抄"的 PowerShell 步骤、`| gzip` 与 `ls -lh` 清零）、`scripts/jdbc/RunSql.java` 与 `scripts/demo-reset.sql`
  注释；本文件 4 处失效的"当前用法"（运行方式速查代码块、功能完成度两行脚本名）已改，历史明细只加注不改写。
- **新增/登记**：`docs/AI工具集与检索编排评估.md`（已登记进 `docs/README.md`，并在 AI 侧 README 加"动工具/检索编排前必读"）；
  `docs/AI前端与集成方案.md` 增 §9 P0 接口契约（冻结）与 §10 前端工程规范，并**修正一处自相矛盾的旧结论**
  （原文写"nginx 加 `location /ai-api/` 让前端调它"——那会让浏览器**绕过主系统的权限解析**直接够到 AI 服务，
  与"权限在主系统收口"冲突；已改为"前端只调主系统 `/api/ai/*`，8100 仅内网可达"）。
- **收尾**：`node scripts/check-docs.mjs` → **19 份 Markdown / 0 问题**、ITERATION 总表与明细行数一致。
  （本轮该体检真抓到 2 处我自己引入的问题：新文档表格里一行单元格列数不符、`迁移方案与对照表` 契约行键顺序歧义，均已修。）

---

### docs-1.3 — 专项论证：要不要引入 LangChain4j（文档处理 / 会话记录）（2026-09-20）

- **问题**："接入 LangChain4j 是不是更好？文档处理、消息记录都能更好处理。"
- **结论：不引入**，但不是"框架不好"，而是**它擅长的那部分我们没有痛点，我们有痛点的部分它帮不上，且它的默认语义与审计要求冲突**。
  完整对照表见 [`docs/AI工具集与检索编排评估.md`](docs/AI工具集与检索编排评估.md) §7。
- **文档处理（逐环节）**：解析是**通用 Tika/PDFBox 路径**，拿不到"文本层优先 vs 平台 OCR 兜底"的判定与页级失败清单，
  等于用**未验证行为替换已验证行为**（我们与 PyMuPDF 是逐字节对齐：182/182、空页 0/0）；
  切片换默认切分**必须重测召回**，而我们还没有评测集；检索层 `OpenSearchEmbeddingStore` 官方文档只写
  **exact kNN + metadata filter**，**混合检索（BM25+kNN）目前仍是社区 PR 状态**——用它要么丢掉我们已实测的
  "混合召回 → Reranker 精排"编排（0.9903 > 0.0278 > 0.0014），要么"用它的 store + 自己再写一遍混合与重排"= **更复杂**。
- **会话记录（三条硬伤，官方文档自证）**：① **只有 memory、没有 history**（官方原话：*"If you need to keep an entire history,
  please do so manually"*），而我们要的正是**审计级完整历史**；② **被淘汰的消息会从 `ChatMemoryStore` 一并删除**
  （官方 note），窗口一滑库里也没了，与"留痕不得因上下文窗口被丢弃"直接冲突；
  ③ **它把会话状态放进 AI 服务**，破坏"主系统是唯一事实源、AI 服务无状态（可重建/可重放/可水平扩）"这条已写进设计稿的边界。
  → P2 会话管理应**在主系统**建会话/消息表（与 `ai_ask_log` 同一条数据），而不是把 memory 交给 AI 服务。
- **量化重估触发条件**（任一出现再评估）：第二家模型/网关；工具数 >8 或需并行工具调用/子代理；
  需要接 MCP 生态；文档格式需求超出"PDF + 扫描件"；团队明确愿意用可复现性换开发速度。
- **将来要接也不返工**：三条接缝 `SearchPort` / `DocumentReader` / `Tools`（替换只发生在它们后面）；
  三条底线不交出去：平台 OCR 路由与页级校验、引用编号与答案出处（`citations`）、主系统权限/口径/留痕。
- **真正的短板是评测集，不是框架**：先做 **10~20 条迷你评测集**（跨文档对比 / 金额求和 / 查不到要说未找到，人工标注答案与页码），
  再做**限时 spike**（独立分支，LangChain4j 重写 `/chat` 最小版），同文档同问题对比五项
  （代码行数 / 延迟 / **引用页码准确率** / 依赖体积与传递依赖数 / **审计明细是否还拿得到**），**用数字决定**。
- **记录位置**：`docs/AI工具集与检索编排评估.md` §7（新增）+ §5（原"不做"改为指向 §7）；本文档 Backlog 同步。

---

### v3.6.1 — 部署配置补全：把 AI 接入参数真正贯通（2026-09-20）

- **为什么必须补（这是"部署完 AI 却用不了"的根因）**：v3.6.0 把 AI 功能做完了，但**部署资产没把参数接进去**——
  `deploy/docker/docker-compose.yml` 与 `docker-compose.deploy.yml` 的 backend 环境里一个 `AI_*` 都没有，
  于是容器内 `AI_SERVICE_BASE_URL` 取应用默认值 `http://127.0.0.1:8100`，**在容器里 127.0.0.1 就是后端自己** → 必然连不上。
  更糟的是 `pm.ai.auto-parse` 应用内默认 `true`：每次上传都会去连一次、失败并记"解析失败"，日志与界面持续报错。
- **改了什么**：
  1. **两个 compose 的 backend 增 6 个变量**（`AI_ENABLED` / `AI_SERVICE_BASE_URL` / `AI_SERVICE_TOKEN` / `AI_AUTO_PARSE` /
     `AI_CHAT_TIMEOUT` / `AI_TIMEOUT`）+ `extra_hosts: ["host.docker.internal:host-gateway"]`
     —— Linux 上容器要访问**宿主机**必须做这个映射（Docker Desktop 自带，Linux 没有）。
  2. **`.env.example` 新增 AI 段**：逐项中文说明；点明 **"绝不能填 127.0.0.1"**、"另一台机器填其内网 IP"、
     **首次部署建议 `AI_AUTO_PARSE=false`**（先在自检页确认可达再开）；并写明"双机负载均衡时 AI 应集中一台"。
  3. **新增 `ai-backend/docker-compose.deploy.yml`**：AI 服务的**服务器专用**编排（无 `build:`、`pull_policy: never`、
     `AI_BIND_IP` 可绑内网 IP、`work` 卷持久化、healthcheck、日志限额）——与主系统同一套"离线只 load"路数，
     但**仍是独立发版**（主系统发布包与 compose 依旧不含 AI 镜像）。
  4. **文档同步**：`deploy/README.md` 新增 §1.1（三个变量表 + 推荐部署顺序 + 两条边界：
     无入站鉴权、双机索引会各自演化）并修过期数字（`V1~V9` → `V13`、**11 张表 → 16 张**、补"迁移无回滚、升级前先备份"）；
     部署手册 §3 的 `.env` 清单加 AI 段、§8.1 补**构建平台必须与目标机一致**（ARM 服务器上跑 amd64 镜像会 `exec format error`）、
     §8.3 新增"服务器无源码部署 AI 服务"三步 + 主系统接入 + 双机提醒、§5 验收加 **A7（自检页）/A8（提问并点引用跳页）**、
     质量门 81 → **94 用例**；`崖山数据库与迁移约定.md` 与根 `README.md` 的 `V1~V12` → `V1~V13`。
- **验证（可复现）**：四个编排文件 `docker compose config --quiet` **全部 exit 0**；
  `docker compose config` 解出的 backend 环境里确实出现
  `AI_ENABLED: "true"`、`AI_SERVICE_BASE_URL: http://host.docker.internal:8100`、`AI_AUTO_PARSE: "false"`、
  `extra_hosts: [host.docker.internal=host-gateway]` —— 即"配置真的落到了容器上"，而不只是写在文件里。
- **仍未验证（如实登记）**：① 没有真实服务器，`scp` / `docker load` / **容器到 AI 服务的连通性**都还没实测；
  ② AI 服务**没有任何入站鉴权**，故新增编排里用 `AI_BIND_IP` 绑定内网 IP，并要求防火墙只放行主系统服务器；
  ③ V13 仍未在真实崖山库执行（下次启动/部署时应用）。
- **追加（同一轮，随后一次提交）**：把"**第一次跑 `.ps1` 必踩的执行策略**"写清并实测。现象
  `无法加载文件 …\make-release.ps1，因为在此系统上禁止运行脚本`（`PSSecurityException`）；
  实测根因：本机 **5 个作用域全为 `Undefined`**，Windows 客户端此时**默认即 `Restricted`**（不是脚本问题，也不是 BOM/编码问题）。
  已在 `scripts/README.md` §0.2 给出两种修法并注明取舍：① **一次性持久**（推荐）`Set-ExecutionPolicy -Scope CurrentUser RemoteSigned`
  —— 仓库脚本**无 Zone.Identifier 网络锁定标记**，实测 `RemoteSigned` 下可正常加载（PS 5.1 与 7 均验）；
  ② **免副作用** `powershell -ExecutionPolicy Bypass -File scripts\make-release.ps1 <版本>`（不改机器策略，每次带上）。
- **追加 2（同一轮，随后一次提交）**：修掉 `make-release.ps1` 第 3 步的真实 bug —— 从"**主目录启动的 PowerShell 里 `cd` 进仓库**"调用时，
  打包在 GZip 那一步抛 `未能找到路径 C:\Users\<你>\dist\… 的一部分`。根因是 PowerShell 有**两套当前目录**：
  `$PWD`（`Set-Location` 改它；cmdlet 与外部程序按它解析）与 .NET 的 `[System.IO.Directory]::GetCurrentDirectory()`
  （`[System.IO.File]::Create` 等按它解析，**`Set-Location` 不同步**）。于是 `New-Item` 按 `$PWD` 在仓库下建好了目录，
  而写 tar.gz 的 .NET 调用去了用户主目录。修法：脚本开头锚定仓库根并**同步 .NET 当前目录**
  （`Set-Location` + `[System.IO.Directory]::SetCurrentDirectory`），顺带让脚本**可以从任何目录调用**（不再要求先 `cd` 到仓库根）；
  该约定已写入 `scripts/README.md` §0.2 供后续脚本照做。
  **实测验证**：故意从 `C:\`（仓库外）调用 → 全部命中构建缓存，**14.2 秒**产出
  `dist/pm-release-v3.6.1/`（镜像包 **150.9 MB** + compose + `.env.example` + `pm-upgrade.sh` + 服务器部署步骤），退出码 0。
- **顺带记下实测构建耗时（回答"要不要优化速度"）**：首次真构建 backend **451s**（其中 `RUN mvn package` **222s**，
  其余为拉 arm64 基础镜像，**一次性**）、frontend **240s**（其中 `RUN npm run build` **218s**）。
  即"改代码后重建两端"≈ **7.3 分钟/次**；而两端都没改时（本例）**14.2 秒**。慢的两个原因已定位：
  ① 两个 Dockerfile 的构建阶段**没钉 `--platform=$BUILDPLATFORM`**，导致 `mvn`/`npm` 也在 QEMU 模拟里跑；
  ② Maven 依赖下载发生在 `RUN mvn package` 这一层内，**没有 BuildKit cache mount**，源码一变这层就重建 → 依赖每轮重下。
  **优化方案已给出、待批准后再改**（改动会触发一次真构建，用于对比数字）。

---

### v3.6.2 — 构建提速 + AI 服务发版链路对齐（2026-09-23）

- **需求**：① 打包太慢（实测 `mvn package` 222s、`npm run build` 218s，"改一行代码要等 7 分钟"）；
  ② AI 服务没有与主系统对等的"本地开发 → 构建 → 打包 → 服务器部署"链路（此前只有手册里的手工 docker 命令）。
- **提速做了什么**（三个 Dockerfile：主系统后端 / 前端 / AI）：
  1. **编译阶段钉 `--platform=$BUILDPLATFORM`**：`mvn` / `npm` 跑在**构建机原生架构**，
     只让最终镜像层是目标架构。后端产物是纯 Java jar、前端是静态文件，与 CPU 架构无关，所以安全。
     不改的话，`--platform linux/arm64` 时编译全程在 **QEMU 模拟**里跑。
  2. **BuildKit cache mount 复用依赖**：`--mount=type=cache,target=/root/.m2/repository` 与 `/root/.npm`。
     依赖下载原本发生在 `RUN mvn package` 这一层内部，源码一改这层就重建 → 每轮重新下载。
     ⚠️ 挂的是 **`repository` 子目录**：挂 `/root/.m2` 会把镜像加速用的 `settings.xml` 一起遮掉（加速失效）。
  3. 要求 **BuildKit**（Docker 23+ / Desktop 默认开）；已验证 `docker compose build` 路径同样支持 cache mount
     （`dev-reload.ps1` 走的是那条，不是 buildx CLI）。
- **实测数字**（同一台机器、真构建）：
  | 步骤 | 优化前 | 优化后 |
  | --- | --- | --- |
  | 后端 `RUN mvn package` | 222s | **47.3s**（首次，含填充缓存）/ **24.3s**（改代码后稳态） |
  | 前端 `RUN npm run build` | 218s | **103s** |
  | AI 镜像首次构建 | —（同款写法，未测） | **44s** |
  | 全缓存重打包（save+gzip） | — | 14.2s；主系统整包流程 72.9s |
  → **日常"改后端代码 → 出发布包"从 ~7 分钟降到 ~40 秒级**；两端都改约 2 分钟。
- **风险点专门验证（这类优化最容易在这里翻车）**：最终镜像架构**仍是 `arm64/linux`**
  （`pm-backend` / `pm-frontend` / `pm-ai-backend` 三个都查了）——换构建阶段没有漏进最终镜像，服务器不会 `exec format error`。
- **AI 服务四链路对齐**：① 源码直跑 `cd ai-backend && mvn spring-boot:run`；② 容器重建 `.\scripts\dev-reload.ps1 -Project ai`；
  ③ 出发布包 `.\scripts\make-release.ps1 <版本> -Project ai` → `dist/pm-ai-release-<版本>/`；④ 服务器 load + `up -d` +
  `/health?with_ocr=true&with_vec=true` 自检。**AI 与主系统仍各自独立发版**（互不包含，这是刻意的）。
- **主系统"只重建改动那一端"**：`-Only backend|frontend [-ReuseTag <旧版本>]`——未改的一端用 `docker tag` 复用现有镜像，
  **打印实际复用的来源 tag**（可追溯）；额外两道保护：复用镜像做**架构校验**（防混架构包）、来源校验放在**构建之前**（写错立刻退出，不白等）。
- **闭环一个挂了两次的历史遗留**：主系统包与 AI 包的 `docker save` → **`docker load` 实机验证通过**
  （`Loaded image: pm-backend/pm-frontend/pm-ai-backend`）——`GZipStream` 产物终于被证明是 `docker load` 能吃的。
- **脚本工程的验证**（子代理完成，我复核）：AST 解析 PS 5.1 + 7 均 0 错误；参数干跑 16 例 × 两壳；
  **用自编译的 docker 桩**（放 PATH 最前，不碰真实 Docker）跑通 11 个场景 × 两壳（BAD=0），覆盖复用来源挑选、
  日期优先于小数秒、无候选/来源不存在/架构不匹配的拒绝路径、AI 全流程产出与 `.env.example` 追加 `AI_IMAGE_TAG`。
  我另外独立复核了 4 个 `.ps1` 的 BOM、孤立 LF 与 PS 5.1 解析。
- **未验证 / 边界**：真实服务器上的 `scp`→`load`→`compose up` 与"容器到 AI 服务"的连通性仍未实测；
  AI 服务**无入站鉴权**（已用 `AI_BIND_IP` + 防火墙建议兜住）；V13 仍未在真实崖山库执行。
  已知遗留（属原有行为、未改）：主系统 `.env.example` 的 `IMAGE_TAG` 行会被正则吃掉 CRLF 的 `\r`（Linux 下无影响）。

---

### v3.6.3 — 服务器"一个根 + 两个隔离项目 + 一个统一入口"（2026-09-23）

- **起因：现状评估的 6 条问题**：① 服务器目录假设过时（主系统 `pm/app` + `pm/releases`，AI 又写在 `pm-ai/…`，
  两个项目散在两棵树里）；② `pm-upgrade.sh` **只认主系统**（只切 `IMAGE_TAG`、只认 `pm-backend`，对 AI 包完全不认），
  且 app 目录探测写死了几个旧路径；③ 没有统一启停（三个服务分属两个 compose 工程）；④ 本地一键启动不含 AI；
  ⑤ 两套发布包内容不一致（主系统带脚本、AI 包啥都没有）；⑥ 路径散落在手册/deploy README/AI README/ITERATION 多处。
- **新布局（唯一事实）**：
  ```
  /home/lhim/pm/
  ├─ pm.sh        ← 唯一入口
  ├─ main/        docker-compose.yml + .env + .env.example + 服务器部署步骤.txt + releases/pm-images-aarch64-<版本>.tar.gz
  └─ ai/          docker-compose.yml + .env + .env.example + 服务器部署步骤-ai.txt + releases/pm-ai-images-aarch64-<版本>.tar.gz
  ```
  **发布包按同一树形产出** → `scp -r dist/<包>/* lhim@<服务器>:/home/lhim/pm/` 一次到位、落地即符合布局
  （两套包都带同一份 `pm.sh`，重复上传无害；主系统包不含 `ai/`、AI 包不含 `main/`，互不覆盖）。
- **新 `scripts/pm.sh`（716 行，取代并删除 `pm-upgrade.sh`）**：
  - 命令：`start|stop|restart [main|ai|all]`、`status`、`logs <main|ai> [服务]`、`upgrade <main|ai> <镜像包>`、`help`；
    另兼容旧习惯 `pm.sh <镜像包>` = `upgrade main <包>`（但**包名是 AI 包时明确拒绝**，避免把 AI 包 load 进主系统白重启）。
  - `start` **先起 ai 再起 main**（主系统的 AI 功能依赖它，少一次"AI 服务不可用"），`stop` **反序**；`stop` 幂等（没容器不报错）。
  - `upgrade` 自动：`docker load` → 按包名解析版本（`VER=` 可覆盖）→ 校验镜像真在 → 备份并切换对应 `.env` 的
    `IMAGE_TAG`（main）/ `AI_IMAGE_TAG`（ai）→ `up -d` → 健康检查。**这才叫"更新脚本会更新 env 文件"**。
  - **main 的健康检查比 HTTP 200 更严**：`/api/health` 在数据库不通时**仍返回 200**（body 是 `db:"down…"`），
    只看状态码会把"库不通"报成"可用"，故要求 body 含 `"db":"up"`。副作用：DB 故障时 `start main` 退出码 1（正确信号）。
  - **工程名 = 目录名**（不传 `-p`）：pm.sh、手工 `cd main && docker compose …` 操作的是**同一个工程**，不会各建一套容器。
- **`make-release.ps1` 同步改造**：两套包按新树形产出 + 复制 `pm.sh`（缺文件时 `[WARN]` 而非静默出一个没有入口的包）
  + 两份服务器步骤文本重写 + 收尾改为递归打印整棵树。
  **顺手修掉一个真 bug**：步骤文本里 `${WEB_PORT:-8080}` / `${AI_PORT:-8100}` 在双引号 here-string 里会被 PowerShell
  当变量展开成**空串**（文本变成 `http://127.0.0.1:/health`）→ 已用反引号转义并做字节级确认。
- **本地一键启动含 AI**：`start-dev.cmd` 增加第 4 步——AI 已在跑则提示；`ai-backend/.env` 存在则拉起到 8100 并等待，
  **失败只 `[WARN]` 不拖垮主系统**（AI 是独立服务，不该让它挡住主系统启动），缺 `.env` 给"怎么建"的提示；
  `stop-dev.cmd` 的端口清单加 8100。
- **模板与编排**：`ai-backend/.env.example` 补 `AI_IMAGE_TAG`（出包自动预填）/`AI_BIND_IP`（当前无入站鉴权，必须绑内网）/
  `AI_WORK_DIR`；`ai-backend/docker-compose.deploy.yml` **去掉写死的 `name: pm-ai`**——否则"工程名=目录名"对 AI 不成立，
  手册 §0.4 的迁移说明就不准。
- **文档**：手册新增 **§0.4「⚠️ 从旧布局迁移」**（工程名一变就撞固定容器名 → `container name is already in use`；
  **必须把旧 `.env` 搬过来**（现场口令/密钥不在发布包里）；**别用 `cp -r` 把旧目录整体覆盖到新目录**（旧编排会盖掉新编排）），
  并全篇把路径与命令改成 `main/ai + pm.sh`；`deploy/README`、`ai-backend/README`、根 `README` 同步；
  `docs/AI前端与集成方案.md` 里"`pm-upgrade.sh` 保持 `.sh`"的旧结论加注"已被 `pm.sh` 取代"。
- **验证**：
  - `pm.sh`：本机**没有可用的 bash**（`bash` 只是 WSL 空壳，默认发行版 docker-desktop 里没有 `/bin/bash`），
    故用容器里的 Ubuntu bash 校验：`bash -n` **exit 0**；参数分支逐条实测（无参数=1、`help`=0、未知子命令=2、
    `upgrade` 缺参=2、`logs` 缺工程=2、`status`=0 且缺目录时 WARN 而非报错）。
  - **不重新构建**（`SKIP_BUILD=1`，按要求）重打两个包并逐项核对：两包 `pm.sh` 与 `scripts/pm.sh` **逐字节一致**、
    `main/docker-compose.yml` 与 `deploy/…/docker-compose.deploy.yml` 一致、`ai/docker-compose.yml` 与 `ai-backend/…` 一致、
    `AI_IMAGE_TAG` 已就地预填为 `v1.0.0` 且模板无 BOM；两个 `.tar.gz` 用 `GZipStream` 解压到底（CRC 通过，tar 头 `ustar` 正常）。
  - `check-docs`：19 份 / 0 问题；ITERATION 总表与明细行数一致。
- **未验证（如实登记）**：真实服务器上的 `scp -r` → `bash pm.sh start|status|upgrade` 闭环、`docker load` 这两个包、
  `/api/health`（含 `db:"up"` 判定）与 `/health?with_ocr=false` 的真实时序、旧布局迁移实操（含**附件本地卷名会随工程名变**：
  `app_pm_uploads` → `main_pm_uploads`，走 OBS 时该卷只是过场不受影响，用 local 存储则需按步骤文本处理）、
  `--env-file` 在服务器 compose 版本上的兼容性。主系统包本轮走 `SKIP_BUILD=1`，未再验证其 buildx 构建链路。

---

### v3.6.4 — 部署流程"一页纸"重排 + 容器名冲突的现场提示（2026-09-23）

- **背景（真机反馈 + 真机报错）**：运维按手册在服务器上操作时① 反馈"`pm.sh` 与文档不一致、**文档太乱、没有一个明确的流程、太多解释性内容、流程分散**"；
  ② 实跑 `bash pm.sh upgrade main …` 撞上 **`Conflict. The container name "/pm-backend" is already in use`**——
  根因是"**`docker stop` 不解开容器名占用**"（容器还在，只是停了）+ **工程名随目录名从 `app` 变成 `main`**，而编排里的 `container_name` 是写死的。
- **文档重排（核心）**：手册 **§0 整段重写为"照抄即可"的线性清单**，结构固定为：
  `0.1 主系统（出包→上传→配 .env→启动→验收→升第二台）` / `0.2 AI 服务（同 5 步 + 让主系统连上它）` /
  `0.3 日常操作` / `0.4 旧布局迁移（4 条命令 + 3 条注意）` / `0.5 最常见 3 个报错 → 一条命令` / `0.6 速查（目录与背景）`。
  **命令块可直接复制**，解释性内容一律下移到 §0.6 或"要为什么再往后翻"；原 §0.1~§0.3 的背景表与目录树压缩进 §0.6（**目录树只保留一份**），
  **实测数字与踩坑结论一条没丢**（构建 24s/103s、镜像包 ~150MB、YAS-02143/02193、token 401、附件 404 等仍在 §2.2/§3/§6/§8）。
  `deploy/README.md` §1 与手册 §0 改为**逐行同一套命令**（两处不会再互相矛盾）。新增两条易错点：
  - **滚动升级显式成步**：先升一台 → 验收 → 再升第二台（避免两台同时不可用）；
  - **AI 自检口径**：`with_ocr=false` 只是探活（HTTP 200 = 进程活着），完整自检要 `with_ocr=true&with_vec=true` + 界面「AI 与知识库 → 服务自检」四项全绿。
  另修掉重排后 §2.2/§2.4/§8.4 共 **4 处过期交叉引用**（`§0.3`/`§0.1` → `§0.6`）。
- **脚本侧（针对该报错）**：`pm.sh` 的 `upgrade` 失败分支原来只给一句"排查：`bash pm.sh logs main`"，
  现在**直接把补救命令打出来**（`docker rm -f pm-backend pm-frontend pm-ai-backend`，并说明"`stop` 不解开占用、必须 `rm`"，
  以及"`APP_STORAGE_TYPE=local` 时附件卷名随之变化（`app_pm_uploads` → `main_pm_uploads`）"的提醒）。
- **验证**：`pm.sh` 改动后容器内 `bash -n` 通过、补丁段逐行核对（我中途插过一段多余占位代码，已删除）；
  `check-docs` 19 份 Markdown / 0 问题；ITERATION 总表与明细行数一致。
- **未验证**：真机上的完整闭环（运维正在跑：`docker rm -f` → `bash pm.sh start main`）；文档流程的"照抄一次成功率"要等真机走完才算数。

### v3.6.6 — 生产 500 的根因修复（`reactive-streams`）+ 深度自检 + OBS 可诊断性（2026-09-23）

- **故障**：服务器手动点「附件解析」报 500「系统繁忙」；自动解析也从不产生任务（`attachment_ai_task` 0 行）。
- **根因（真机日志确认）**：`Handler dispatch failed: java.lang.NoClassDefFoundError: org/reactivestreams/Publisher`。
  Spring 6.1 `RestClient` 走 multipart 时，`MultipartBodyBuilder` 常量池引用 `Publisher`；项目只有 `spring-boot-starter-web`
  （无 webflux/reactor），无依赖把它带进来 → 运行期链接失败。`/chat` 问答同一条路径，同样会 500。
- **为什么 66 个单测全绿却线上炸（本仓库最值得记住的一条）**：不是"mock 掩盖"那么简单——
  `AiServiceClientTest` **从来没有覆盖 `submitParse`（multipart）这条路径**。修法不只是加依赖，而是补**真 socket 回归测试**
  （JDK `com.sun.net.httpserver.HttpServer` + 真 `RestClient`，5 例：multipart / GET / JSON POST / 类加载守卫 / 状态码），
  并**先验证"修依赖前 3 条红"**再让它变绿。适用于所有"只有真发请求才会被链接到"的缺陷。
- **顺带两件**：① 服务自检页三个模型改**三态**（可用/不可用/**未探测**）+ **「深度自检」按钮**（`?deep=true` 真探对话/向量化/重排；
  深探走 60s 长超时 client、前端放宽 120s；未探测时给引导提示）；② OBS 缺对象时 WARN 打出 **bucket + 完整 key + file_path + 核对提示**。
- **出包**：`dist/pm-release-v3.6.6/`（后端镜像 16:16 已含全部改动、前端按当前源码重建；两者均 arm64）。
  **v3.6.5 包被本包取代**（它只有后端修复，且前端复用旧镜像、没有「深度自检」按钮）。
- **另一个生产问题的结论（与代码无关，已查清）**："桶里有文件却看不到"是 **mock 期在开发机 local 模式上传的那批，字节从未进过 OBS**：
  开发机 Docker 卷 `docker_pm_uploads` 有 1315 个文件 / 266MB，而库里 413 条有效附件中 **412 条**的字节**只**在该卷里。
  已按库内 `file_path` 精确挑出并复制到 `dist/obs-upload/2026/09/`（412 个文件，0.4MB；`dist/` 已 gitignore），
  **数据库无需任何修改**；把这批补传到桶的 `uploads/2026/09/` 即可（**不要清空桶**，会删掉服务器上传的那批）。

### v3.7.0 — P2 受控查询：结构化事实走主系统受控查询 RPC + 口径同源 + 评测集（2026-09-23）

- **需求来源（用户实测）**：问"**某项目某阶段有几个附件**"，模型只数出**已入库的 1 个**。原因不是模型笨——
  AI 侧手里只有 `search_documents / read_page / calculate`，**根本看不到业务数据**，只能把"文档库里搜到的条数"当成"附件数"。
- **定案：B 方案（受控查询 + 口径 + 评测集）**。为什么不做 **A 方案（把"项目事实块"注入提示词）**：
  ① 注入的是**一次性快照**——用户一改数据（传了个附件、改了金额）答案立刻变错，而错得**看不出来**（模型会照抄旧快照并言之凿凿）；
  ② 快照是"整块"的，答不了"**某个具体阶段**有几个附件""**某一笔**付款付了多少"这类需要**收窄**的追问，只能把整棵树都塞进提示词；
  ③ 快照随会话膨胀，且把"业务事实源"搬到了 AI 侧——与既定边界（**主系统是唯一事实源、AI 服务无状态**）相反。
  B 方案把"取数"留在主系统、把"口径"做成**同源实现**、把"验收"做成**可复跑的评测集**，三者缺一不可（只有受控查询没有评测集，等于没人知道答案对不对）。
- **主系统侧**：
  - **4 个 RPC**：`POST /api/ai/query/{entity}`，entity ∈ `projects`／`contracts`／`payments`／`stats`。入参只收**结构化字段过滤**，不收 SQL/表达式/字段名拼接。
  - **scope 令牌**：与用户 JWT **同一把 `JWT_SECRET`**、`typ=ai_scope` 区分类型、带 `jti` 便于排查定位，`projects` 即授权范围，
    **上限 300s**（`ScopeTokenService.MAX_TTL_SECONDS`，配大了会被夹回、只能配小）。
  - **越权在 mapper 之前拒绝**：拒绝路径**对库的查询次数为 0**（不给越权请求留下任何读库痕迹），绝不接受 body 里的 projectId 越权查询。
  - **口径同源**：统计口径抽到 `ProjectMetricsService`，**项目详情页与受控查询 RPC 共用同一份实现**——
    "AI 说的数 == 页面上的数"因此是**由构造保证**的，而不是靠两边各写一遍再人工对。
  - **`AiQueryEntity` 字段白名单即 400 提示原文**：非法 filters 的报错**直接列出该 entity 支持的全部字段**（错误信息本身教会调用方怎么改）。
  - **留痕**：`operate_log` 逐次记录（谁/entity/返回行数/耗时）；`ai_ask_log` 记 `biz_query_count`（用了几次系统查询）与 `biz_entities`（查了哪些 entity）。
  - **迁移 V14**：`ai_ask_log` 加 `biz_query_count INT NOT NULL DEFAULT 0`（存量行读出 0 = P0/P1 确实没用过系统数据，语义自洽）与 `biz_entities VARCHAR(200 CHAR) NULL`。
  - **附件预览缓存**：加 `Cache-Control: private` + `ETag` + `304`；顺带修掉 `file_size` 为空时把字面量 `"null"` 当 Content-Length 发出去的缺陷。
  - **`stats` 支持 `projectIds` 收窄**（一次问多个项目的聚合，不必逐个项目各查一遍）。
- **AI 侧**：
  - **第 4 个工具 `query_business_data`，条件注册**：主系统传了 `biz_query` 才注册；**不传时工具集与行为与本版本前逐字节一致**（可前后分批发版）。
  - **四条路由铁律**（写死在提示词里）：**A** 系统事实（项目/合同/付款/附件数量/统计）**必须查系统**，查不到就说"系统里没有"，不许用文档或常识顶上；
    **B** 文档内容（条款、验收标准原文）仍走文档检索并给 `[cite]` 页码；**C** 引用系统数字**必须带口径与数据时间**、两类信息混用时**分开陈述**；
    **D** **不许用 `calculate` 反推系统已有的数字**（能查的只能查，算出来的必须标明是估算——两者在审计上不是一回事）。
  - **错误映射四类话术**：403 授权范围 / 4xx 参数 / **空结果** / 5xx 调用失败；**明确"空结果 ≠ 调用失败"**——把"没数据"说成"系统坏了"或反之，都会让用户得到错误结论。
  - **工具超时 20s**（比整轮问答短得多，避免一个查不通的 RPC 拖死整轮）。
- **一条刻意的行为变更**：开通受控查询（传了 `biz_query`）时，**即使当前没有已上传文档，也不再走"还没有可问答的文档"这条兜底**——
  因为此时"项目有几个附件""合同金额多少"这类问题**不依赖任何文档**，继续用旧兜底会把本可以答对的问题拦成拒答。**不传 `biz_query` 时旧兜底与全部行为不变。**
- **前端**：新增「系统数据」区块（**值 + 口径 + 数据时间**，与文档引用**视觉区分**，避免用户把系统事实当成文档原文）；
  问答超时 **180s**（与主系统 `AI_CHAT_TIMEOUT` 对齐）；**全屏预览不再重建 iframe**（此前每次全屏都重新下载一遍附件）。
- **评测集**：`eval/smoke-30.json`（**35 题**）+ `scripts/eval-ai.mjs`。设计要点：**真值取自页面接口**（用户看到的那套），
  runner 每次运行**现场算真值再比对**；`--dry` 做数据集体检（不发请求，可作质量门）；`--scope-token` 做"页面接口 vs 受控查询"两条路径交叉校验；
  `--write-truth` 写漂移快照。**真机后端上 20/20 真值解析成功并与 SQL 逐位一致**；页码类 **9 道文档题待人工标注**（`citation_pages` 全为 null，引用命中率恒 `n/a`——如实登记）。
- **造题期间发现的两件事**（都写进 `eval/README.md`）：
  ① `reactive-streams` 缺失**已在前一版（v3.6.6）修掉**，本版不再重复叙述、只作引用（不然会让人以为本版还在修它）；
  ② 造题期间**库被灌了演示数据**，真值随实测漂移：阶段附件 **31→34**、READY 文档 **3→6**、付款 **0→9 条**、中标额 **NULL→1884960**——
  题库已按**新真值**改，并加了**漂移检测**（快照值 vs 现场值不一致时直接打出来，避免"数字悄悄过期、评测还全绿"）。
- **验证数字**：backend `mvn -o test` **147 例全绿**；ai-backend `mvn -o test` **129 例全绿**；前端 `npm run build` **0 错**；
  `node scripts/check-docs.mjs` **0 问题**（20 份）；`eval-ai.mjs --dry` 数据集体检 **exit 0**；三个镜像全部 **arm64/linux**；
  两个发布包 **`docker load` 均成功**（`pm-backend:v3.7.0` / `pm-frontend:v3.7.0` / `pm-ai-backend:v1.1.0`）；
  从 **load 出来**的镜像里 `docker cp` 出 `app.jar`，确认含 `BOOT-INF/lib/reactive-streams-1.0.4.jar` 与新类
  `AiQueryController`/`ScopeTokenService`，AI 镜像内含 `BizQueryClient`；`--list-truth` **20/20**。
- **未验证清单（照实抄，不美化）**：
  1. **真机 nginx 反代下的回调连通性**（AI → `PM_AI_QUERY_CALLBACK_URL` → 主系统），本地只有单测与 mock；
  2. **崖山 `FETCH FIRST n ROWS ONLY` 的实际执行**（分页/限量语法未在真库跑过）；
  3. **`operate_log` / `ai_ask_log` 的真实落库**（含 V14 两列）；
  4. **V14 在真库的 `ALTER`**（沿用 V8/V10/V11 已成功应用的多列写法，但方言未实测）；
  5. **OBS `getObjectMetadata` 的 ETag 取值**（304 协商在 OBS 存储下的实际表现）；
  6. **180s 长问答后段仍能查**（scope_token 300s 覆盖得住 180s 这件事，目前**只有单测推理**，没有真机长跑）；
  7. **`/api/ai/chat` 全链路未打真实系统**（评测用 mock 跑通了判定链，真实链路未端到端跑）；
  8. **§11 交叉校验因拿不到 `scope_token` 恒 `n/a`**。
- **出包**：`dist/pm-release-v3.7.0/`（主系统，前后端都改了故两端都重建）与 `dist/pm-ai-release-v1.1.0/`（AI，新增工具属特性版本故走 minor）。

---

### docs-1.5 — AI 模型调用配置评估 + 并发上限推导 + 「统一管理 + 任务环境隔离」队列方案（2026-09-23）

- **需求来源（用户三问）**：① 目前对平台模型的调用配置是否合理；② 能否提高并发；③ 是否应当增加"统一管理 +
  任务环境隔离的任务队列"模块来提效。**本轮只评估、不改源码**（未动 `scripts/**`、`deploy/**`、`ai-backend/**`、
  `frontend/**`、`backend/**` 任何代码），产出 [`docs/AI模型调用与任务队列评估.md`](docs/AI模型调用与任务队列评估.md)。
- **评估方法（先读清楚，再算）**：逐调用点读源码与配置，得到**真实值表**（§2.1/§2.2：13 个调用点 × 超时/重试/并发池/批量上限 + 判断），
  再用平台既有**实测数字**做量化推导（§3）；所有无实测依据的数字一律标 `估算（假设：…）`，读不到的写"未确认"（§8 共 11 条）。
- **结论一：配置"能用但不合理"。** 四类模型**共用一把 sk、一个网关地址、一个 300s 超时**（`application.yml:30-32`）；
  `LlmClient` 的 `timeoutSeconds` 参数**被忽略**（`LlmClient.java:182,293-296`），于是"自检 15s"实际按 300s 发出；
  **内长外短**（AI 侧 300s > 调用方 180s）导致用户已超时、槽位仍被占用（最坏 8 轮 × 300s）；
  除 OCR 外**无任何并发上限**（全仓 `grep Semaphore` 只命中注释）；rerank **一次打 75 对**（recall 50 + 25）不分批；
  **全链路重试 0 次**（连幂等的 OCR/embedding/rerank 都不重试）；**无 actuator/micrometer → 无任何指标**。
- **结论二：并发能提，而且不用加机器。**
  - **问答上限 ≈0.16 QPS（≈10 问答/分钟），由重排单点决定**：每次问答 2 次检索 × 75 对 = 150 对 ÷ 手册实测 **24 对/s**；
    生成侧 4 副本 ÷ 10s ≈ 0.4 QPS。**`RETRIEVAL_RECALL` 50→20 ⇒ 24/60 = 0.4 QPS（约 2.5×）**，此后瓶颈转为生成侧。
  - **向量化今天只跑出平台能力的 ~12%**：`embedChunks` 是**串行**批 32（`RetrievalService.java:582-588`），
    按手册"32 条 + 并发 8 = 147.9 条/s"反推单批 ≈1.73s ⇒ ≈**18.5 条/s**；改并发 8 即 **147.9 条/s（≈8×）**。
  - **OCR 的 `OCR_CONCURRENCY=12` 对典型文档是死配置**：在飞 = `min(12, ceil(页数/8))` 且每任务**自建线程池**
    （`PlatformOcrClient.java:152,168`）→ 8 页文档只有 **1** 个在飞、25 页文档 4 个；要逼近平台上限 6.98 页/s 需 ≈96 在飞。
- **结论三：任务队列值得做，但要做"薄"——隔离在 AI 侧（资源），队列在主系统侧（事实）。**
  - **必须先纠正三个前提**（§1.2）：①"embedding 单点是容量问题"其实**是接线问题**——向量化**不在入库路径**上，
    而是**第一次检索时在问答请求里**惰性补算（3,000 切片 ≈162s，撞穿前端 180s）；②抢占不在 GPU 之间
    （embedding 在 GPU6、rerank 在 GPU7 物理不冲突），而在**同一个 JVM 的 CPU、同一个网关地址、以及"向量化跑在问答路径上"**；
    ③"6 个 OCR 并行"实际受"每份 `min(12,批数)` + 最多 4 份并发文档"双重约束，常见只有 1~4 在飞。
  - **方案**：`ModelRegistry`（一处 baseUrl/key/超时/重试/并发上限/能力声明 + 启动 fail-fast 探测 + 每模型 5 项指标，
    4 步可回滚迁移）；任务侧**复用 `attachment_ai_task` 作唯一事实源**（V15 增 `task_type`/`priority`/`attempts`/`next_run_at`/
    `content_hash`/`claimed_by`/`claim_expires_at`），**双机用 DB 抢占式领取**（`UPDATE … WHERE status='QUEUED'` 影响行数=1 才算领到 + 心跳续约 + 过期待领）；
    AI 侧只保留 `chat 4 / ocr 12 / embed 8 / rerank 2` 四个信号量与交互/批量两条通道（AI 因 `local` 向量存储**必须单实例**）。
- **量化触发点（必须有的结论）：本地"进程内向量"什么时候必须换 OpenSearch。** 本轮真机读到
  `ai-backend/work/vectors/38c6637b44d949dd.json`：**1 个 4096 维切片 = 38,333 字节**（9.36 字节/维）。
  由此得三条任一成立即必须换：① **延迟**——切片 **≥4,000（≈130 份）**时每次提问 **+1.0s**、15,000 时 **+3.8s**（估算）；
  ② **内存**——常驻 `16KB × 切片数 × 并发`，4 并发时 **≈3 万切片触顶**（AI 容器**没有 `-Xmx`**，属未确认项）；
  ③ **架构（最硬）**——`local` 是进程内状态 ⇒ AI **必须单实例**，一旦需要 HA/2 实例立刻不成立，且切片**没有项目/密级元数据**、
  "先过滤再检索"今天做不到。→ 建议把 OpenSearch 从 **P2 上提为 P1**；这与既有《平台能力实测结论》§4.9"规模不是选型理由"
  **不矛盾**：那句话对**余弦**成立（15,000 切片 ≈61ms，本文复核），本文补的是它没算的 JSON 往返/并发内存/单实例三项成本。
- **发现的两个既有缺陷（有代码证据，不是猜）**：
  1. **请求级 `doc_ids` 只是"提示词级"软约束**：`QaService` 只把它拼进 system（`Prompts` 原话是"**优先**检索这些文档"），
     而 `Tools.searchDocuments` 直接把**模型给的** `docId` 传给检索（`Tools.java:183`），与作用域**无交集运算** →
     模型不传 `doc_id` 就检索**全库**；叠加 AI 服务**无入站鉴权**，网络可达者即可读全库（建议 P1 改硬过滤）。
  2. **解析队列满 → 任务永久 `QUEUED`**：`submit()` 先 `tasks.put`+`persist` 再 `execute`，而 executor 未设拒绝策略（默认 AbortPolicy）
     → 抛 `TaskRejectedException` 落通用 500，**任务停在默认 `QUEUED`（`UploadTask.java:49`）永不变更**，
     且控制器先落的 `work/tmp/` 临时文件**残留**（`UploadTaskController.java:40-42`）。
- **P0 五项（本周可做、低风险）**：① 超时对齐（chat 150s / embed 30s / rerank 20s / ocr 600s，且**必须 < 调用方 180s**）；
  ② 重排降配（recall 50→20~25，先补页码标注建 recall 基线）；③ 向量化并发化（共享信号量并发 8）或**前移进解析任务**；
  ④ 队列满**诚实失败**（标 FAILED + 删临时文件 + 429/503 带原因）；⑤ 每模型信号量（batch 占用设 per-permit 上限）。
  验收指标：网关挂死时自检 ≤20s、单轮问答内部 ≤150s、问答上限 ≥0.3 QPS、3,000 切片补算 ≤30s、
  导入期间问答 P95 劣化 ≤20%、0 条永久 QUEUED / 0 个临时文件残留。
- **明确不做/推迟**（§7）：不引 Redis/MQ/Celery、不引 Spring Batch/Quartz、不在 AI 侧新建持久化队列、不自动重试 `chat`（不幂等）、
  暂不新建 `ai_task` 表、暂不放开 262K、暂不降维（**先向平台确认**，见未确认项）、不引 LangChain4j/Spring AI（沿用既有结论）。
- **验证方式**：`node scripts/check-docs.mjs` **0 问题**（21 份 Markdown）；本文所有"实测"数字均可在
  [`docs/附件智能处理-验收标准与现状.md`](docs/附件智能处理-验收标准与现状.md)、[`ai-backend/docs/平台能力实测结论.md`](ai-backend/docs/平台能力实测结论.md)、
  [`ai-backend/docs/Qwen3-VL-Embedding-Reranker调用手册.md`](ai-backend/docs/Qwen3-VL-Embedding-Reranker调用手册.md)
  或本轮真机读数（`ai-backend/work/vectors/38c6637b44d949dd.json`）中复核；**本轮无源码变更，故未跑 `mvn test`**。

---

### docs-1.6 — 为两台新服务器出 OpenSearch 部署与接入文档 + 部署资产（2026-09-23）

- **需求**：为两台新服务器 **`10.254.212.110` / `10.254.212.111`** 写一份**可照抄**的 OpenSearch 部署 + 接入文档，并把配套部署资产落到仓库。
  环境与既有服务器同构：**内网、无外网**（只 `docker load`，**绝不 `--build`/`docker pull`**）、银河麒麟 aarch64（文档要求先 `uname -m` 确认并给出 x86_64/arm64 两种取法）。
- **交付物 5 个**：① [`docs/OpenSearch部署与接入.md`](docs/OpenSearch部署与接入.md)（主交付，风格照《部署与发布全流程手册》§0：先"照抄即可"的线性步骤，原理/运维/排障在后）；
  ② `deploy/opensearch/docker-compose.yml`；③ `deploy/opensearch/.env.example`；
  ④ `deploy/opensearch/os.sh`；⑤ 文档与资产**逐字自洽**（当时用脚本核对了 compose 代码块与 `.env` 代码块逐字一致）。
  > ⚠️ 上面 ②③④ 三个 Docker 路线资产**已在【修订二】中删除**（改为 tar + systemd 资产），保留此段仅为记录当时的交付与验证方式。
- **决策一：定稿单节点（推荐默认）。** 两台机器 **8 核 / 16GB 内存 / 200GB 存储**，并发不大 ⇒ 单节点足够：
  `discovery.type: single-node`（**不写** `cluster.initial_master_nodes` / `discovery.seed_hosts`）、
  **`OPENSEARCH_JAVA_OPTS: "-Xms8g -Xmx8g"`**（16GB 的 50%，另 8GB 留给文件系统 cache；两值必须相等、上限 31g）、
  `bootstrap.memory_lock: true`（配 `ulimits.memlock: -1`）、`path.data` / `path.repo` 挂卷、
  索引 **`number_of_shards: 1` + `number_of_replicas: 0`**（单节点设副本只会 yellow + 白占盘；这个量级分片越少越好）、健康检查期望 **`"status":"green"`**。
- **决策二：2 节点 quorum 明账（写进 §0 的"为什么不推荐"）。** OpenSearch 选举需**多数派**：`N` 个可选举节点需 **`⌊N/2⌋+1`** 票。
  `N=2` ⇒ **quorum = 2 票** ⇒ **挂掉任意一台就失去 master：集群不可写（也读不了集群状态）**；副本 = 1 只保证"数据不丢"，**不保证服务可用**。
  所以 **2 节点相比单节点几乎换不到可用性，却多一倍运维复杂度**（seed/initial_master_nodes 只能写一次、滚动重启必须一台一台来、升级窗口翻倍）——
  **明确不推荐**。真要 HA 必须**第 3 台**（可用轻量机做 **dedicated cluster-manager**，不存数据），
  届时只改**两个参数**：`discovery.seed_hosts` 与 `cluster.initial_master_nodes`（3 个节点名/IP），并把副本从 0 改成 1 → 路径与示意编排见文档**附录 A**。
- **决策三：第二台 `10.254.212.111` = 冷备 + 演练机。** 跑同一套编排但**默认停着**；每晚在 `.110` 打快照（`_snapshot` 到本地 `fs` 仓库）
  并 `rsync` 到 `.111`；文档给出**七步恢复演练**（起容器 → 注册仓库 → 列出快照 → `_restore` → 核 `_count` → 停掉），
  **RTO 分钟级**（估算：索引 ≈400MB 时 `_restore` 约 10~60s + 起容器约 90s + 操作 ⇒ 约 5 分钟），RPO ≈1 天（每晚一份）。
  并写明"将来①需要两个 AI 实例做无中断检索、或②切片 >50 万时，再加第 3 台转 3 节点集群"。
- **决策四：安全取内网 HTTP + basic auth（强口令）。** `DISABLE_INSTALL_DEMO_CONFIG: "true"`（**明确不用 demo 配置**；它把"忘了设口令"从"跑起来但弱口令"变成"直接启动失败"）、
  `OPENSEARCH_INITIAL_ADMIN_PASSWORD: ${OPENSEARCH_PASSWORD:?…}` 强制必填（复杂度：**≥8 位且大写/小写/数字/特殊字符四类齐全**）；
  TLS 作为**可选方案 B** 列出（自签证书、AI 侧要导信任库、证书轮换运维），并给出选择建议：**仅当等保/合规要求传输加密时选**。
  补偿措施写死：**9200 只放行两台应用服务器 + 另一台 OS 节点**，9300 只放行集群内，9600 不放行，**9200 绝不对外**，并给"从不该通的机器验证它确实不通"的自检命令。
- **决策五：容量口径（回答"换 OpenSearch 值不值"）。** 4096 维 `float32` = **16,384 字节 ≈16KB/条**（+HNSW 图约 1~2KB）⇒
  **2 万切片 ≈350~400MB、10 万 ≈1.8GB、100 万 ≈18GB**（估算，含原文/倒排/段开销约 ×1.15~1.25）；
  对比现有 `local` 的**实测 38,333 字节/切片（9.36 字节/维，十进制 JSON）**——**同样数据只占几百 MB、检索毫秒级**，
  故本项目这个量级**不需要量化、也不需要 `on_disk`**（百万级才考虑；并注明磁盘化向量检索是 2.x 后期能力、各版本支持度不同，用前核对官方 k-NN 文档）。
- **决策六：mapping 把"先过滤再检索"的字段设计进去。** `vector`（`knn_vector` 4096 / `cosinesimil` / HNSW `m:16, ef_construction:128` / `engine: lucene`）
  + **`project_id` / `phase_code` / `attachment_id` / `security_level` / `doc_type` / `source` / `created_at`（keyword/date）**，
  并给出建索引、`_bulk` 写入（`_id` = 切片键 `docId:pageNo:sha1前12位`，幂等）、kNN + filter 预过滤查询、
  以及 **hybrid（BM25 + kNN）** 的两种落地（沿用项目"向量优先去重 + Reranker 精排"口径；加权求和必须**各自归一化**；RRF 属较新能力不依赖）。
  ⚠️ **如实写明**：现有 `OpenSearchIndex.toDocument()` 只写 6 个字段，这几个元数据字段**当前无人写入**、切片本身也没有元数据
  ⇒ 过滤器目前只能按 `doc_id` 用起来，**"先过滤再检索"是能力就绪、不是功能可用**（属应用改动，不在本轮）。
  ⚠️ **注（本轮 `docs-1.7 修订十二`）**：本条里的 `ef_construction:128` 与 `refresh_interval:-1` 是 **docs-1.6 当时的取值**，
  现已把手册 步骤 16 / 附录 E 对齐为代码的 **`100` / `1s`**（见总表 docs-1.6 行）；**以手册当前文本为准，本段不再作为当前口径**
  （另注：上面"`toDocument()` 只写 6 个字段"一条在 `ai-1.2.0` 已变为"元数据非空时一并写入"，见 `ai-1.2.0` 明细）。
- **决策七：AI 侧接入、重建、回滚、降级口径。** 改 `ai/.env`：`VEC_BACKEND=opensearch` + `OPENSEARCH_URL`（**必须是 AI 容器内可达的地址，不能写 127.0.0.1**）/`OPENSEARCH_INDEX`/`OPENSEARCH_USER`/`OPENSEARCH_PASSWORD`；
  **全量重建索引**给出八步顺序与耗时估算（平台手册实测 **147.9 条/s** 口径：2 万切片 ≈3~4 分钟、10 万 ≈17~20 分钟、100 万 ≈3 小时），
  并强调**必须带进度与可中断续跑**（以 **`chunk_key`** 为断点、`_id` 幂等、**不许用"删索引重来"当重试**）；
  指出**最容易踩的坑**：向量化/写索引**不在入库路径上**（第一次检索惰性补算）⇒ "切完开关就完事"会让第一个提问扛下全量重建、**必然撞穿 180s 超时**，所以**先灌满索引再切**；
  ⚠️ **注（`ai-1.2.0`）**：这一条已随 **向量化前移**（`DocIndexer`，解析入库即完成）与 **`/admin/reindex` 全量重建端点**落地而改变——
  当前状态下"惰性补算"只应作为兜底出现（`ai.vector.lazy_backfill` 正常为 0），详见 `ai-1.2.0` 明细与手册 步骤 19；
  回滚 = `VEC_BACKEND=local` + `pm.sh restart ai`（`work/vectors/` 不删即**秒级回滚**，无需重新向量化）；
  **降级口径定死**：集群不可达时 **①明确报错（不是"没找到相关内容"）②`/health?with_vec=true` 的 `vec` 块 not ok ③日志给原因**，**绝不静默换检索方式**（与代码既有 `checkBackend()` 行为一致）。
- **顺带收益（写进 §6）**：向量状态搬出进程后，**AI 服务从"必须单实例"变成可跑 2 个实例**（`VEC_BACKEND=local` 是进程内状态，正是它不能 HA 的根因）；
  同时**如实划边界**：`work/docs/`（文档库）与 `work/vectors/` 仍是本地卷，完全无状态还需把文档库也搬出进程（**不在本轮**）。
- **未确认项 §8 共 14 条**（含"实际架构（先 `uname -m`）""AI 服务跑在哪台""`3.1.0` 这个 tag 是否存在且含 arm64（本轮开发机到 registry 连接超时，**未能联网核实**）""
  磁盘类型与容量""是否允许内网 HTTP""是否需要 Dashboards""NTP 时间源""防火墙用哪个""快照保留期""现网真实切片数""AI 容器是否设 `-Xmx`""元数据落地排期""平台是否真不支持降维""是否上监控栈"）；
  已由本轮决定解决的（节点数/第二台角色/副本数/堆大小）**不再列为未确认**。
- **验证方式**：`bash -n deploy/opensearch/os.sh` **exit 0**（本机 Git Bash 5.3.15；本机 Docker 引擎未运行，未用容器复验——已在报告里说明）；
  另跑了不依赖 docker 的**行为复验**（`.env` 缺失/只填必填项/口令带引号/口令为空/probe 失败/版本解析含四种 arch 与 `.tar.gz`/无 `.env` 时 `start` 必须失败并给下一步命令）与**自洽性核对**
  （文档 §3.1 compose 代码块与资产**逐字 66 行一致**、§3.2 `.env` 代码块**逐字 37 行一致**、`os.sh` 与 compose 引用的 `.env` 键全部存在于 `.env.example`、命名与路径三处一致、compose 结构自检 6 项）；
  `node scripts/check-docs.mjs` **0 问题**。**本轮无源码变更，故未跑 `mvn test` / 前端 build**。

**★ docs-1.6 修订二（同日，决策级修正，不新开版本号）：部署形态改为官方 tar.gz 解包 + systemd（这两台机器不装 Docker、也不使用 Docker）。**

- **为什么改**：新机器本来就没装 Docker，且这两台"部署完就基本不用怎么运维"；官方 Tar + systemd 已经够用，
  少一层容器抽象对"部署完就不管"更有利（但也因此把官方那套"tar 不定义路径/用户/权限，配错会有意外行为"的提醒当成硬要求来落实）。
- **资产全换**：`git rm` 掉 Docker 路线的 `docker-compose.yml` / `.env.example` / `os.sh`（**不留"另一条路"的残影**），
  新增 **`opensearch.yml.example`**（单节点 + `path.data/logs/repo` + REST 层 TLS 取舍 + transport 证书三行）、
  **`jvm.options.d/heap.options`**（`-Xms8g -Xmx8g`，16GB 的 50%，并写明为什么不是更多）、
  **`opensearch.service`**（**照官方 Tar 页给的 systemd 示例改写**：`Type=forking`、`ExecStart=…/bin/opensearch -d`、
  `User/Group=opensearch`、`StandardOutput=journal`、`LimitNOFILE=65536`、`LimitNPROC/LimitAS/LimitFSIZE`、
  `TimeoutStopSec=0`、`KillSignal=SIGTERM`、`KillMode=process`、`SendSIGKILL=no`、`SuccessExitStatus=143`、
  `TimeoutStartSec=75`，**另补官方要求的 `LimitMEMLOCK=infinity` 与 `Environment=MAX_MAP_COUNT=262144`**，并加 `Restart=on-failure`）、
  **`snapshot-backup.sh`**（每晚快照 → 本地 `fs` 仓库 → `rsync` 到 `.111`，含保留期清理、幂等、失败给下一步命令、`bash -n` 通过）。
- **两处事实性修正**：① **架构**：这两台是 **x86_64**（安装包用 `opensearch-<版本>-linux-x64.tar.gz`），
  而本项目其它服务器是 aarch64 —— 文档里明确"别把两边的产物搞混"；
  ② **按官方文档逐条对齐**（附录 B 共 19 条），其中三条是**真错**：
  （a）**官方默认 REST 层是 HTTPS**（demo 脚本装自签证书，quickstart 是 `curl https://localhost:9200 -k`），
  我们原稿只说"内网 HTTP + basic auth"、**没有显式关 TLS** ⇒ 现在给出**三选一**（HTTP+basic auth 推荐 / 自签 TLS / 禁插件不推荐）
  并在配置资产里**显式**写 `plugins.security.ssl.http.enabled: false`；
  （b）**口令复杂度**官方是四条（8~100 字符、四类字符各一、**zxcvbn 达 strong 以上**、**不得与 admin 相似**），我们原来只写了前两条；
  （c）**原 compose 设 `DISABLE_INSTALL_DEMO_CONFIG=true` 且启用安全插件 —— 按官方镜像 README 的 Scenario 3，这会因"没有证书与安全配置"直接起不来**；
  现在改为"**让 demo 脚本正常跑**（拿到证书与 admin 用户）+ 用强口令保证口令安全"，并把顺序（跑脚本 → 再接入我们的 `opensearch.yml`）
  与"**不能把 transport 证书行丢掉**"写成显式步骤。
- **验证**：`bash -n deploy/opensearch/snapshot-backup.sh` **exit 0**（Git Bash 5.3.15）；另跑不影响真实数据的**行为复验**
  （`help` / 未知子命令 exit 2 / `restore` 缺参数 exit 2 / 无口令 exit 1 且给出三种给法 / 配置文件读取生效 / 版本与架构解析）；
  **自洽性核对**（文档引用的资产内容与 `deploy/opensearch/**` 逐字比对、命名与路径一致性、无 Docker 残影）**全部通过**；
  `node scripts/check-docs.mjs` **0 问题**。**本轮仍无任何应用代码变更**。

**★ docs-1.6 修订三（同日，两件事合并在一个提交里，不新开版本号）：① 部署根定为 `/home/opensearch/`（D 方案，= 专用账号 `opensearch` 自己的家目录）；② 新增 OpenSearch Dashboards。**

- 部署根目录树（两台一致）：

  ```text
  /home/opensearch/                     ← 专用账号 opensearch 的家目录（= 部署根）
  ├─ app/                 ← 当前程序（tarball 解包内容：bin/ config/ jdk/ lib/ modules/ plugins/）
  ├─ app-<旧版本>/         ← 升级时保留的旧目录（回滚点）
  ├─ config/              ← 我们维护的 opensearch.yml + jvm.options.d/heap.options + snapshot-backup.sh
  ├─ data/                ← path.data
  ├─ logs/                ← path.logs
  ├─ backup/fs-repo/      ← path.repo（快照仓库）
  └─ dashboards/app/      ← OpenSearch Dashboards（config/opensearch_dashboards.yml）
  ```

- **建账号方式改掉**：不用官方示例那种"系统账号 + `--no-create-home`"（D 方案要求部署根就是该账号的家目录），
  改为 `sudo useradd -m -d /home/opensearch -s /bin/bash opensearch` → `sudo passwd -l opensearch`（锁登录，仅 root 可 `su -`）
  → `sudo chown -R opensearch:opensearch /home/opensearch`；文档 §2.4 给了完整命令与复核项。
- **删掉上一版的 `/home/lhim` 穿透权限（`chmod 711`）要求**（D 方案下不再需要，留着会误导），
  换成 **§2.4.1 家目录可用性检查**：`sudo -u opensearch ls -d /home/opensearch` +
  `sudo -u opensearch touch /home/opensearch/.wtest`（自证能读写自己的家目录）；
  §3.4 再用 `sudo -u opensearch ls /home/opensearch/app/bin/opensearch` 做最终确认。
- **新增 §2.4.2 `/home` 挂载前置检查**（D 方案成立的前提）：`df -h /home`、
  `findmnt -no SOURCE,FSTYPE,OPTIONS /home` / `lsblk -f` 确认**本地盘、非 NFS/autofs/CIFS、空间够**；
  给判定表与**既定退路**（只把 `path.data` 指到 `/data/opensearch`：建目录 + `chown opensearch` + 改 `config/opensearch.yml` + 重启 + 复核）；
  并写明 **`nosuid`/`nodev` 对本服务无害、不要为此改挂载参数**（真正会挡路的只有 `noexec`）。
- **全量改名**：文档 + 四个 OpenSearch 资产（`path.data|logs|repo`、`ExecStart`/`WorkingDirectory`/`OPENSEARCH_HOME`、
  `snapshot-backup.sh` 的仓库目录与 rsync 目标）+ `deploy/README.md` + `docs/README.md` + 本段一次性对齐。
- **升级流程按新结构重写**（§7.3 逐步命令）：打快照 → 记录当前版本 → 解包到 `app-<新版本>/`（**不覆盖 `app/`**）→
  拷 `config/opensearch.yml` 与 `config/jvm.options.d/heap.options` 进新目录 → **把 demo 生成的证书（`*.pem`）、
  `opensearch-security/`、`opensearch.keystore` 也带过去**（不带就起不来）→ 停服 → 旧 `app/` 改名 `app-<旧版本>`、
  新目录改名 `app/` → `chown -R opensearch:opensearch /home/opensearch` → 启动 → 验收；
  **回滚即反操作**（失败的新 `app/` 改名 `app-failed-<新版本>`、旧目录改回 `app/`、`chown -R`、启动）。
- **统一 `config/` 与 `app/config/` 的关系（只留一种做法）**：我们**只维护** `/home/opensearch/config/` 下的
  `opensearch.yml` 与 `jvm.options.d/heap.options`；安装与每次升级时**拷贝**进 `app/config/`（**不用软链**）；
  运行时生效的是 `app/config/` 那份，`heap.options` 必须落在 `app/config/jvm.options.d/` 才不被新版本 `jvm.options` 覆盖。
- **新增 OpenSearch Dashboards（文档 §12）**，与 OpenSearch 同机（`10.254.212.110:5601`）：
  - **官方依据**：Dashboards tar 页（**只有三步：解包 → 改 `config/opensearch_dashboards.yml` → `./bin/opensearch-dashboards`，没有 systemd 示例**）、
    Configuring 页（配置文件位置口径）、以及官方示例 `config/opensearch_dashboards.yml`（**字段名与默认值的权威来源**）。
  - **版本硬约束**：必须与 OpenSearch **完全一致**（`3.1.0`，三数字全同）；下载 + `.sha512` 校验 +
    **归档一份 tar 到 `.111`**（离线重建的前提）；解包到 `/home/opensearch/dashboards/app/`（同属主 `opensearch`、非 root 运行）。
  - **配置**：新增资产 `opensearch_dashboards.yml.example`——`server.host` 绑内网 IP（官方默认 `localhost`，远端连不上）、
    `server.port: 5601`、`opensearch.hosts: ["http://127.0.0.1:9200"]`（**与"关 REST 层 TLS"的取舍绑定**）、
    `opensearch.username/password`（**建议专用只读账号 `dashboards_ro` 而非 admin**，文档给了建角色/用户 + `securityadmin.sh` 的步骤）、
    `opensearch_security.multitenancy.enabled`（并说明官方示例里"workspace 与多租户互斥"）、
    **`opensearch.requestHeadersAllowlist` 必须含 `authorization`**（官方示例里 `requestHeadersWhitelist` 已标 DEPRECATED）。
  - **systemd**：新增资产 `opensearch-dashboards.service`——官方**没给** Dashboards 的 unit，所以骨架照官方【OpenSearch tar 页】那份示例，
    按 Node.js 运行方式改 3 处并写明原因：`Type=simple`（不是 `forking`）、`KillMode=mixed`（包装脚本 + Node 子进程一起收）、
    `Environment=NODE_OPTIONS=--max-old-space-size=1024`（**官方 `config/node.options` 默认是 `4096`，16GB 机器必须封顶**）。
  - **内存预算**：Dashboards 是 **Node.js 不是 JVM**；文档给出估算（Node 约 0.6~1.2GB，标注估算（假设：1GB 上限内、单实例））
    与"OpenSearch 8g 堆 + 页缓存 8g + Node 1GB ≈ 17~18GB 名义需求 vs 16GB 物理内存"的明账与建议（加内存到 32GB 或把 UI 挪到 `.111`）。
  - **端口与防火墙**：`5601` **只放行运维网段/跳板机**（不对全网），并说明它与 9200（只给应用服务器）、9600（不放行）的暴露差异。
  - **冷备结论（回答用户疑问）**：Dashboards **不需要单独冷备**——它的状态（saved objects/租户/索引模式）存在
    OpenSearch 的 `.opensearch_dashboards*` 里；DR = OpenSearch 快照 + 一份 yml + `.111` 上的 tar 包。
  - **⚠️ 快照必须显式包含系统索引（已同时改脚本）**：OpenSearch 快照**默认不含系统索引** ⇒ 只备业务索引的话，
    恢复到 `.111` 后 **Dashboards 是空的、安全配置回默认**。`snapshot-backup.sh` 默认索引列表改为
    `pm-ai-chunks,.opensearch_dashboards*,.opendistro_security`，并在请求体加 **`expand_wildcards: all`**
    （否则通配符展开不到系统索引 ⇒"快照成功但内容不全"的假成功）；文档 §12.7 给出**原因 + 三条验证命令**
    （打快照后看 `indices` 列表、恢复后 `_cat/indices` 看得到系统索引、浏览器里仪表盘还在）。
- **保持不变**：集群名 `pm-os`、节点名 `os01`（用户只批了目录名）。
- **验证**：① 全仓 `git grep`：**两种历史路径写法（`lhim` 家目录下的前后两版）均 0 命中**；
  ② 文档 ↔ **6 个资产**（OpenSearch 4 + Dashboards unit + Dashboards yml）逐项取值一致（自洽性脚本含 Dashboards 项，全部 OK）；
  ③ `bash -n deploy/opensearch/snapshot-backup.sh` **exit 0**；④ `node scripts/check-docs.mjs` **0 问题**；
  ⑤ 正文（附录 B 之前）**零 Docker 残影**。**本轮仍无任何应用代码变更**。

**★ docs-1.6 修订四（同日，版本升级 + 安装包目录统一，不新开版本号）：版本升 3.1.0（按 3.x 官方重核，含 k-NN 引擎变更）+ 安装包目录统一 `/home/opensearch/`。**

- **版本**：全文版本号统一到 **`3.1.0`**（OpenSearch 与 Dashboards 同版本），包名与体积按**真机 `pdmsosgh` 实际值**写：
  `opensearch-3.1.0-linux-x64.tar.gz` **1,000,330,285 字节**、`opensearch-dashboards-3.1.0-linux-x64.tar.gz` **385,456,866 字节**
  （合计 **≈1.32 GiB**）。**上一版固化的上一代版本 SHA512 作废**：本文件**不再固化校验和**，改为"以现场 `.sha512` 为准"
  （本轮无法联网核实 3.1.0 的校验和，已在 §1.1 与 §8 第 1 条如实登记）。
- **安装包目录统一到 `/home/opensearch/`**（真机就是放在部署根下）：`scp` 目标由 `/tmp` 改为 `/home/opensearch/`，
  并把**跨用户/跨家目录拷贝**写成显式前置（新增 **§1.3**）——
  为什么 `lhim` 直接 `scp` 会 `Permission denied`（`/home/opensearch` 属主是专用账号、`useradd -m` 默认 0700）；
  **做法 A（与真机现状一致）**：`sudo usermod -aG opensearch lhim` + `sudo chmod 2775 /home/opensearch`（setgid 让新文件继承 `opensearch` 组）
  → 重登使组生效 → 直传；**并写明代价**（`lhim` 与 `opensearch` 组对该目录有写权限，属同一运维信任级；不接受就收到 `2750` 或用做法 B）；
  **做法 B（不动权限）**：先落 `/tmp`（仅中转）再 `sudo install -o opensearch -g opensearch -m 644`；
  并明确**不要** `sudo -u opensearch cp /home/lhim/…`（穿不过 0700 的家目录）。
  **解压后必须 `sudo chown -R opensearch:opensearch /home/opensearch/app`**（用 `lhim` 解压会让 `app/` 混入 `lhim` 属主 ⇒ 服务启动报权限错误）；
  **§3.1 加"已自行解压则跳过"的兼容说明**（用户现在就是已解压状态）；新增 **§1.6 占用与清理**（≈1.32 GiB；验收通过后 `.110` 可删、`.111` 留一份归档，并给删除命令与"想留原包做离线重装则保留"的一句交代）。
- **按 3.x（`docs/latest`）逐项重核，附录 B 新增第 27~34 条**（"官方 3.x 怎么说 → 我们现在怎么写"），其中**真改的四处**：
  1. **k-NN 引擎**：官方 3.x 文档里 NMSLIB 标为 legacy/"now deprecated"、`engine` 省略时**默认 `faiss`**、Faiss 的 `cosinesimil` 是 **2.19+** 且**会自动归一化向量（存储值 ≠ 输入值）**、另有需单独插件的 JVector ⇒ **§5.3 改为"默认用 `lucene`、`faiss` 可选并写明归一化副作用、3.x 新索引不要用 `nmslib`"**。
  2. **k-NN mapping 键名**：`space_type` **既可写字段层也可写 `method` 内**、`data_type` 默认 `float`、`mode` 默认 **`in_memory`**、`dimension` 合法区间 **[1, 16000]**、参数键名是 **`parameters`**（不是 `params`）、`m` 默认 16、`ef_construction` 默认 100 ⇒ **§5.2/§5.3 改为只写字段层 `space_type` + 显式 `data_type`，并把各项与官方默认值对齐/对照**。
  3. **k-NN 查询语法**：3.x 是 **`"knn": { "<字段名>": {...} }`**（字段名是 `knn` 下第一层），`filter` **只能配 `faiss`/`lucene`**，`k` 范围 [1, 10000] ⇒ **§5.5 补 3.x 语法说明**；并**如实登记一处不一致**：仓库适配层 `OpenSearchIndex.search()` 仍按 2.x 固定结构拼查询体，**因我们的字段名恰好叫 `vector` 而语义仍正确**，但上线前必须做"top-k 顺序与 local 一致"的实测（真要改适配层属应用改动，已登记 §8 第 20 条）。
  4. **快照请求体**：官方 Create Snapshot API 的请求体字段**只有** `indices`/`ignore_unavailable`/`include_global_state`/`partial`，**没有 `expand_wildcards`**（上一版脚本误加了它）⇒ **脚本移除该字段**，并在脚本注释与 §12.7 留档"为什么不能加回来"；`indices` 原生支持 `,` 列表与 `*` 通配（官方示例本身就用了通配 + 系统索引）。
- **3.x 复核后确认"未变"的项**：`opensearch-tar-install.sh` 仍存在且仍装 demo 证书/改 `config/opensearch.yml`；
  `OPENSEARCH_INITIAL_ADMIN_PASSWORD` 仍是 2.12+ 必需项、**口令四条要求未变**；`plugins.security.ssl.http.enabled`、
  transport 三个 `pem*_filepath`、`allow_unsafe_democertificates`、`allow_default_init_securityindex` **四个键都还在**；
  systemd 示例 **3.x 与 2.x 逐行相同**（且同样标注"非生产推荐、要 systemd 就用 RPM"）；
  Dashboards tar 页**仍只给三步、仍无 systemd 示例**；Dashboards 的 `requestHeadersWhitelist` 仍标 DEPRECATED、
  多租户与 workspace 仍互斥、`config/node.options` 默认仍 **4096**。
- **一处口径澄清（`jvm.options.d`）**：官方 Tar 页给的是**直接改 `config/jvm.options`**，页面**没有提** `jvm.options.d`；
  我们保留该做法但**改口径**为"**本项目的做法**（借 OpenSearch 自带 JVM 启动脚本会读 `jvm.options.d/` 的机制）"，
  并写明 **3.x 的 tar 包自带 JDK**（官方原文 "including an integrated Java Development Kit (JDK)" ⇒ **宿主不需要预装 Java**，`OPENSEARCH_JAVA_HOME=/home/opensearch/app/jdk`）。
- **保持不变**：集群名 `pm-os`、节点名 `os01`。
- **验证（六项自查，真实输出）**：① 全仓 `git grep` 两种历史路径写法 **0 命中**；② **上一代版本号（2.19.x）0 命中**；
  ③ 文档 ↔ **6 个资产**（含 3.x 引擎/查询语法/快照字段/Dashboards 项）逐项一致，并校验 6 个资产均 **UTF-8 无 BOM + LF** —— **全部通过**；
  ④ `bash -n deploy/opensearch/snapshot-backup.sh` **exit 0**；⑤ `node scripts/check-docs.mjs` **0 问题**；
  ⑥ 正文（附录 B 之前）**零 Docker 残影**。**本轮仍无任何应用代码变更**。

**★ docs-1.6 修订五（同日，权限落位写清，不新开版本号）：仓库资产落位对照表（属主/权限/`install` 命令 + 为什么 `cp` 会失败）+ 两条省事路径。**

- **真机卡点**：用 `lhim` 能把包 scp 进 `/home/opensearch`（父目录 `2775`、组可写），但**进不去 `/home/opensearch/config`**
  （该子目录 `750`，组只有 `r-x`）；`cp` 过去同样 `Permission denied`；**即使写进去，属主也是 `lhim`**，
  而服务以 `opensearch` 运行 ⇒ 读不了配置。
- **新增 §1.5 仓库资产落位对照表**（源 → 目标 → 属主:组 → 权限，覆盖 6 个资产）：
  `opensearch.yml.example`→`config/opensearch.yml`→再拷 `app/config/opensearch.yml`（`opensearch:opensearch` **640**）、
  `jvm.options.d/heap.options`→`config/jvm.options.d/`→再拷 `app/config/jvm.options.d/`（**640**）、
  `snapshot-backup.sh`→`config/`（**750**）、`opensearch.service`→`/etc/systemd/system/`（**`root:root` 644**）、
  `opensearch_dashboards.yml.example`→`dashboards/app/config/opensearch_dashboards.yml`（**640**）、
  `opensearch-dashboards.service`→`/etc/systemd/system/`（**`root:root` 644**）；
  **逐条给出可直接复制的 `sudo install -D -o <属主> -g <组> -m <权限> <源> <目标>`**（一条命令同时建目录/复制/定属主/定权限），
  而"再拷进 `app/config/`"那一步**用 `sudo -u opensearch cp`**（目标已存在，`cp` 覆盖内容并**保留 `opensearch` 属主**；
  若改用 `install`，源是 `lhim` 属主文件会把属主带成 `lhim`）。
- **新增 §1.5.1「为什么会卡 + 三条纪律」**：① 父目录 `2775` 与子目录 `750` 的差别**是故意的**（父目录开给运维搬包、子目录只给服务自己），
  且**不能**把子目录也改成组可写——安全插件拒绝"组/其他人可写"的配置、`data/` 被别账号写更危险；
  ② `cp` 默认按 `lhim` 身份创建文件 ⇒ 属主变 `lhim` ⇒ 服务读不了/写不了；
  ③ **禁止** `sudo -u opensearch cp /home/lhim/...`（`opensearch` 穿不过 `0700` 的 `/home/lhim`，必失败）——跨用户搬运只能 `sudo` 或先放两边都能读的位置。
- **新增 §1.5.2 落位核对 4 条**：`ls -l /home/opensearch/config/`、`ls -ld /home/opensearch/app/config`、
  `sudo systemd-analyze verify` 两个 unit（期望无输出）、
  **`find /home/opensearch -perm /022 -type f`（期望为空 —— 配置文件不得组/其他人可写）**。
- **新增 §1.5.3 两条省事路径**（用户反馈"权限太麻烦"）：**路线一（★推荐，不动权限）"以服务账号身份干活"**
  ——`sudo cp -r … /home/opensearch/` + `chown -R opensearch:opensearch` + `sudo -u opensearch -s` 进去后
  所有 `cp/mkdir/chmod` 都不需要 `sudo`，**完全不改权限、不削弱隔离**且比每条命令加 `sudo` 顺手；
  **路线二（可选捷径）"权限共享"**（★按用户真机反馈更正过一版）——目标是"能用终端工具把文件传进 `/home/opensearch` 及所有子目录"：
  `usermod -aG opensearch lhim` + **`find /home/opensearch -type d -exec chmod 2775 {} +`**（目录组可写 + setgid）
  + **`find /home/opensearch -type f -exec chmod 664 {} +`**（**文件也要给组写**）+ `find … -name '*.pem' -exec chmod 640 {} +`（私钥例外）
  + `umask 002`，并要求**断开终端工具重连**。
  **更正原因（已在文档里留档，免得改回去）**：① `chmod -R 2775` 一把梭会把 setgid 位与可执行位加到**文件**上（变 775），语义错；
  ② 更关键——**SFTP 覆盖已存在文件需要"文件本身可写"**（工具做的是 **open + truncate**，不是先删再建），
  只让目录可写，覆盖 `config/opensearch.yml` 这类文件照样失败。
  同时写明**三条底线**（① 配置不得组/其他人可写，给出**唯一回退点**：`chmod 640` 那两个 `opensearch.yml` +
  `find … -path '*opensearch-security*' -name '*.yml' -exec chmod 640 {} +`；并说明走了路线二后 `find -perm /022` 这条自检会命中、
  它此时是"你开了哪些文件"的清单而非体检判据；② **仍必须 root 的两处**：`/etc/systemd/system/*.service` 与 `systemctl`；
  ③ **建议保留 `data/` 例外**：`chmod -R 2750 /home/opensearch/data`，坚持全开则风险自负）
  与**不美化的代价**（等于把服务目录写权限交给 `lhim`，**一次手滑尤其批量删除就能毁掉数据**，
  把"服务账号自包含"降级为"同一运维信任级"，因此**列为可选捷径、非默认**）；
  并给出**更省事的替代**：若终端工具支持**以 root 建 SFTP 会话**，则上述 `chmod` 全都不需要（取决于是否允许 root 登录，交由用户决定）。
- **权限统一到 640/750**：文档与资产里原先散落的 `chmod 644`（配置文件）改为 **`chmod 640`**；
  `snapshot-backup.sh` 的 `755` 改为 **`750`**（组/其他人只读、不可执行）；systemd unit 保持 `root:root 644`。
- **交叉引用**：§3.3（接入配置）与 §3.4（权限收口）都加了指向 **§1.5** 的说明，避免两处各说一套。
- **同一轮补齐的 7 个"文件落位"缺口**（用户上机时正是反复撞在这类问题上）：
  1. **§12.2 真错修正**：原来在服务器上写 `deploy/opensearch/...` **仓库相对路径**直拷（服务器上没这个路径），
     且没有先建 `dashboards/app/config` ⇒ 改为"**按 §1.5 表落位 + `sudo install -D`（自动建目录）**"，
     并明确"**本节不再另立一套说法**"，消除与 §1.5 的两套口径。
  2. **`dashboards/app/` 属主**：把"**以谁解压就归谁**"提到显眼位置——解压后统一 `sudo chown -R opensearch:opensearch /home/opensearch/dashboards`，
     并给核对命令（`ls -ld dashboards dashboards/app` + `sudo -u opensearch ls …/bin/opensearch-dashboards`）。
  3. **`backup/fs-repo` 进落位表（表二）**：与 `data/` 同类（**服务要写、运维不该写**），属主 `opensearch:opensearch` / `750`，
     并说明"快照是唯一恢复来源，被手工改坏等于没有备份"。
  4. **`snapshot-backup.env`（可选覆盖配置）**：落位行 + **`600`** + 属主 `opensearch`；
     并写明**口令推荐放 `/etc/opensearch-backup.pass`（`root:root` `600`），两处只留一处**（脚本读法顺序也已注明）。
  5. **`app/plugins/opensearch-security/tools/*.sh` 可执行位**：进表（`750`，必须有 `x`）+ 核对命令
     （`ls -l …/tools/*.sh` 期望 `-rwxr-x---`，缺 `x` 就 `chmod 750`），否则 `hash.sh`/`securityadmin.sh` 跑不了。
  6. **§7.3 升级段补"属主与权限"列**：证书 / `opensearch-security/` / keystore 复制后**显式 chown+chmod**
     （`*.pem` 与 `opensearch-security/*.yml` = `640`、`keystore` = `600`、`tools/*.sh` = `750`），
     并点明"**升级后最常见的 644/640 事故就在这里**"；步骤编号顺延为 ⑥→⑨，回滚文案同步改为"⑦⑧⑨ 的反操作"。
  7. **`/etc` 下两处也进表**：`/etc/profile.d/lhim-umask.sh`（仅路线二需要，`root:root` `644`）与
     `/etc/opensearch-backup.pass`（`600`），避免读者以为"只有 `/home/opensearch` 下要管权限"。
- **给"看不懂权限"的读者的最小解释（§1.5.3 末尾）**：**"往目录里新建/拖入文件 ⇒ 看目录有没有 `w`；
  覆盖已有文件 ⇒ 还要看那个文件有没有 `w`"**，并配对照表（父目录 `2775` 能往里拖 ✅／子目录 `750` 不能拖 ❌／
  覆盖 `640` 的文件需目录与文件都有 `w` ❌ ⇒ 这正是路线二必须把文件也设 `664` 的原因／以 `opensearch` 身份则都行 ✅）。
  另把 §1.5.2 的核对从 4 条扩到 **7 条**（新增 `tools/*.sh` 的 `x` 位、`backup/fs-repo` 属主、口令与覆盖文件落位），
  并在附录 B 增第 35 条（资产落位与权限约定：官方只要求"自己保证正确"，本方案给出唯一口径）。
- **收口补的 4 条（本轮到此为止，不再扩大范围）**：
  1. **（真缺陷）cron 落位与口令可读性 → 新增 §7.2.1**：明确"**cron 用户 / 口令文件属主:权限 / 脚本读法顺序**"三者必须自洽，
     给出二选一**定稿口径**（**A＝推荐**：`root` 的 crontab（`sudo crontab -e`）+ `/etc/opensearch-backup.pass` `root:root 600`；
     B：`opensearch` 的 crontab + 口令文件改 `opensearch:opensearch 600`），并写明**配错的现象是"备份每天静默失败"**
     与验证办法（`sudo crontab -l`、`ls -l` 口令文件、**以 cron 用户身份手工跑一次 `… status`**，以及看 `journalctl -u crond` 或 `/var/log/cron`）。
     脚本内的 cron 提示与 usage 注释也同步改成"写进 **root 的 crontab**"并解释为什么。
  2. **`app/config/opensearch.keystore` 进 §1.5 表二**（**首次安装由 demo 脚本生成**）：`opensearch:opensearch` / **`600`** + 核对命令，
     并注明"升级时也要一起带过去并重设 600"。
  3. **`opensearch-security/` 目录本身**补进表二（**目录 `750`**／里面 `*.yml` `640`）+ `ls -ld` 核对，
     并说明"目录若被开成组可写 = 谁都能塞一份 `internal_users.yml`"。
  4. **日志与磁盘**：表二补 `/home/opensearch/logs/*.log` 一行（文件 `640`／目录 `750`）+ **logrotate 建议**，
     给出最小可用配置（`/etc/logrotate.d/opensearch`，含 `copytruncate` 与 `su opensearch opensearch`）与 `logrotate -d` 演练命令，
     并写明"平台方若有统一采集/轮转则以平台方为准"，与 §7.5「磁盘满 / 索引变只读」排障条目**双向交叉引用**
     （§7.5 那条现在第一步就是 `du -sh /home/opensearch/logs`）。
     另在表二补 **`backup/dist/`（仅 `.111`，归档安装包）** 一行的属主建议（`lhim:opensearch` 或 `root:root` / `755`）。
  于是 **§1.5.2 的核对从 7 条扩到 9 条**（新增 keystore 与安全目录、日志，以及 **cron 自洽性**一条）。
- **验证（六项自查，真实输出）**：① 全仓 `git grep` 两种历史路径写法 **0 命中**；② 上一代版本号（2.19.x）**0 命中**；
  ③ 文档 ↔ **6 个资产**逐项一致，并**新增 22 项落位/权限断言**（含 6 个资产的目标路径、640/750、`root:root 644`、
  `install` 命令、三条纪律、4 条核对命令、两条路线与代价、交叉引用）—— **全部通过**；
  ④ `bash -n deploy/opensearch/snapshot-backup.sh` **exit 0**；⑤ `node scripts/check-docs.mjs` **0 问题**；
  ⑥ 正文（附录 B 之前）**零 Docker 残影**。**本轮仍无任何应用代码变更**。

**★ docs-1.6 修订六（同日，不新开版本号）：主线去分支，按真机现状写成唯一路径。**

- **删除"校验"整块**（主线零命中，grep 自证）：`sha512sum -c`、`.sha512` 文件说明、Windows `Get-FileHash`、
  以及"校验和文件"表行**全部移出主线**；官方 URL 口径只在 **附录 C 第 16 条**留档，且**明确写"本次部署不做校验步骤"**、不再指向任何主线步骤。
- **删除"过程性/搬运"叙述**（主线零命中）：浏览器下载 → `/home/lhim/software` → 复制到 `/home/opensearch` 这条链路、
  `scp`、跨用户/跨家目录拷贝、`/tmp` 中转、`install -D -o/-g/-m` 与 `chown` 那一堆"怎么把包搬进去"的内容**全部删除**；
  连带删除原 §1.3（传到两台机器/做法 A、B）、§1.4（服务器侧再校验）、§1.6（占用与清理）、§3.1（解包）与相关安装包路径说明。
  主线现在从**现状**开始："**两个安装包已在 `/home/opensearch/`，`app/` 已解压完成**"（写在 §1 的第一句事实里）。
- **保留并压缩**：仓库 6 个资产的落位表仍在（§2.2），但**删掉"为什么会卡 / `cp` 会变属主 / 禁止 `sudo -u opensearch cp`"那类解释段**，
  只留「目标路径 + 属主:组 + 权限 + 状态 + 一条定权命令组（§2.3）」；权限共享那节只留**命令与结果**，代价压缩成一句。
- **权限改为唯一写法**（本机采用权限共享，用户已明确接受）：`find -type d -exec chmod 2775` / `-type f ... 664` /
  `*.pem ... 640` / `umask 002` / **断连重连**；**删除**"路线一/路线二""做法 A/B""`data/` 建议收紧"等并列说法
  （「以服务账号身份干活」与「收紧 `data/`」移到**附录 B 变更项**）。
- **安全模式唯一**：**HTTP + basic auth**（`plugins.security.ssl.http.enabled: false`）；自签 TLS 移到附录 B。
- **Dashboards 账号用 `admin`**；专用只读账号移到附录 B。
- **备份 cron 唯一口径**：`root` 的 crontab + `/etc/opensearch-backup.pass`（`root:root 600`）；**删除 B 方案**。
- **logrotate 本机自建**（保留唯一那份配置与 `logrotate -d` 演练）；"平台方统一采集"移到附录 B。
- **防火墙以 firewalld 为主线**（唯一命令组）；iptables 等价命令**只作同一代码块内的注释**，不构成分支段落。
- **每步状态标注**：（当前状态：已完成）/（待执行）/（将来执行）/（说明）/（结论）/（排障用）。
- **章节重排为一条路**：现状(§1) → 权限与落位(§2) → 宿主准备(§3) → 安装(§4) → systemd 验收(§5) → 索引与检索(§6) →
  Dashboards(§7) → 运维·含快照/cron/防火墙(§8) → AI 接入(§9) → 未确认项(§10) → 附录 A（3 节点）/
  **附录 B（变更项，原"将来加固"内容）** / **附录 C（官方逐条核对 35 条）** → 变更记录(§11)。
- **§10 未确认项只留真正待定的 11 条**（磁盘类型与容量、NTP 源、快照保留期、现网切片数、元数据排期、平台降维、
  AI 所在机器与 `-Xmx`、监控栈、`.111` 免密 ssh、Dashboards 系统索引实际名字、适配层 kNN 查询体）；
  **删掉已定死的项**（内网 HTTP、只读账号、cron 装谁、防火墙实现、是否需要 Dashboards 等）。
- **规模变化**：文档 **2261 行 → 1733 行**；附录 C 的 **35 条官方对照完整保留**（并逐条把引用改到新章节号）。
- **验证（六项自查，真实输出）**：① 主线分叉关键词 **26 个词全部 0 命中**；
  ② 文档 ↔ **6 个资产**逐项一致 + 按真机现状的描述（`app/` 已解压、`dashboards/` 尚未创建、两个包字节数）—— **全部通过**；
  ③ `bash -n deploy/opensearch/snapshot-backup.sh` **exit 0**；④ `node scripts/check-docs.mjs` **0 问题**；
  ⑤ 主线**零 Docker 残影、零 `sha512`/校验和、零 `scp`//`tmp` 叙述**，全仓上一代版本号（2.19.x）与两种旧路径 **0 命中**；
  ⑥ 全篇 **§N.M 引用零悬空**。**本轮仍无任何应用代码变更**。

**★ docs-1.6 修订七（同日，不新开版本号）：按"先收暴露面、再起服务"调顺序 + 去强调词。**

用户对上一轮报告里列的 5 点逐条做了决定，本轮全部落实：

1. **§2.1/§2.2 的权限衔接**（目录 `2775` 管"能不能放"，配置 `640` 管"最终权限"）——按用户决定保留该处理，
   并把衔接说明**写明确**：**要"覆盖"一个已存在的配置文件时，在终端工具里【先删除、再上传】**
   （目录组可写 ⇒ 有权删；删除只需要目录的 `w`，不需要文件本身的 `w`），随后重跑 §2.3 第 ① 步收回 `640`；
   并加一句指路：更省事的做法见 **附录 B.2「以服务账号干活」**。
2. **`snapshot-backup.env` 保留**（"用不到就别建"是事实陈述，不是分支）。
3. **去强调词**：§4.4 标题由"安全模式（**本机唯一写法**：HTTP + basic auth）"改为"安全模式（HTTP + basic auth）"；
   正文里"唯一写法 / 唯一口径 / 唯一路径 / 唯一一套"等**形容词全部去除**（靠内容本身表达）；
   §2 标题改为"权限模型与资产落位（**照抄即可**）"。
4. **§5.4 单节点故障演练保留在主线、按"必做"**（新装无数据，停机成本为零；它是验证"重启能自愈"的手段）。
5. **防火墙顺序倒挂修正**：**从运维章末提前到 §3.5（宿主准备内）**，即"**先收暴露面，再起服务**"；
   §3.7 跨机可达加了前提说明并引用 §3.5；§3.8 自检新增两条（`firewall-cmd --state`、`--list-rich-rules`）
   与一条 `ss -lntp | grep 9200/9300/9600/5601`（此时应无任何监听）；原 §3.5~§3.7 顺延为 §3.6~§3.8；
   正文所有 `§8.6` 引用改指 `§3.5`。
6. **附录 B 新增 B.2「以服务账号干活（不动任何权限，落位最省事）」**（含"两个 unit 仍必须 root 落位"与
   "`cp` 保留源权限位 ⇒ 补 `chmod 640`"两条必记项）；原 B.2~B.6 顺延为 **B.3~B.7**，相关引用同步改号。

- **验证（六项自查，真实输出）**：① 主线分叉关键词 26 个词 **0 命中**；
  ② 文档 ↔ 6 个资产 + 按真机现状的描述 —— **全部通过**；③ `bash -n` **exit 0**；④ `check-docs` **0 问题**；
  ⑤ 主线零 Docker / 零 `sha512`+校验和 / 零 `scp`+`/tmp`；全仓上一代版本号与两种旧路径 **0 命中**；
  ⑥ 全篇 **§N.M 与 §N 引用零悬空**。**本轮仍无任何应用代码变更**。

**★ docs-1.6 修订八（同日，不新开版本号）：修一条范围写错的命令（上机真故障）。**

- **现象**：`systemctl start opensearch` 连续失败，`journalctl -u opensearch` 报
  `Control process exited, code=exited, status=203/EXEC`，**重启计数已到 15**，且 `logs/` 里什么都没有。
- **根因（文档的错，不是用户操作错）**：`status=203/EXEC` 是 systemd **exec 阶段**失败 ⇒ 应用根本没被启动，所以应用日志必然为空。
  触发点是 §2.1 原文那条 **无范围限制** 的 `sudo find /home/opensearch -type f -exec chmod 664 {} +`：
  它**递归抹掉了程序目录的执行位** —— `app/bin/opensearch`、`app/jdk/bin/*`（自带 JDK）、
  `app/jdk/lib/jspawnhelper`、`app/plugins/**/tools/*.sh` 全部失去 `x`，JVM 与启动脚本无法执行。
- **改动（三处 + 四处顺带）**：
  1. **§2.1 权限命令改为"只作用于运行期目录"**（`config`/`data`/`logs`/`backup`），
     并在节首用醒目块**明确禁止**："**不要对 `app/`（程序目录）或 `dashboards/app/` 套用 `chmod 664`** ——
     会抹掉 `bin/`、`jdk/bin/`、`jspawnhelper`、`tools/*.sh` 的执行位，导致 systemd 报 `status=203/EXEC`"；
     并给出 `app/` 的正确权限对照与"自查小技巧"（跑完 §2.1 后确认 `bin/opensearch`、`jdk/bin/java` 仍是 `-rwxr-x---`）。
  2. **新增 §4.5「程序目录可执行位恢复」**：三条 `chmod 750`（`app/bin`+`app/jdk/bin`、`jspawnhelper`、`app/plugins` 下的 `*.sh`）
     → `daemon-reload` + `restart` → 四条 `ls -l` 复核；并给"拿不准时从 tar 包重新解压程序目录"的更稳替代（含"必须把我们的配置再拷回去"的提醒）。
  3. **§8.5 新增 `status=203/EXEC` 排障条目**：写明含义（**exec 阶段失败 ⇒ 应用日志为空，别在 `logs/` 里找**）、
     四处日志（`systemctl status -l`、`systemctl cat`、**`sudo -u opensearch /home/opensearch/app/bin/opensearch` 手工执行看真实原因**、
     `journalctl -k`/`ausearch`/`getenforce`）、四类原因与判据（① 执行位被抹掉（**本项目曾发生**）② `/home` 带 `noexec`
     ③ 路径/属主导致服务账号穿不过去 ④ SELinux/kysec 拒绝 exec）。
  4. 顺带：**§2.5 核对新增** `ls -l /home/opensearch/app/bin/opensearch`（期望带 `x`）；
     **§7.1 加同款红线**（不要对 `dashboards/app/` 套 `chmod 664`）；
     **附录 B.1 的递归 `find` 限定到运行期目录**并加"不要对 app/ 递归 chmod"的注释；
     资产侧：`opensearch.yml.example` 顶部加"权限红线"注释、`opensearch.service` 删掉已废弃的 `chmod 711 /home/lhim` 历史注释、
     `opensearch_dashboards.yml.example` 示例权限 `644` → `640`。
- **全篇"递归 chmod"范围核对**：文档里仅剩 6 处带范围限制的 `find … chmod`，全部限定在
  `config/data/logs/backup`、`app/bin`+`app/jdk/bin`（恢复用）、`app/plugins` 下的 `*.sh`（恢复用）、
  `app-<新版本>/config`（升级用）；唯一的 `chmod -R` 是附录 B.3 的 `chmod -R 2750 /home/opensearch/data`（只此一个目录，已注明）。
- **验证（六项自查，真实输出）**：① 主线分叉关键词 26 词 **0 命中**；② 文档 ↔ 6 个资产 + 按真机现状的描述 **全部通过**
  （`/tmp` 现仅出现在 §4.5 的"重新解压"做法里，共 2 处，已按白名单核对）；③ `bash -n` **exit 0**；④ `check-docs` **0 问题**；
  ⑤ 主线零 Docker 残影、零 `sha512`+校验和、零 `scp`；全仓上一代版本号与旧路径 **0 命中**；⑥ 全篇 **§N.M 与 §N 引用零悬空**。
  **本轮仍无任何应用代码变更**。

**★ docs-1.6 修订十（同日，不新开版本号）：补 Dashboards 侧的同源漏洞（`status=126`）。**

- **现象（真机）**：`opensearch-dashboards.service` 启动失败，journald 报
  `bin/use_node: cannot execute: Permission denied` → `Main process exited, code=exited, status=126/n/a`，**重启计数 22**。
- **根因（与修订八同源）**：之前那次**全量 `chmod 664` 也波及了 `dashboards/` 树**，而手册只给了 OpenSearch `app/` 的执行位恢复
  （步骤 4 后的恢复块 / 参考 B 的 203 条目），**没有 Dashboards 的恢复块**，也没把 `status=126` 这个签名写进排障表。
- **三处补充**：
  1. **步骤 17 新增「恢复块 A · Dashboards 程序树执行位恢复」**（与 OpenSearch 的恢复块同格式）：
     `chmod 750` 三条覆盖 `dashboards/app/bin`、`dashboards/app/node/bin`、`dashboards/app` 下 `*.sh`
     → 核对 `ls -l …/bin/use_node …/node/bin/node`（期望 `-rwxr-x---`）
     → **`systemctl reset-failed opensearch-dashboards` + `restart`**（先 reset-failed 清掉重启计数，否则可能卡在 start-limit）；并给期望输出/判据/失败怎么办。
  2. **排障表新增两行**：`status=126/n/a`（含 `bin/use_node: cannot execute: Permission denied`）与 `status=203/EXEC`（原文已有，本轮改写为覆盖两个服务的统一条目），
     写明 **exec 阶段失败 ⇒ 应用日志为空**、四处取证（`status -l`、`cat`、**以服务账号手工执行**、`getenforce`/`ausearch`/`journalctl -k`）与**四类原因**，
     并注明"**`126` 与 `203` 都是权限位问题，修法一致**"。
  3. **步骤 4 权限红线扩写**：`chmod 664` **只允许作用于 `config`/`data`/`logs`/`backup`**；
     **`app/` 与 `dashboards/app/` 两棵程序树都不得递归**；并给出**一次核对两棵树的判据**：
     `ls -l /home/opensearch/app/bin/opensearch /home/opensearch/app/jdk/bin/java /home/opensearch/dashboards/app/bin/use_node /home/opensearch/dashboards/app/node/bin/node`
     （**四个都必须带 `x`**，只要一条不带就按对应恢复块修）。
- **验证（自查真实输出）**：① 主线记录性词 **0 命中**；② 主线分叉关键词 **0 命中**；
  ③ **20 步四件套齐全 20/20**，均有耗时估计；④ 文档 ↔ 6 个资产 **全部通过**（含新增的 Dashboards 恢复块与 126/203 条目、两棵树四文件判据）；
  ⑤ `bash -n` **exit 0**；⑥ `check-docs` **0 问题**；⑦ 主线零 Docker / 零 `sha512`+校验和 / 零 `scp`；⑧ **§ 引用零悬空**。
  **本轮仍无任何应用代码变更**。

**★ docs-1.6 修订九（同日，不新开版本号）：由"部署记录"改写为傻瓜式部署手册。**

用户定位性意见：**"这个文档是部署文档，不是部署记录，我要能够傻瓜式的按照步骤就能部署的。"**
即：任何人拿到一台新机器 + 安装包，照着 1→N 就能一路部署成功，而不是"记录某台机器已经做到哪一步"。

- **一、去掉"部署记录"的一切痕迹（主线内）**：
  ① **删除全部状态标注**（`（当前状态：已完成）`/`（待执行）`/`（当前状态）`/`（说明）`/`（结论）` 等），主线 grep **0 命中**；
  ② **"现状描述"改造为前置条件**：新增 **§1 前置条件（开始前必须具备）**，6 条各给"怎么达成"的命令 ——
  机器/架构/内存/磁盘/Docker 检查、**专用账号 `opensearch` 从零建立**（`useradd -m -d /home/opensearch -s /bin/bash` + `passwd -l` + `chown` + `usermod -aG opensearch lhim`）、
  目录结构建立、两个安装包位置、资产（`$ASSETS`）位置、端口与跨机可达；并逐条给出**期望输出 / 完成判据 / 失败怎么办**；
  ③ **"解压 tarball 到 `app/`"恢复为正式步骤**（步骤 3：`sudo -u opensearch tar -zxf …` → `mv … app` → `chown -R` + 期望输出），**新机器可从零照做**；
  ④ **删除主线回溯性文字**（"本项目已实际踩过这个坑"、"用户真机现状"、"（本次部署不做校验）"等），只保留在附录与变更记录里。
- **二、把主线做成"傻瓜式"（每步四件套）**：**20 步全部统一为**
  `① 执行（可直接复制的命令块）` → `② 期望输出（逐字给出 `"status" : "green"`、`-rwxr-x---` 等）` → `③ ✅ 完成判据` → `④ ✗ 失败了怎么办`（指向 §4.5 或参考 B · 常见故障的具体条目），
  **每步带耗时估计**（如"约 1 分钟""首次约 30~90 秒"）；**每步只依赖它前面的步骤**；
  顶部新增 **"怎么用这份文档"（3 条）** 与 **总步骤清单（可勾选，20 步 + 耗时）**；
  危险动作（递归 `chmod`、防火墙、停机演练）在命令块**紧邻处**加 🔴 警告。
- **三、章节重排（一条路走到底）**：
  `§1 前置条件` → `步骤 1..20`（核对 → 建账号 → 解压 → 权限 → 内核/资源 → swap → `/home` → 防火墙 → 时间 → 落位 → 官方脚本 → 接配置 → 启动 → 验收 → 重启与演练 → 建索引 → Dashboards → 快照与 cron → AI 接入 → 第二台）
  → `运维速查` → `参考 B · 运维与排障`（原运维章，含 9.5 常见故障与 203/EXEC 条目）→ `参考 C · 未确认项`
  → `附录 A`（3 节点）`附录 B`（变更项）`附录 C`（官方 35 条）`附录 D`（结论与前提）`附录 E`（索引与检索设计）→ `变更记录`。
- **四、保留不动**：附录 A / 附录 B / 附录 C（35 条）/ 变更记录 / 常见故障排障表 / 运维速查 —— 均为参考与排障，主线**不依赖**它们也能走完。
- **验证（自查真实输出）**：① 主线记录性词（已完成/待执行/当前状态/已解压完成/已实际踩过/用户真机现状）**全部 0 命中**；
  ② 主线分叉关键词 **0 命中**；③ **20 步四件套齐全 20/20**（脚本逐步骤核对 ①②③④），且每步都有耗时估计、顶部有"怎么用"与清单；
  ④ 文档 ↔ 6 个资产逐项一致（含落位表 6 条目标路径、版本 3.1.0、包字节数、`cluster.name`/`node.name`/`http.port`、REST TLS 关、heap 8g、索引参数、系统索引、cron 装 root、chmod 范围、§4.5、203/EXEC、解压步骤、账号建立命令）；
  ⑤ `bash -n` **exit 0**；⑥ `check-docs` **0 问题**；⑦ 主线零 Docker、零 `sha512`/校验和、零 `scp`（主线 `/tmp` 仅出现在解压做法里）；
  ⑧ **§ 引用零悬空**。**本轮仍无任何应用代码变更**。

---

### ai-1.2.0 — 接入 OpenSearch 向量后端 + P0 模型调用参数与效率优化（AI 服务，2026-09-23）

- **需求来源（两条，都不是"想做就做"）**：
  ① **接入 OpenSearch，提高检索规模与 HA 前提**——《AI模型调用与任务队列评估》给出的量化触发点：进程内 `local`
  在 **≈4,000 切片**时给每次提问 **+1s**、15,000 切片 **+3.8s**，且 `local` 是**进程内状态 ⇒ AI 服务必须单实例**；
  "需要第 2 个 AI 实例做无中断检索"这一刻，`local` 立刻不成立。部署侧的落地文档见
  [`docs/OpenSearch部署与接入.md`](docs/OpenSearch部署与接入.md)（单节点 `.110` 生产 / `.111` 冷备演练，`docs-1.6`）。
  ② **P0 五项**（同一份评估文档）：超时对齐、重排降配、向量化并发化或前移、队列满**诚实失败**、每模型信号量。
- **改动四块**：
  - **① OpenSearch 接入（`VEC_BACKEND=local|opensearch` 可切换）**：传输层用**原生 REST**（HttpClient + Jackson），
    **不引入 OpenSearch Java Client**（本轮 `pom.xml` 唯一新增依赖是 `spring-boot-starter-actuator`，用途见第 ③ 块）；
    索引**自建**（3.x 写法：`knn_vector` **4096** 维 / `space_type: cosinesimil`（只写字段层）/ `engine: lucene` /
    HNSW `m=16`·`ef_construction=100` / **1 主分片 0 副本** / `refresh_interval: 1s`），
    另有 **6 个 keyword 元数据字段**（`attachment_id`/`project_id`/`phase_code`/`security_level`/`doc_type`/`source`）
    与 `created_at`(date)；`_bulk` **幂等**（`_id = chunk_key`，重写不翻倍 ⇒ 可中断续跑）；kNN 带**作用域硬 filter**
    （`doc_ids`/`attachmentIds`/`projectIds` **在召回前**收窄，元数据缺失 = 越界，不做通配）；
    `POST /admin/reindex` **全量重建**（`?docIds=` 局部 / `?force=` 全重写，`GET /admin/reindex/{jobId}` 给
    `processed_docs`/`total_docs`/`failed_docs`/`skipped_docs`/`written_chunks`/`eta_seconds`/`percent`，
    `POST …/{jobId}/cancel` 协作式取消）；集群不可达**不回退**（HTTP **503 + "向量后端不可用"**，不退回 `local`、
    不退回关键词检索）；`/health?with_vec=true` 的 `vec.ok` 取**集群真实探活**并另给 `upstream_ok`。
  - **② P0 七条**：分级超时（chat **150** / embed **30** / rerank **20** / ocr **600**，调用方预算 `AI_CALLER_TIMEOUT=180`，
    `StartupDiagnostics` **启动校验超时链**并逐条打印结论）+ 修 `LlmClient` **忽略入参**（原先无论传什么都用同一个超时）
    + **每模型信号量**（chat 4 / OCR 12 / embed 8 / rerank 2；交互式等 permit **1.5s**，批量 **60s**）+ **幂等重试退避**
    （只重试 OCR/embedding/检索；1s → 4s + 抖动 0~250ms；chat 永不重试）+ **向量化前移**（新增 `DocIndexer`：
    从"问答请求线程里按 32 条**串行**惰性补算"改为**解析入库时就完成**，批 **32** / 并发 **8** / 共享 embed 信号量；
    查询侧仍在补算会记 `ai.vector.lazy_backfill`，正常应为 0）+ **OCR 并发语义修正**（原 `min(12, ceil(页数/8))`
    对 8 页文档恒为 1 ⇒ 等于没并发；改为**共享 12 的池 + 动态批页** `min(页数, ceil(页数/在飞上限))`）+
    **队列满诚实失败**（429 + 任务标 `FAILED` + 清 `work/tmp`，**不再出现"永久 QUEUED"与残留半成品**）。
  - **③ 指标（P0-6）**：`spring-boot-starter-actuator` + micrometer（**只用进程内 `SimpleMeterRegistry`**，不加端口、
    不接外部中间件）——`ai.model.requests`/`latency`(P50/P95/P99)/`inflight`/`queue.depth`/`rejected`/`retries`、
    `ai.upload.queue.depth`/`rejected`、`ai.retrieval.rerank.pairs`、`ai.vector.embedded`/`indexed`/`lazy_backfill`、
    `ai.retrieval.scope.filtered`、`ai.opensearch.retries`；`/health?with_metrics=true` 给"四模型 × 5 项 + 队列 +
    重建状态"的聚合视图。**如实登记一处取舍**：评估文档 §7 曾把 actuator/micrometer 列为"⏸ 推迟（零新增依赖取向优先）"，
    本轮按 P0-6 的明确要求**推翻该推迟**（代价：多 2 个 jar）。
  - **④ 召回档位 + top-k 一致性比对工具**：`RETRIEVAL_RECALL_MODE=baseline`(默认 **50**) / `low`(**25**，启动打 WARN
    说明已降配) / `custom`——**默认未改**，改默认前必须用 `eval/smoke-30.json` 跑降配前后对比；
    新增 `com.pmgt.ai.tools.TopKCompareTool`（在 `src/test/java`、**不带 `@Test` ⇒ 不进 `mvn test`**）：
    同一批切片 + 同一组 query 分别跑 `local` 与 `opensearch`，打印两边 top-k 的 **重合率**、top-1 一致数与耗时
    （口径：**相似度数值不必逐位相等，要求一致的是排序/集合**）。
- **刻意偏差与已对齐项（如实登记，不是笔误）**：
  ① **唯一的刻意偏差**：kNN 的 **`k` 用"生效召回数"**（baseline 50 / `low` 模式 25）而**不是** `RETRIEVAL_TOP_K`——
  若拿 `TOP_K=5` 去做 kNN 候选数，精排就只剩 5 个候选、**等于废掉精排**；
  ② **原与手册不一致、已在 `docs-1.7 修订十二` 对齐（现不再构成偏差）**：`ef_construction = 100`
  （HNSW 官方默认，够用且建索引更快）与 `refresh_interval = 1s`（OpenSearch 默认，为了"灌完即可查"）——
  原先手册 步骤 16 / 附录 E 的手工示例写的是 `128` 与 `-1`，照它建出来的索引与代码**参数不一致且因
  `ensureIndexOnce` 只在 404 时才 `PUT`、已存在不动而永远不会被自动纠正**；现已把手册两处改成与
  `OpenSearchIndex.indexDefinition()` **逐字一致**，并写明"以本节参数为准；建错了要 `DELETE` 再重建"。
  ⇒ 步骤 19 保留了"手工建索引与代码自建**只能选一种**、参数必须一致、索引已存在**不会被改写**"这条运维红线。
- **未验证清单（如实登记）**：① **未对真集群（`10.254.212.110:9200`）跑过建索引 / `_bulk` / kNN 查询**
  （开发机无法访问内网）⇒ 步骤 19 ①-1/①-3/①-4 必须在真机上执行一次；② **top-k 一致性比对工具未真跑**；
  ③ **P1-3（`/chat` 请求级 `doc_ids` 一路接到 `Tools`/`QaService`）未做**：本轮只把"模型给的 `doc_id`"下推成硬 filter，
  请求级 `doc_ids` 的端到端串联需要动 `ToolAgent`/`QaService` 签名，不在 P0 范围；④ 召回降配**只提供档位、未改默认、未跑评测**；
  ⑤ **hybrid（BM25 + kNN 融合）未启用**（默认 false：两路量纲不同，且没有评测基线）；⑥ **OCR 600s 超出调用方 180s
  预算是有意例外**（批量链路、不占问答槽位）；⑦ 队列满的诚实失败**只做了服务层验证**（单测覆盖 429 + FAILED +
  临时文件清理），未在真机压测下验证端到端表现。
- **验证**：`mvn -o test` ⇒ **Tests run: 180, Failures: 0, Errors: 0, Skipped: 0 / BUILD SUCCESS**
  （新增 `OpenSearchIndexTest`、`DocIndexerReindexTest`、`EmbedBatcherTest`、`RetrievalBackendParityTest`、
  `ModelRegistryTest`、`LlmClientTimeoutTest`、`OcrQueueConcurrencyTest`、`UploadTaskQueueFullTest` 等）；
  `ai-backend/README.md` 同步更新（接口表、指标读法、重建索引、比对工具、运维边界）；
  `ai-backend/.env.example` 同步新增 `VEC_BACKEND`/`OPENSEARCH_*` 与并发/超时/重试键（口令留空）。
- **发布包与镜像**：`dist/pm-ai-release-v1.2.0/`（`pm.sh` + `ai/{docker-compose.yml,.env.example,服务器部署步骤-ai.txt,
  releases/pm-ai-images-aarch64-v1.2.0.tar.gz}`）；镜像 **aarch64**（沿用既有 AI 发布线）。
  ⚠️ **架构待确认**：若应用服务器 `10.254.208.86/87` 的 `uname -m` 是 `x86_64`，需按 **amd64** 重出一次
  （`scripts/make-release.ps1 v1.2.0 -Project ai` 加对应平台参数即可，一条命令）。
- **文档同步**：`docs/OpenSearch部署与接入.md`（**步骤 19 写实**：5 步固定顺序 + 不静默降级 503 + 建索引两种方式的取舍 +
  只接一台的风险提示；**参考 C** 把向量后端选型与 `.110` 生产/`.111` 冷备落到"已定死"，第 3/4/6/7/10 条按现状改写；
  顺带修掉 8 处失效的步骤引用与 2 处过期表述，见该文档 `变更记录` 的 `docs-1.7` 行）。
  **`docs-1.7 修订十二` 收掉最后一处分叉**：步骤 16 与 附录 E 的手工建索引参数改为与代码一致
  （`ef_construction` 128→**100**、`refresh_interval` `-1`→**`1s`**，并加"以本节参数为准；索引一旦存在不会被服务改写，
  建错了要 `DELETE /pm-ai-chunks` 再重建"），步骤 19 ①-1 的取舍说明随之简化；附录 C 第 28 条由"刻意偏差"改为"已完全对齐"。

---

### docs-1.8 — 全链路 RAG 完整性评估：五环节现状 / 主流对照 / 缺口清单 / 技术栈评判（2026-09-23，**只评估、只写文档**）

- **起因（用户原话）**："我想先评估一下，整个流程，解析，清洗，切分，召回，生成。流程是否完善，企业主流的流程，当前项目是否有缺失，技术栈是否合理？先评估完再研究如何完善。"
  ⇒ 交付物是**一份评估文档**，`ai-backend/**`、`backend/**`、`frontend/**`、`scripts/**`、`deploy/**` **一行未动**。
- **新增** [`docs/RAG流程完整性评估.md`](docs/RAG流程完整性评估.md)（§1~§7 + 附"证据清单"），结构与要点：
  1. **§1 结论摘要**：五环节评级 —— **解析 B**（PDF 双路 + 版面块 + 页级溯源扎实，但只吃 PDF 与 7 种图片、混合型 PDF 不逐页回退、无解析质量抽检）；
     **清洗 D（无独立清洗阶段）**；**切分 C**（500 字、不跨页、无重叠、无父子块、无结构感知）；
     **召回 B-**（双路 + 硬作用域下推 + cross-encoder 精排齐全，但请求级 `doc_ids` 未下推、OpenSearch 路径每次检索全量 `_bulk`）；
     **生成 B**（提示词六条铁律 + 结构化引用 + 拒答口径，但 `/chat` 无上下文预算、答案侧无机器校验）。
     每条评级都写了**可证伪判据**（达到即升级）。另给"最该做的 5 件事"排序。
  2. **§2 现状盘点**：逐环节把行为落到 `文件:行`，例如 `DocumentReader.java:107-111`（整份平均每页字符 <50 才走 OCR）、
     `PlatformOcrClient.java:198-238`（共享池 + 动态批页）、`DocStore.java:42,205-249`（500 字/不跨页/无重叠）、
     `RetrievalService.java:228-245`（作用域先过滤）、`:320-344`（精排）、`Prompts.java:204-277`（问答六条铁律）、
     `QaService.java:52,303-312`（6 轮历史）、`ToolAgent.java:48,269-289`（8 轮 + 到顶禁用工具再问）。
  3. **§3 与主流企业实践对照表**（本文核心）：解析 7 项 / 清洗 7 项 / 切分 7 项 / 索引与召回 10 项 / 生成 9 项 / 横切 8 项，
     逐条判 **有 / 部分 / 无 / 不适用（给理由）** + 差距 + 影响 + 优先级。含"逐页判定 vs 整份判定""父子块 small-to-big""RRF/归一融合"
     "history-aware 查询改写""答案质量评估（人工 + LLM 评委）""多租户/密级隔离"等主流能力的逐条落点。
  4. **§4 缺口清单 22 条**：现象（代码依据）→ 影响（质量/吞吐/成本/可运维）→ 建议做法 → 工作量级 → 优先级；
     工作量一律标 **估算（假设：熟悉本仓库的 1 名后端工程师、含自测与文档同步）**。
  5. **§5 技术栈评判**：逐项给"合理 / 勉强 / 该换"与**该动的时机**；并给 **9 个量化触发点**（T1 切片 ≥4,000 必须换后端、
     T2 问答 >0.16 QPS、T3 向量规模触顶需加**分片并重建**（该文档 §5.2：**估算约 30~50 万向量**）、T4 需要第 2 个实例、T5 文档 >500 份、
     T6 任何切片/召回/提示词改动前必须有页码标注与 recall 基线、T7 清洗一改切片键即全失效需带 `clean_rev`、T8 OCR 排队、T9 入站鉴权）。
  6. **§6 明确不做/推迟 13 项**（不引 LangChain4j/Spring AI、不引 OpenSearch Java Client、不引 Redis/MQ、NL2SQL 永不做、
     GraphRAG 不做、第二 OCR 引擎不做、降维推迟、答案结构化推迟等，各给理由与触发条件）。
  7. **§7 未确认项 14 条**，每条附"怎么确认"的可执行方法（例如：平台 `markdown` 是否含表格/水印 → 打一次 `/ocr/file` 把
     `results[].markdown` 落盘比对；`SCANNED_CHAR_THRESHOLD` 是否死配置 → 起服务设 200 看 `/health` 的 `config.scanned_char_threshold`）。
- **本轮首次登记的代码级发现（本文件之前没人写过）**：
  ① **查询侧全量 `_bulk`**：`RetrievalService.java:440-442` 在**每次 `search()`** 里把当前作用域**全部**切片 `upsertAll` 回索引
  （`_id` 幂等故结果正确，代价巨大；作用域为空时即全库）——**估算（假设：15,000 切片 × 38,333 字节/切片，字节数取自《AI模型调用与任务队列评估》§3.1 真机读数）≈575 MB/问**，列为 **P0**；
  ② **请求级 `doc_ids` 未下推**（`QaService.java:206` 只进提示词、`Tools.java:183` 只用模型给的 `docId`；`RetrievalService.java:200-202` 自认未做），叠加"AI 服务无入站鉴权"⇒ 软作用域 + 网络可达即全库，列为 **P0**；
  ③ **混合型 PDF 无逐页回退**（`DocumentReader.java:107-111,121-139`）：整份按平均字符二分，文本层路径**不**对空页补 OCR ⇒ 静默丢页，列为 **P0**；
  ④ **`/chat` 无上下文预算**：`LLM_MAX_INPUT_CHARS` 全仓只有 `AnalyzeService.java:78` 一个使用点（grep 证明），8 轮工具循环的消息列表无上界；
  ⑤ **`/chat` 答案侧无机器校验**：`Checks.verifyNumbersInSource` 只被 `AnalyzeService.java:146` 调用；答案里的 `[n]` 与 `citations` 表**无人比对**；
  ⑥ **`hybrid=true` 会混量纲**：`OpenSearchIndex.java:558-572` 的融合结果被当成 `vecScore`，而 `RetrievalService.java:299,685-692` 按分数降序选候选 ⇒ BM25（5~30）会挤掉 cosine（0~1）。**默认 false 是正确处置，但开启前必须先归一**；
  ⑦ **密级不是作用域维度**：`DocMeta.securityLevel` 有字段、`security_level` 有 mapping（`OpenSearchIndex.java:222`），但 `SearchScope.java:23` 只有 `docIds/attachmentIds/projectIds`；
  ⑧ **`SCANNED_CHAR_THRESHOLD` 疑似死配置**：`.env.example:59` 有这个键，但 `application.yml` 里没有对应的 `${...}` 映射（yml 只认 48 个变量，该键不在其中）⇒ 按 Spring 宽松绑定规则它绑不到 `ai.ocr.scanned-char-threshold`（**未实机验证**，已登记为未确认项）；
  ⑨ **可观测性只覆盖速度/容量**：micrometer 指标齐全，但**没有**零命中率、空引用率、重排降级次数、拒答率，日志也无 traceId（`application.yml:139-141` 的 pattern 与注释不符）。
- **与既有四份评估的边界（已在文首写成表格，确保不重复结论）**：《AI工具集与检索编排评估》（工具与框架取舍）、《AI模型调用与任务队列评估》（超时/并发/队列与 OpenSearch 触发点）、
  《AI前端与集成方案》§11（受控查询契约）、《OpenSearch部署与接入》附录 E（索引与查询设计）——本文只引用它们的结论与数字，新增的是**五环节完整性视角**与上述 9 条代码级发现。
- **文档同步**：`ITERATION.md`（本行 + 本明细段）、`docs/政府信息化项目管理系统-设计方案.md` §0 增一行、根 `README.md` 版本行加 `docs-1.8`、
  `docs/README.md` 权威文档表登记本文；`node scripts/check-docs.mjs` **0 问题**（23 份 Markdown，总表行数 == 明细段数）。
- **未改任何应用代码**（`ai-backend/**`、`backend/**`、`frontend/**`、`scripts/**`、`deploy/**` 一行未动）；文档提交按显式路径暂存，未使用 `git add -A`。提交：`793846c`（文档本体）、`6d29946`（总表哈希回填）、`71ee908`（口径收紧：编码归一影响描述、T3 估算假设与既有"50 万加第 3 台"口径显式区分）；此后仅哈希登记类小提交不再逐条列出。

---

### docs-1.9 — RAG 流水线设计与并发管理（2026-09-23，**只设计、只写文档**；参考 data-classification 的交互）

- **起因（用户四条原话）**：① "OpenSearch Java Client 可以接入，另外 http 调用，引入 okhttp 等框架会不会效率更高或者更加便于管理。"② "整个流程可以在解析任务里以**任务流**的方式展示……可以做**落库**，做到**可溯源**。"③ "我觉得还可以参考 data-classification 这个项目，也做一个**统一的并发管理模块**。"④ "整个解析到生成的流程环节一定要**设计好**，这是核心关键。"；另经补充：参考项目在 `C:\Users\yjc\Desktop\data`（项目名 data-classification，**不在本仓库内**），用户要求"参考**交互**，逻辑**按本项目实际**"。
- **新增** [`docs/RAG流水线设计与并发管理.md`](docs/RAG流水线设计与并发管理.md)（§1 结论摘要 → §2 技术选型 → §3 流水线总体设计 → §4 任务流/落库/可溯源 → §5 统一并发管理 → §6 分期与验收 → §7 不做/推迟 → §8 未确认 + 附证据清单），**目标是把《RAG流程完整性评估》的 G1~G22 与 T1~T9 在设计层面闭合**。
- **§2 技术选型（用户第 1 条）**：现状盘点 6 个 HTTP 出口（`LlmClient:83-86`、`VecClient:84-87`、`PlatformOcrClient:153-157`、`BizQueryClient:74-78`、**`OpenSearchIndex:782-786`（每次现建 HttpClient，连接池完全不生效）**、主系统 `AiHttpClientConfig:31-62`）；四方案逐项对照（连接池/HTTP2/超时/重试/上限与排队/可观测/错误语义/依赖体积/离线影响/与 `RestClient` 结合/迁移代价/镜像影响）。**分侧结论**：平台四模型调用**保持 JDK HttpClient**（R1~R5 五条可证伪理由）；OpenSearch **保持原生 REST 但改单例 HttpClient**（估算每次问答省 15~30ms，真正收益是连接与线程不再重建）；`opensearch-java` **不引、留开关**，触发条件（动作数 >10~15、需要 PIT/scroll/聚合树、真集群验证完成）。**§2.3 传递依赖清单（POM 实测）**：14 个新增 artifact（httpclient5 5.5、httpcore5 5.3.4、httpcore5-h2 5.3.4、commons-logging 1.3.5、jsr305 3.0.2、parsson 1.1.7、jakarta.json.bind-api 2.0.0、jakarta.annotation-api 1.3.5、yasson 2.0.2、jackson-core/databind 2.18.3〔会被 Spring Boot BOM 压回 2.17.x〕等），**估算合计 8~9 MB**，建议钉 **3.1.0**（与服务端同轨，不用 3.10.0）。
- **§3 流水线总体设计（用户第 4 条）**：三条不变式（主系统事实源 / 可重建物不进库 / 越界即空）；**七阶段契约表**（PARSE·CLEAN·CHUNK·EMBED·INDEX·RETRIEVE·GENERATE 逐项：输入/输出/产物/状态机/幂等键/失败与重试/可续跑边界/超时预算）；**清洗阶段落地**（`TextCleaner`/`CleanContext`/`CleanResult`/`CleanRule` 接口 + 8 条规则 C1 页眉页脚（≥50% 页重复且页首页末）/C2 纯页码行/C3 空白与不可见字符/C4 断行与连字符/C5 表格标记/C6 段级去重（只标记）/C7 编码归一/C8 水印（默认关）；**`clean_rev` 三层防护**：L1 切片键增补版本段、L2 向量缓存加 `clean_rev/chunk_rev`、L3 按 rev 差异只重建受影响文档；任务级幂等键 `task_key = sha1(内容 sha1 + pipeline_rev)`）；**切分改进**（标题/条款结构感知、表格整块不截断且超长按行切并重复表头、10~15% 按句回退重叠、父子块 small-to-big 与 `read_page` 分工（先做"同页邻块"）、切片元数据补齐 11 个字段含 `order_in_page`/`parent_key`/`section_path`/`is_table`/`clean_rev`/`char_len`）；**解析改进**（混合型 PDF **逐页 OCR 回退** + `work/pages` 页级缓存；docx/xlsx/txt/md/pptx 扩展路径与页码近似口径；表格结构化"先不做"）；**召回与生成**（请求级作用域硬下推并与模型给的 docId **取交集**、密级进 `SearchScope`、history-aware 改写（预算 8s，失败降级并留 trace）、**RRF（k=60）免归一**作为 `OPENSEARCH_HYBRID` 打开前提、query embedding（LRU 512）/rerank（5min）/检索（60s）/biz（30~60s）四类缓存与检索总预算 5s、`/chat` 上下文预算 `CHAT_MAX_INPUT_CHARS=60000` 的四级裁剪与"必须告知"、答案侧 `verification`（`[n]` 合法性 + 数字可溯源 + 拒答一致性 + 降级可见））；**两张 mermaid 时序图**（入库图标出 7 个落库点与 4 个产物、问答图标出 9 个落库点与溯源链）；超时预算总表（新增 CLEAN 60s / CHUNK 30s / 检索总预算 5s / 单次问答 170s；不变式 `chat 150 < 调用方 180 ≤ nginx 300`）。
- **§4 任务流 + 落库 + 可溯源（用户第 2 条）**：五条设计原则（不建第二事实源 / DB 只存摘要 / 阶段行 upsert / 产物行只 INSERT / AI 不直连库）；数据模型全景（1 张扩列表 + 3 张新表 + 体量 **估算 ≈18 万行/年、200~400 MB/年**）；**V15 DDL 草案全文**——`attachment_ai_task` 扩 **13 列**（content_hash / pipeline_rev / clean_rev / task_type / priority / stage_key / stage / stage_done / stage_total / elapsed_ms / attempts / claimed_by / claim_expires_at）+ 新建 `ai_pipeline_stage`（run_id+stage_key 唯一；status/counters_json/item_failed/attempts/error_msg）、`ai_pipeline_artifact`（只 INSERT、artifact_type 五类：page_digest/clean_diff/chunk_manifest/embed_batch/index_result；content_json ≤4000 摘要 + object_key + sha1）、`ai_pipeline_event`（状态迁移审计），全部 **`VARCHAR(n CHAR)` + 表外 `COMMENT ON`**，与 V13/V14 同风格；**"扩展还是新建"的结论与迁移/兼容/回滚策略**（存量行 `stage_key` 为空显示"历史任务"；AI 服务不升级时视图退化为单阶段；回滚=停止写入+隐藏视图；表数 16→19）。**状态机**：任务级 7 状态（新增 `PARTIAL` 部分成功 / `CANCELLED` / `DEAD` 重试耗尽）+ 11 条合法迁移 T1~T11（含 `RUNNING→QUEUED` 的 stale claim 回退、`DONE→QUEUED` 的 rev 变更重建）；阶段级 7 状态；"可续跑/不可续跑/部分失败"三概念落库表现；**"谁写状态"四方案取舍**（AI 服务写库**否决**、**AI 回调主系统接口为主 + 主系统轮询投影兜底**、终态以主系统为准、AI 侧不建持久队列）。**可溯源**：6 跳链路（答案 `[n]` → `citations[].index` → **新增 `chunk_key`** → 切片清洗后全文 → 原始页 markdown → 附件第 N 页）+ **7 个新增接口 API-1~API-7**（任务流、产物详情、两次解析对比、按 chunk_key 取切片、页级原文/清洗后对照、质量看板、并发队列看板）+ 契约纪律（只增不改、走主系统代理、AI 不可达 503 不降级）。**解析质量六项指标** Q1~Q6（页级空页率 / OCR 回退页数 / 置信度与标签分布 / 清洗剔除量 / 切片数与表格数 / 向量化成功率）与阈值。**保留与清理**（DB 只存摘要、全文留 `work/`、阶段/产物 180 天、事件 90 天、`chunk_manifest` 永久、重建按 `pipeline_rev` 三级跳过；"只改清洗规则"的重建 **估算 ≈20s**）。**§4.9 交互借鉴**：data-classification 的顶栏常驻入口+角标、作业中心（进行中/历史两段、3s 轮询、"只看失败"）、进度弹窗（6 个 Statistic + 进度条 + 项级明细 + 1.5s 轮询 + 失败项一键重试 + 排队 `Alert` 说明"在等什么/等了多久"）、`JobProgressModal.tsx` 的"打开即重取全量"与"结束后停轮询"、协作式取消语义；并给出落到本项目的**组件层级/字段清单/刷新策略**（antd 5 现有组件、不引新库）。
- **§5 统一并发管理（用户第 3 条）**：**两级分层**——L1 业务并发（新，AI 服务内 `PipelineGate`：谁可以开始干活）→ L2 模型并发（已有 `ModelRegistry` 4/12/8/2，一次模型调用的在飞上限），**单向获取**；**三条防死锁/防优先级反转硬规则**（H1 先 L1 后 L2 且 L1 permit 全程持有、H2 排队不嵌套、H3 优先级只在 L1）；五类通道（INTERACTIVE / BATCH.PARSE / BATCH.REINDEX / BATCH.EMBED / BATCH.EVAL）与准入上限、`effective_priority = 任务优先级 + 类型权重 + 老化`、抢占"做与不做"（L2 不抢占改为 1.5s 快速失败；唯一"抢占"= 交互式队列非空时暂停派发新 BATCH.PARSE 的软闸门）；按 `project_id` 加权轮转 + 每项目在飞上限与公平性判据；全局限流（网关总在飞 ≤26 作交叉校验）与**诚实失败硬纪律**；10 项 `ai.gate.*` 指标；热更新取舍（只支持优先级/老化/软闸门的运行时调整，其余重启生效）；**落地位置**（持久化与领取在主系统 DB、L1/L2 在 AI 服务、看板由主系统聚合）+ 双机 LB 的 DB 抢占式领取与 30s 心跳续约；**验收指标 V1~V8**（导入 100 份问答 P95 劣化 ≤20%、0 条永久 QUEUED、按项目公平性、交互式 P99 ≤1.5s、30 分钟混合压测无死锁与 permit 泄漏、优先级与不饥饿、重建不阻塞问答、取消 5s 内释放）。**§5.10 参考项目对照**：逐项（R-1~R-14）列出它的做法与来源文件 → 可借鉴 → 必须改造（14 行对照表），并给 **8 条否决清单**（照搬"每环境线程池+同大小信号量"会与 `ModelRegistry` 重复限流且新池无指标；照搬 `CallerRunsPolicy` 会让 Tomcat 线程去跑几分钟 OCR、破坏"先返回后解析"；照搬 JPA 运行期建表会破坏"V*.sql + YashanMigrationRunner 是 schema 唯一入口"；照搬它的并发数字/串行到交互式；等等）。
- **§6 分期实施与验收**：**P0-α 正确性三修（3~5 人日）**= 删查询侧全量 `_bulk`（G2）+ 作用域硬下推（G3/G17）+ OpenSearch 共享 HttpClient 与重试判定收紧；**P0-β 任务流落库与可溯源（8~12 人日）**= V15 + 阶段产物上报 + 任务流视图 + 溯源 + 质量看板；**P1-α 清洗与切片改进（10~16 人日）**（前置 G8 评测基线）；**P1-β 统一并发管理（8~12 人日）**；**P2 解析扩展与召回/生成改进（15~25 人日）**（含借鉴"只重跑失败页"作为新增选项）；每项都给了**可测验收指标**；并写明每期的文档同步与提交纪律（不用 `git add -A`、`git commit -F`、回填哈希、`check-docs` 0 问题）。
- **§7 明确不做/推迟 19 项**：不引 OkHttp/HC5 替换平台客户端、本阶段不引 `opensearch-java`、不引 Redis/MQ、不在 AI 侧建持久队列、不新建 `ai_task`、**不照搬参考项目的每环境线程池/`CallerRunsPolicy`/JPA 运行期建表/配置热更新机制**、L2 信号量动态调整推迟、表格结构化推迟（先看未确认 1）、答案结构化推迟、HyDE 推迟、章节树推迟、时间维度进作用域推迟、按网关自适应限流推迟、多租户不做、配置页推迟。**§8 未确认 18 条**（含：平台 OCR markdown 是否含表结构、OpenSearch 是否支持 HTTP2、平台网关是否有独立配额、`opensearch-java` jar 真实体积、AI 实例数、`next_run_at` 是否需要、主系统 worker 并发、`chunk_key` 3→5 段兼容策略、V1 的 P95 基线；以及 **参考项目"未读到"的部分如实登记**：只精读了 `scheduler/` 13 个文件 + `SysConfigService`/`SysConfigController` + `application.yml` + 4 个前端文件，`JobRunner.java`/`JobParamsCodec.java`/`ClassificationService.java`/`ClassifyQueueModal.tsx` 等未精读）。
- **与既有文档的边界**：文首用表格写明与《RAG流程完整性评估》（缺口编号）、《AI模型调用与任务队列评估》（超时/并发/队列数字）、《OpenSearch部署与接入》附录 E（mapping 与查询）、《AI工具集与检索编排评估》（框架取舍）、《AI前端与集成方案》§9/§11（契约）的分工，**不重复结论**。
- **参考项目纪律**：`C:\Users\yjc\Desktop\data`（data-classification）**只读、未改它任何文件**；引用处都标了**来源文件路径**（如 `data-classification-backend/src/main/java/com/example/dc/scheduler/JobScheduler.java`、`data-classification/src/components/JobProgressModal.tsx`）。
- **文档同步**：`ITERATION.md`（本行 + 本明细段）、`docs/政府信息化项目管理系统-设计方案.md` §0 增一行、根 `README.md` 版本行加 `docs-1.9`、`docs/README.md` 权威文档表登记本文；`node scripts/check-docs.mjs` **0 问题**（24 份 Markdown，总表行数 == 明细段数）。
- **未改任何应用代码**（`ai-backend/**`、`backend/**`、`frontend/**`、`scripts/**`、`deploy/**` 一行未动）；文档提交按显式路径暂存，未使用 `git add -A`。提交：`8155cb6`（文档本体）、`4b2490d`（哈希回填）、`007857c`（口径收紧：§1.2 的 V15 扩列数 12→13 列）；此后仅哈希登记类小提交不再逐条列出。
### code-1.0 — RAG 流水线 P0-α 落地（2026-10-13，**只动 `ai-backend/**`**）

- **起因**：用户对 [`docs/RAG流水线设计与并发管理.md`](docs/RAG流水线设计与并发管理.md) 的执行指令——"开始执行。重点关注整体性，做好**脚本、代码、文档的统一**，不要有冗余或者模糊性描述"。
- **范围纪律**：本轮只落地该设计文档 §6.1 的 **P0-α 三项正确性修复**；`backend/**`、`frontend/**`、`scripts/**`、`deploy/**` 与参考项目 `C:\Users\yjc\Desktop\data` **一行未动**。设计文档第 1~8 章仍是**设计目标**，**进度以新增的 §9「实施状态」为唯一口径**（已落地 4 条 I1~I4，其余逐项列在 §9.2/§9.3）。
- **① 删查询侧全量 `_bulk`（G2，`RetrievalService`）**：改造前每次 `search()` 把当前作用域全部切片 `upsertAll`（估算 ≈575 MB/问）；现在先 `existingChunkKeys` 只补缺片，补写走 `indexChunks`（带元数据、`_id` 幂等）且 **best-effort**（失败只 WARN，不让"补写失败"把整次问答打挂——少写几片只是召回少几条命中）。
- **② 请求级作用域硬下推（G3+G17，`SearchScope`/`Tools`/`ToolAgent`/`QaService`/`ChatController`）**：`SearchScope` 新增 `securityLevels` 第四维 + `intersect` + `provablyEmptyAgainst`；模型给的 `doc_id` 与请求作用域**取交集**，越界返回 `scope_violation`（不退回更大范围）；kNN filter 增加 `security_level` terms 子句；`/chat` 新增可选 `scope`（四维，snake_case 主名 + camelCase 别名）；**所有老签名保留并转发**，老调用行为不变（有测试钉住）。
- **③ OpenSearch 出口单例共享（§2.4）**：原来每次请求 `new HttpClient()`（连接池/keep-alive 完全不生效），现在进程内唯一实例 + `HTTP_1_1` + `followRedirects(NEVER)` + `connectTimeout=min(10s, 单请求超时)`；新增 `ai.opensearch.requests` 指标（与"线程数不随请求数线性增长"配对验收）。
- **验证**：`mvn -o -f ai-backend/pom.xml test` → **Tests run: 189, Failures: 0, Errors: 0**（新增 `ToolsScopePushdownTest` 6 例、`ChatControllerRequestTest` +2 例；`RetrievalServiceTest` 的 StubIndex 补 `existingChunkKeys`/`indexChunks` 替身并增两条断言；`ChatControllerBizQueryTest`/`ChatControllerRequestTest` 的 stub 改覆写控制器真正调用的六参 `ask`，否则 stub 静默不生效）。
- **未做（如实登记）**：真集群压测与 top-k 一致性验证（步骤 19 ①-3）；V15 迁移、任务流/溯源、统一并发管理仍未落地。
- **文档同步**：`docs/RAG流水线设计与并发管理.md` 增 **§9 实施状态**（§9.1 已落地 4 条含代码位置与验证方式、§9.2 未落地清单、§9.3 下一批依赖顺序）并在文首加"实施状态先看 §9"的提示；`ai-backend/README.md` 更新 `/chat` 请求字段（新增 `scope`）与指标清单（新增 `ai.opensearch.requests`）；`ITERATION.md` 本行 + 本明细段；`docs/政府信息化项目管理系统-设计方案.md` §0 增一行；根 `README.md` 版本行；`docs/README.md` 索引口径补"已落地 P0-α"。`node scripts/check-docs.mjs` **0 问题**。
- 提交按显式路径暂存（**未用 `git add -A`**）、`git commit -F <临时文件>`：`3de0621`（应用代码，11 files / +692 −53）、`767d328`（文档同步：设计文档 §9 + ITERATION + README + 索引 + check-docs 前缀白名单）。

### code-1.1 — 迁移 V15 落成真实 SQL 文件（2026-10-13，**只加列与加表**）

- **起因**：设计文档 [`docs/RAG流水线设计与并发管理.md`](docs/RAG流水线设计与并发管理.md) §9.3「下一批建议」的第 1 项——V15 是任务流/溯源/统一并发的前置，先把 schema 定下来，后续主系统阶段表与 AI 侧阶段上报才有落点。
- **新增** `backend/src/main/resources/db/migration-yashan/V15__ai_pipeline_flow.sql`（与 V13/V14 同风格：`VARCHAR(n CHAR)`、`BIGINT GENERATED BY DEFAULT AS IDENTITY`、表外 `COMMENT ON`、表外 `CREATE INDEX`、不做"列已存在则跳过"的方言判断）：
  - **`attachment_ai_task` 扩 13 列**：`content_hash`（附件字节 sha1，与 `pipeline_rev` 构成幂等键）、`pipeline_rev`、`clean_rev`、`task_type`、`priority`、`stage_key`/`stage`/`stage_done`/`stage_total`/`elapsed_ms`（任务流展示）、`attempts`、`claimed_by`/`claim_expires_at`（双机抢占租约）；新增 `idx_att_ai_task_claim`（status+priority+claim_expires_at）、`idx_att_ai_task_tasktype`、`idx_att_ai_task_content`。
  - **新建 `ai_pipeline_stage`**：一行 = 一任务一阶段，`uk_ai_pl_stage_run_stage(run_id, stage_key)` 唯一 ⇒ 重跑更新同一行、`attempts+1`（前端阶段条不会出现重复节点）；status 覆盖 PENDING/RUNNING/DONE/**PARTIAL**/SKIPPED/FAILED/CANCELLED；`counters_json` 存阶段计数、`input_digest`/`output_digest` 人读摘要、`item_count`/`item_failed`/`error_msg`。
  - **新建 `ai_pipeline_artifact`**：**只 INSERT**（`artifact_rev` 递增 ⇒ 支持"两次解析差异对比"）；五类 `artifact_type`（page_digest/clean_diff/chunk_manifest/embed_batch/index_result）；`content_json` **只存摘要**（≤4000 字符，超长截断并记 `char_count` 真实值），全文留 AI 服务 `work/`，由 `object_key` 指路。
  - **新建 `ai_pipeline_event`**：状态迁移审计（from_status/to_status/reason/operator），回答"谁/何时/为什么把状态改成了什么"。
- **边界与回滚**：**只加列与加表**（13 列全部可空或带默认值 ⇒ 存量行零影响）；回滚口径 = **停止写入这两类行 + 前端隐藏任务流视图**，不需要 DROP（崖山迁移无自动回滚，见 [`docs/崖山数据库与迁移约定.md`](docs/崖山数据库与迁移约定.md)）。**表数 16 → 19**，迁移推进到 **V1~V15**。
- **验证**：`mvn -o -f backend/pom.xml -DskipTests package` 通过；`jar tf` 确认 `BOOT-INF/classes/db/migration-yashan/V15__ai_pipeline_flow.sql` 已随包发布（发布资产无需额外改动）。
- **未验证（如实登记）**：**未在真实崖山库执行**——下次主系统启动/部署时由 `YashanMigrationRunner` 应用并按文件名登记 `schema_version`；库外只做了方言与风格对照（多列 `ALTER TABLE … ADD (…)` 与 V13/V14 同形）。
- **文档同步**：设计文档 §9.1 加 I5（含代码位置与验证方式）；`docs/崖山数据库与迁移约定.md` 版本表加 V15 行 + 表数改 19 + "下一个版本号 V16"；`docs/政府信息化项目管理系统-设计方案.md` §0 加 code-1.1 行、§8 标题与说明改 19 张表、§13 第 30 条改 `V1~V15`；`deploy/README.md`、根 `README.md`、`docs/OpenSearch部署与接入.md` 的迁移口径改 `V1~V15`；`node scripts/check-docs.mjs` **0 问题**。
- 提交按显式路径暂存（**未用 `git add -A`**）。

### code-1.3 — 前端「解析流水线」任务流视图 + 可溯源交互 + 轻量质量看板（2026-10-13，**只改 `frontend/**` 与文档同步行**）

- **起因**：设计文档 [`docs/RAG流水线设计与并发管理.md`](docs/RAG流水线设计与并发管理.md) §9.3「下一批建议」的第 4 项（前端任务流视图），交互口径见 §4.9（来源是对参考项目 `C:\Users\yjc\Desktop\data` 的只读盘点）。
- **位置选择（新增「解析流水线」签，而不是改造「任务队列」签）**：既有的「任务队列」读 `GET /api/ai/tasks`（`QUEUED/RUNNING/DONE/FAILED` 四态 + 重试），本轮的流水线读 `GET /api/ai/pipeline/runs*`（八态含 `PARTIAL/SKIPPED/CANCELLED/DEAD`，主键是 `run_id`）；两者主键与状态枚举都不同，硬拼一张表只能靠 `attachment_id` 猜关联——那会造出"看起来对、其实可能错"的视图。因此新增页签（放在「任务队列」之后），并在签标签上挂**进行中角标**（借鉴参考项目"顶栏常驻入口 + 角标"，`usePipelineActiveCount` 5s 只取计数、**失败即熔断**；顶栏属于共享布局 `MainLayout`，不属 AI 页面，故不下沉到那里）。
- **新增组件（`frontend/src/`）**：`pages/ai/PipelineTab.tsx`（进行中/历史两段 + 只看失败 + 失败行红底 + 加载更多）、`components/ai/PipelineFlowDrawer.tsx`（阶段条 + 统计卡 + 阶段卡片 + 只读说明）、`PipelineArtifactDrawer.tsx`（五类产物摘要，含结构无关的 `ContentKV` 递归渲染）、`PipelineQualityBoard.tsx`（五项指标卡，逐卡标注字段来源）、`CitationTraceDrawer.tsx`（四跳溯源）、`useVisiblePolling.ts`（可见性感知轮询）、`usePipelineActiveCount.ts`、`pipelineFormat.ts`（时长/键值/切片反查等纯函数）。
- **改动**：`types/ai.ts`（流水线类型 + 状态/阶段/产物/任务类型标签表 + **snake_case 主名、camelCase 兼容**的归一化 + `AiCitation.chunkKey` 与 `citationChunkKey`）、`api/ai.ts`（`pipelineRuns`/`pipelineRunDetail` + 待接端点注释）、`pages/ai/AiPage.tsx`（新签 + 受控 Tabs + 角标）、`components/ai/AiChatPanel.tsx`（引用旁「溯源」入口，**原点击语义不变**）。
- **轮询策略**（任务书三条要求逐条落地）：列表 **3s**（仅当已加载行里存在进行中/排队中的 run，终态即停）；详情 **1.5s**（与参考项目详情一致，本设计文档原稿写的 2s 已在 §4.9.3 更正）；**打开抽屉必先重取一次全量**（列表只给表头）；**页面不可见暂停**（参考项目没做这一步）；**连续 3 次读失败自动停**并提示可手动刷新。
- **表达口径**：`PARTIAL` = 橙色感叹号 + `Tag color=warning` + tooltip"可检索但不完整"（**与 `DONE` 的绿色对勾明确区分**）；`SKIPPED` 显示 `error_msg`/`counters.reason` 里的跳过原因，没有就写"该环节未上报跳过原因"；`DEAD` 深红 `#a8071a` 区别于 `FAILED` 的红；详情里带 `projection_note` 时用 `Alert type=warning` 明说"**这份任务流是投影兜底来的：AI 侧可能已中断**"，而不是让用户以为后端一直在正常跑。
- **溯源链的每一跳与缺数据兜底**：① 答案 `[n]` → 引用项（`index`/`score`/`snippet`）；② 引用项 → 切片（`citations[].chunk_key`，兼容 `chunkKey`；缺失即写"主系统未回填 chunk_key"，并说明仍可跳到原文但无法定位具体切片）；③ 切片 → 清洗后文本/产物摘要（`snippet` + 该附件最近一条**已结束**的 run 详情里的 `page_digest`/`clean_diff`/`chunk_manifest`；三类逐个判断，缺哪类写哪类；设计里的 API-4 切片全文**不在冻结契约内故未调用**，界面明写"该环节未上报"而不是拿 snippet 冒充全文）；④ 附件 + 页码 → 原文第 N 页（复用既有 `AttachmentPreviewModal` 的跳页能力与 `attachmentUrl(id,'inline')#page=N`）。
- **质量看板的字段来源**（**后端没给就"暂无数据"，前端只在"分子+分母都给了"时算比率并在 tooltip 写明用哪两个字段**）：页级空页率 ← `page_digest.content.empty_pages / page_count`（或后端给的 `empty_page_ratio`）；清洗剔除字符比 ← `clean_diff.content.removed_chars_ratio`（或 `removed_chars / total_chars`）；切片数/平均长度 ← `chunk_manifest.content.chunk_count / avg_char_len / max_char_len`；向量化成功率 ← `embed_batch.content.embedded / failed`（或 `embed_success_rate`）；失败阶段分布 ← 详情 `stages[].status` 逐行计数。**不做阈值判红黄**（阈值口径归后端，§4.6 的建议阈值只写进 tooltip 作参考），**不做跨项目聚合**（API-6 未实现）。
- **失败与取消**：失败原因、尝试次数（">1 显示已重试 N 次"）齐全；**冻结契约没有流水线级重试/取消端点 ⇒ 只读展示**，在 `api/ai.ts` 末尾以注释登记待接的两个端点，界面上用一句说明代替"点不动的按钮"。任务级重试仍走既有「任务队列」签（未改动）。
- **验证**：`cd frontend && npm run build` → **0 错**（`tsc` + `vite build`，4196 modules，无新增依赖）；`node_modules\.bin\tsc.cmd --noEmit --noUnusedLocals --noUnusedParameters` → **无输出**。
- **未验证（如实登记）**：**没有在浏览器里连真实接口跑过**——本轮前端只按冻结契约写完调用与类型；因此"打开抽屉能看到五段阶段条与产物摘要""1.5s 轮询真的会停"这些**运行时行为尚未被实际验证**（构建与类型检查通过 ≠ 运行时正确）。另：溯源第 ③ 跳的"run 定位"在**同一附件多次解析**时只能取最近一条已结束记录（契约没有 `chunk_key → run_id` 反查），界面已把这个局限写在抽屉里。
- **后续小提交（`code-1.4` 的定案接口对齐）**：主系统侧的定案是 `/api/ai/pipeline/**` **只认服务间令牌**（浏览器调 401），用户侧另开同形状入口 ⇒ 前端把两处路径改为 **`GET /api/ai/runs`**（列表）与 **`GET /api/ai/runs/{run_id}/pipeline`**（详情），**参数/字段/分页信封与归一化逻辑一行未动**；同步改清 `api/ai.ts`·`types/ai.ts`·`PipelineTab.tsx`·`PipelineFlowDrawer.tsx`·`PipelineArtifactDrawer.tsx`·`CitationTraceDrawer.tsx`·`AiPage.tsx` 里引用旧前缀的注释与**用户可见文案**（错误提示里现在写的是用户侧接口），并把 `docs/AI前端与集成方案.md` §12 的"待改 2 行"标为已完成、设计文档 §9.1-I6 的路径口径同步。顺带按 `ArtifactVO` 把产物卡片的 `char_count` 标注从"摘要字符数"更正为"**全文字符数**"（该字段是产物全文真实长度，摘要落库长度另有 `content_chars`，本轮按"类型/字段不动"的约束未接该字段）。**流水线级重试/取消仍未提供 ⇒ 仍只读**；`api/ai.ts` 末尾的待接注释补了一句"将来要接必须挂在用户侧前缀下"（避免照抄服务间前缀再吃一次 401）。提交：`5d29363`（前端 7 files）+ `bc1e818`（文档同步）。
- **文档同步**：设计文档 §9.1 加 I6、§9.2 把已落地的 `§4.3`/`§4.8~4.9` 勾掉并把剩余的"写入侧/回调接口/API-3~API-7"单列、§9.3 标出第 1、4 项已落地、§4.9.3 登记三处与设计原稿的差异；`docs/AI前端与集成方案.md` §3.1 页签清单加"解析流水线"、§9 接口表加 #11/#12 与字段命名例外说明、§9 枚举表加流水线状态与阶段键、§10 目录行补组件路径；根 `README.md` 版本行加 `code-1.3`；`node scripts/check-docs.mjs` **0 问题**。
- 提交按显式路径暂存（**未用 `git add -A`**）：`c7a4fec`（前端应用代码，12 files / +2897 −21）、`093b3c0`（文档同步：设计文档 §9 + §4.9.3 + AI 前端方案 + ITERATION + README）。

### code-1.4 — RAG 流水线**主系统侧**落地：V15 三表实体/回调写库 + 状态机强校验 + 抢占式领取 + 服务间鉴权 + 只读投影兜底（2026-10-13，**只改 `backend/**` 与文档同步行**）

- **起因**：设计文档 [`docs/RAG流水线设计与并发管理.md`](docs/RAG流水线设计与并发管理.md) **§4（任务流/落库/可溯源）与 §5.3/§5.4（抢占式领取）的主系统侧**，接口按任务书"冻结契约"逐字实现（前缀 `/api/ai/pipeline/**`，鉴权 `X-AI-Service-Token`，JSON 以 snake_case 为主名 + camelCase 别名，失败用**真实 HTTP 状态码**）。**编号说明**：`code-1.2` 未被任何批次占用（AI 侧并行分支在做阶段上报），本轮取 **code-1.4** 避免同号两义。
- **新增 10 个端点**（`backend/.../module/ai/pipeline/controller/AiPipelineController.java`）：`claim`（抢占式领取，**空队列 404**）、`heartbeat`（续约，**租约失效 409**）、`release`（放回队列）、`stages/{stage_key}`（**幂等 upsert**：同键更新同一行 + `attempts+1`）、`artifacts`（**只 INSERT + `artifact_rev` 自增**）、`events`（只追加审计）、`finish`（终态，**主系统为准**：非法迁移 400 + 允许目标、并发冲突 409、同态重复幂等）、`GET /runs/{run_id}`（详情 + 投影兜底）、`GET /runs`（列表）；第 10 条"投影兜底"不是独立端点而是详情里的只读标记。
- **抢占式领取（§5.4/§5.7）**：`UPDATE attachment_ai_task SET status='RUNNING', claimed_by=?, claim_expires_at=?, attempts=attempts+1, stage_key='PARSE' WHERE id=? AND status='QUEUED' AND (claim_expires_at IS NULL OR claim_expires_at < now)`——**受影响行数 = 1 才算领到**，0 就换下一个候选；每次领取前先把"租约过期却还挂在 RUNNING"的行放回队列（**T7**，记 `STALE_CLAIM` 事件）。**刻意不用 `SELECT … FOR UPDATE`**（崖山 Oracle 模式下会把行锁绑到分钟级的长事务上，见 §5.7）。
- **状态机强校验（§4.4.1）**：`AiPipelineStateMachine` 把 T1~T11 写成**11 条规则表**（`transitionRules()`），边表由它派生（T9 一条规则两个来源 ⇒ 12 条边，单测逐条核对）；非法迁移 400 且报错里带"允许的目标状态"。**边界（如实登记）**：既有的 `AiTaskService` 对账/启动恢复路径**不加**这层校验（它要处理 V15 之前的存量形状，强校验会把老数据的清理路径堵死）。
- **鉴权（双向不通用）**：新增 `AiPipelineTokenFilter`（只认 `X-AI-Service-Token`，**常量时间比较**，未配置即 **fail closed 全拒**），`AuthFilter` 旁路该前缀（`ApiPaths.SERVICE_PIPELINE_PREFIX` 唯一常量点）。**用户 JWT 调该前缀 ⇒ 401**；**AI 令牌调用户接口 ⇒ 进不了业务链**；运行级 `pipeline_token`（JWT，`typ=ai_pipeline`）**当不了用户 JWT**（claims 用途隔离），带了就必须属于本 run（否则 403）。
- **与既有链路衔接（§5.7 的"分工"选择）**：**文件交付仍走推送**（`AiTaskService.submit` → `POST /upload-tasks`，这是唯一把字节交给 AI 的通道），**任务归属权统一走 claim 的同一把锁**：提交成功后主系统立刻用同一条条件 UPDATE 把该行登记为 `RUNNING` + 租约（`registerPushedClaim`），因此 AI 侧来 claim 时领不到它——这就是"推送模式与拉取模式互斥"的落点。理由：拉取模式要求 AI 能自己取到附件字节，而冻结契约里没有"按 `attachment_id` 取附件内容"的接口，硬改成纯拉取会留下"领到了但取不到文件"的断链（详见该服务类注释与 §9.2）。
- **提交时写入 V15 列**：`content_hash`（**边把附件流推给 AI 边算 sha1**，不重复读、不整份入内存）、`pipeline_rev`、`clean_rev`、`task_type`（手动 `PARSE`/自动 `PARSE`/`RETRY`）、`priority`（交互式 10 / 批量 0）。**`task_key` 与 `run_id` 都不落库、不新增列**：`run_id = run-<taskId>`、`task_key = sha1(content_hash + pipeline_rev)`，claim 响应与详情接口按需实时派生（新列要走 V16，本批不需要）。
- **投影兜底（§4.4.3 方案 C 的只读形态）**：详情里若某阶段仍是 `RUNNING` 且超过 `pm.ai.pipeline.stale-running-seconds`（默认 300）无上报 ⇒ 展示层 `display_status=STALE` + `stale_stage_keys` + `projection_note`，**绝不改数据库状态**（单测断言 4 个 Mapper 的写方法全是 `never()`）。
- **前端只读入口（用户 JWT）**：`GET /api/ai/runs`、`GET /api/ai/runs/{run_id}/pipeline`（**与冻结契约同形状**：查询参数/字段/分页信封一致，`run_id` 原样可用）+ `GET /api/ai/tasks/{taskId}/pipeline[/artifacts[/{artifact_type}]]`、`GET /api/ai/attachments/{id}/pipeline[/runs]`、`GET /api/ai/stage-dict`；既有 `GET /api/ai/tasks` 的 VO **只增**阶段字段（`stage_key/stage/stage_done/stage_total/elapsed_ms/attempts/task_type`），老前端不读它们 ⇒ 行为不变。溯源入口：`chunk_manifest` 的 content 即切片清单（含 `chunk_key`），另有单条产物内容接口；**主系统不代理取 `work/` 全文**（503 语义未定义，不擅自开）。
- **验证**：`mvn -o -f backend/pom.xml test` → **Tests run: 245, Failures: 0, Errors: 0**（改造前 **147**，新增 **98** 例：状态机 9 / 领取 23 / 回写 17 / 查询与投影 11 / 鉴权 12 / 契约字段名 5 / 端点级 17 / 既有 `AiTaskServiceTest` +4）。**10 个端点的真实请求与响应样例（含 401/400/404/409）**由 `AiPipelineEndpointTest` 写到 `backend/target/pipeline-endpoint-samples.txt`（`target/` 不入库），报告直接引用该文件。
- **本轮抓到的两个真缺陷（已修，写进设计文档 §9.4）**：① `content_hash` **算了两遍 sha1**（`MessageDigest.digest()` 的 20 字节结果又被 `sha1Hex` 哈希一次 ⇒ 指纹形状正常但永远对不上），修法是新增 `AiPipelineKeys.digestHex(DigestInputStream)` 作"取流指纹"的唯一入口；② MyBatis-Plus 3.5.7 下 `getParamNameValuePairs()` 在构造期是空的，单测原本想用它区分两条 `selectList` ⇒ 回收逻辑误把刚插入的 QUEUED 行当过期行（用例表现为"事件写了两条"），改为连续返回值/状态位区分，并把"回收"与"领取"拆成 `claim`/`claimNext` 两个方法。
- **与 AI 侧并行分支的联调核对**：读 `ai-backend/.../module/pipeline/PipelineReportClient.java` 逐字段核对——请求体字段名、`X-AI-Service-Token` 头、`409 ⇒ 停止并放回` 的语义、claim 响应读的 6 个字段全部一致；发现 **AI 侧心跳发的是空 body**（不带 `claimed_by`），故把 `claimed_by` 放宽为**可选**（带了必须是当前持有者，不带只校验"仍是 RUNNING 且租约未过期"，两者都给 409 语义），并补两条单测钉住。
- **未做/未验证（如实登记）**：① **V15 未在真实崖山库执行**——条件 UPDATE、`LambdaUpdateWrapper` 生成的 SQL 与 `@TableLogic` 的 `deleted=0` 只经过单测（Mapper 全为桩），**没有连库跑过一条真实 SQL**；② 10 个端点**没有在真实 HTTP + 真库上端到端跑过**（样例来自 MockMvc 独立装配：真 Controller/真 Service/真过滤器/真异常处理器，只有 Mapper 是桩）；③ AI 侧上报链**未与主系统联调**（两侧代码都在，未同机跑过）；④ **按项目公平调度、批量/交互式分流、队列上限与诚实拒绝、`attempts>=3 ⇒ DEAD` 的自动判定、投影兜底的写入侧、API-3~API-7、保留与清理作业**均未做（见设计文档 §9.2）；⑤ **前端仍调 `/ai/pipeline/runs*`**（浏览器会 401）——用户侧同形状入口已提供，需前端改 2 行（`frontend/src/api/ai.ts` 第 183/202 行），已写进 `docs/AI前端与集成方案.md` §12（**已于 `code-1.3` 的后续小提交改完**：`/ai/runs`、`/ai/runs/{run_id}/pipeline`，同时改清注释/文案与文档口径）；⑥ 本轮**未新增演示数据**（§14-6 的固定交付项）：`scripts/**` 不在本轮允许改动的范围内，且没有可连的库，故未做（建议下一步加 `scripts/pipeline-demo.mjs` 模拟一次 claim→5 阶段→5 产物→finish，既能演示也能当端到端验收）。
- **文档同步**：设计文档 §9.1 加 I7~I12、§9.2 逐条勾掉/收敛未落地项、§9.3 标出第 1/2/4/5 项状态并新增第 6 项（投影写入侧）、§9.4 新增"本轮抓到的真缺陷"、§4.5.2 增"两条路径一套读逻辑"说明；`docs/AI前端与集成方案.md` §9 的 #11/#12 权限与字段更正 + 新增 **§12 解析流水线回调契约（10 个端点 + 状态码 + 前端路径迁移 2 行）**；`docs/政府信息化项目管理系统-设计方案.md` §0 加 code-1.4 行、§13 加第 44 条；根 `README.md` 版本行加 `code-1.4`；`node scripts/check-docs.mjs` **0 问题**。
- 提交按显式路径暂存（**未用 `git add -A`**）：`1573d7b`（应用代码，57 files / +7056 −44）、`c65b487`（文档同步：设计文档 §9 + §4.5.2 + AI 回调契约 §12 + 设计方案 §0/§13 + ITERATION + README + docs/README，6 files / +160 −20）。

### code-1.2 — AI 侧：五阶段边界上报（§4）+ L1 业务并发闸门 `PipelineGate`（§5）（2026-10-13，**只动 `ai-backend/**`**）

- **起因**：设计文档 §9.3「下一批建议」的第 3 项（AI 侧在 5 个阶段边界上报 + `run_id` 贯穿）与第 5 项（L1 `PipelineGate`），并需与已落地的 `code-1.4`（主系统 10 端点）**逐字对齐契约**。
- **范围纪律**：只改 `ai-backend/**` 与文档同步行；`backend/**`、`frontend/**`（并行分支正在改）**一行未动**；`git add` 全按显式路径（**未用 `git add -A`**）。
- **① 五阶段边界上报（新增 `module/pipeline/**`）**：`PipelineReporter`（门面：一次判开关、一处生成 `run_id`、一处算 `task_key`）+ `PipelineReportClient`（七条契约：`/claim`·heartbeat·release·stages·artifacts·events·finish；`X-AI-Service-Token` **只在这一处出现**；响应兼容 `{code,message,data}` 信封与裸对象两种形态；心跳 409 ⇒ `conflict()`）+ `RunContext`（`run_id` 全程贯穿、写日志 MDC、`close()` 幂等）+ `StageKey`/`StageStatus`/`StageReport`/`ArtifactType`。
  - **接入点**：`UploadTaskService.run` 报 `PARSE`（`RUNNING → DONE/PARTIAL/FAILED`）、`CLEAN`（**`SKIPPED` + 原因**："本批尚未实现清洗阶段（G1 属 P1-α）"）、`page_digest`/`clean_diff` 产物、状态事件与 `/finish` 终态；`DocIndexer.prepare` 报 `CHUNK`（+ `chunk_manifest`），`DocIndexer.indexPrepared` 报 `EMBED`（+ `embed_batch`）与 `INDEX`（+ `index_result`，含新增的 **`PARTIAL`** 语义）。
  - **纪律**：best-effort（非终态失败只 WARN + `ai.pipeline.report_failed`，**不重试**）；**终态重试**（默认 2 次 ⇒ 共 3 次尝试，用尽后 ERROR 并提示按 `run_id` 人工核对）；`AI_SERVICE_TOKEN` **绝不进日志/异常/请求体/自检**（自检只报"配没配"）。
- **② `pipeline_rev`/`clean_rev` 进幂等键与向量缓存校验（T7 的 L1/L2 两层防护）**：新增 `PipelineRev`；`RetrievalService.chunkKey` 委托它（形态可切：`legacy` 三段 = **默认**，与接入前逐字节一致；`rev` 五段 `d=…:p=…:h=…:c=<cleanRev>:k=<chunkRev>`）+ `parseChunkKey` 两种形态都认；向量缓存 `work/vectors/<docId>.json` 头部增 `clean_rev`/`chunk_rev`，不匹配即**整体失效重算**（含"接入前写的、缺这两个字段的老缓存"）；`task_key = sha1(内容 sha1 + pipeline_rev)`。
- **③ L1 `PipelineGate`（新增 `common/gate/**`）**：五通道（`INTERACTIVE`/`BATCH.PARSE`/`BATCH.REINDEX`/`BATCH.EMBED`/`BATCH.EVAL`）；`有效优先级 = 任务优先级 + 通道权重 + 老化`（100/20/10/5/0，老化每 30s +2、上限 40）；**按 `project_id` 轮转 + 每项目在飞上限**；队列上限 + 等待超时 + **诚实失败**（`reason=full|timeout|paused` + 深度 + 上限 + 建议）；**软闸门**（交互式有等待者时只暂停**派发**新的 `BATCH.PARSE`，绝不踢在跑的批量）；10 项 `ai.gate.*` 指标；`/health?with_metrics=true` 增 `queues.gate`/`queues.pipeline`；启动日志打印通道一览并做 **L1↔L2 交叉校验**（`ΣL1 ≤ ΣL2`，超了只 WARN）。
  - **三条硬规则可检**：**H1**（先 L1 后 L2、L1 全程持有）——`ModelRegistry` 增 **H1 守卫**：未持 L1 permit 就调 L2 时**立刻抛错**（消息里给出正确写法），并以 `ai.model.h1.violations` 计数（正常恒 0）；上传链路因此把 permit 的持有者改成**任务线程**（提交线程只做 `probe` 预检，不占许可），保证"持牌的人就是干活的人"。**H2**（排队不嵌套）——L1 排队只发生在任务开始前，L2 排队只发生在单次调用前。**H3**——L2 恒为 `new Semaphore(limit, true)`，优先级不在这里生效。
  - **语义保持**：`/chat` 仍是 **503 快速失败**（交互式等待 1500ms、队列 0）；`/upload-tasks` 队列满仍是 **429 + FAILED + 清临时文件**（0 条永久 QUEUED、0 个 `work/tmp` 残留）；**取消后 permit 立即归还**（协作式取消在阶段/页边界生效，但指标与 permit 立刻回落）。
- **验证**：`mvn -o -f ai-backend/pom.xml test` → **Tests run: 239, Failures: 0, Errors: 0**（改造前 **189**，新增 **50** 例）：`PipelineGateTest` 16（准入/队列满/超时/预检/按项目轮转/优先级/老化防饥饿/指标/软闸门/人工暂停/取消立即释放/禁用放行 + H1/H2/H3，其中**死锁反例**用"L1 与 L2 各只有 1 个许可 + 交互式与批量混合并发 + 屏障 + 25s 超时断言 + 压测后 L1/L2 在飞全回 0"验证）、`PipelineReporterTest` 12（含终态重试到成功、终态诚实放弃、CLEAN=SKIPPED 带原因、幂等同体、令牌不进请求体）、`PipelineRevTest` 6、`VectorCacheRevisionTest` 4、`UploadTaskStageReportTest` 4（端到端：真 HTTP 桩 + 真闸门 + 真线程池）、`ChatGateTest` 5、`AiSettingsBindingTest` 3（**yml 键必须真绑到 `AiSettings`**，防"配置写了没生效"）。全程用既有 `StubHttpServer` 做上报桩，**未连真主系统/真集群**。
- **测试过程中真实抓到的两个并发缺陷**（都已修 + 有测试钉住）：① `wouldPause` 读的是**通道自己的**交互式计数（恒 0）⇒ 软闸门永不生效；改为进程级计数并把坑写进注释。② 派发扫描原先"从轮转游标起第一个可派发的即选中"，**无视有效优先级** ⇒ 高优先级反而排在后面；改为"**先取有效优先级最高，同优先级再按 `project_id` 轮转**"。
- **未做/未验证（如实登记）**：① **AI 侧 `/claim` 轮询领取未开启**（七条契约客户端已实现并测试，含心跳 409；开启会与既有"主系统推送 → `/upload-tasks`"形成两条入口，按 §5.7 分工本轮不开）；② L1 的 `BATCH.REINDEX`/`BATCH.EMBED`/`BATCH.EVAL` 三条通道**已实现并测试但没有业务调用点**（重建仍走 `ReindexService` 单线程 + 启动期 409；批量向量化在 PARSE 任务内部完成）；③ §5.6 的 `/admin/gate/config`、`/admin/gate/pause-batch` 两个运行时端点**未开**（只有内存开关）；④ **未与真主系统联调**（字段名逐字对齐，但没有一次真机端到端）；⑤ V1~V8 真机压测未做（单测覆盖 V2/V4/V5/V8 的**语义**，不覆盖真实负载的 P95）；⑥ 真集群 top-k 一致性验证沿用前批未做。
- **文档同步**：设计文档 §9.1 加 **I13~I15**（含代码位置与验证方式）、§9.2 勾掉 §3.2/§5 并收敛措辞、§9.3 标出第 3/5 项状态；`ai-backend/README.md` 新增「L1 业务并发闸门 `ai.gate.*`」与「阶段上报 `ai.pipeline.*`」两节 + 指标清单 + `/chat` 的 503 说明；`ai-backend/src/main/resources/application.yml`、`ai-backend/.env.example`、`ai-backend/README.md` **三处一致**；`node scripts/check-docs.mjs` **0 问题**。
- 提交按显式路径暂存（**未用 `git add -A`**）、`git commit -F <临时文件>`。

### code-1.5 — RAG 清洗阶段（§3.3 G1 + T7）+ 切片改进（§3.4 G11/G12）+ 检索级评测入口（2026-10-13，**只改 `ai-backend/**` 与文档同步行**）

- **起因**：设计文档 [`docs/RAG流水线设计与并发管理.md`](docs/RAG流水线设计与并发管理.md) **§6.3 P1-α**（"清洗 + 切片改进"，前置是 G8 评测基线）与 **§9.3 下一批建议**；本批同时把 **T7（`clean_rev` 三层防护）的 L3** 与 **检索级评测入口** 一并落地，否则"改了规则要不要重建""检索到底排对没有"两件事都无法回答。
- **范围纪律**：只改 `ai-backend/**` 与文档同步行（设计文档 §9、`ai-backend/README.md`、`ITERATION.md`、根 `README.md`）；`backend/**`、`frontend/**`、`scripts/**`、`deploy/**` **一行未动**；`git add` 全按显式路径（**未用 `git add -A`**）。
- **① 独立清洗阶段（新增 `module/clean/**`）**：
  - `TextCleaner`（接口：**纯函数**，同输入 + 同 `clean_rev` ⇒ 同输出；分两层：`cleanDocument` 先做跨页检测再逐页应用）、`RuleBasedTextCleaner`（默认实现）、`CleanOptions`（配置快照：规则清单/阈值/是否删重复段/水印词表）、`CleanContext`（整份文档 + 页来源）、`CleanResult`（`pages[].before/after` + `removed[]`/`normalized[]` + `rulesFired` + `stats`）、`CleanWork`（可变工作区，删/归一**只能经它记账**——规则作者不可能忘了留痕）。
  - **规则 C1~C8**（一条一个类，顺序即应用顺序：`c7 编码归一 → c5 表格标记 → c1 页眉页脚 → c2 页码行 → c8 水印 → c6 段级去重 → c4 断行合并 → c3 空白归一`）：`c1` 跨页重复行（≥50% 页 + 页首/页末 2 行 + 短行不参与 + 命中留痕）、`c2` 纯页码行（**先把"共 Y 页"抽成 `total_pages` 再删行**）、`c3` 空白/不可见字符归一（**表格块内不压缩对齐空格**）、`c4` 断行合并与连字符修复（条款/列表/标题**强制断行**）、`c5` 表格与正文分离（**只标记不改写**）、`c6` 段级去重（**默认只标记** `duplicate_of`）、`c7` 编码归一（全角字母数字→半角，**句读类标点 `，；：？！（）` 按设计保留**，`\uFFFD` 只统计）、`c8` 水印（**默认关**，只有正则白名单命中才删）。
  - **规则只作用于两路来源**：`text-layer` 与 `platform`（未知来源的页**原样传下去**并计入 `pages_skipped`）——"不认识就照原样传"比"顺手洗一遍"安全。
  - **阶段上报与产物**：启用 ⇒ `CLEAN` 报 `DONE`/`PARTIAL`（`pages_all_removed > 0` 即 `PARTIAL`，交人工复核）+ counters（`clean_rev`/`rules_enabled`/`rules_hit`/`pages*`/`before_chars`/`after_chars`/`removed_chars(_ratio)`/`removed_lines`/`pages_all_removed`/`duplicate_paragraphs`/`table_blocks`/`table_chars`/`replacement_chars`/`total_pages`），`clean_diff` 摘要 ≤4000 字符进 DB、全文落 `work/clean/<docId>.json`；**关闭 ⇒ `SKIPPED` + 原因 + 一个 counters 都不给**（`item_count=0`、`clean_diff` 无 `content`、不落任何产物目录）。
  - **默认关闭的回归口径**：`ai.clean.enabled=false` 时 `CleanResult.pages[].after == before`（逐字）、`removed/normalized` 为空、统计全 0 ——`CleanRevRegressionTest` 用"默认口径 + 回退切分 == `DocStore.iterChunks`"把"升级不改行为"钉死。
- **② T7 三层防护补齐（L3 可见）**：L1（切片键版本段）与 L2（向量缓存头部校验）在 `code-1.2` 已落地；本批补 **L3**：新增只读 `GET /admin/reindex/plan`（`stale_docs`/`fresh_docs`/`unknown_docs` + `needs_rebuild` + 建议 + `index_checked=false`；**只读**：不发请求、不写文件、不改索引），`ReindexService.Job` 增版本快照（`pipeline_rev`/`clean_rev`/`chunk_rev`/`clean_enabled`/`chunk_improved`）——"这次重建是哪一版规则跑的"可事后核对。同时把 `ReindexService.fullyIndexed` 与 `RetrievalService.loadChunks` 改成与入库**同一口径**（`DocumentChunker.chunksOf`），否则"索引其实已齐"会被误判成没齐、白跑一遍向量化。
- **③ 切片改进（新增 `module/chunk/**`）**：`DocumentChunker`（`chunk(cleaned, doc, options)`）+ `ChunkOptions`（配置快照）+ `common/text/TextStructure`（标题/条款/句末/表格判据**一处**，清洗与切分共用，避免"清洗说这是表格、切分当正文"）。要点：**表格整块**（780 字表格不被 500 字目标切断；超硬上限按行切并重复表头）、**硬上限 2000**（6800 字段落按句二次切，无超限切片且不丢内容）、**重叠 0.12**（按句回退、只在本页内、表格片与结构边界处不加）、**结构边界**（标题处开新片 + `section_path` 逐片记录）、**元数据**（`order_in_page`/`parent_key`/`is_table`/`table_rows`/`section_path`/`char_len`/`source`；索引 mapping 与 `_bulk` 文档都写）、**父子块**（父块 = 一页；命中后检索层现算 `parent_summary` 给模型，省一次 `read_page`；`work/chunks/<docId>.json` 带 `parents[]` 父块索引）、**回退口径**（`ai.chunk.improved=false` 走 `DocumentChunker.legacy`，与接入前**逐字一致**）。`CHUNK` counters 与 `chunk_manifest` 摘要同步扩充（`parent_count`/`table_chunks`/`max_char_len_limit`/`overlap_ratio`/`overlapped_chunks`/`over_limit_chunks` …）。
- **④ 检索级评测入口**：主源码 `module/eval/RetrievalEval`（纯函数：`recall@k`/`MRR`/`命中率`；匹配优先切片键、否则页码；`docId` 限定）+ CLI `src/test/java/com/pmgt/ai/tools/RetrievalEvalTool`（**不进 `mvn test`**、口令只从环境变量读，与既有 `TopKCompareTool` 同一先例）。**`citation_pages=null` ⇒ `SKIPPED_UNLABELED`（跳过而不是失败）**，指标分母只算已标注题、全未标注时打印 `n/a`（**不是 0**——0 会被读成"全错"）。**为什么不开 `/admin/eval` 端点**：它依赖平台网关与人工标注（开发/验收期活动）、AI 服务当前无入站鉴权（新开"能对全库跑任意 query"的端点 = 未鉴权探测面）、且与既有手工工具同一先例；逻辑仍在主源码并被单测覆盖。
- **验证**：`mvn -o -f ai-backend/pom.xml test` → **Tests run: 292, Failures: 0, Errors: 0, Skipped: 1**（改造前 **240**，新增 **52** 例：`CleanRulesTest` 18 + `DocumentChunkerTest` 11 + `RetrievalEvalTest` 8 + `TextCleanerTest` 7 + `CleanRevRegressionTest` 3 + `ReindexPlanTest` 2 + `UploadTaskCleanStageTest` 2；另 `AiSettingsBindingTest` +1）。**CLI 离线实跑**（真实评测集、全部未标注 ⇒ 不触发任何检索调用）：`题 35（已标注 0，跳过未标注 35）；recall@5=n/a，MRR=n/a，命中率=n/a`，**退出码 0**。全程用既有 `StubHttpServer` 做上报桩，**未连真主系统/真集群/真平台网关**。`node scripts/check-docs.mjs` **0 问题**。
- **测试过程中抓到的实现缺陷（都已修 + 有用例钉住）**：① **重叠前缀贴到了结构边界上**——标题片变成"上一片的尾巴 + 标题"，直接违反"标题总是边界"（用例 `structureBoundariesStartNewChunks` 暴露）；改为**边界处不加重叠**。② **表格保护依赖 C5 开启**：清洗关闭（默认）时没有 C5 标记，表格会被 500 字目标切断——切分侧补上"自己在清洗后文本上跑竖线结构识别"，两个来源取并集。③ **表格行号错位**：C3 会删多余空行，而表格区间是按"工作区行号"记的 ⇒ 切分可能把表头当正文；改为在固化结果时把区间换算成**清洗后文本**的行号。④ C4 连字符修复多补了一个空格（`inter-` + `national` 变成 `inter national`）；⑤ C2 的裸页码判据漏了 `- 4 -` 这种**两侧带破折号**的写法。
- **未做/未验证（如实登记）**：① **没有一次真机端到端**——清洗/切片/父块上卷只被单测与本地 CLI 覆盖，**没有**在真平台网关与真 PDF 上跑过"上传 → 清洗 → 切片 → 向量化 → 索引 → 检索"；② **文档题页码仍待人工标注**（用户的任务）：真实评测集 35 题的 `citation_pages` 全是 `null` ⇒ 检索级指标当前全为 `n/a`，本批只交付"有标注就能算"的入口与报告；③ `c5` 的平台 `blocks[label=table]` **bbox 匹配未做**（`BlockRef` 只有 label+bbox、无行号/行文本），无竖线的表格按正文处理；④ `c8` 只做词表（"非页首/页末高频重复行"未做）、`c1` 白名单正则未提供；⑤ 父子块**只做同页邻块**（父块 = 一页），章节树父块是 P2（接缝已备：`section_path` 逐片已算）；⑥ `opensearch` 后端上"缓存一致 ≠ 索引齐"——`/admin/reindex/plan` 明写 `index_checked=false`，**未连集群核对索引里的 `chunk_key`/`parent_key`/`is_table` 字段**；⑦ 改 `clean_rev`/`chunk_rev` 后的**真实重建未跑**（`ReindexPlanTest` 只验"计划与任务行"，写入用离线替身）。
- **文档同步**：设计文档 §9.1 加 **I16~I19**（含代码位置与验证方式）、§9.2 把 §3.3/§3.4 勾销并写清剩余未做、§9.3 加第 7 项（"真机验收 + 页码标注"收尾）、新增 `code-1.5` 验证证据与未做清单；`ai-backend/README.md` 新增「清洗阶段 `ai.clean.*`」（含 C1~C8 规则表）、「切分 `ai.chunk.*`」、「`/admin/reindex/plan` 与检索级评测」三节；`ai-backend/src/main/resources/application.yml`、`ai-backend/.env.example`、`ai-backend/README.md` **三处一致**（新增 13 个配置项）；根 `README.md` 版本行加 `code-1.5`。`node scripts/check-docs.mjs` **0 问题**。
- 提交按显式路径暂存（**未用 `git add -A`**）、`git commit -F <临时文件>`：`a25b3c0`（应用代码，35 files / +5624 −92）、文档同步（设计文档 §9 + `ai-backend/README.md` + ITERATION + 根 `README.md`）。
### code-1.6 — 发版门槛：端口 8080→8180 全联动 + 两个保守默认值 + 流水线 demo 脚本 + 出包 v3.7.1 / v1.2.1（2026-10-26）

- **起因**：本轮任务书的四件事——① 宿主机发布口 8080 改 8180（**只改对外发布口**）；② 两个保守默认值（`AI_CHUNK_IMPROVED=false`、领取租约 1800）；③ 新增 `scripts/pipeline-demo.mjs` 端到端演示兼验收；④ 出 `v3.7.1` / `v1.2.1` 两个包并 `docker load` 实测。
- **① 端口全联动（逐文件）**：
  - `deploy/docker/.env.example`：`WEB_PORT=8180` + 注释"宿主机发布口，与容器内部 8080 无关"；`PM_AI_QUERY_CALLBACK_URL` 示例改 8180；**新增** `PM_AI_PIPELINE_LEASE_SECONDS=1800`。
  - `deploy/docker/docker-compose.yml` / `docker-compose.deploy.yml`：前端端口 `${WEB_PORT:-8180}:80`；`PM_AI_QUERY_CALLBACK_URL` 兜底改 `host.docker.internal:8180`。
  - `backend/.../config/AiProperties.java`：`queryCallbackUrl` 默认值改 8180，注释写清"端口是宿主机发布口、不是容器内部 8080；改 `WEB_PORT` 时这里要同步"；`backend/src/main/resources/application.yml` 的 `${PM_AI_QUERY_CALLBACK_URL:…}` 兜底同步。
  - 单测断言同步：`AiServiceClientTest`（2 处）、`AiChatServiceTest`（1 处）。
  - `scripts/pm.sh`：main 的端口兜底 `proj_portdef` 改 8180；帮助文本改"`WEB_PORT`，默认 8180"。健康检查/提示本来就读 `main/.env`，**没有反过来硬编码**。
  - 开发脚本：`deploy/windows/start-dev.cmd`（`B_PORT=8180`，启动后端时 `set SERVER_PORT=%B_PORT%`）、`deploy/windows/stop-dev.cmd`（按 8180 停）、`local/start-project-local.cmd`、`local/stop-project-local.cmd`（本机助手，`local/` 已 gitignore，**不入库**）、`frontend/vite.config.ts`（`/api`、`/uploads` 代理 8180）、`scripts/dev-reload.ps1`（`.env` 缺 `WEB_PORT` 时兜底 8180）、`scripts/eval-ai.mjs`（默认 `--base` 8180）。
  - 文档当前态：根 `README.md`、`docs/部署与发布全流程手册.md`、`docs/AI前端与集成方案.md`、`deploy/README.md`、`scripts/README.md`、`eval/README.md`、`ai-backend/README.md`。**ITERATION 历史行一行未改。**
  - **保留 8080 的位置（及理由）**：`backend/src/main/resources/application.yml` 的 `server.port: 8080`（容器内进程端口，nginx 反代目标）；两个 compose 的 `expose: "8080"` 与容器 healthcheck `</dev/tcp/127.0.0.1/8080>`；`deploy/docker/frontend-nginx.conf` 的 `proxy_pass http://backend:8080`（2 处）；`deploy/docker/.env.example` 里说明"反代到 pm-backend:8080 / 容器内 expose 8080"的注释；`docs/AI前端与集成方案.md` 的 `location /api/ → pm-backend:8080` 与"只在 compose 内网 expose 8080"；`ai-backend/docs/知识库实施方案与路线.md` 的 `PM_API_BASE=http://pm-backend:8080`；AI 单测里的 `http://10.0.0.1:8080`（纯桩地址，与发布口无关）。**宿主发布口语义的 8080 已清零**（grep 见下）。
- **② 两个保守默认值（三处一致）**：
  - `AI_CHUNK_IMPROVED`：`ai-backend/src/main/resources/application.yml`（`improved: ${AI_CHUNK_IMPROVED:false}`）、`ai-backend/.env.example`（`AI_CHUNK_IMPROVED=false`）、`ai-backend/README.md`（表格默认列 **false**）三处一致；代码默认 `AiSettings.Chunk.improved=false` 同步。注释写清**开启条件**：先有 `eval/smoke-30.json` 的 `citation_pages` 标注与 recall@5 基线，再开 `true` 并跑 `POST /admin/reindex?force=true`；默认 `false` = 与接入前切法逐字一致。
  - `pm.ai.pipeline.lease-seconds`：`backend/src/main/resources/application.yml`、`AiPipelineProperties` 代码默认 → **1800**；`deploy/docker/.env.example` 新增 `PM_AI_PIPELINE_LEASE_SECONDS=1800`；手册 §3 主系统 `.env` 示例、§8.2 配置表、§0.2 AI 步骤提示同步。新增单测 `defaultLeaseSecondsIsConservative`（1800 且生效值不变）。
  - **谁驱动 `reclaimStaleClaims`（结论 + 证据）**：**没有定时任务**，唯一产品调用点是 `claim()`。证据：`grep -rn "reclaimStaleClaims" backend/src` → 产品代码 2 处（`AiPipelineClaimService.java:129` 调用、`:363` 定义）+ 测试 2 处（`AiPipelineClaimServiceTest:439/456`）；`grep -rn "@Scheduled|@EnableScheduling|TaskScheduler|cron|CRON|Timer|ScheduledExecutor|Quartz" backend/src/**/*.java` → **0 命中**。按任务书要求，已把"**不要加定时任务**"写进 `claim()` 与 `reclaimStaleClaims()` 的注释（并写明后果：RUNNING 被提前放回 ⇒ 同一文件被二次解析、`artifact_rev`/`attempts` 都涨且不报错；将来真要扫描必须独立开关默认关 + 判心跳 + 同一把条件 UPDATE）。
- **③ `scripts/pipeline-demo.mjs`**：Node 18+ 原生 `fetch`，**不新增 npm 依赖**；参数 `--base/--user/--pass/--token/--task-id/--dry/--timeout`，口令与令牌只从参数或环境变量读（`PM_USER`/`PM_PASS`/`AI_SERVICE_TOKEN`），脚本内无默认口令，日志与错误文案都不打印令牌；`--dry` 只 `GET /api/health`，非 dry 依次登录 → 选任务（`GET /api/ai/tasks` 或 `--task-id`）→ 11 次服务间上报（5 阶段 × 先 RUNNING 后终态，`CLEAN=SKIPPED` 带原因）→ 5 类产物 → `finish DONE` → 用户 JWT 读 `GET /api/ai/runs` 与 `GET /api/ai/runs/{runId}/pipeline` 并断言 5 阶段/5 类产物；输出"步骤/请求/HTTP/关键字段/结论"表，退出码 0/1；401/403/404/409/400 分别给下一步命令（例如 401 ⇒ 核对 `main/.env` 与 `ai/.env` 的 `AI_SERVICE_TOKEN` 是否同一个值）。
- **④ 出包与实测**：
  - `dist/pm-release-v3.7.1/`：`pm.sh`（34,548 B）+ `main/{.env.example 9,058 B, docker-compose.yml 6,852 B, 服务器部署步骤.txt 7,028 B, releases/pm-images-aarch64-v3.7.1.tar.gz 158,403,022 B}`；`dist/pm-ai-release-v1.2.1/`：`pm.sh` + `ai/{.env.example 12,390 B（AI_IMAGE_TAG=v1.2.1 / AI_CHUNK_IMPROVED=false）, docker-compose.yml 3,082 B, 服务器部署步骤-ai.txt 7,492 B, releases/pm-ai-images-aarch64-v1.2.1.tar.gz 130,654,505 B}`；两包的 `pm.sh` 与 `scripts/pm.sh` **SHA256 完全一致**（`FBD9BBD4…`）。
  - 三个镜像 `arm64/linux`（`docker image inspect`）；**`docker rmi` → `docker load` → ID 对比**：`pm-backend:v3.7.1` `sha256:b6c49109ab41e3b365f9d7c926ab7c3abfe197ac0218c390e0222f5e92820889`、`pm-frontend:v3.7.1` `sha256:f44a39a410f1230e65ef5a6571d46ddb68c4a1262ce2128453aa4bbaedf94fd3`、`pm-ai-backend:v1.2.1` `sha256:9f912b09d8ba4df548bd2dd3c3fb96058f80f0767f6d21c1a18d49db4d3697ba`，**load 后 ID 与构建产物一致**。
  - 从 load 出的镜像里 `docker cp` 出 `app.jar` 并 `jar tf`：`pm-backend`（33,869,405 B）含 `BOOT-INF/classes/db/migration-yashan/V15__ai_pipeline_flow.sql`、`AiPipelineController.class`、`AiPipelineClaimService.class`；`pm-ai-backend`（28,453,409 B）含 `PipelineGate.class`、`TextCleaner.class`、`DocumentChunker.class`、`RetrievalEval.class`。
- **⑤ 真实运行（不是"应该能跑"）**：
  - 为跑 demo，临时用 `deploy/docker/.env` 的本地库凭据把后端起在 **8180**（`SERVER_PORT=8180`，容器内部端口未改），并给本次演示进程注入一次性 `AI_SERVICE_TOKEN`（值只写在 `work/demo-service-token.txt`，**不入库、不进日志**）。
  - 启动日志显示 **V15 在本机库执行成功**：`开始执行: V15__ai_pipeline_flow.sql` → `完成并登记: V15__ai_pipeline_flow.sql` → `迁移检查完毕，共 15 个脚本`（库：`10.254.212.106:1688/PM`）。
  - `node scripts/pipeline-demo.mjs --base http://127.0.0.1:8180 --user admin --task-id 68` → **20 行检查全部 HTTP 200/OK**：探活 `db=up`、登录 200、5 阶段 RUNNING/DONE（CLEAN→SKIPPED）、5 类产物 `rev=1`、`finish DONE` 200、`GET /api/ai/runs?attachment_id=1326` 可见 `run-68`、详情 `stages=5 artifacts=5`，**退出码 0**。
  - `node scripts/pipeline-demo.mjs --dry`（服务未起时）→ 明确打印"服务不可达（fetch failed：ECONNREFUSED）"+ 下一步命令，**退出码 1**（`--dry` 不是"永远成功"的摆设）。
- **验证数字**：`mvn -o -f backend/pom.xml test` → **Tests run: 246, Failures: 0, Errors: 0, Skipped: 0**；`mvn -o -f ai-backend/pom.xml test` → **Tests run: 292, Failures: 0, Errors: 0, Skipped: 1**；`node scripts/check-docs.mjs` → **总表 61 行 / 明细 61 段，体检 24 份 Markdown，问题 0 处**。
- **本轮踩到的真坑（值得记住）**：`edit` 工具改写 `scripts/make-release.ps1` 时**去掉了 UTF-8 BOM**，Windows PowerShell 5.1 按 GBK 解析 → 满屏"Array index expression is missing"假语法错误、打包直接失败；给 `make-release.ps1` / `dev-reload.ps1` **补回 BOM** 后一次通过。**改 `.ps1` 必须复验 BOM**（`.ps1` 是 UTF-8+BOM，其余文本是 UTF-8 无 BOM）。
- **未做/未验证（如实登记）**：① 生产两台服务器上的 `pm.sh status`、网关健康检查、nginx 反代**没有实机验证**（本机只有 x86 + QEMU，镜像只验证到"内容正确 + 能 load"）；② demo 用的是**已有 DONE 任务**（task 68），`finish` 走的是"DONE → DONE"幂等分支，**`QUEUED → RUNNING → DONE` 这条迁移没有被脚本走到**（脚本刻意不替你 `claim`）；③ AI 主动 `/claim` 轮询仍未开启（`code-1.2` 的登记项），因此 **AI 侧 `AI_PIPELINE_LEASE_SECONDS=90` 那条路径未真机验证**，当前推送模式生效的是主系统 1800；④ 本机 `deploy/docker/.env` 指向的崖山库被本轮的启动/demo **写入过**（V15 建表 + run-68 的 5 阶段/5 产物），这是真实副作用，不是"只读验证"；⑤ 包的 `.env.example` 在 Windows 工作区是 CRLF（`core.autocrlf=true`，git 入库为 LF，与历史包一致），服务器上按手册 `cp` 后未复核 CRLF 对 `docker compose` 的影响。
- **提交**：代码+配置+文档**一个提交** `9ecbfca`（34 files / +729 −85；显式路径暂存，**未用 `git add -A`**；`git commit -F` 传中文正文）；随后回填本节提交列（本条回填提交不单独登记哈希），再 `git push origin main` + `git fetch -q` 校验 `HEAD == origin/main`。

### code-1.7 — 跨存储附件可见标识：批量"可用性"探测 + 前端标签与交互降级 + "本地不要上传附件"写进文档与脚本（2026-10-26）

- **起因（要解决的到底是什么）**：库是**共享**的（开发机连的就是生产崖山库），而 `app.storage.type=local` 时附件字节**只写在开发机磁盘**上。于是本地用 local 模式传的附件，到服务器上必然"文件缺失"（历史事故：**412 条孤儿附件**，服务器点预览/下载一律 404「附件文件缺失」）。此前界面完全不标，用户只能靠一次次 404 猜原因；这轮把"读不到"变成**可见 + 可理解 + 不再发无谓请求**，并把"本地不要上传附件"的纪律写进文档与脚本。
- **① 后端（`backend/**`）**：
  - `GET /api/attachments/availability?ids=1,2,3`（用户 JWT 即可；别名 `attachmentIds`，两者都给时以 `ids` 为准）。
  - `AttachmentAvailabilityService`：**元数据一次批量查**（`selectBatchIds`，不循环查库）→ 逐个 `attachmentStorage.stat(filePath)`：`stat != null` ⇒ `available=true` + 存储侧 `size`；`null` ⇒ `false` + `当前存储中不存在该附件文件`；异常 ⇒ **只影响这一条**（`available=false` + 同一句通用原因），日志只记 `id + 存储类型 + 异常类型`（**不记 message/堆栈**：OBS 异常文案可能带 endpoint/桶名/对象 key 全名）。
  - **上限 50**（`MAX_IDS`，去重后计数）：空 / 全是空格 / 非正整数 / 超上限 → **真实 HTTP 400** + 说明上限（`AttachmentAvailabilityException` + `GlobalExceptionHandler` 单开一个分支；响应体仍是统一信封 `{code,message,data}`）。**为什么这唯一一处用真实 400**：前端探测失败是**静默降级**，参数错误必须靠 HTTP 状态才能被发现；与 `AiQueryException`/`AiPipelineException` 同一取舍，代码注释写清了。
  - **不泄漏**：响应只有三句通用中文（`当前存储中不存在该附件文件` / `附件记录不存在（可能已被删除）`），没有 OBS 端点/AK/SK/对象 key 全名/异常堆栈；`size` 只取存储侧值，**不回落** `attachment.file_size`（那正是要被验证的值）。
  - **60 秒内存缓存（只给本接口）**：键 = `id + filePath + 存储类型`。类注释写明两件事：为什么可以缓存（OBS 上每次探测是一个 HEAD，一个项目 50 条就是 50 次往返；"存在性"秒级内不变，代价只是"刚重新上传/刚修好后最长 60 秒仍显示不可读"）与**键为什么必须含 `filePath`**（重新上传后 `file_path` 会变，只用 id 会把"旧路径不存在"的结论套到新文件上）；`local`/`obs` 下同一 `file_path` 指向不同对象，故键里还要有存储类型。纯内存、重启即清空，不存在与库对账问题。
- **② 前端（`frontend/**`）**：
  - `types/index.ts`：`AttachmentAvailabilityItem` / `AttachmentAvailabilityResult`；`AttachmentItem` 增**客户端字段** `available?: boolean`（`undefined` = 未知 ⇒ 不显示标签）。
  - `api/http.ts`：`api.get` 新增 `opts.silent`（走**静默实例**：失败不弹全局 toast，401 仍回登录页），鉴权头注入抽成 `withAuth` 两实例共用。
  - `api/project.ts`：`attachmentApi.availability(ids)`（`timeoutMs: 8000` + `silent: true`）。
  - `hooks/useAttachmentAvailability.ts`：附件列表加载后**按 50 个一批**批量探测（不每行发一个请求），卸载/换项目丢弃在飞响应；**任一批失败只让这批"没有结论"**（不 toast、不让列表报错），成功批照常显示标签。
  - `components/AttachmentAvailabilityTag.tsx`：`Tag color="warning"` **`本地附件·当前存储不可读`** + Tooltip 完整说明；标签与提示文案**同一处定义**。`available !== false`（含未知）**不渲染任何东西**。
  - 覆盖与降级：**附件中心列表**（行内标签 + 下载按钮拦住）、**阶段卡片芯片**（`.pm-chip-unreadable` 虚线警告色 + Tooltip）、**合同附件**、**付款凭证**、**预览弹窗**（头部标签 + 正文说明 + 下载按钮）；不可读附件点**下载**=`preventDefault` + 同一句提示（**不发请求**），点**预览**仍开弹窗但弹窗**一个取字节请求都不发**（比一次 404 + toast 多一层上下文）；AI 引用/文档库打开预览前追加**一次单条探测**（失败静默，`available` 未知时行为与改动前一致）。
- **③ 同轮修掉的真 bug：流水线列表把阶段级状态当任务级筛选（真机 400）**：真机一进「解析流水线」页签就报
  `GET /api/ai/runs?status=PENDING → 400 status 非法：PENDING`。根因是 `PENDING` 属于**阶段级**
  （`ai_pipeline_stage.status`），任务级（`attachment_ai_task.status`）只有 QUEUED/RUNNING/DONE/PARTIAL/FAILED/CANCELLED/DEAD
  ——前端把两套枚举当一套用了，而且角标为"进行中"发了两次请求（其中一次就是 `PENDING`）。
  修法两端一起：**后端** `AiPipelineQueryService.parseStatuses` 支持逗号分隔多值（`QUEUED,RUNNING`，去重保序、单值兼容），
  收到 `PENDING`/`SKIPPED` 时**报错直接点明"这是阶段级状态，任务级请用 QUEUED,RUNNING"**；**前端**
  `types/ai.ts` 拆成 `AiPipelineTaskStatus`（7 态）与 `AiPipelineStageStatus`（7 态，含 PENDING/SKIPPED）两套类型与各自常量，
  `AiPipelineStatus` 只留作**显示字典**的键，`isPipelineActive` 改回任务级 `QUEUED/RUNNING`（以前把 PENDING 当进行中，
  反而漏掉了 QUEUED 的行），角标改成**一次** `status=QUEUED,RUNNING`，并删掉会诱导混用的 `AI_PIPELINE_STATUS_OPTIONS`（当时无人使用）。
  同一轮把前端所有"列表/筛选"参数与后端枚举对了一遍（见报告"检查过的接口 × 参数 × 结论"）。
- **④ 文档与脚本限制**：`scripts/README.md` §0.3「三条硬约定」→「**四条硬约定**」，新增第 4 条 **本地不要上传附件**（local + 共享库 ⇒ 孤儿附件；真跑上传**必须用独立库**并清 `UPLOAD_DIR` + 库；判断口诀"**共享库 + local 存储 ⇒ 别传附件；要传就换独立库**"）；`scripts/pipeline-demo.mjs` 头部与 `--help` 写明"**本脚本不上传附件；如需真跑上传请用独立库**"；`docs/附件与预览方案.md` 新增 §6（接口/样例/前端行为/代价）；`docs/部署与发布全流程手册.md` 附件存储段与 §5 A3 加"**跨存储上传的附件会在服务器不可读，界面会标『本地附件·当前存储不可读』**"；`docs/RAG流水线设计与并发管理.md` §9.1 加 **I21**（附件可用性）与 **I22**（状态筛选）。
- **验证（真实输出）**：`mvn -o -f backend/pom.xml test` → **Tests run: 260, Failures: 0, Errors: 0, Skipped: 0**（基线 **246**，新增 **14** 例：`AttachmentAvailabilityEndpointTest` **9** 例——全可用 / 全不可用 / 混合逐条独立 / 记录不存在 / **超上限真实 400** / 单条存储异常隔离 / **不泄漏**（断言响应体不含 endpoint、AK、SK、桶名、对象 key、堆栈）/ `attachmentIds` 别名 / 60 秒内只 stat 一次；`AiPipelineQueryServiceTest` 新增 **5** 例——单值照旧 / 多值去重保序 / **多值真的进 `WHERE … IN`** / `PENDING` 400 且消息含"阶段级"与"QUEUED,RUNNING" / `SKIPPED` 与空 token 被拒）；`cd frontend && npm run build` → **0 错**（`✓ built in 13.24s`）；`node_modules\.bin\tsc.cmd --noEmit --noUnusedLocals --noUnusedParameters` → **无输出**；`node scripts/check-docs.mjs` → **0 问题**。五种真实请求/响应样例由测试落盘到 `backend/target/attachment-availability-samples.txt`（`target/` 不入库，报告直接引用）。
- **真机验证（源码实例 `SERVER_PORT=8181`，同一个崖山库；不是在 8180 的旧镜像上）**：① `GET /api/ai/runs?status=RUNNING` → HTTP 200；② `?status=QUEUED,RUNNING` → **HTTP 200**（多值生效）；③ `?status=PENDING` → **HTTP 400** + `status 非法：PENDING——PENDING 是【阶段级】状态（ai_pipeline_stage.status），任务级没有它；按任务级筛选「进行中」请用 QUEUED,RUNNING。任务级合法值：QUEUED/RUNNING/DONE/PARTIAL/FAILED/CANCELLED/DEAD`；④ `GET /api/attachments/availability` 在**真实库 + 真实本地盘**上跑出**混合**结果：同一次响应里 id 963/964 `available=true,size=990`，其余 `available=false` + 「当前存储中不存在该附件文件」；⑤ 51 个 id → **HTTP 400**「一次最多探测 50 个附件 id（本次 51 个），请分批查询」；⑥ 不带 token → `{"code":401,...}`（宿主端口探针是 8180 的旧镜像，其 `QUEUED,RUNNING` 仍 400，正好反证修复前状态）。
- **代价（一句话）**：一个项目 N 条附件 ⇒ N 次存储元信息查询（OBS 上 N 次 HEAD），按 50 一批串行、60 秒内复用后端结论；换来的是"服务器上不会再有人对着 404 猜原因"，以及本地测试附件一眼可辨。
- **未做/未验证（如实登记）**：① **未在真 OBS 上验过可用性探测**——桩存储覆盖了语义（可用/不存在/抛异常），真机验证用的是 `local` 存储 + 真实库；OBS `getObjectMetadata` 的真实延迟、无权限/桶不存在的失败形态、以及"50 个 id 的真实耗时"未实测；② **没有出包**（本轮不出 `v3.7.2`，`v3.7.1` 因此变旧；等指令再出）；③ **前端未在浏览器里做端到端**（按项目约定：类型检查 + 构建 + 数据/接口核对即收尾，交互效果由用户刷新确认）；④ 界面上的标签"肉眼可见"这一步**还没被人眼确认过**（数据链路已用真机 curl 验过）；⑤ 临时源码实例（8181）启动时会执行既有的"残留上传任务标失败"逻辑（本轮库里没有残留任务，未产生写入），验证完已停止并清理临时目录。
- **提交**：**两个提交**（显式路径暂存，**未用 `git add -A`**；`git commit -F` 传中文正文、消息文件用 .NET 写 UTF-8 无 BOM——`Set-Content -Encoding UTF8` 在 PowerShell 5.1 下会给消息加上 BOM，首次提交首行因此多了 `\uFEFF`，已 amend 修掉）：`17f7151`（原 `e5d7dcc`）`fix(ai-pipeline): 列表任务级状态筛选支持多值，前端不再发阶段级 PENDING`（6 files / +238 −42）、`d1523a1` `feat(attach): 跨存储附件可用性探测与可见标识 + 本地不上传附件纪律`（21 files / +1209 −29，含 `ITERATION` 与三份文档）；本条为回填提交，随后 `git push origin main` + `git fetch -q` 校验 `HEAD == origin/main`。

### code-1.8 — 两个真机缺陷：孤儿 AI 文档让文档库列表 500（不可变 Map `.get(null)` NPE）+ AI 镜像不该自带运行期 `work/`（2026-10-26）

- **起因**：本地 `v3.7.2` 真机上打开「AI 与知识库 → 文档库」必然报"系统繁忙"。`GET /api/ai/documents?page=1&size=10` 回 HTTP 200 但 `{"code":500,"message":"系统繁忙"}`（统一信封把异常包成了 200，所以只看状态码会以为接口正常），服务端日志：
  ```
  java.lang.NullPointerException: null
      at java.base/java.util.Objects.requireNonNull
      at java.base/java.util.ImmutableCollections$MapN.get
      at com.pmgt.module.ai.service.AiDocumentService.list(AiDocumentService.java:130)
  ```
  同一轮还发现新部署的 AI 服务一启动就"自带"陌生文档——正是这些孤儿文档触发了上面的 500。
- **① Bug1 根因**：文档列表以 AI 服务的文档列表为骨架，用 `doc_id` 反查 `attachment.ai_doc_id` 补业务字段。**孤儿文档**（AI 侧有、主系统没有任何附件引用它）⇒ `projectIdByDoc` 里没有这个 `doc_id` ⇒ `pid = null`；而 `AiScopeResolver.projectNames(projectIds)` 在 `projectIds` 为空时返回 **`Map.of()`（不可变 Map）**，`MapN.get(null)` 走 `Objects.requireNonNull` ⇒ NPE ⇒ 整页 500。
  - **为什么既有单测没抓到**：只要还有**一个**附件能算出项目，`projectNames` 返回的就是可变 `LinkedHashMap`，`get(null)` 只是返回 null、不抛错。既有用例 `列表用docId反查附件补齐项目与附件id` 正好有"项目一"打底，所以缺陷被掩盖。**复现条件是把"一个带项目的附件都不给"**。
  - **修法**：`AiDocumentService.list()` 里 `String projectName = pid == null ? null : projectNames.get(pid);`（守卫写在**取值处**，而不是指望 `projectNames` 永不为空）；`toVO` 的 `projectName` 直接输出，**删掉原来的 `"未知项目"` 伪造兜底**——算不出归属就是 null，由前端显示空态。
  - **行为变化（如实登记）**：项目已被删除、但附件仍指向它的文档，以前显示 `"未知项目"`，现在也是 `projectName=null`（按本轮要求"不要伪造"）。前端 `AiPage.tsx` 的列渲染是 `v || '-'`，因此当前显示 `-` 而不是"未关联项目"（未改前端）。
- **② 同类审计（这是一类 bug，不止一处）**：全仓 `Map.of()` / `Map.copyOf()` / `Collectors.toMap` 产出点共 **24 处**，逐个看它被 `.get(...)` / `.getOrDefault(...)` 消费时**键是否可能为 null**：

  | 位置 | 不可变 Map 来源 | 键可能为 null | 处理 |
  | --- | --- | --- | --- |
  | `AiDocumentService.list:130` | `AiScopeResolver.projectNames()` → `Map.of()` | **是**（孤儿文档 pid=null） | **已修**（真机 NPE 元凶） |
  | `AiQueryService.payments` 的 `projectName` | 同上 | **是**（`Payment.project_id` 可为 null：付款走 contractId 那条 OR 分支时也命中） | **已修**（`getProjectId() == null ? null : ...`） |
  | `AttachmentController.toTaskVO` 的 `phaseName`/`bizName` | `phaseNameOf`/`contractNameOf` → `Map.of()` | **是**（`biz_id` 为 null 的单条上传任务） | **已修**（`getBizId() == null ? null : ...`） |
  | `AiTaskService.toVO:408` | `projectNames()` | 是 | 原本已有守卫（本轮未改，作为正面范式） |
  | `AiPipelineQueryService.fill:352` | `projectNames()` | 是 | 原本已有守卫（本轮未改） |
  | `ProjectService.optionalName:729` | `userNameMap()` → `Map.of()` | 是 | 原本已有守卫（本轮未改） |
  | `AiAnswerAdapter:86` | 自身 `byDocId` | 是 | 原本已有守卫（本轮未改） |
  | `AiQueryService.scopeText` 的 `names.get(pid)` | `projectNames()` | 否（pid 来自作用域令牌，已过滤 null） | 不改（无风险） |
  | `AiQueryService.contracts` 的 `projectNames.get(pid)` | `projectNames()` | 否（pid 来自 `project_contract` 关联表） | 不改（无风险） |
  | `StatsService` 的 `nameOf.getOrDefault(...)` | `Collectors.toMap`（**可变 HashMap**） | 否（HashMap 允许 null 键） | 不改（无风险） |
  | `AiPipelineStateMachine.allowedTaskTargets` | `Map.copyOf` 的迁移边表 | 否（`normalize(null)` 归一成 `""`，而 `""` 是合法键） | 不改（无风险） |
  | `AiPipelineStages.stageOfArtifact` | `Map.of` 的产物→阶段表 | 否（入口先判 `artifactType == null`） | 不改（无风险） |
  | `ProjectMetricsService` / `ProjectService` 的 `phasesByProject`、`paymentsByProjects`、`attachmentCountByPhase`、`childCounts` | `Map.of()` | 否（键都是 DB 主键/外键，非空） | 不改（无风险） |
  | `AiJson.text/longValue/...` | `Map.of()`（非 Map 入参时） | 否（键是常量字面量） | 不改（无风险） |
  | `AiScopeResolver.latestTaskByAttachment` → 三处 `.get(att.getId())` | `Map.of()` | 否（`attachment.id` 非空） | 不改（无风险） |

  合计：**3 处修改**（1 处真机已触发 + 2 处同类风险），**4 处本来就有守卫**，**17 处键恒非空**。
- **③ Bug2 查证与修法（结论与任务书描写的"镜像 COPY 了 work/"不同，以实测为准）**：
  - **镜像里没有 `work/`**：`docker export`（不启动容器，避免挂载干扰）镜像根文件系统后 `tar -t` 只有 `app/app.jar`；`docker history` 也只有 `COPY /app/target/pm-ai-backend-*.jar app.jar` 一层。`docker exec pm-ai-backend ls /app/work` 看到的那批文件（`docs/ chunks/ pages/ samples/ vectors/ tasks.json`，日期 2026-09-20）来自**本机 bind mount**：`ai-backend/docker-compose.deploy.yml` 的 `- ${AI_WORK_DIR:-./work}:/app/work`，而本机 `-p ai-local` 从 `ai-backend/` 目录起、`AI_WORK_DIR` 未设 ⇒ 挂的是 `ai-backend/work`（开发机 2026-09-20 留下的运行期数据）。`docker inspect` 的 `.Mounts` 可直接核对。
  - **但 `.dockerignore` 之前确实没生效**：AI 镜像的构建命令是 `docker build -f ai-backend/Dockerfile .`，**构建上下文 = 仓库根**，Docker 只读上下文根目录的 `.dockerignore`，所以 `ai-backend/.dockerignore` 从来没参与过（它只在"上下文=ai-backend/"时才有意义，而那个上下文跑不了这份 Dockerfile 的 `COPY ai-backend/...`）。仓库根 `.dockerignore` 之前排除了 `backend/target`，**漏了 `ai-backend/work` 与 `ai-backend/target`**。
  - **修法**：① 仓库根 `.dockerignore` 增 `ai-backend/work`、`ai-backend/target`、`ai-backend/.env`（现在构建上下文不再上传 `target` 的 **27.1 MB / 490 文件**与 `work` 的 **0.4 MB / 53 文件**）；② `ai-backend/.dockerignore` 保留 `work/`、`target/`、`.env`、`*.log` 并**写清"`work/` 是运行期数据，绝不能进镜像"**及"即便漏写，仓库根 `.dockerignore` 也兜着"；③ `ai-backend/Dockerfile` 在 `VOLUME ["/app/work"]` 上方写明**刻意不 COPY `work/`**（它只是运行期挂载点）。
  - **新部署为什么不会再"自带文档"**：新环境没有任何 bind mount 数据源，`/app/work` 是空目录（或命名卷），启动时自建子目录。本机为了复现 Bug1 仍然挂 `ai-backend/work`，**这是刻意保留的现场数据，不是镜像内容**。
- **④ 单测（`backend/src/test/java/com/pmgt/module/ai/service/AiDocumentServiceTest.java`，新增 5 例，该类由 6 → 11 例）**：
  - `孤儿文档无关联附件时列表不抛NPE且项目名为null`（**原缺陷复现用例**：AI 侧有文档、`attachment.ai_doc_id` 无匹配 ⇒ 断言 `total=1`、`attachmentId=null`、`projectId=null`、`projectName=null`、`indexStatus=READY`、`pageCount=2`、估算切片 2 片）
  - `按项目过滤时孤儿文档被排除`（`projectId=1` ⇒ `total=0`、records 空）
  - `有匹配附件时项目名与索引状态保持不变`（回归：附件 `ai_index_status=PARSING` ⇒ 列表必须以附件表为准给 `PARSING`，项目名仍是"项目一"）
  - `keyword过滤对孤儿文档同样生效`（文件名子串 / `doc_id` 子串各命中 1 条且项目名仍为 null / 匹配不到为 0）
  - `页码越界返回空页但total仍是过滤后总数`（`page=99` ⇒ records 空 + total=2；`size=100000` ⇒ 按上限 500 处理；`page=0&size=0` ⇒ 夹到 1）
  - **复现证据**：把 `list()` 里那行临时改回 `projectNames.get(pid)` 后重跑该类 → `Tests run: 11, Errors: 2`，堆栈正是 `java.util.ImmutableCollections$MapN.get(ImmutableCollections.java:1232)`（与真机栈同一条）；改回即 `11/0/0`。
- **⑤ `page`/`size` 口径核对（未改口径）**：`AiDocumentService.slice()` 已有 clamp —— `page` 下限 1、`size` 夹在 **[1, 500]**（上限 500 是给前端"引用兜底"一次拉全量用的，见代码注释），`page` 越界返回空列表但 `total` 仍是过滤后的总数。本轮只补了用例，没有动数值。
- **验证**：`mvn -o -f backend/pom.xml test` → **Tests run: 265, Failures: 0, Errors: 0, Skipped: 0**（基线 **260**，新增 5）；`node scripts/check-docs.mjs` → **0 问题**；出包 `dist/pm-release-v3.7.3/`（镜像包 158,413,424 B）与 `dist/pm-ai-release-v1.2.2/`；本地按 `IMAGE_TAG=v3.7.3` / `AI_IMAGE_TAG=v1.2.2` 重启后两条真机 curl 见"真机验证"。
- **真机验证（`v3.7.3` + `v1.2.2`，`pm-ai-backend` 挂的仍是开发机 `ai-backend/work`，所以孤儿文档在）**：`POST /api/auth/login`（`{"account":"admin","password":"123456"}`）→ 取 token → `GET /api/ai/documents?page=1&size=10` → `code=0`、`total=1`、该条 `attachmentId=null`/`projectId=null`/`projectName=null`/`indexStatus=READY`（修复前同一请求是 `code=500`）；`GET /api/ai/runs?status=QUEUED,RUNNING` → HTTP 200。
- **未验证（如实登记）**：① **没有在真机复现"全新部署"**——本机 AI 容器为保留 Bug1 现场仍挂 `ai-backend/work`，所以"新部署 `/app/work` 为空"是由镜像根文件系统无 `app/work` + 无挂载时的 `VOLUME` 语义推断的，**没有跑过一次干净的命名卷启动**；② 没有把 `v1.2.2` 镜像推到任何服务器/仓库，服务器侧的 `ls /app/work` 未复核；③ 前端未改也未重建（`pm-frontend:v3.7.3` 与 `v3.7.2` 是同一批层），"未关联项目"的文案仍是 `-`；④ `Collectors.toMap` 在生产里键恒非空是**读代码得出的结论**，没有对真实库做"是否真存在 null 外键"的 SQL 核查；⑤ `AiQueryService.payments` 与 `AttachmentController.toTaskVO` 两处同类修复**只有代码审查，没有专门用例**（构造 null 键需要额外的 mapper 桩，本轮未加）。
- **提交**：`b99acb9`（显式路径暂存，未用 `git add -A`；`git commit -F` 传中文正文），随后回填本节提交列，再 push + `git fetch -q` 校验。

### code-1.9 — H1 守卫跨线程缺陷：附件解析全量失败（2026-11-03，**只改 `ai-backend/**` 与文档**）

- **起因**：真机执行解析，`run-101`（扫描件）与 `run-102`（文本 PDF）双双 FAILED；前者报「未从文件中提取到任何文本」，后者报「违反 L1→L2 获取顺序（H1）」。
- **根因**：H1 守卫的判据是 `PipelineGate.HOLDER`（普通 ThreadLocal），只认「本线程持牌」；而模型调用早在 `d72f608`（2026-10-10）就搬到了 `EmbedBatcher` / `PlatformOcrClient` 的自建池，H1 是 `d01b60e`（2026-10-13）才加的守卫 ⇒ 池线程看不到任务线程的上下文，合法解析被判违规。扫描件受害更隐蔽：OCR 逐页失败被 `runBatch` 兜成空页，`doc.error` 仍为空，上层只报「未提取到任何文本」。
- **为什么单测没抓住**：端到端用例 `UploadTaskStageReportTest` 用 `TstRegistry.l2()` 显式关闭 H1 守卫（`setH1GuardEnabled(false)`），恰好跳过唯一的问题点；唯一正面覆盖 H1 的 `PipelineGateTest` 是「裸线程 + 裸 L2」，不经过任何池。
- **改动**：① `PipelineGate` 新增两态 `GateContext`（准入 / 旁路）、`hasContext()`、`wrap(Callable/Runnable)`、`withL1Bypass(Supplier)`、`runWithL1Bypass(Runnable)`；② `ModelRegistry` 的守卫判据改为 `hasContext()`，文案给出 `wrap` 的正确写法；③ `EmbedBatcher` / `PlatformOcrClient` / `ReindexService` 三个池提交点加 `wrap`，重建补 `BATCH.REINDEX` 准入；④ `/health` 探活与 `/ocr/file` 走显式旁路（能穿过池），`/analyze` 与 `POST /documents` 补 `admitInteractive`；⑤ `ai.gate.enabled=false` 时 `admit` 写入旁路上下文（原来「关闸门」比「开闸门」更糟：全线拒绝）；⑥ OCR 全页失败时把首错（含页号）上浮到 `doc.error`；⑦ `/health?with_metrics=true` 顶层输出 `h1_violations`。
- **验证**：`mvn -o -f ai-backend/pom.xml test` → **298 例 / 0 失败**（基线 292，新增 6：`GateContextCrossThreadTest`——开守卫验「不 wrap 必拒 / wrap 放行 / 旁路穿池 / 关闸门放行 / 无上下文不伪造 / EmbedBatcher 真实池」）；端到端用例改用 `TstRegistry.l2Guarded`；镜像 `pm-ai-backend:v1.2.3` 经 `jar tf` 确认含 `PipelineGate$GateContext.class`；**本地真网关冒烟**：`/health?with_llm=true` → `{"ok":true,...}`（修复前是 H1 报错）、`/ocr/file` 测试图 → `text` 非空且 `failed_pages=[]`（修复前 `text=""`、`failed_pages=[1]`）、`h1_violations=0`。
- **未做（如实）**：P1 上报链路（`run_id` 透传 + `AI_PIPELINE_ENABLED` + 主系统轮询投影）未做，`/ai` 任务流抽屉仍只有事件、没有阶段/产物；未做真机附件复跑（部署后由用户验证）；未加「新增池必须 wrap」的架构门禁。
- **提交**：`0ccb7e6`

### code-1.10 — P1 解析流水线上报打通（2026-11-03，**主系统 + `ai-backend`**）

- **起因**：`code-1.9` 修好解析后，`/ai` 的任务流抽屉仍然只有两条事件、没有阶段/产物。查下来是三个断点叠加：上报开关默认关、`/upload-tasks` 只收 `file+dpi`（AI 只能自建 `upload-<uuid>`，主系统只认 `run-<taskId>` ⇒ 必然 400）、400 又被 best-effort 吞掉 ⇒ 静默空白。
- **改动（主系统）**：`AiServiceClient.submitParse` 新增 5 参重载，multipart 带 `run_id` / `project_id`（3 参保留给测试）；`AiTaskService.submit` 传 `AiPipelineKeys.runIdOf(task.getId())` 与 `projectId`；`AiPipelineQueryService` 对"零阶段"的运行返回 `projection_note`（三个自查点），**不改库、不伪造阶段行**。
- **改动（AI）**：`POST /upload-tasks` 接收 `run_id` / `project_id` / `task_key`；`UploadTask` 记 `run_id` 并在详情回显；`run()` 只在"上报已启用且 run_id 非空"时开 `RunContext`，缺失则 WARN 一次并整条跳过（不再发注定被拒的请求）；`UploadTaskService` 新增 7 参 `submit`，旧的 4/6 参保留。
- **配置**：AI 的 `.env.example` 把 `AI_PIPELINE_ENABLED` 改为 **true**，并写明必须同时填 `AI_PIPELINE_BASE_URL`（主系统宿主 IP + 8180，**不能 127.0.0.1**）与 `AI_SERVICE_TOKEN`；主系统 `.env.example` 的 `AI_SERVICE_TOKEN` 注释改为**双向**语义（出站发给 AI、入站校验 `/api/ai/pipeline/**`，留空 = 全部 401）。
- **验证**：`ai-backend` **300 例 / 0 失败**（新增 2 例：`run_id` 透传后所有上报都在 `/runs/run-42/` 下；无 run_id 时 0 次回调）；主系统 **265 例 / 0 失败**（断言 `submitParse` 收到 `run-<taskId>` 与项目 id）；**本地桩端到端**（假主系统 + 真 AI 服务）：提交 `run_id=run-7`、`project_id=55` 的图片任务，桩按序收到 PARSE(RUNNING/DONE) → page_digest → CLEAN(SKIPPED) → clean_diff → CHUNK → chunk_manifest → EMBED → embed_batch → INDEX → DONE → finish，全部 `/api/ai/pipeline/runs/run-7/` 且 `X-AI-Service-Token` 存在。
- **未做（如实）**：没有在真主系统 + 真崖山库上跑一遍完整回写（本地桩不校验状态机与表约束，交给部署后验证）；主系统的 `projection_note` 未在浏览器里人眼确认（按约定只做接口/构建核对）。
- **提交**：`ca10c36`

### code-1.11 — 部署自动化：`.env` 三态合并（`pm.sh env-merge`）+ 开发机一键发布（`deploy.ps1`）（2026-11-03）

- **需求**：① 迭代后模板可能新增/修改/删除键，服务器 `.env` 里存着数据库口令、`JWT_SECRET`、OBS AK/SK、LLM key，**既不能回传也不能被覆盖**，手工 diff 慢且易漏；② 想要"开发机一条命令：上传 → 替换 → 重载 → 启动 → 本地同步看日志"。
- **`pm.sh env-merge <main|ai> [--dry-run]`**（三态合并：新模板 / 现状 / 上次模板基线 `.env.template-state`）：新增键补齐（密钥留空提示）；当前值==基线（没改过）跟随新模板；当前值!=基线（改过）保留并标注；**密钥类永不覆盖**；**拓扑/存储/端口类即使模板默认值变了也不跟随**（`APP_STORAGE_*`/`YASHAN_*`/`WEB_PORT`/`AI_BIND_IP`/`VEC_*`/`UPLOAD_VOLUME`/`IMAGE_TAG` 等）；模板已删除的键只报数量、绝不自动删；改写前备份 `.env.bak.<时间戳>`（保留 5 份）；日志与 `--dry-run` 里密钥只露首尾 2 位。
- **接入升级**：`bash pm.sh upgrade <工程> <包>` 在 load 之前自动跑 `env-merge`（新版本要用的新键先补齐，避免"容器起来才发现缺配置"）；合并失败则不启动任何容器。
- **`scripts/deploy.ps1`**：解析 `dist/` 包 → 检查免密 ssh/建目录 → 逐个 `scp`（`pm.sh` + 工程目录，不用通配符）→ `bash pm.sh upgrade` → `pm.sh status` → 打印并保存最近 N 行日志（`-Tail`，默认 200，落 `.workbuddy/deploy-logs-*.log`）；`-Follow` 持续跟踪；失败自动带回最近 80 行容器日志；`-SkipUpload` 只跑远端。原生调用统一包在临时降级 `$ErrorActionPreference` 的函数里（PS 5.1 的 NativeCommandError 坑，与 `db-sql.ps1` 同手法）。
- **验证**：`bash -n scripts/pm.sh` 通过；用 `bash:5` 容器跑离线回归（`main/.env` 含真密钥 + 基线 + 新模板）：密钥/自定义值/未知键/行尾注释全部保留，`AI_AUTO_PARSE` 跟随更新，`IMAGE_TAG`/`APP_STORAGE_TYPE` 作为环境相关键保留，新增两键追加在文件末尾，第二次运行报"无需变更"（幂等），改写前生成 `.env.bak.<时间戳>`；`deploy.ps1` 经 PowerShell Parser 校验无语法错，缺包/连不上 ssh 均给出可照做的提示（不打印原始栈）。
- **未做（如实）**：没有在真实服务器上跑过 `deploy.ps1` 全流程（需要目标机与免密登录，交由首次使用验证）；`-Follow` 与 `-Project all` 同时使用时只跟 main（已提示）；未做 Windows→Linux 换行/编码的额外处理（`.env` 按行读写，CRLF 会在读取时剥掉）。
- **提交**：`390fb2a`

### code-1.12 — 部署入口重构：原子动作 + 双端菜单 + 可回滚（2026-11-03）

- **起因**：发布脚本越堆越多（make-release / deploy / pm.sh …），失败后只能从头再来；且主系统（v3.x）与 AI（v1.x）版本线不同，`-Project all` 用一个版本号会找错包。
- **原子划分**：`scripts/lib/Pm.Tools.ps1`（输出/交互/脱敏/ssh-scp 参数/包解析/配置）与 `Pm.Actions.ps1`（`Invoke-PmBuild/Upload/Deploy`、`Show-PmStatus/Logs`、`Get-PmHistory`、`Invoke-PmRollback`、`Test-PmEnvironment`）。入口脚本只做编排，不再各写一套 ssh 参数。
- **Windows 统一入口** `scripts/pm.ps1`：**强制 PowerShell 7**（低于 7 直接提示并退出）；菜单 9 项（构建/上传/升级/日志/跟踪/回滚/一键/改目标/自检），也支持 `-Action build|upload|deploy|logs|rollback|all|doctor`；目标/版本/端口/私钥记在 `.workbuddy/deploy-config.json`（**不含密钥**）；主/AI 版本分开（`-Version` / `-AiVersion`）。`deploy.ps1` 改为同一套函数的薄封装。
- **服务器入口** `pm.sh` 新增：`history`（版本 + 快照 + 包名，最近 20 条）、`rollback`（`--to`/交互选择，镜像不在本机时自动从 `releases/` load）、`menu`（10 项，复用已有子命令）。`upgrade` 成功后写一条历史并把**运行态 .env**（合并后、切 tag 后）存为 `.env.snap.<时间戳>`（权限 600，留 10 份）。
- **回滚语义**：先备份当前 `.env`（`.bak.pre-rollback.*`）→ 恢复目标版本快照 → 切 tag → `up -d` → 健康检查 → 记 `ROLLBACK`。被回滚掉的版本仍在历史里，**回滚错了可以再滚回来**。
- **SSH 安全**：`BatchMode=yes`（只允许密钥/agent，不弹密码、不存密码）、`StrictHostKeyChecking=accept-new`、指定私钥时 `IdentitiesOnly=yes`；远端输出与落盘日志统一脱敏（`sk-***`/`password=***`/`token=***`）；配置文件只存地址与路径。
- **验证**：`bash -n scripts/pm.sh` 通过；`bash:5` 容器回归——`history` 渲染、`rollback --to` 的候选选择/确认/快照恢复/切 tag/回滚前备份全部符合预期（用 stub docker 顶替，健康检查按预期失败）；`help` 与 `menu` 渲染正常。PowerShell 侧四个脚本经 Parser 校验无语法错；`pm.ps1 -Action doctor` 在假主机上正确报"包就绪 main v3.7.5 / ai v1.2.5 + SSH 不可用"并 **exit 1**；缺 `-AiVersion` 时给出可照做的提示；菜单可渲染并按 0 退出。
- **未做（如实）**：没有在真实服务器上跑过菜单全流程（需目标机与免密登录）；`-Follow` 与 `-Project all` 同用时只跟 main（已提示）；`make-release.ps1` 仍为 Windows PowerShell 5.1 时代写法，本次由 `pwsh` 调用（未改写它，只验证了语法与调用参数）。
- **提交**：`e2d3d9e`

### code-1.13 — 部署工具与应用包解耦：`pm.sh` 独立成包（2026-11-03）

- **起因**：`pm.sh` 之前被复制进 main 与 ai 两个应用包（内容相同）。同机部署时后传的会覆盖先传的，虽然"内容相同无害"，但存在**版本漂移**风险（只发 AI 包 → 带过去一份可能是旧的 pm.sh），也让"工具属于谁"说不清。
- **结论**：工具与应用的**发布节奏不同**，应各自成包——工具固定目录 `dist/pm-tools/`（无版本号，改了才重传），应用包只装应用。**不做"一个总包"**：主系统 `v3.x` 与 AI `v1.x` 版本线不同，且两份镜像合计 ≈290 MB，只发一边也要传另一边，反而更慢更乱。
- **改动**：`make-release.ps1` 新增 `-Project tools`（产物 `dist/pm-tools/{pm.sh, 部署说明.txt}`，不需要版本号，且在动 docker 之前就退出）；两个应用分支删除 pm.sh 拷贝，包内只剩 `main/` 或 `ai/`；包内「服务器部署步骤」增加第 0 步"先放 pm.sh"，并注明应用包不带。
- **`pm.sh`**：新增 `PM_TOOL_VERSION`（当前 1.0.0）与 `version` 子命令，`help`/`menu` 标题都打印工具版本，便于判断服务器上那份是不是旧的。
- **Windows 侧**：`pm.ps1` 的「构建」会顺手刷新工具包（秒级、无镜像）；「上传」先传 `dist/pm-tools/pm.sh`，本地没有该包时检查服务器是否已有 pm.sh，都没有则**直接报错并给出命令**（而不是等到 upgrade 时报 `pm.sh: No such file`）；`doctor` 增加"部署工具就绪"检查，并把远端 `pm.sh version` 打出来。
- **验证**：`make-release.ps1 -Project tools` 产出 2 个文件（pm.sh 56 KB + 说明）；重打 v3.7.5 / v1.2.5 后两包根目录**只剩 `main/` / `ai/`**，包内步骤已含"先传工具"；五个 ps1 经 Parser 校验；`pm.ps1 -Action doctor` 输出"部署工具就绪 + main v3.7.5 / ai v1.2.5 包就绪 + SSH 不可用"并 exit 1。
- **兼容**：服务器上已有的 pm.sh 不会被应用包覆盖（应用包已不带它）；老包里的 pm.sh 可留可删，只要部署根下那份是新的（`bash pm.sh version` 可核对）。
- **未做（如实）**：没有在真机上跑"先工具后应用"的完整首次部署；`pm-tools` 不做版本目录（工具回滚靠 git 历史，不另设发布版本）。
- **提交**：`051da29`

### code-1.14 — 部署工具包补齐 Windows 端（`win/`）+ 脱离仓库可运行（2026-11-03）

- **起因**：`dist/pm-tools/` 只有服务端的 `pm.sh`；Windows 入口只存在于仓库 `scripts/`。把工具包发给运维（或换一台机器）时，Windows 侧还得clone仓库才能用。
- **改动**：`make-release.ps1 -Project tools` 额外复制 `win/{pm.ps1, deploy.ps1, lib/*.ps1}`；`部署说明.txt` 增加 Windows 用法与"win/ 不必上传"。
- **脱离仓库的关键**：`Pm.Tools.ps1` 原来用 `$PSScriptRoot` 上两级当仓库根。现在：① `Get-PmRepoRoot` 以"同目录是否有 make-release.ps1"判定，没有就返回空；② 新增 `Get-PmDistDir`，优先级 `-DistDir` > `PM_DIST_DIR` > 上次配置 > 仓库 `dist` > 工具包所在目录（`<dist>/pm-tools/win` → `<dist>`）；③ 配置在仓库外用 `%LOCALAPPDATA%\pm-deploy`，日志用 `<dist>/.pm-work`；④ `Get-PmRepoRootOrThrow` 让工具包里的"构建"给出可照做的提示而不是空引用异常。
- **入口**：`pm.ps1` / `deploy.ps1` 增加 `-DistDir`；`pm.ps1` 菜单与 `doctor` 都打印当前发布包目录；配置里记住 `DistDir`。
- **验证**：重打工具包后文件为 `pm.sh / win/pm.ps1 / win/deploy.ps1 / win/lib/Pm.{Tools,Actions}.ps1 / 部署说明.txt`；**在 `dist/pm-tools/win` 目录下直接运行** `pm.ps1 -Action doctor` → 自动识别发布包目录为 `...\dist`、工具与 main v3.7.5 / ai v1.2.5 两个包均就绪，SSH 假主机失败 → exit 1；同目录跑 `-Action build` → 明确提示"当前是部署工具包…构建请在仓库里执行"（exit 1）。
- **未做（如实）**：`win/` 里没有 `make-release.ps1`（构建必须回仓库）；工具包内的 Windows 入口未在真实服务器上跑过完整发布。
- **提交**：`087d067`

### code-1.15 — 双击入口 `pm.cmd` / `deploy.cmd`（修"双击 .ps1 闪退"）（2026-11-03）

- **现象**：双击 `pm.ps1` 窗口一闪而过。**两个原因叠加**：① Windows 默认把 `.ps1` 关联到"编辑"（记事本），右键"使用 PowerShell 运行"才会执行；② 那种方式启动的是 **Windows PowerShell 5.1**，而脚本要求 7，打印提示后 `exit 1`，临时控制台随即关闭。
- **为什么 cmd 也不解决**：`cmd /c` 或双击 `.cmd` 时，如果脚本结束，窗口照样关——关键是"结束后要有人暂停"，不是"用哪个宿主"。
- **改动**：新增 `scripts/pm.cmd` 与 `scripts/deploy.cmd`：`where pwsh` 找 7、`chcp 65001`、`pwsh -NoProfile -File <同名 ps1> %*`、**无参数（双击）时 `pause`**、带参数时不暂停（脚本化/CI 不被卡住）；找不到 pwsh 时打印 `winget install --id Microsoft.PowerShell` 并暂停。两个 `.cmd` 保持纯 ASCII（cmd 按 OEM 码页逐行解析批处理，非 ASCII 会乱码甚至截断命令）；中文提示仍在 ps1 里。
- **打包**：`-Project tools` 把 `*.cmd` 一并复制进 `win/`；`部署说明.txt` 增加"双击 pm.cmd"与闪退原因说明；`scripts/README`、部署手册 §4.2 同步。
- **验证**：`.cmd` 三份文件（仓库 2 + 包内 1）非 ASCII 字节数为 0；工具包 `find` 结果含 `win/pm.cmd`、`win/deploy.cmd`；`.ps1` 侧已在前序迭代验证（doctor / 菜单 / 缺 pwsh 分支为纯 echo）。
- **未做（如实）**：本沙箱禁止从 PowerShell 调 `cmd.exe`，`.cmd` 未做运行时回归；其逻辑仅为 `where/if/pwsh/pause` 四件事，建议首次双击时确认。
- **提交**：`00729d3`

### code-1.16 — 自检升级为真连通性检查 + 未配置服务器不再报错（2026-11-03）

- **起因**：首次使用按菜单 9，直接得到 `[FAIL] 缺少服务器地址`——它既没说明怎么配，也没真的测过 ssh/scp。
- **未配置服务器时**：`Test-PmEnvironment` 接受空 Target，只做本机检查（PowerShell 版本、发布包目录、工具包、两个应用包），然后打印"配 SSH 四步"：`ssh-keygen` → `type 公钥 | ssh ... authorized_keys`（Windows 没有 ssh-copy-id）→ `ssh -o BatchMode=yes ... "echo ok"` → 回菜单 8 填参数。**返回 false（exit 1），但不抛异常**。
- **配置了服务器时**（这才是真正的自检）：SSH 探测 → **SCP 实测**（上传一个小探针文件到部署根再删掉；ssh 通不代表 scp 通）→ 远端 `docker compose version` / `bash pm.sh version` / `df -h .` / 部署根可写。SSH 失败时按 OpenSSH 报文给下一步建议（`Permission denied (publickey)` / `Host key verification failed` / `Connection refused` / `timed out` / 主机名解析）。
- **顺带修**：`make-release` 生成工具包/应用包时，如果旧目录被占用（杀软、编辑器、资源管理器预览）导致 `Remove-Item` 失败，原来会**直接中断打包**；现在只 WARN 并改为覆盖写入（旧 `releases/` 保留），不再卡住流程。
- **菜单**：未配置服务器时头部多一行黄字提示；"修改目标/版本"保存后提示"按 9 做连通性自检"。
- **验证**：`-Action doctor` 不带 `-Server` → 本机检查 + 四步提示 + exit 1；带假主机 → `SSH 不可用：Connection refused` + "端口不通…"建议 + exit 1；工具包内 `win/pm.ps1` 同样表现（已逐文件哈希核对与仓库一致）。
- **未做（如实）**：真实服务器上的 SSH/SCP 成功路径未验证（没有可用目标机）；`scp` 探针会临时写一个隐藏文件，若部署根只读会按预期报"SCP 上传失败"。
- **提交**：`a078488`

### code-1.17 — 多台服务器 + SSH 522 端口 + pm.sh 执行权限自愈（2026-11-03）

- **起因（用户现场）**：`ssh -p 522 -o BatchMode=yes lhim@10.254.208.86 "echo ok"` 已通 ⇒ 86 的 SSH 是 **522**，
  之前 `Connection refused` 是连了默认 22；服务端 `/home/lhim/pm/pm.sh` 是 `-rw-rw-rw- 56928`，`./pm.sh` → `Permission denied`；
  用户怀疑"pm-tools 没更新脚本、是不是旧版"。
- **先做证据核对（不猜）**：本地 `scripts/pm.sh` 与 `dist/pm-tools/pm.sh` **SHA256 前缀同为 `f221304af8c8`、均 56928 B**，
  服务端那份也是 56928 B ⇒ **pm.sh 不是旧版**，缺的只是执行位（Windows 打包 / scp 丢 x 位）。
  但 `dist/pm-tools/win/lib/Pm.Tools.ps1`、`Pm.Actions.ps1` 与仓库**哈希不同**（仓库已含进行中的多服务器改动、包里没有），
  服务端 `部署说明.txt` 1822 B < 本地 3423 B ⇒ **win 端工具包与服务端说明确实没刷到最新版**，用户怀疑成立。
- **服务端 `pm.sh` 升 1.1.0**：`version` 打印工具版本 + 路径 + `stat` 权限 + 执行位自检（`self_exec_hint`），
  没有 x 位直接给出 `chmod 755 ./pm.sh`；`usage` 与 `cmd_menu` 同步提示。一条 `bash pm.sh version` 即可自证"是不是旧版"。
- **Windows 端多服务器 / 522**：`New-PmTarget` 解析 `user@host:端口` 覆盖全局端口（86:522、87:22 可并存），
  `Split-PmServers` 逗号/分号分隔；`pm.ps1` 的 `Get-CurrentTarget` → `Get-CurrentTargets`，
  上传/升级/日志/状态/doctor/一键**逐台串行**，`Do-All` 每台跑完"上传→升级→状态→日志"再进下一台；
  **回滚多台时先选目标**，绝不一次动两台；`deploy.ps1` 同步。三个入口默认端口 22 → **522**。
- **执行权限自愈**：`Invoke-PmUpload` 在上传（或沿用服务器已有）`pm.sh` 后执行 `chmod 755 $RemoteRoot/pm.sh`；
  `Test-PmEnvironment` 远端加 `test -x pm.sh` 探针，缺执行位时给修复提示（不算连通性失败，工具内部一律 `bash pm.sh`）。
- **提示与文档**：SSH hints 的 `Connection refused` 分支补 `-p 522` / `-P 522`；未配服务器四步改 **cmd 版 `%USERPROFILE%`**
  并标明 pwsh 用 `$env:USERPROFILE`；明确"两台装同一把公钥、**不用重新生成密钥**"。
  `部署说明.txt` 新增 §0（522 端口 + `scp -P` + chmod + 自证版本）；部署手册 §0.1/§2.4/§4.2/§6、
  `scripts/README.md` §1/§2.1/§4.1 同步。
- **验证**：重新 `-Project tools` 打包；`pm.sh` `bash -n`；四个 `.ps1` Parser；
  `New-PmSshArgs` / `New-PmScpArgs` 断言注入 `-p 522` / `-P 522`；
  `Split-PmServers` 两台拆分 + `user@host:端口` 覆盖；包内文件与仓库**逐文件哈希一致**；
  `node scripts/check-docs.mjs` 0 问题（总表与明细一一对应）。
- **未做（如实）**：未在真实 86/87 上执行完整发布（用户自行部署测试）；87 的 SSH 端口未实测，
  工具支持每台独立端口；`~/.ssh/config` Host alias 方案未落地（保留为可选）。
- **提交**：`33e70e8`（代码与文档；另有单独一笔哈希回填提交）

### code-1.18 — 发布菜单：版本自动检测 + 工具包内"构建"友好降级（2026-11-03）

- **现象（用户现场）**：从 `dist/pm-tools/win` 启动 `pm.ps1`，菜单头部 `版本：main=（未设置） ai=（未设置）`；
  选 1 得到 `[FAIL] 当前是部署工具包（不含源码与构建脚本）：构建/出包请在仓库里执行`，之后只能手工填版本。
- **版本自动检测**：新增 `ConvertTo-PmVersionKey`（版本每段补零到 6 位，`v3.7.10 > v3.7.9` 不会被字符串排序弄反）、
  `Get-PmVersionList`、`Get-LatestPmVersion`：扫 `dist/pm-release-*` / `pm-ai-release-*`，按语义版本取最新。
  `pm.ps1` 配置新增 `VersionAuto` / `AiVersionAuto`（默认 true）：启动即填最新，头部显示 `v3.7.5（自动）`；
  菜单 8 输入具体版本 → 锁定为"手动"，输入 `auto` → 恢复自动；`Get-VersionMap` 与 `deploy.ps1` 未给版本时同样兜底，
  只有 `dist` 里确实没有发布包才提示"先出包"（不再要求手填）。
- **工具包内菜单 1 降级**：`Do-Build` 检测不到仓库时不再抛异常，改为说明"工具包没有源码与 make-release.ps1" +
  给出回仓库的两条命令（菜单 / 直接出包）；菜单项文案动态显示"（工具包内不可用：需回仓库执行）"。
  上传/升级/日志/回滚/自检不受影响（`Get-PmDistDir` 在工具包里正确推断到上一级 `dist`）。
- **顺手修的 bug**：`-Action rollback` 分支仍调用 `Get-CurrentTarget`（上一轮改名为 `Get-CurrentTargets` 时漏改），
  无参数跑 `-Action rollback` 会报"无法识别"；已改为取 `Get-CurrentTargets` 的第一台。
- **重打包**：`make-release.ps1 -Project tools` 刷工具包；`SKIP_BUILD=1` 重打 `dist/pm-release-v3.7.5/`
  与 `dist/pm-ai-release-v1.2.5/`（复用本机已有镜像，**未重建镜像**）。
- **验证**：4 个 `.ps1` Parser OK；`Get-PmVersionList` main 13 个 / ai 8 个，最新 `v3.7.5` / `v1.2.5`；
  `ConvertTo-PmVersionKey` 断言 `v3.7.10 > v3.7.9`；**在工具包目录下**验证 `DistDir=<repo>\dist`、
  `RepoRoot` 为空、版本检测仍正确；工具包 5 个文件与仓库哈希一致；镜像包 158.7 MB / 131.0 MB 已刷新。
- **未做（如实）**：未在真实 86/87 上跑完整发布；菜单交互由用户自行刷新验证。
- **提交**：`61e5a91`（代码与文档；另有单独一笔哈希回填提交）

### code-1.19 — 工具包内也能构建（上溯三级定位仓库）+ 空服务器自检崩溃修复（2026-11-03）

- **起因（用户纠正）**：上一版把"工具包内不能构建"当成硬约束。用户指出 `dist/` 与代码目录是**固定相对位置**
  （`<仓库>/dist/pm-tools/win` 上溯三级就是仓库根），工具包内完全可以构建，这个必须支持。
- **仓库定位**：`Get-PmRepoRoot` 保留原分支（仓库内 `<repo>/scripts`，同目录有 `make-release.ps1`），新增第二分支：
  从 `$PmHome`（`.../pm-tools/win`）上溯三级取候选根，**且必须存在 `scripts/make-release.ps1` 才采纳**——
  工具包被拷到仓库外时上溯到的目录不会有这个文件，仍返回空（不会把 `D:\` 之类误判成仓库）。
- **不删自己**：`make-release.ps1 -Project tools` 会 `Remove-Item dist/pm-tools`，而进程正运行在这个目录里。
  新增 `Test-PmInsideToolsPack`（按 `PmHome` 是否位于 `pm-tools` 下判断），`Do-Build` 在工具包内**跳过工具包自刷新**、
  只构建应用包并打印原因；在仓库里仍先刷工具包（保持原来"工具改了顺手带上"的行为）。
- **顺手修的真 bug（空服务器自检崩溃）**：`Split-PmServers` 空输入 `return @()` 会被 PowerShell 展开成 `$null`，
  `Get-CurrentTargets` 与 `Do-Doctor` 没有用 `@()` 包裹，于是在"没配服务器"这条最常见路径上
  `$servers.Count` 在 `StrictMode 3.0` 下抛 `[FAIL] 在此对象上找不到属性"Count"`（本该打印配 SSH 的四步）。
  两处改为 `@(Split-PmServers ...)`，并在函数注释里写明"调用方必须用 `@()` 包住"。
- **配置不丢**：工具包进了仓库后 `Get-PmConfigPath` 走 `<repo>/.workbuddy`，早期从工具包运行写在
  `%LOCALAPPDATA%\pm-deploy` 的那份会读不到；`Import-PmConfig` 增回落——仓库配置缺失时读用户级那份（不复制、只读）。
- **文档同步**：`部署说明.txt`（`win/pm.ps1` 那段改为"放在 `<仓库>\dist\pm-tools\win` 时构建直接可用"）、
  `scripts/README.md` 的 `pm.ps1` 行、部署手册 §4.2 两段；另补齐模板里两处缺端口的 `scp`（`-P 522`）。
- **验证**：5 个 `.ps1` Parser OK；在工具包目录下断言 `Get-PmRepoRoot=<repo>`、`Test-PmInsideToolsPack=True`、
  `DistDir=<repo>\dist`、最新版本 `v3.7.5` / `v1.2.5`；把工具包副本放到仓库外再断言 `Get-PmRepoRoot` 为空（降级正确）；
  在 `dist/pm-tools/win` 里实跑 `pm.ps1 -Action doctor`（`-Server ''`）→ 本机检查通过、版本自动识别、打印配 SSH 四步、`exit 1`（不再报 Count）；
  工具包 5 个文件与仓库哈希逐一 `SAME`。
- **未做（如实）**：没有在工具包内真跑一次 `-Action build`（会触发 docker 构建，按约定不主动重建镜像）；
  真实 86/87 的完整发布仍未跑。
- **提交**：`6d9a25d`

### code-1.20 — 空库 dashboard 修复 + 用户-项目数据权限（V16）（2026-11-03）

- **问题 1（dashboard 报"系统繁忙"但 HTTP 200）**：用户清空工作空间后 `project` 表为空，
  `StatsService.dashboard` 的"我的待办"查询把空集合传给 MyBatis-Plus `in()`，生成 `project_id IN ()`，
  崖山报 `YAS-04213 expression expected`，被 GlobalExceptionHandler 兜底成"系统繁忙"。**不是 env 配置问题**。修复两层：
  - 全局兜底：新增 `EmptyInFixInterceptor`（InnerInterceptor），把 SQL 里的空 `IN ()` 改写为 `IN (NULL)`
    （Oracle/崖山语义恒为假，与"空集合不匹配任何行"的业务语义一致），一处修 30+ 个调用点，新增查询也不会再踩；
  - 点位优化：dashboard 在无可见核算单元时直接短路返回空列表，不发查询。
- **问题 2（用户-项目数据权限，V16）**：
  - 新表 `user_project`（V16 迁移，唯一索引 `uk_user_project(user_id, project_id)`，物理删除避免唯一索引被逻辑删除行占位）；
  - `ProjectScopeService`：ADMIN 不受限；MANAGER/VIEWER 可见范围 = 分配项目 + 全部子孙（BFS 展开）；
    `scopeIdsForWrapper()` 空分配返回 `[-1L]` 哨兵（不生成空 IN）、`assertCanRead()` 不可见抛 403、
    `anyVisible()` 供合同这类"覆盖多项目"的资源做交集校验；
  - 收口点位：项目分页列表（`ProjectService.page`）、项目详情（`detail`）、工作台与全部统计（`StatsService.loadProjects`），
    合同/付款的项目入口与单条读取（`ContractController` / `PaymentController`；付款/合同的写操作本就 `@RequireRole(ADMIN)`）；
  - 管理端接口：`GET/PUT /api/admin/users/{id}/projects`（全量覆盖式保存，校验项目存在性、去重）+
    `GET /api/admin/users/project-options`（分配弹窗的项目树数据，轻量四字段）；
  - 前端：系统管理 → 用户管理新增「分配项目」按钮（仅非 ADMIN 行显示）+ 树形多选弹窗
    （`AssignProjectsModal`：勾父带子、空选=清空、含语义提示）；
  - **边界如实**：AI 问答作用域沿用既有 scope_token 机制，本轮未接入 user_project（受控查询是服务间调用、
    无用户态，接入需把用户身份透传到 scope 解析，后续单独迭代）；`/api/attachments` 全局按 biz 查询未按项目过滤
    （前端入口都在项目内，风险低）。
- **问题 3（AI 解析 + pm-ai-chunks 无记录）排查结论（86 现场）**：
  - OpenSearch（10.254.212.110:9200）**开着安全认证**：匿名 curl 401 是预期；用 `ai/.env` 的
    `OPENSEARCH_USER/PASSWORD` 访问正常，索引 `pm-ai-chunks` 存在（1 分片 0 副本），AI 容器内密码已注入。
  - 当天 14:29 AI 日志有"向量化入库完成：切片 8，写入索引 8"——**解析链路（OCR→切片→向量化→写 OS）全程通过**；
    现在 `_count=0` 是清空工作空间时索引数据被一并清掉（`_cat/indices` 显示 8 是段未合并的陈旧统计，勿信）。
  - "附件没解析成功"的观感来源：清库把 `attachment` / `attachment_upload_task` / `attachment_ai_task`
    都删了，前端附件中心与任务中心全空；且清库重启（14:46）之后**没有任何新的解析请求到达 AI**。
    重新上传附件即可验证；清理要两端一起清（主系统表 + AI `work/` 目录 + OS 索引），否则两边不一致。
  - 顺带发现：主系统日志有 `[ai-pipeline] 拒绝 HTTP 400：非法阶段迁移：DONE → FAILED`——
    AI 终态后又有 FAILED 上报被主系统状态机正确拒绝（未污染数据）。AI 侧为何补报 FAILED 待复现后再查（观察项，未修）。
- **验证**：后端 `mvn compile` 通过；前端 `tsc --noEmit` 通过；运行时表现以重新出包部署后为准
  （dashboard 空库应返回正常空数据；重新上传附件后 `pm-ai-chunks` 应出现新记录）。
- **提交**：`14df4ce`

### code-1.21 — 五角色体系：开放厂商/监理（2026-11-03）

- **场景**：系统面向政府项目管理，需开放给**厂商的开发/管理人员**与**监理**——他们只能操作被分配的项目，
  且只做「协同贡献」动作（推进阶段、上传交付物/监理报告、触发附件解析），不能碰合同金额、付款、分工与项目档案。
- **权限矩阵（后端 @RequireRole + ProjectScopeService 双层收口）**：

  | 能力 | ADMIN | MANAGER | VIEWER | VENDOR | SUPERVISOR |
  | --- | --- | --- | --- | --- | --- |
  | 数据范围 | 全量 | 分配+子孙，无分配=空 | **未分配=全量**；分配后=分配+子孙（只读） | 分配+子孙，无分配=空 | 分配+子孙，无分配=空 |
  | 用户/字典/模板/日志 | ✅ | — | — | — | — |
  | 项目建/删/编辑、概览、分工 | ✅ | ✅ | — | — | — |
  | 合同/付款（金额敏感） | ✅ | 只读+凭证编辑 | 只读(范围) | 只读(范围) | 只读(范围) |
  | **阶段推进** | ✅ | ✅ | — | ✅ | ✅ |
  | **附件上传/触发解析** | ✅ | ✅ | — | ✅ | ✅ |
  | 附件/文档删除、AI 文档删除 | ✅ | ✅ | — | — | — |

- **后端改动**：`Role` 枚举 +`VENDOR`/`SUPERVISOR`（纯枚举，库中角色列为字符串，**零迁移**）；
  `ProjectScopeService.unrestricted()`：VIEWER 无分配 → 全量（领导只读看全局，一旦分配过就只看分配范围）；
  `ProjectController.updatePhase`、`AiController` 重试/触发解析、`AttachmentController.upload`
  放开到 `{ADMIN,MANAGER,VENDOR,SUPERVISOR}`；上传接口顺手加 `assertCanRead(projectId)`
  （厂商只能往被分配的项目传）；`DataInitializer` 种子补 `vendor01`/`supervisor01`（密码 123456，仅空库时种）。
- **前端改动**：新增 `utils/perm.ts`（`isAdmin/canManageContent/canContribute` 三个判定，与后端矩阵一一对应）；
  `ProjectDetailPage` 拆分 `canEdit`（甲方管理）与 `canUpload`（协同贡献）——阶段推进、附件中心上传、
  分组上传、批量解析、附件卡重解析用 `canUpload`；付款凭证、合同附件、删除、基本信息编辑保持 `canEdit`；
  `ProjectsPage` 新建项目 = `canManageContent`；用户管理角色选项加「厂商/监理」+ 角色 Tag 悬浮显示权限说明；
  **AI 问答/知识库入口本轮维持 ADMIN/MANAGER**——开放给厂商/监理前必须先把 user_project 接入
  AI 作用域解析（scope_token 是服务间调用无用户态），否则会越权问答，记为后续迭代。
- **管理员账号**：`DataInitializer` 空库时预置 `admin/123456`（存量环境已有）；上线后请立即改密——
  用户管理模块已支持：新增人员（账号/姓名/角色/初始密码）、启停、重置密码、**分配项目**（code-1.20）。
- **问题 2（[ai-pipeline] 非法阶段迁移 DONE→FAILED）**：按用户要求**本次仅记录**，待重新上传复现后再查；
  该 400 是主系统状态机正确拒绝了 AI 的乱序终态上报，未污染数据。
- **验证**：`mvn compile` ✅；`tsc --noEmit` ✅；权限行为以出包部署后为准（用 vendor01 未分配项目登录应看不到任何项目）。
- **提交**：`49a6ce6`
- **提交**：`49a6ce6`

### code-1.22 — 修「子项目建错 / AI 悬浮窗报错 / 解析后 chunks 查不到」三连（2026-11-03）

- **① 子项目建成普通项目 + 字段时有时无**：`ProjectFormModal` 的「所属总项目」字段是
  `{!!parentOptions?.length && …}` 条件渲染——候选为空（清库后/无分配）字段消失；
  **项目详情页的弹窗压根没传 parentOptions**，从详情「新增子项目」时字段不渲染，
  `presetParentId` 写不进表单 → 建成普通项目。修复：字段**始终渲染**（空候选给提示 placeholder）；
  详情页弹窗打开时拉取顶层项目候选（**排除自己**）并传入；预设父项目时字段锁定不可改。
- **② AI 悬浮窗选项目报 `e.warning is not a function`**：`main.tsx` 只有 ConfigProvider，
  **没有 antd `<App>` 包裹**——`AiChatPanel`/`useAttachmentPreview` 用的 `App.useApp()`
  拿到的 message 对象方法全为 undefined。修复：`<AntdApp>` 包裹（潜伏 bug，首次使用悬浮窗即触发）。
- **③ 解析 DONE 但 pm-ai-chunks 查不到 + 耗时极短**（86/87 双机现场）：
  - **耗时短是正常的**：该 PDF 是文本型（`provider: text-layer`，7 页直接抽文本层，不走 OCR）；
  - **解析其实成功了**：87 的 AI 完成 8 切片并向 OS bulk 成功（`_cat/indices` docs.count=16），
    但 `_search/_count` 恒为 0——**索引 `refresh_interval=-1`**（旧版本/人工建索引遗留，
    新版 AI 建索引代码明确写 1s 但不会更新已存在的索引）：文档进 lucene 后永不 refresh，
    带参数 `?refresh=true` 或外部手动刷新后瞬间全部可见。已在线上把该索引改回 1s（数据无损恢复）；
    代码兜底：`ensureIndexOnce` 对已存在索引**自愈**（探测到 -1 就幂等 PUT 回 1s）；
  - **docId=null**：AI 终态上报 `finish` 不带 doc_id（主系统契约有字段、还专门写了兜底 note）。
    修复：`PipelineReportClient.finish`/`RunContext.finish` 加 docId 参数，
    `UploadTaskService` 终态上报传 `task.getDocId()`（DONE 时主系统即回填附件 ai_doc_id）。
  - **双机部署注意**：86/87 各有一个 AI 实例（各自 work 目录、上报各自 backend、共用同一 OS 索引）——
    部署手册 §8 早已建议“双机时 AI 应集中一台，避免两个索引各自演化”，本次现场再次印证。
- **验证**：`mvn compile`（backend/ai-backend）✅、`tsc --noEmit` ✅；线上索引 refresh 修复后
  count=16、search 正常返回；docId 回填与前端修复以出包部署后为准。
- **提交**：`0e09e5c`
- **提交**：`0e09e5c`

### code-1.23 — pm.sh 1.2.0：升级免手输（2026-11-03）

- **需求（用户）**：部署目录固定（`/home/lhim/pm`），部署/升级还要手敲镜像包路径不合理——
  直接扫描已有文件做菜单选择，尽量避免输入，但保留输入入口。
- **实现**（`scripts/pm.sh`，工具版本 **1.1.0 → 1.3.0**）：
  - `list_releases`：`ls -1t <proj>/releases/*.tar.gz`（修改时间新→旧，最新上传≈最新发布）；
  - `pick_tarball`：合并 main+ai 两边列表，逐行打印 `[主系统]/[AI]` 标签 + 包名 + 大小 + 时间；
    **回车 = 第 1 个（最新）**；数字序号自选；`m` 手动输入路径；`0` 取消；非法输入拒绝；
    工程归属由包名自动判定（`tarball_project`），识别不了的包拒绝并说明原因；
  - 菜单 8 改为「升级（自动选包）」：选包 → 显示即将升级的工程与包名 → 一次确认 → `cmd_upgrade`；
    无包时给出两个 releases/ 的期望路径提示；
  - **保留的输入入口**：`m` 手动输入任意路径（包在别处/重命名过）、`VER=vX.Y.Z` 环境变量覆盖版本解析、
    CLI `bash pm.sh upgrade <main|ai> <镜像包>` 脚本化用法完全不变。
- **验证**：`bash -n` 通过；用临时目录构造 3 个包（main v3.7.7/v3.7.6 + ai v1.2.6）对五个输入场景
  （序号 3 / 回车 / m 手动 / 0 取消 / 非法输入）逐一模拟，选择结果与工程判定全部符合预期。
- **服务端更新方式**：重传 `dist/pm-tools/pm.sh`（或随下次发版带上）；`bash pm.sh version` 应显示 1.3.0。
- **提交**：`0e09e5c`

### code-1.24 — pm.sh 1.3.0：服务隔离 + 全部升级 + 启停工程选择（2026-11-03）

- **用户指出的逻辑问题**：v1.2.0 把 main/ai 两工程的包混在一个列表里按时间排序、回车=最新——
  "最新上传的包"不等于"要升级的服务"（只部署了 ai 时回车就误升级 ai），**没有做服务隔离**。
- **重构**（工具版本 1.2.0 → **1.3.0**）：
  - `pick_tarball <main|ai>` 只列**该工程自己**的包；手动输入跨工程包直接拒绝（提前于 cmd_upgrade 拦截）；
  - 菜单 8 先选工程：1 主系统 / 2 AI / **3 或回车 = 全部**（各取最新包 main→ai 串行升级，没包的跳过并说明，
    结束后 `summary` 汇总）；单工程模式回车 = 该工程最新；
  - 每行展示「当前 .env 版本 ｜ 最新包版本」，是否需要升级一眼可见；
  - **启动/停止/重启（菜单 2/3/4）加工程选择**：回车=all、1=main、2=ai（CLI `start|stop|restart <proj|all>` 不变）；
  - 修 v1.2.0 的一个言行不一：无包时提示"可以用 m 手动输入"却提前 return，m 根本没机会——
    现在无包分支保留 m 入口（输入跨工程包照样拒绝）。
- **验证**：`bash -n` 通过；六场景模拟（all 升级 / main 单独 / ai 单独 / 跨工程包拒绝 / 无包提示 / 无包时 m 手动）
  全部符合预期；菜单显示「当前版本 vs 最新包」正确。
- **服务端更新方式**：重传 `dist/pm-tools/pm.sh`（或随下次发版带上）；`bash pm.sh version` 应显示 1.3.0。
- **提交**：`1cb9eca`

### code-1.25 — 问答历史回看（V17）+ 双机数据分裂清理（2026-11-03）

- **问题 1（出处已查不到对应附件）**：文档库/问答引用按 doc_id 反查主系统附件——
  双机各跑一个 AI 导致同一附件被解析出多个 doc（86/87 各一份），清库前的孤儿 doc（附件已删）
  与关联断裂 doc（ai_doc_id 没回填）点开原文必弹此提示。**这是防御性提示，根因是数据分裂**。
  已清理：OS 中删除孤儿 doc 的切片（delete_by_query），保留两个有效关联：
  `8c1d…`↔附件 1339（概算批复）、`57b34440`↔附件 1340（施工合同水印版，46 切片）。
  **根治要靠 AI 集中一台**（部署手册 §8），或至少固定用一台的环境测试。
- **问题 2（问答没有历史对话）**：ai_ask_log 每次问答都有落库（审计口径），但只存 200 字摘要、
  没有查询接口也没有前端入口——历史回看功能本身不存在。本轮补齐：
  - **V17**：ai_ask_log 加 `answer CLOB`（完整答案；存量行 NULL 前端兜底显示摘要）；
  - 写入：`AiChatService.recordAskLog` 与 digest 并存写入完整答案；
  - 接口：`GET /api/ai/ask-logs?projectId=&size=`（**只返回当前用户自己的提问**，倒序 ≤100；
    别人的提问属审计数据，走操作日志，不开进问答界面）；
  - 前端：AiChatPanel 顶部加「历史」按钮 → 抽屉列出时间/问题/引用数/降级标记，
    点击展开完整答案（ReactMarkdown 渲染）+ 提示信息；随作用域联动（限定项目只看该项目）。
- **问题 3（解析快是否真成功）**：已实证——切片内容与原文逐字一致；文本型 PDF 走 text-layer
  （不 OCR）所以快，扫描件才走 OCR（分钟级）。
- **验证**：v1.2.6 的 docId 回填已在 16:55 的新任务上生效（DONE 即带 doc_id ✅）；
  `mvn compile` ✅、`tsc --noEmit` ✅；历史接口与抽屉交互以出包部署后为准。
- **提交**：`9914a24`


### code-1.26 — 附件删除级联清理 AI 产物（2026-11-03）

- **场景**：合同更新 = 删旧附件 + 传新附件重新解析。旧附件伪删除后，其解析产物（OS 切片、work/docs）
  原来没有任何级联清理。
- **影响评估（先说结论）**：**问答不会因此出错**——检索作用域按 `ai_index_status=READY 且 ai_doc_id 非空`
  的**存活附件**解析（AiScopeResolver:115），已删附件的 doc_id 不进检索范围，不会召回旧版本导致幻觉；
  但有三处脏：① OS 里旧切片永久残留；② 文档库列表显示孤儿文档（点开即"出处已查不到"，现场已复现）；
  ③ force reindex 时孤儿 doc 反复重建。
- **修复**：
  - AI 侧：`DocumentController.delete` 级联清理——work/docs 删除后同时 `delete_by_query` 该 doc 的
    OS 切片 + 删向量缓存文件（两步 best-effort，失败返回 warning 不阻断）；
  - 主系统侧：`AttachmentController.delete` 伪删除后级联调 `AiDocumentService.delete(aiDocId)`
    （best-effort，AI 不可达不阻断）；级联时附件已伪删除，AI 侧按 docId 反查不到附件 →
    恰好命中既有的"孤儿清理"分支放行，语义自洽。
- **删除策略全表盘点**（哪些伪删除、哪些物理）：

  | 表 | 删除方式 | 理由 / 备注 |
  | --- | --- | --- |
  | project / project_phase / project_overview / contract / project_contract / payment / project_division | **伪删除** | 业务主档，关联历史与审计，误删可恢复 |
  | sys_user | **伪删除** | 登录/操作日志按 user_id 关联，审计要求可追溯 |
  | dict_item / phase_template / phase_tpl | **伪删除** | 历史数据要能解析字典/模板含义 |
  | **attachment** | **伪删除** | 合同类文档有保留期合规要求；物理文件保留不删；AI 产物级联清理（本轮新增） |
  | attachment_upload_task / attachment_ai_task | **伪删除** | 解析任务审计（谁触发/何时/结果），attachment_ai_task 还是双机领取的事实源 |
  | ai_pipeline_stage | **伪删除** | 流水线审计 |
  | ai_pipeline_artifact / ai_pipeline_event | **只追加，不删** | 事件流/产物证据，审计数据不允许改删（无 deleted 字段，物理上也没有删除入口） |
  | ai_ask_log | **只追加，不删** | 问答审计（谁/何时/问什么/当时范围），合规保留 |
  | operate_log | **只追加，不删** | 操作审计 |
  | user_project | **物理删除** | 分配关系无留痕价值（操作日志已记录变更）；且唯一索引 (user_id, project_id) 会被逻辑删除行占位，物理删才可重复分配 |
  | OS pm-ai-chunks 切片 / work/* 产物 | **物理删除（级联）** | 检索缓存与可重建物，不是业务数据；附件删除时级联清理（本轮新增） |

  一句话口径：**业务与审计 = 伪删除或只追加；关联关系与检索产物 = 物理删除**。
- **验证**：`mvn compile`（backend/ai-backend）✅；级联行为以出包部署后为准（删一个已解析附件 →
  OS 切片应减少、文档库列表不再显示）。
- **提交**：`b3b1677`

### code-1.27 — 删除链路测试 + 向量知识库架构评估（2026-11-04）

- **任务 1（附件删除模拟测试）**：新增 `AttachmentDeleteCascadeTest`（Mockito 编排测试，6 用例）：
  三层级联都执行 / 物理文件失败不阻断且 AI 级联仍执行 / AI 失败不阻断 / 无 aiDocId 不触发 AI /
  404 不触碰存储与 AI / 文件缺失返回 false 流程照常；`LocalAttachmentStorageTest` 补 delete 用例
  （存在→true 且文件消失 / 不存在→false / 路径穿越拒绝）；既有测试补 `AttachmentStorage.delete` 桩。
  **26/26 通过**。线上是 v3.7.8（无级联代码），部署 v3.7.9 后行为与测试一致。
- **任务 2+3（架构调研与评估）**：产出 `docs/向量知识库架构评估与优化路线.md`（6 来源交叉调研），核心结论：
  - **骨架合规**：五环节与主流逐项对照后，识别/清洗/向量化/治理四项达标（清洗留痕与 RBAC 前置过滤优于多数实现）；
  - **三大差距**：① 评估体系缺失（golden dataset / recall 基线 / 回归）——主流共识"没有评估就没有调优"，
    也是切分改进（P4）开不了的根本原因；② 切分仍 legacy（主流公认固定字数切分是 RAG 失败首因，
    改进版已实现待基线）；③ 问答的结构化数据访问靠预定义 biz_query 模板——已是 Agentic 形态雏形
    （AI tool-call 查库 + 审计），与主流差在模板覆盖与语义层，不建议放开自由 NL2SQL（政府库合规风险）；
  - **领先点**：RBAC 前置过滤 + scope_token + security_level 字段 + 全量审计——主流警告"向量库是
    语义影子副本、多数实现不设防"，本系统在 day one 就做了；
  - **优化路线 P1~P7**：P1 评估体系（最优先）→ P3 解析产物持久化 → P4 切分改进 → P5 结构化问答增强
    （扩 biz_query 模板 / 受限 NL2SQL / 检索自校验）→ P6 检索精调（RRF / 引用核验）→ P7 OS 生产化。
- **验证**：mvn test（4 类 26 用例）✅、check-docs ✅。
- **提交**：`cfc9ea5`
- **提交**：`cfc9ea5`

### code-1.28 — RAG 优化六问：可行性分析与改造方案（2026-11-04）

产出 `docs/RAG优化六问可行性分析与改造方案.md`。六个问题的核心结论：

1. **评估体系**：= golden dataset（30~200 条问题+答案+**引用页码标注**）+ 跑批脚本 + 指标
   （recall@5 / MRR@10 / faithfulness / 引用准确率 / 拒答正确率）+ 回归门槛（CI 阻断）；
   企业方案 ragas / deepeval / LangSmith；本项目 2~3 人天（标注 0.5~1 天 + 脚本 1~1.5 天 + CI 0.5 天）。
2. **切分现状（实测 87 env）**：`AI_CHUNK_IMPROVED=false` **未开启**（legacy 500 字切分生效，表格会被截断）；
   基线 = 同一批 QA 跑 recall@5/MRR@10/faithfulness，切 improved + force reindex 后对比，
   **只升不降（或降 ≤2pp）** 为达标。
3. **bbox 布局分析**：版面检测给每块 label+bbox（title/paragraph/table/figure/header/footer/seal）；
   **实测发现平台 OCR 已返回 blocks（label+bbox），已存进 work/docs 的 PageInfo.blocks，但清洗/切分从未使用**
   （BlockRef 缺行文本/行号映射）。补上后可做：块级表格整块（不依赖竖线）、块级页眉页脚剔除
   （比跨页重复行更准）、行归属与阅读顺序。工作量 3~5 人天。
4. **RRF**：**不能纯配置**——现状融合在应用层硬编码为"向量榜 + 关键词榜前 recall/2 的串行拼接"，
   语义分与字面分量纲不同直接并列会导致向量永远优先；OS 侧 hybrid 只影响召回。
   需改代码（融合方法 + AiSettings 加 RRF_K/权重三项）+ 基线回归，约 1~1.5 人天。
5. **引用核验与置信度**：复用现有 `vec.rerank()`（把答案句子当 query、引用切片当候选打分），
   **不引入新模型**；每条引用 1 次、批量 1 调用，一次问答 +0.2~0.5s，可异步；低分标"弱引用"（黄色提示），
   全弱/空检索扩展拒答。代码 1~1.5 人天。
6. **biz_query 现状**：主系统 `/api/ai/query/{entity}` + AI 工具 `query_business_data`（仅主系统下发通道时注册）；
   **AI 不直连库、不生成 SQL**；entity 只有 projects/contracts/payments/stats 四个（过滤 + limit≤100 + 预定义
   stats 口径）；留痕进 ai_ask_log。优化顺序：扩 stats 口径（每个 0.5 天）→ 扩 entity（attachments/phases/divisions）
   → 工具描述语义层 → 检索自校验 → 受限 NL2SQL（最后评估，政府库合规风险）。

- **汇总改造顺序**：A 评估体系 → B 切分+bbox → C RRF → D stats/entity 扩充 → E 引用核验 → F 自校验 → G 受限 NL2SQL（需评审）。
- **待用户确认 4 点**：① recall@5 验收门槛（业界 0.85）；② bbox 是否本期做（文本型 PDF 为主可先跳过）；
  ③ 弱引用标黄提示是否可接受；④ 政府库是否允许只读从库 SELECT-only 的 NL2SQL。
- **验证**：check-docs ✅（文档类交付，无代码改动）。
- **提交**：`24d46b4`
- **提交**：`24d46b4`

### code-1.29 — 评估体系落地：30 条真实问答测试集草案（2026-11-04）

- **做法**：从 87 上两个已完成解析的附件（概算批复 7 页 / 施工合同 30 页）拉取真实页文本，
  按页出题并标注**预期页码**（recall@5 的判定依据），共 34 条：
  fact 8 / table 10 / clause 8 / cross_page 3 / refusal 3 / biz_query 2（结构化题待定）。
- **覆盖设计**：表格题占 10 条（概算金额表、合同金额与四期付款）——**专门用于验证切分改进**（legacy 500 字会切断表格）；
  跨页题 3 条验证重叠/父子块；拒答题 3 条（质保金/项目经理/上线日期，文档均未提及）验证拒答正确率。
- **产出**：`ai-backend/eval/qa-checklist.md`（人读：类型/问题/预期文件/页码/参考要点/验收门槛）、
  `ai-backend/eval/smoke-30.json`（机器可读，`status=draft-pending-user-confirmation`）。
- **门槛定稿（用户确认）**：recall@5 **0.8**、MRR@10 0.7、faithfulness 0.9、拒答正确率 0.8、引用准确率 0.9。
- **其余三个决策**：bbox 布局分析**先试点**（同批 QA 对比开/关的 recall 与表格题表现，提升不明显不启用）；
  弱引用**标黄**显示；内网 + 本地千问模型环境下**可开放库读取**（仍坚持只读 + SELECT-only + 白名单 + 超时熔断）。
- **待用户确认的细节**：① 是否删除含敏感信息的题（#7 甲方统一社会信用代码）；② #19 四期付款的第一/四期比例待原文核对；
  ③ #33/#34 结构化题保留与否。确认后：JSON status 改 confirmed → 写跑批脚本 → 跑现有基线 → 开切分改进对照。
- **验证**：JSON 可解析、34 条结构与类型统计正确；check-docs ✅。
- **提交**：`9176801`
- **提交**：`9176801`

### code-1.30 — 测试集定稿 36 条 + 附件与数据库融合问答方案（2026-11-04）

- **用户质疑核查（合同付款与质保）**：对 57b34440 全文检索「质保/预付款/第一期/10%」后确认——
  PDF 原文四期付款为 **30%（¥11,176,890）/ 40%（¥14,902,520）/ 20%（¥7,451,260）/ 剩余款项**，
  与解析文本一致、**无内容遗漏**；用户记忆中的「10% 质保金」实际是 **4.4 条履约保函**（¥3,725,630，
  决算审计后 10 个工作日内提供），合同**没有质保金条款**（只有 8.2 条质保期硬/软各 3 年）。
  处理：#30 从「纯拒答」改为 **trap 陷阱题**（正解 = 指出无质保金条款 + 履约保函 10% + 质保期 3 年），
  新增 #35 履约保函金额与时限、#36 质保期起算；JSON 转 `status=confirmed`，共 36 条
  （fact 8 / table 11 / clause 9 / cross_page 3 / trap 1 / refusal 2 / biz_query 2）。
- **解析精度实测（两个真实缺陷核实）**：
  - 页码：`page_no` 1~30 完整，引用页码链路正常（此前误判为 null 是读错了字段名 `pageNo`）；
  - **LaTeX 装饰噪声**：全文 26 处 `$ \underline{\text{...}} $`（集中在 p3/4/7/8/9/10/11/20/26），
    公司名、金额、百分数被包裹（如 `$ \underline{30} $%`、`$ \underline{¥37,310,560.00} $`）——
    LLM 读数字时需"解毒"，关键词召回也会引入 `underline`/`text` 噪声词。
    **提案清洗规则 c9「LaTeX 装饰剥离」**（正则 `\$\s*\\underline\{(?:\\text\{)?([^}$]*)...` → 保留内容），
    确定性、可单测、可留痕；建议随下一次清洗规则迭代加入（本次仅提案，未实现）。
- **结构化题可用性**：实测项目 66 原无合同/付款数据（biz_query 必答"查不到"），已通过 API 灌入演示数据——
  合同 105（37,256,300 元、两家供应商、甲方龙华区卫健局、2022-12-01 签订）+ 四期付款 271~274
  （PREPAY/FIRST_ACCEPT/FINAL_ACCEPT/WARRANTY，金额按合同比例）。#33/#34 已启用。
- **融合方案**：新增 `docs/附件与数据库融合问答方案.md`——四层设计：
  L1 语义路由（工具描述补"涉及金额/进度/统计优先调 biz_query"）、L2 混合引用（`dataRefs` + 前端独立样式 + 审计）、
  L3 冲突与口径（同一字段附件与库内不一致时**以库为准并提示差异**；stats 口径字典化）、
  L4 受限 NL2SQL（用户已确认内网可开库读：只读从库 + SELECT-only + 表列白名单 + LIMIT≤200 + 5s 超时 + 全量审计 +
  候选 SQL 由主系统校验执行）。落地 S1~S5（S1 扩 stats 口径与工具描述、S2 混合引用、S3 扩 entity、S4 NL2SQL、S5 跨源评估题）。
- **验证**：JSON 36 条可解析、类型统计正确；项目 66 contracts/payments 接口返回灌入数据；check-docs ✅。
- **提交**：`c29fb0f`
- **提交**：`c29fb0f`

### code-1.31 — 清洗规则 c9~c11 + 评估链路（2026-11-04）

- **调研对照（市面常见 PDF/OCR 清理规则）**：软换行合并、连字符拆词、跨页页眉页脚、纯页码行、空白/零宽、
  表格结构、编码归一（含连字 ﬁ/ﬂ）、水印、LaTeX/OCR 标记残留、装饰分隔线、目录行。逐条对照后，
  已有 c1~c8 覆盖前 8 类；**缺失的三类**本轮补齐：
  - **c9 LaTeX 装饰剥离**：`$ underline{text{X}} $` → X（实测施工合同 26 处：公司名/30%/金额被包裹），
    表格块内也处理（金额 LaTeX 就在表格里）；**刻意用字符串解析而非正则**——Java 源码里不能出现「反斜杠+u」
    组合（javac 词法前扫描，注释与字符串都算），LaTeX 命令恰好以反斜杠开头；
  - **c10 软连字符与连字归一**：U+00AD 删除、U+FB00~FB06（ﬀ/ﬁ/ﬂ/ﬃ/ﬄ/st）拆开——只做这两类，不做全量 NFKC；
  - **c11 装饰分隔行清理**：整行仅 `————`/`***`/`===`/`◆◆◆` 等且长度≥3 删除；表格块内跳过（`|---|---|` 是结构）。
- **配置语义修正**：默认规则清单原为硬编码 `c1,c2,c3,c4,c5,c6,c7`（`application.yml` 与 `AiSettings`），
  导致**新增规则必须改配置才生效**，与 `defaultEnabled()` 的设计矛盾。已改为**默认空**——空则自动启用所有
  `defaultEnabled` 规则；显式列出时只开列出的（c8 水印仍默认关）。87 的 `.env` 同步为显式清单
  `c1,c2,c3,c4,c5,c6,c7,c9,c10,c11`，并把 `AI_PIPELINE_CLEAN_REV` 由 1 递增为 **2**（规则变化必须换 rev，
  否则 reindex 幂等会复用旧结果）。
- **评估链路（"开始跑"的前提）**：
  - AI 新增 `POST /admin/search`（运维面，与 `/admin/reindex` 同类）：入参 `{query, docIds, topK}`，
    返回 top-k 命中的 `doc_id/page_no/chunk_key/score/keyword_score/vector_score/is_table/text摘要`——
    recall@5/MRR 必须看到"召回了哪些切片"，而 `/chat` 只给最终引用；
  - 新增 `scripts/eval-run.mjs`：读 `smoke-30.json`，检索侧算 recall@5/MRR（按 `expected_pages` 比对），
    问答侧算答案命中（answer_key 关键 token 覆盖率）/ 拒答正确 / 陷阱题正确 / 引用准确率，
    汇总打表 + 结果落盘 `ai-backend/eval/results/run-<时间>.json`；支持 `--only-search` / `--only-answer` /
    `--main` / `--ai` 参数（用于切分/清洗改动的前后对照）。
- **验证**：mvn test 全量 **303 通过**（含新增 c9/c10/c11 正反例 3 条与既有 21 条清洗用例）；
  `CleanRulesTest` 21/21、`AiSettingsBindingTest` 4/4、`TextCleanerTest` 7/7。
- **发布物**：`dist/pm-ai-release-v1.2.8/`（124.9MB，含 v1.2.7 的删除级联 + 本轮规则与端点）。
  **待用户确认后部署**（需重启 AI 容器 + force reindex，问答中断约 1~2 分钟）。
- **提交**：`ed0d330`
- **提交**：`ed0d330`

### code-1.32 — 配置治理与环境变量收敛方案（2026-11-04）

产出 `docs/配置治理与环境变量收敛方案.md`。

- **用户批评的评审结论**：
  - 代码形态没问题：`CleanRule` 接口 + `CleanRules.ALL` 有序列表 = 责任链等价实现（顺序即链、每环独立可测、逐环留痕），
    **装饰器不适用**（清洗是顺序文本变换，包裹只会增加间接层；经典 Handler 链反而丢失"顺序可见性"这一关键设计信息）；
  - 真问题：**启用集合由 `AI_CLEAN_RULES` 决定**——规则清单是算法组成（代码契约），不该由运维字符串配置。
    修正方向：回 `defaultEnabled()`；env 只留总开关；要"关某条"用代码 preset 而非手写 id 串。
- **env 实测规模**：AI 侧 **91 项**（45 个 AI_*、14 个 AI_GATE_*、11 个超时、9 个 OCR、8 个 VEC、7 个 OPENSEARCH、5 个 MODEL_RETRY），
  主系统 24 项（健康）。四分：**必填 15**（连接/凭据/端口/模型名）/ **可调应收敛 35**（超时/并发/重试/闸门/批次）/
  **代码契约 10**（规则清单、chunk_key 形态、三个 rev）/ **内部细节外泄 10**（DPI、水印像素、扫描阈值、向量维度）。
- **目标四层模型**：L0 代码常量（rev/规则顺序/表格保护/解析阈值）→ L1 环境凭据（~15）→ L2 运行策略（`config/tuning.yml` 集中，
  env 留 ~8 个覆盖点）→ L3 feature flag（`features.yml`，带"默认值+生效条件+复核时间"）。env 目标 **~25 项**。
- **迁移清单**：删除 8 类（`AI_CLEAN_RULES`、`CHUNK_KEY_FORMAT`、`PARSE/CLEAN/CHUNK_REV`、`OCR_SEAL*`、`OCR_PLATFORM_*`、
  `SCANNED_CHAR_THRESHOLD`、`VEC_EMBED_DIMENSIONS`）；合并 5 组（超时 11→1 覆盖点、并发 4→倍率、重试 5→一段、闸门 14→`AI_GATE_ENABLED`、批次 2）；
  保留 L1/L3 与少量需按文档集调的粒度参数。
- **与后续落地衔接**：L1~L4 / S1~S5 **全部处于"方案已定、代码未动"**；唯一推进的是评估体系（测试集 36 条 + `/admin/search` + 跑批脚本，
  **基线未跑**待部署）。明确指出 **做 L4 受限 NL2SQL 之前必须先完成 C0/C1 分层**，否则凭证与策略混在一起、再叠 8 个 env。
- **实施计划**：C0（半天，规则清单与 rev 回代码——本次批评的直接回应）/ C1（1 天，策略集中 `tuning.yml`）/ C2（半天，删内部细节）/
  C3（半天，features.yml + 样例瘦身）/ C4（pm.sh 加 config-check）。建议先做 C0。
- **C0 的一个前置约束（已识别）**：rev 固定为代码常量后，常量值必须与线上当前值一致（线上 CLEAN_REV 刚改为 2 且尚未 reindex），
  否则新旧切片版本错乱——C0 落地时需把代码常量设为 2 并同步部署顺序。
- **验证**：文档交付（未改代码）；check-docs ✅。
- **提交**：`13a12e8`
- **提交**：`13a12e8`

### code-1.33 — 清洗规则语义化命名 + env 契约类收敛（2026-11-04）

- **命名整改（用户要求：严格按阿里巴巴 Java 开发规范，禁止 C1/C7 这类编号命名）**：
  - 类名 11 个：`C1HeaderFooter`→`HeaderFooterRemovalRule`、`C2PageNumber`→`PageNumberRemovalRule`、
    `C3Whitespace`→`WhitespaceNormalizeRule`、`C4LineMerge`→`BrokenLineMergeRule`、`C5Table`→`TableBlockMarkingRule`、
    `C6ParagraphDedup`→`ParagraphDedupeRule`、`C7Encoding`→`EncodingNormalizeRule`、`C8Watermark`→`WatermarkRemovalRule`、
    `C9LatexDecorate`→`LatexDecorationStripRule`、`C10Ligature`→`LigatureNormalizeRule`、`C11Decorative`→`DecorativeLineRemovalRule`；
  - 规则 id 同步语义化（kebab-case）：`header-footer` / `page-number` / `whitespace` / `line-merge` / `table` /
    `dedupe` / `encoding` / `watermark` / `latex` / `ligature` / `decorative`——它们会进 `rules_fired` 指标标签与
    `clean_diff.rule` 字段，语义化后运维/审计能直接读懂；
  - `@DisplayName` 同步（"C1 正例"→"页眉页脚 正例"）；
  - **影响面**：历史 clean_diff 里仍是 `c1~c11`（映射表见文档 §9.2）；监控看板标签需改（已列入注意事项）。
- **env 契约类收敛（91 → 79 项，业务零影响）**：
  - 删除 12 个键：`AI_PIPELINE_CHUNK_KEY_FORMAT`、`AI_PIPELINE_PARSE_REV/CLEAN_REV/CHUNK_REV`、`AI_CLEAN_RULES`、
    `OCR_SEAL`/`OCR_SEAL_MIN_PIXELS`、`OCR_PLATFORM_DPI/FORMAT/QUALITY`、`SCANNED_CHAR_THRESHOLD`、`VEC_EMBED_DIMENSIONS`；
  - **做法**只删「绑定占位符」（yml 的 `${ENV:default}`），Java 字段与读取路径一行未改 → 行为不变；
    默认值与线上实际值对齐（`cleanRev` 由 0 常量化为 **2**，即 87 已设的值）；
  - 三处同步：`application.yml`（删 11 行绑定）、`ai-backend/.env.example`（删 12 行 + 顶部加"配置分层"说明）、
    87 的 `ai/.env`（删 12 行，备份 `.env.bak-*`）；
  - 测试更新 3 处断言（binding 默认值、stage-report 的 clean_rev、规则 id 串）→ **全量 303 通过**。
- **后续注意事项已写入文档 §9.3**（6 条）：rev 成代码契约（改算法必须发版递增）、历史映射、看板标签、
  C1 策略集中未做（做 NL2SQL 前必须完成）、残留键不报错但不生效、备份保留策略。
- **提交**：`7915136`
- **提交**：`7915136`

### code-1.34 — 首次部署 + 评估基线（2026-11-04）

- **部署**（用户确认后执行）：
  - 87：AI `v1.2.9` → 发现 `/admin/search` 触发闸门 H1（检索要调 embed 但未持 L1 permit）→ 修 `SearchController`
    （`gate.admitInteractive` + finally 释放）→ `v1.2.10`；主系统 `v3.7.9`（V17 已执行，17 个脚本）；
  - 86：主系统 `v3.7.9`（V17 跳过 ✓），AI 仍指向 87（`aiServiceBaseUrl=http://10.254.208.87:8100`，documentCount=2）；
  - `force reindex`（clean_rev=2）：2 文档 → **48 切片**（清洗从 50 → 48），清理旧 clean_rev=1 共 13 条 → 索引 48 条全为 rev=2。
- **基线结果（legacy 切分 + 清洗 rev=2）**：

  | 指标 | 值 | 门槛 | 判定 |
  | --- | --- | --- | --- |
  | recall@5 | **1.000** | 0.8 | ✅ |
  | MRR@10 | **0.901** | 0.7 | ✅ |
  | 答案命中（faithfulness 代理） | **1.000** | 0.9 | ✅ |
  | 拒答正确率 | **1.000** | 0.8 | ✅ |
  | 陷阱题正确率 | **1.000** | — | ✅ |
  | 引用准确率 | **1.000** | 0.9 | ✅ |

  基线报告固化：`ai-backend/eval/results/baseline-legacy-chunking.json`（跑批明细 `run-*.json` 不入库，见 .gitignore）。
- **跑批脚本的两次校准（如实记录，因为直接影响结论可信度）**：
  1. **串行改并发**：原实现 36 题串行、每题一次 LLM 生成 → 5~10 分钟；改并发池（默认 2，与 rerank 在飞上限 2 对齐，
     并发 4 会撞「模型 rerank 繁忙」被拒）；检索侧 34 题 68s 完成。
  2. **判分口径校正**：原实现要求"中文长串精确命中 60%"——模型改写表述（"一式捌份"→"一式捌（8）份"）就被判错，
     首轮报 5 题失败、人工复核 **5/5 全对**。新口径：**以数字/期间/编号为主判据（覆盖率 ≥0.8，含中文数字映射
     捌/肆/贰→8/4/2、万分之一→0.01%）**，无数字的定性题用 2 字实体命中 ≥40%；并修掉"存盘只留 160 字答案"
     导致长答案关键数字被截断的问题（改为存全文、仅控制台截断）。校准后答案命中率 0.848 → **1.000**。
  - 新增 `--rejudge <results.json>`：离线重判（不重复调用接口），用于判分规则演进后复算历史报告。
- **测试集 3 处页码修正**（核对 work/docs 实际页码）：#35 履约保函 8→**9**、#36 质保期 9→**15**、#30 陷阱题 → **9**。
- **结论**：基线全项达标，说明"新清洗规则 + legacy 切分 + 当前检索链路"在 36 条真实问答上表现良好；
  下一步（第 3 步）开 `AI_CHUNK_IMPROVED=true` 做同一批对照，验证表格题是否进一步提升。
- **提交**：`3072a7a`
- **提交**：

### code-1.35 — 切分改进对照实验（2026-11-04）

- **实验设计**：同一批测试集，仅改变 `AI_CHUNK_IMPROVED`（legacy 500 字切分 vs 结构感知+表格整块+0.12 重叠+父子块）。
  切法改变 → 切片键变化 → **必须清空索引重建**（不能混存）：`_delete_by_query match_all` → `force reindex`。
- **结果**：

  | 指标 | legacy（48 切片） | improved（186 切片） |
  | --- | --- | --- |
  | recall@5 | 1.000 | 1.000 |
  | MRR@10 | 0.901 | 0.893 |
  | 答案命中 | 1.000 | 1.000 |
  | 拒答 / 陷阱 / 引用准确率 | 1.000 | 1.000 |
  | 检索耗时（34 题） | 68s | 35.5s |

- **补做的 3 道"难题"仍无法区分**（两种切法 3/3 全对）：#37 项目总投资汇总（需读表格末行并跨行相加）、
  #38 第三方测评费费率（细粒度表格行）、#39 履约保函有效期（条款长句，易与质保期混淆）。
- **结论与决策**：
  - 切分改进**在当前文档集与测试集上无可测量收益**；切片数 ×3.9 意味着 embed 成本、索引体积、检索候选都放大；
  - **维持 legacy**（已切回并重建，48 切片），改进切分保留为可选开关，等真实难题出现或文档集扩大再评估；
  - **更重要的发现**：39 题基线全项满分 → 这套测试集**只能防回归，不能区分优化**。要指导调优需补"难题集"
    （多文档对比、数值精确对比、跨文档推理）或采集真实用户提问，这是评估体系下一阶段的工作。
- **同时改进**：跑批脚本加 `--ids`（只跑指定题号，用于快速对照）；测试集扩到 39 条。
- **验证**：`check-docs` ✅；线上已恢复 legacy + clean_rev=2 + 48 切片。
- **提交**：`77eae46`

### code-1.36 — L1 语义路由 + S1 扩 stats 口径（2026-11-04）

- **现状核查**：`query_business_data` 的工具描述其实已写明"项目/合同/付款/统计这类事实必须用它、不得推测"——
  **L1 的语义路由基本已具备**，真正短板是 **stats 只有 3 个口径**（阶段附件数/类型分布/年度金额），
  用户高频的"合同总额多少 / 付了多少 / 执行率 / 有几个在建"都查不到。
- **S1 实现（主系统）**：`AiQueryEntity` 加 3 个 kind 常量与枚举值；`AiQueryService` 加 3 个实现：
  - `contract_amount_total`：范围内可见合同（`contractLinkService.visibleContractIds`）金额合计 + 合同数，
    **按合同主键去重**（一份合同覆盖多个项目时不重复计入）；
  - `payment_progress`：合同总额、已付（`payment.paid_amount` 之和）、未付、**执行率**（已付÷合同金额×100，
    合同为 0 时返回 null 不臆造）、付款节点数与未付节点数；
  - `project_status_count`：按 `project.status` 计数并附中文标签（进行中/已完结/暂停/中止）；
  - 每条都带 `caliber`（口径人话说明）、`data_time`、`scope`——模型必须原话转述。
- **L1 实现（AI 侧）**：`Tools.BIZ_QUERY_SCHEMA` 的 kind 清单补齐三个新口径，并新增判定规则：
  「问题涉及合计/总额/一共多少钱/付了多少/执行率/有几个项目在建这类**可由系统精确计算**的值时，
  **先用 stats 对应 kind**，不要用附件条文自行累加或推算；附件只用来解释口径与条款依据」。
- **线上验证（v3.7.10 + v1.2.11，两台已部署）**：

  | 提问 | 回答 | 判定 |
  | --- | --- | --- |
  | 合同总额、已付款、资金执行率 | ¥37,256,300 / 0 元 / 0.0%，附 4 个未付节点与口径说明 | ✅ |
  | 当前有几个进行中的项目 | 1 个（RUN），并列出该项目完整摘要 | ✅ |
  | 合同金额合计 | ¥37,256,300（共 1 份合同），**并援引合同原文说明"与系统登记金额一致"** | ✅ |

  第三问是这次改造的价值证明：**数据（stats）+ 附件（原文）在同一答案里互证**，正是"综合数据库与附件"的目标形态。
- **回归**：39 题全绿——recall@5 1.000、答案命中 1.000、拒答 1.000、陷阱 1.000、引用准确率 1.000，MRR 0.895。
- **提交**：`1ba7556`


### code-1.37 — L2 混合引用接通 + 无状态化方案（2026-11-04）

- **L2 混合引用（原以为已完成，实际后端是空实现）**：前端 `SystemDataBlock`（"来自系统数据"区块）早已存在，
  但 `AiAnswerAdapter.systemData()` 是 `return List.of()`（注释写着 P0 占位）。本轮接通：
  - AI 侧 `ToolAgent.ToolTrace` 增加 `result` 字段（**仅** `query_business_data` 保留结构化结果，
    检索类工具不保留——原文已在 citations 里，避免大响应体）；`toMap()` 输出 `data`；
  - 主系统 `systemData()`：从工具轨迹里取受控查询结果，单行结果**逐字段拆成 label-value**
    （字段中文名映射如 contractAmountTotal→合同总额），多行结果给"N 条记录"，
    并附口径（caliber）、数据时间、授权范围；单位按字段类型（比率 %／计数 个／文本无单位）。
  - **线上验证（v3.7.11 / v1.2.12，两台已部署）**：问"合同总额、已付款、资金执行率"，
    响应 `systemData` 回传 **7 条**：合同总额 37,256,300 元、已付款 0 元、未付款 37,256,300 元、
    资金执行率 0.0%、付款节点数 4、未付节点数 4、合同名称——与附件引用并列展示，互证成立。
  - 单位映射小缺陷（节点数曾显示"元"）已修，**留在 v3.7.12 本地待发版**，不为此单独重启。
- **AI 无状态化方案**：产出 `docs/AI服务无状态化与真负载均衡改造方案.md`，核心结论：
  - **粘性路由解决不了数据隔离**：检索候选来自本机 `work/docs`（`loadChunks` → `docStore.allDocs()`），
    本机没有该文档就不会进候选，OS 召回的 key 也会被丢弃；
  - 必须做四项改造：**A 解析产物持久化**（写 OS `pm-ai-docs`，读路径改共享层）/
    **B 检索候选 OS 驱动**（不再回填本地文本）/ **C 任务状态去本地**（以主系统库为事实源）/
    **D doc_id 内容哈希派生**（防重复解析产生多份）；
  - 工作量 **3.5~4.5 人天 + 2 次基线回归**；A 与 B 作为一批（带 `AI_RETRIEVAL_SOURCE` 开关可回退），
    C/D 作为第二批；**在此之前双机形态应保持"AI 单实例 + 主系统双实例"**；
  - 验收：跨实例可见（87 解析的文档、只用 86 副本提问能命中）+ 清空 work 后功能正常 + 基线不退化 +
    重复上传切片数不增长 + 任务跨副本可见。
- **发版节奏调整（用户要求）**：不再为小改动单独打包重启；单位修正等随下一批实质改动一起发。
- **提交**：`32550a2`


### code-1.38 — L3 冲突规则 + S3 扩 entity + S5 跨源题（2026-11-04，本地待发版）

- **L3 冲突规则（提示词层）**：`Prompts.QA_BIZ_QUERY_PROMPT` 增加 **E 条**——同一事实（合同金额/付款/工期/附件数/状态）
  在系统数据与文档原文不一致时：**以系统数据为准**并明确指出差异（"文档载明 X；系统登记 Y，以系统为准"）；
  不得只引用文档就断言系统状态；只查了文档就不要对系统登记下结论。
  该规则**条件拼接**（仅在主系统下发 biz_query 通道时注入）——避免没开受控查询时误导模型去调不存在的工具。
- **S3 扩 entity（主系统 + AI 两侧）**：受控查询从 4 个实体扩到 **6 个**：
  - `phases`：项目阶段（阶段名/状态/进度/计划完成日/**是否逾期**——逾期=计划完成日已过且非 DONE/SKIPPED），
    filters：projectId?、status?；
  - `attachments`：附件清单（文件名/归属类型/大小/上传时间/**解析状态 aiIndexStatus**），filters：projectId?、bizType?；
    **按业务归属逐类查询后合并**（PROJECT 直接按项目、PROJECT_PHASE 按阶段 id、PAYMENT 按付款 id、CONTRACT 按可见合同 id），
    而不是写一条易错的 OR——范围收敛更可靠；
  - `AiQueryEntity` 补两个定义与字段白名单，`AiQueryService` 注入 `ProjectPhaseMapper`/`AttachmentMapper` 并实现两个方法，
    `FilterValues` 加 `bizType()`；主系统 `AiChatService.BIZ_ENTITIES` 与 AI 侧 `Tools.BIZ_ENTITIES` 同步；
  - 工具描述补两个实体的字段与示例（模型照着编 filters 是最容易出错的地方，清单必须给全）。
- **S5 跨源评估题**：测试集加 #40「合同金额在合同原文与系统登记中是否一致？」（期望"一致，均为 37,256,300 元"，
  需同时引用文档与系统数据），测试集共 **40 条**。
- **验证**：`mvn test`（backend）`AiQueryServiceTest` **24/24 通过**；两侧 `compile` 通过；check-docs ✅。
- **未部署（按用户要求减少重启）**：本批改动（含 v3.7.12 的单位映射修正）**攒到下次实质发版一起上**，
  届时需要重新跑 40 题基线验证 L3/S3 的实际效果。
- **L4（受限 NL2SQL）仍暂缓**：前置的配置分层 C1 未做，且 S1/S3 已覆盖大部分"数字类"提问；
  待 S1/S3 效果验证后再评估是否引入。
- **提交**：`346334d`


### code-1.39 / code-1.40 — L4 受限 NL2SQL + 问答体验升级 + 全量发版（2026-11-04）

- **L4 受限 NL2SQL**（AI 生成候选 SQL，主系统校验后执行——放开表达力、不放开放权限）：
  - 主系统新增 `AiSqlQueryService` / `AiSqlQueryController`（`POST /api/ai/query/sql`，与受控查询同一 scope_token 鉴权链）；
  - 安全壳七条：只读连接 / 单语句 / 禁注释 / **表白名单**（project/contract/payment/project_phase/project_division/attachment）/
    **必须带授权范围内 project_id 字面量** / 自动 ROWNUM≤200 / 5s 超时 + 全量审计（SQL 摘要+行数+耗时写操作日志）；
  - AI 侧新增 `query_by_sql` 工具（与 biz_query 同条件注册），描述写死安全规则，
    **违规被拒后只允许修正一次**——与 §11「AI 不直连库」纪律一致，放开的是表达力而不是权限；
  - 验证：预定义口径能答的问题模型优先走受控查询（正确）；"按上传时间排序取最新 2 个附件"这类
    需要排序/聚合的问题走 SQL 通道。
- **问答体验升级（前端）**：历史记录从"只能看"升级为「**载入到对话，继续追问**」；AI 答案加「复制」。
- **发版**：v3.7.13 + v1.2.13 已部署两台（含 L3 冲突规则 / S3 扩 entity / S5 跨源题 / L4 / 前端升级 / v3.7.12 单位修正）。
- **发现待查**：项目 66 的附件清单接口只返回 1 个（概算批复），施工合同附件未被 `attachments` 实体查出——
  疑似该附件的 bizType/bizId 归属与合同 105 不一致（历史数据），待核对 attachment 表；代码按归属查询逻辑正确。
- **验证**：`AiQueryServiceTest` 24/24、`AiChatServiceTest` 13/13、两侧 compile、tsc 无错、40 题回归（见 run 记录）。
- **提交**：`f3769cc`（L4+前端）、发版部署完成。


### code-1.41/1.42 — 附件归属治理（V18/V19）+ 检索恢复（2026-11-04）

- **根因定案**：问答 scope 丢失文档 =  的条件拼接为「(project_id IN 子树) **AND** (四类 bizType/bizId 展开)」——施工合同附件挂在阶段 593，阶段重建后 bizId 悬空，被第二块 AND 过滤。（本地打印 MP 生成的 SQL）复现。
- **修复**：① V18 加  冗余列 + 按 bizType 回填；② V19 悬空附件显式挂回项目 66；③ 归属判定**简化为 project_id 单一事实**（resolver 与 S3 attachments、文档库接口三处统一，删除四类多级展开）；④ 上传落库时写 projectId。
- **发版**：v3.7.14（V18）/ v3.7.15（V19）/ v3.7.17（简化）/ v3.7.18（上传+文档库），两台部署。
- **验证**：文档库附件 2 条恢复（施工合同 PROJECT_PHASE + 概算批复 PROJECT）；信用代码题正确引用合同 P10；40 题回归 **recall@5=1.000、答案命中 0.946、拒答/陷阱/引用 1.000**（#18/#33 为判分表述差异，非真错误）。
- **AI 无状态化方案**已备（docs/AI服务无状态化与真负载均衡改造方案.md），下一步按其实施。
- **提交**：、、


### code-1.43 — AI 无状态化 MS1：解析产物 OS 持久化 + 检索/清单 OS 驱动 + 会话系统（2026-11-04）

依据《AI服务无状态化与真负载均衡改造方案》§7 里程碑定案（commit `a0a8422`），一次实施批 1 + 批 2，
完成后统一构建 **v3.7.19 / v1.2.14** 部署测试（构建部署**待用户确认**，按约定不主动重建镜像）。

- **批 1A（解析产物 OS 持久化，A 项）**：新增 OS 索引 **`pm-ai-docs`**（`_id = docId`，无向量字段；
  元信息字段照常建索引，`payload`/`check_summary` 用 `enabled:false` 整存整取）。写路径：
  解析入库（`UploadTaskService`）与同步上传（`DocumentController`）后经新增 **`DocRepository`** best-effort 写 OS
  （失败只 WARN，本地副本保留、reindex 可补写）；元数据回填（`PUT /documents/{id}/meta`）同步重写 OS 产物。
  读路径：`DocRepository.get()` = **本地优先 + OS 回源**——`read_page` 工具（`Tools`）、文档详情、
  reindex 回源（`ReindexService.processDoc`）全部接入；删除级联扩展一处（`DELETE /documents/{id}`
  现删 本地 + OS 产物 + OS 切片 + 向量缓存，两处都没有才算不存在）。
- **批 1B（检索候选与清单 OS 驱动，B/M2 项）**：`OpenSearchIndex.chunksOfScope(scope, limit)`——
  作用域四维下推 `bool.filter`（与 kNN 的 `filterOf` 同一套子句、"缺失 ≠ 通配"语义一致），
  **候选上界** `RETRIEVAL_OS_CANDIDATE_LIMIT`（默认 20000 ≈ 全库两倍余量），
  `search_after` 分页（每页 1000，不受 `max_result_window` 限制），排序 `doc_id→page_no→chunk_key`（恒存在字段、稳定全序）。
  `RetrievalService.searchInScope` 新增 OS 驱动分支：候选/文本/切片键全部来自索引 `_source`
  （**键用存储键**——版本漂移时现算键会错位，存储键天然与召回命中对上）、**只 embed 查询本身**
  （消灭"一次问答 = 全库向量重算"）、命中键不再需要 byKey 回填；**开关 `AI_RETRIEVAL_SOURCE`** =
  `local`（默认，改造前行为逐字保留）/ `os`（须配 `VEC_BACKEND=opensearch`，否则显式报错）/ `auto`。
  M2：文档清单（AI `/documents`、system 提示词清单）与 reindex 枚举改 OS 驱动（未配置/失败回落本地并 WARN）。
- **批 2（会话系统，方案 §6.1）**：**V20** 迁移（`ai_ask_log` 加 `conversation_id` + 索引）；
  `AiChatService.ask` 会话 id **只生成一次**（修掉原"每调一次 `conversationId()` 就 new 一个 UUID"的隐性 bug）、
  **从共享库组装最近 6 轮 history 传给 AI `/chat`**（任何 main 实例都能组装出相同 history；
  只回放纯文本问答对、失败轮次跳过、只查本人会话——conversation_id 是前端可控字符串，
  不按 user_id 收口等于跨用户信息泄漏）；`recordAskLog` 写 conversation_id。
  会话 CRUD 三接口：`GET /api/ai/conversations`（窗口函数一把查：轮数/最近活跃/首问作标题，无 N+1）、
  `GET /api/ai/conversations/{id}/messages`、`DELETE /api/ai/conversations/{id}`
  （**置 NULL 撤归属**——审计留痕不删不改，幂等）。前端 `AiChatPanel` 加「会话」抽屉
  （列出/载入续聊/删除；删当前会话时本地一并清空）。
- **AI 侧 history 支持既有**（`ChatIn.history` + `MAX_HISTORY_TURNS=6`），无需改动——契约对齐。
- **顺手修复**（上一迭代遗留的陈旧测试/文案，非本项引入）：`entityHint()` 与 `query_by_sql` schema
  描述里"合法取值只有四个"未随 S3 扩 entity（4→6）同步——模型幻觉 entity 时会**报出错误提示**，
  误导第二轮修正；`BizQueryToolRegistrationTest` 3 处断言同步。
- **验证**：ai-backend **全量 303 例通过**（新增 OS 产物/chunksOfScope 相关路径全部走既有 Stub 覆盖；
  修复前 4 例 BizQuery 陈旧失败已清零）；backend 编译通过；前端 `tsc --noEmit --noUnusedLocals --noUnusedParameters`
  **0 错**（顺带清掉 `historyOpenId` 死状态）；`git` 提交见本轮 commit。
- **Mock 数据**：新增 `scripts/demo-ai-conversations.sql`（3 个多轮会话：预算审计 3 轮 /
  缺件核查 2 轮含失败轮次 / 降级轮次；幂等，先删 `conv-demo-%` 前缀）——
  **须在 V20 迁移执行后（新版本启动时）再灌**，顺序登记进 `scripts/README.md` §2.2。
- **部署注意**：① 新 `.env` 键 `AI_RETRIEVAL_SOURCE=os` / `OPENSEARCH_DOCS_INDEX=pm-ai-docs` /
  `RETRIEVAL_OS_CANDIDATE_LIMIT`（已进 `.env.example`，服务器 `.env` 由 env-merge 自动补齐）；
  ② 存量文档的 OS 产物需**跑一次 `POST /admin/reindex`** 回填 `pm-ai-docs`（此后跨实例回源才有数据）；
  ③ 回退口径：`AI_RETRIEVAL_SOURCE=local` 即恢复改造前行为（索引与本地副本都在，无需重建）。

### code-1.44 — MS1 上线部署 + 实测验收（含两处修复）（2026-11-05）

把 code-1.43 的 MS1 真正部署到两台服务器并逐项实测，**发现并修掉一个真实功能缺陷 + 一个部署工具缺陷**。

- **部署结果**：87 = `pm-backend:v3.7.19`（healthy）+ `pm-frontend:v3.7.19`（8180）+ `pm-ai-backend:v1.2.14`（8100）；
  86 = `v3.7.19`（healthy，`AI_SERVICE_BASE_URL=http://10.254.208.87:8100`）。
  ⚠️ 86 的 `deploy` 体检会报 `[FAIL] AI 能力服务不可用`——**是诊断噪音**：86 按设计只跑主系统，
  AI 能力服务只在 87（`/home/lhim/pm/{main,ai}` 两套运行目录，各自 `.env`）。
- **env 合并自动化生效**：`pm.sh upgrade ai` 自动补齐 `AI_RETRIEVAL_SOURCE=os` /
  `RETRIEVAL_OS_CANDIDATE_LIMIT=20000` / `OPENSEARCH_DOCS_INDEX=pm-ai-docs`，
  同时按"用户改过则保留"跳过 `AI_IMAGE_TAG`/`VEC_BACKEND`/`AI_PIPELINE_BASE_URL`/`AI_CLEAN_ENABLED`，
  并留了 `.env.bak.20261105-085459`。
- **V20 迁移**：86/87 均 `开始执行: V20__ai_ask_log_conversation.sql → 完成并登记 → 迁移检查完毕，共 20 个脚本`。
- **实测验收（4 项全过）**：
  ① **OS 驱动检索**：`POST /admin/search` 返回 `"note":"候选与召回均由 OpenSearch 驱动（无状态检索：不依赖实例本地文档）"`、
  `retrieval=hybrid`、命中合同 P9「第二期 40%」；
  ② **reindex 回填**：`?force=true` → job `5d7e2ce4b513`：2 份文档、**48 切片全写**、`pm-ai-docs` count=2；
  ③ **会话链路**：`GET /api/ai/conversations` 返回 3 个会话（轮数/最近活跃/项目 id），
  `messages` 返回完整答案，`DELETE` 返回 `{"clearedTurns":1}`（置 NULL 撤归属、审计留痕）；
  ④ **端到端跨实例**：在 **86** 上提问（86 没有本地文档，AI 在 87）→ 答案「第二期 40%、￥14,902,520.00」
  带 `[1][施工合同(水印).pdf P9]` 引用 —— 证明"任意副本都能答"这一改造目标成立。
- **修复 1（真实功能缺陷，MS1 批 1B）**：`ReindexService.processDoc` 里 `docRepository.persistToOs(doc)`
  原本在 `skipExisting && fullyIndexed` 判断**之后**，于是 `?force=false` 时 2 份文档全被 skip、
  **`pm-ai-docs` 索引根本没被创建**（日志：`OS 文档枚举失败… HTTP 404（POST /pm-ai-docs/_search）`），
  OS 驱动检索直接查空。**语义纠正：`skipExisting` 只表示"切片已齐、不必重算"，不表示"OS 产物已存在"**。
  已把补写前移 + 加回归测试 `reindexBackfillsOsArtifactEvenWhenDocumentSkipped`（ai-backend **305 例全绿**）。
- **修复 2（部署工具）**：`scripts/lib/Pm.Tools.ps1` 的 `Invoke-PmSsh`/`Invoke-PmScp` 直通分支
  `& ssh @all` / `& scp @all` 的输出会混进函数返回值（`$r` 变成数组），`StrictMode 3.0` 下
  `$r.ExitCode` 抛"在此对象上找不到属性 ExitCode"——导致 `deploy` 在 **main 成功后中断、AI 没升级**。
  两处补 `| Out-Host`。**（该修复尚未经真实部署复验）**
- **待办**：修复 1 需随 **v1.2.15** 出包验证 `?force=false` 也能建/补 `pm-ai-docs`（当前线上仍是 v1.2.14，
  存量已由 `?force=true` 补齐，不影响现网检索）。


### docs-1.10 — AI 无状态化 MS2/MS3 实施方案定稿（2026-11-05，**只写方案、不改源码**）

把「MS2 = 批 3」从一句话清单变成可直接照做的定稿（写入
[`docs/AI服务无状态化与真负载均衡改造方案.md`](docs/AI服务无状态化与真负载均衡改造方案.md) **§八 11 个小节 + 附录实测记录**，
§九 为 MS3 预告）。**调研中推翻了原计划的三个技术判断**，这是本轮最有价值的部分：

- **① 租约不需要新建列**：原计划写"任务指派/租约需 V21 新建 `assigned_instance`/`lease_expire_time`/`heartbeat`"，
  实查 `V15__ai_pipeline_flow.sql` —— `claimed_by VARCHAR(64 CHAR)` / `claim_expires_at TIMESTAMP`
  与索引 `idx_att_ai_task_claim (status, priority, claim_expires_at)` **早就有了**。
  缺的不是列，而是"**续约 / 启动清理 / 对账**"三件事，于是 **MS2 不新增任何迁移**。
- **② M1 不只是改回调 URL**：实测 `app.lhim.com` → `10.254.208.80 / .60`（两台池），
  `:8180` **只收 HTTPS**（明文直接 `400 The plain HTTP request was sent to HTTPS port`），
  证书**自签**（`subject/issuer = CN=lhim.com`，`2026-05-12 ~ 2046-05-07`，**无 SAN**），
  `curl -sk https://app.lhim.com:8180/api/health` = **200 + `db:up`**，假 token 打 `/api/ai/query/projects`
  返回**主系统原文 401**（路由通、只差真 token）。而 `BizQueryClient` 建 `HttpClient` 时
  **没有任何 `sslContext`/hostnameVerifier** ⇒ 换成 https 域名必然 `SSLHandshakeException`。
  故方案必须包含 AI 侧 trust-all `SSLContext` + `AI_CALLBACK_INSECURE_TLS` 开关，并要求错误文案带
  `SSLHandshakeException`/`certificate` 关键字（否则"证书问题"会被说成"没数据"）。
- **③ 多副本真正的阻塞点不是"缺指派"，而是对账只问一台**：`AiTaskService.syncPendingTasks()` 只调一次
  `ai.listTasks()`，`applyRemote(task, null)` 直接置 `FAILED` 并改 `attachment.ai_index_status`
  ⇒ 双副本下会把**另一台正在正常跑的任务判死并落库污染**。这与"要不要上双副本"无关，**现在单副本也在写坏数据**，
  故被提为 **8.1 缺陷 A** 排在所有新能力之前（与缺陷 B 启动全量判死、缺陷 C 租约从不续约并列）。

- **§八 结构**：8.0 前提核对（计划假设 vs 实际现状 4 行对照）→ **8.1 三个必修缺陷**（按"错误代价 × 触发频率"排序，
  缺陷 C 修复用"**事件即心跳**"零新线程：在 `stages`/`artifacts`/`events` 三个入口 renew，回收挂到
  `syncPendingTasks()` 入口，租约建议 600s；**明确禁止给回收加定时器**）→ **8.2 M1**（4 处改动 + 2 条 trust-all 理由 +
  中期换 SAN 证书的退出路径）→ **8.3 M4 reindex 单写者三层**（AI 侧 OpenSearch `op_type=create` 抢占、**409 = 已有**、
  `finally` 删锁 + `expires_at` 自愈 + **明确不建 `ai_reindex_job` 表**（会要求 AI 连主库、破坏"AI 只认主系统 HTTP 契约"边界）
  → main 代理端点 `/api/ai/admin/reindex` + `@RequireRole(ADMIN)` + 固定实例 → AI `/admin/**` 入站 `Bearer ${AI_TOKEN}`）→
  **8.4 least-loaded**（`AiInstanceRegistry` 的 per-instance `inFlight` 原子计数、被动 30s 半开摘除、**不新增探活定时器**；
  如实登记局限"in-flight 只是本 main 实例视角，属局部最少"，并说明为什么不上共享计数器；`submitParse` **不可跨实例重试**
  因为 multipart `InputStream` 已消费）→ **8.5「88% 进度缺口」口径待确认**（全仓仅 3 处提及、代码无该常量，
  `UploadTask.STAGE_RANGE` 是 5/20/95/96/99/100；给两种可能与各自落点，明确"确认前其余四项可先做"）
  ——**该口径已于同日被 `code-1.45` 确认为"任务队列完成行仍显示 88%"并修复，本节保留当时判断以存证** →
  **8.6 新增配置 9 键**（全部可选、缺省 = 现状，按配置分层标 L1/L2/部署事实）→ **8.7 不需要新迁移**（审计先落已有 `operate_log`）→
  **8.8 验收口径 15 条**（逐条可测）→ **8.9 工作量与顺序 5~6.5 人天 / 出包 v3.7.20 + v1.2.15** → **8.10 风险与回退 5 条**。
- **同步改动**：`ITERATION.md` 功能完成度行与「后续待办」第 15 条按新口径重写（前置段已成事实、批 3 内容改为引用 §八、
  88% 标注待确认）；顺带修正功能完成度里过期的"迁移 V1~V15"→ **V1~V20**。
  （其中"88% 待确认"已由 `code-1.45` 收口；另 `docs/README.md` 无新增条目——§13 属同文档扩章。）
- **不改源码**：本轮 `backend/**`、`ai-backend/**`、`frontend/**`、`scripts/**`、`deploy/**` 一行未动。

### code-1.45 — 88% 进度缺口修复（三层加固）+ 对话工作台重构方案定稿（2026-11-05）

一轮里回答用户的三个问题：**「88% 到底指什么」（已定位为真缺陷并修掉）**、
**「对话历史为什么要有抽屉」（改成左栏线程 + 右栏对话，并补上留痕数据）**、
**「这个改动会不会打乱 MS2~MS4」（评估结论：不冲突，但需拆包并给 MS4 定义）**。

**① 88% 口径确认 + 定位（用户原话："施工合同已经解析完成，但是解析进度是 88%"）**

指 `/ai` →「任务队列」那一行：**状态已是「已完成」，进度列却显示 88%**。
此前文档里"可能是整体完成度 88%"的猜测**作废**。根因是三层叠加，**没有一层是前端算错**：

| 层 | 缺陷 | 坐标 |
| --- | --- | --- |
| 写侧 | 终态条件 UPDATE **不写 `progress`** ⇒ 落 `DONE` 时库里保留最后一次对账到的中间值 | `AiPipelineReportService.finish()` |
| 对账侧 | `syncPendingTasks()` 只查 `QUEUED/RUNNING` ⇒ DONE 之后永不刷新；`applyRemote()` 的 `percent` 缺省回落是"上一次的值"，终态变了值不跟着变 | `AiTaskService` |
| 读侧 | 进度列 `status === 'RUNNING' ? <Progress/> : v ? \`${v}%\` : '-'` ⇒ 非 RUNNING 直接把存量脏值渲染成字符串 | `AiPage.tsx` |

**88 是怎么算出来的（可复算）**：`UploadTask.percent()` 分段 `render 5~20 / ocr 20~95 / check 95~96 / embed 96~99 / store 99~100`，
反解 `0.88 = 0.20 + 0.75×frac ⇒ frac ≈ 0.9067`；施工合同 **32 页、对账到 29 页** 时 `29/32 = 0.90625 → 0.8797 → 88.0`，正落 **ocr 段**。
所以不是"卡在 88%"，而是**最后一份报告发生在 88% 那一刻，之后再没人写它**。

**修法（四层，写侧根治 + 读取侧归一，存量脏数据不需要刷库脚本）**：

1. 写侧：`finish()` 的终态 UPDATE 补 `.set(progress)` —— `DONE/PARTIAL → 100`，失败类**不编百分比**
   （诊断看 `stage` + `stage_done` + `error_msg`，一个停在 37% 的数字既不准确也无意义）。
2. 对账侧：`applyRemote()` 终态强制 `progress = 100`。
3. 读侧：`toVO()` 改用新增 `visibleProgress()` —— pending 给原值、`DONE/PARTIAL` 给 100、其余 `null`
   ⇒ **历史存量行也一次性归一到正确口径**。
4. 前端：按状态渲染（`RUNNING → <Progress/>`、`DONE → '100%'`、其余 `v ? v% : '-'`），旧缓存里的 88 不再被直接显示。

**不动的地方（刻意，别顺手"优化"）**：`UploadTask.percent()` 分段算法**一个字没改**（它没错，错的是终态没人收口）；
附件徽标的 `attachmentStatus()` 非 pending 仍一律 `null`，与任务队列的 `DONE → 100` **口径不同是故意的**
（徽标给 100 会让人以为还在跑），两处注释已写明，**不要互相改成一致**。

**② 对话工作台重构方案（写入 [`docs/AI前端与集成方案.md`](docs/AI前端与集成方案.md) 新增 §13，10 小节）**

用户指出的三个现象**其实是两件事**：「内容对不上/很多省略」与「出处不能跳转」是**同一个数据结构缺失**——
`ai_ask_log` 只存答案正文 + 引用条数，没有 citations 明细 / toolTrace / systemData，回放时只能塞 `{role,text}`，
`openCitation()` 要的 `attachmentId`+`pageNo` 根本没落库；「为什么要有抽屉」则是**布局决策错误**——把"线程导航"做成了弹层，
且「会话」「历史」两个抽屉职责重叠。

- **布局**：废弃两个 Drawer，改 **左栏 264px（项目分组 → 线程）+ 右栏对话**；`AiChatPanel` 只加 `layout?: 'panel' | 'workbench'` 变体
  （悬浮窗 520 宽继续 `panel`，`/ai` 用 `workbench`），**不写第二份对话组件**；「全部问答留痕」从抽屉提升为 `/ai` 的独立页签。
- **数据面**：`V21__ai_ask_log_answer_payload.sql` 加**一列** `answer_payload CLOB NULL`，整存
  `{ver,citations[],toolTrace[],systemData[],degraded,notice}`。凑成"一列 JSON"的理由：留痕 append-only、只整存整取、
  不按引用检索；拆三列只多两次 parse；建子表会引入外键/级联，与"永不改不删"冲突。存量 NULL 天然兼容。
- **接口**：**只增不改、零新接口**（`conversations` 补 `projectName`、`messages` 反序列化且坏 JSON 记 warn 不打断、
  `ask-logs` 顺带带明细、`chat` 多写一列）；新建会话 = 前端置空 `conversationId`。
- **影响评估（用户直接问的那条）**：MS2 缺陷 A/B/C **不冲突**（不同模块，仅 `AiTaskService` 同文件需 rebase）；
  §8.7"不需要新迁移"仍成立（V21 被本批占用 ⇒ MS2 日后要 DDL 从 **V22** 起）；MS3 反而**更好验**（引用带页码便于跨实例核对）；
  **MS4 在改造方案里不存在**（§七 止于 MS3），用户所指应即待办第 16 条「RAG 全链路补强」，**需先正式编号**。
- **出包解耦**：本批含**唯一一次 DDL**，与 MS2 的"零迁移"混包会把两种风险绑在一起（出问题分不清是 DDL 还是 LB 的锅，也退不了一半）
  ⇒ **本批独立出包 v3.7.20**，MS2 顺延 **v3.7.21 / v1.2.15**（AI 侧本批零改动，v1.2.15 语义不变）。
- **工作量 / 验收 / 边界**：1.75~2.25 人天；验收 11 条；明确不做 5 项（流式、线程重命名置顶搜索、多用户共享、消息级 👍/👎、移动端）。

**③ 验证**：`frontend` `tsc --noEmit`（含 `--noUnusedLocals --noUnusedParameters`）**0 错**；
`backend` offline `compile` **exit 0**；`ai-backend` 本轮未动。
**未做**：按约定不在浏览器里做端到端验证（交互效果由用户刷新页面确认）；`V21` 与 `AiChatPanel` 重构**尚未实施**，
等方案批准后开工。⚠️ 期间遇一个 TS 契约缝隙：`AiTaskStatus` 前端只有 4 态，后端 VO 可能出现 `PARTIAL/CANCELLED/DEAD`，
`tsc` 直接判 `'FAILED'|'QUEUED'` 与 `'PARTIAL'` 无交集报错 —— 选择**按状态分支 + 兜底渲染**而非放宽类型（放宽会掩盖契约缝隙），
并在注释里登记该缝隙。

**同步文档**：`docs/AI前端与集成方案.md` 新增 **§13**（10 小节）；`docs/AI服务无状态化与真负载均衡改造方案.md`
§七 里程碑去掉"88% 待确认"并登记出包顺延、**§8.5 整节改写**（口径已确认 + 三层根因 + 四层修法 + 已落地）、
§8.7 补"V21 已被占用"、§8.9 出包号改为 v3.7.21；本文件功能完成度与待办第 15 条同步改写。

**顺手修掉本文件自身的既有结构损坏（取证在先，非本批引入）**：核对文档一致性时发现两处错乱，
用 `git show HEAD / 166fdd9 / 691af20 / 4f817de / ae7aaf8 / b3b1677` 逐版比对，确认**成因在历史提交里**、
与本轮改动无关：① `## 项目速览` 表头被写成 `| 项 | 内容 - **提交**：`9914a24`` 且表体（11 行）遗失
（`b3b1677` 起表头被污染，`fbf374d` 清孤儿块时把表体一并删掉）→ 整张表退化成一行普通段落；
② `code-1.26`~`code-1.45` 共 **19 段明细**落在「项目速览」与「迭代总表」之间（表头插入时把新段写在了
错误位置）→ 「各迭代明细」里反而缺这 19 段。修法：**重建速览表**（版本口径更新到 v3.7.19 / `ai-1.2.14` /
迁移 V1~V20 + V21 预留）、**按 `### ` 段边界整体搬迁**这 19 段回「各迭代明细」末尾、清掉 2 行重复悬空提交行
（`1cb9eca`/`360dd48`，各自段落末尾已有）、把 `code-1.7`/`code-1.8` 与总表 `code-1.41/1.42` 调成编号升序。
搬移前后按段逐字比对（99 段集合一致、仅 `code-1.25` 因删重复行有差异）；`check-docs` 仍 0 问题，
另加一次性强校验（总表 99 行 ⇄ 明细 99 段，**集合一致 + 顺序一致**）。

**迭代总表瘦身 + 编号规则定稿（用户指出两个老问题）**：① 「`code-*` 不知怎么就混进来了」——实际是 `code-x.y`
自 2026-10-13 起承担了"开发批次"这一**第五类**语义，却从未在文档里定义，于是混装了「只动 AI」「只动主系统」
「只写文档」三种内容，看编号猜不出发了哪个包；② 「说明内容太多，把过程写进了迭代表」——实测 **78/99 行超 150 字**，
中位数 **341 字**、最长 **2752 字**（`code-1.6`），大量根因分析、排查过程、未验证清单堆在索引里。
处理：**① 加「工程」列**（取值 `main` / `ai` / `main+ai` / `tooling` / `docs`），不靠人工判断，改用
`git show --name-only` 聚合每个版本的提交文件推导（`backend|frontend|db`→main、`ai-backend|ai-service`→ai、
`deploy|scripts|pm.sh`→tooling、`docs|根 md`→docs），共 99 行逐行得出；**② 摘要统一压缩**：
78 条重写为「做了什么 + 关键数字 + 出包版本」，主题+摘要均值 **341 → 114 字**、最大 **149 字**、**0 行超 150**，
过程性内容全部留给明细（明细正文一字未删）；**③ 编号规则写进「变更记录说明」**：`v3.x` 主系统发布版本 /
`ai-x.y` AI 服务发布版本 / `docs-x.y` 纯文档轮 / `code-x.y` 过渡批次号，**明确 `code-*` 不再新增**；
历史行不改名（40 余条 commit message 里带 `(code-x.y)`，改名会让文档与提交历史对不上，追溯更贵）；
**④ 体检加固**：`check-docs.mjs` 增第 5 项「明细段归属与顺序」，并把"明细段"限定为**版本号模式**的三级标题
（否则正文 `### 编号规则` 会被误算成迭代段）；`README.md` 维护约定、设计方案 §14、`scripts/README.md` 三处同步。

**对话工作台实施（同轮，方案批准后按 §13 顺序落地：一次 DDL + 前后端各一处结构改造）**：
① **数据面（V21）**——`ai_ask_log` 加 `answer_payload` CLOB；`AiChatService.recordAskLog` 把
`{ver,citations,toolTrace,systemData,degraded,notice}` 整存一列（序列化失败只 WARN、不阻断问答；
`response == null` 时不存，NULL 就是事实）；`AiAskLogVO` 回读反序列化，**解析失败三列保持 null**
（一条坏数据不能让整页历史 500，也不能被判成"没有引用"）；VO 另补 `conversationId`，留痕页才能"回到该轮所在线程"。
② **接口只增不改**——`ask-logs` 与 `conversations/{id}/messages` 的响应多出 `citations/toolTrace/systemData/
conversationId`，`conversations` 的 SQL 左联 `project` 补 `projectName`（带 `deleted = 0`；项目删了就给 null，
不伪造"未知项目"）；**零新接口**。
③ **前端一份实现两种布局**——`AiChatPanel` 加 `layout?: 'panel' | 'workbench'`（悬浮窗仍 `panel`；`/ai` 用
`workbench`：消息区限宽 860 居中、两个抽屉入口隐藏），新增 `openThread(conversationId)`，**回放时把 V21 明细
一起还原成 `answer`**，所以历史线程里的引用照样可点、可溯源（旧实现只回放纯文本，正是"内容对不上、出处不能
跳转"的根因）；`restoreHistory` 改为"有会话就打开整个线程，只有 V20 前的存量才退回单轮插入并说明原因"。
④ **左栏 + 留痕页**——新增 `AiConversationSidebar`（264px，项目分组 → 线程，支持新建/切换/删除，删除前明确
告知"留痕保留"；项目已删除的会话归「未归属项目（原项目已删除）」而不是"未知项目"）；`/ai` 新增「问答」工作台
（**默认页签**）与「问答留痕」独立页签，后者复用**导出的** `MessageBubble` 渲染详情——不写第二份渲染，
引用点击与溯源与对话里完全一致。
⑤ **演示数据**——新增 `scripts/demo-ai-answer-payload.sql`：给 3 轮预算审计会话补 payload（引用/轨迹/系统数据），
**并刻意留下"未留存明细"的边界行**（缺件核查 4 轮、降级 1 轮不写 payload），用来验证如实提示；演示引用不带
`attachmentId`（没有真实绑定，点了会如实说"附件已删除"，不伪造指向别的文档的 id）。
⑥ **验证**——`backend` offline `compile` **exit 0**；`tsc --noEmit`（含 `--noUnusedLocals --noUnusedParameters`）
**0 错**；`vite build` **exit 0（14.2s）**；`check-docs` **0 问题**（总表 99 == 明细 99）。
**未做（如实登记）**：没跑浏览器端到端（按约定由用户刷新页面确认）；**未重建镜像、未出包 v3.7.20**；
V21 **未在真库执行**（下次启动由 `YashanMigrationRunner` 应用并登记，届时脚本数 20 → 21）。

### v3.7.21 — MS2 多副本前置 + MS3 双副本上线（2026-11-05）

**目标**：解掉"AI 只能单实例"这条限制，并在 86 上跑起第二个 AI 副本。方案见
[`docs/AI服务无状态化与真负载均衡改造方案.md`](docs/AI服务无状态化与真负载均衡改造方案.md) §八/§九。

#### 一、三个会写坏数据的缺陷（先修，与是否上双副本无关）

| # | 缺陷 | 后果 | 修法 |
| --- | --- | --- | --- |
| A | 任务对账只问一个实例 | 双副本下另一台的正常任务被判失败 → 用户重传 → 重复文档与重复向量 | `listTasksAcross()` 扇出所有实例、按 `task_id` 合并（DONE>PARTIAL>FAILED>RUNNING>QUEUED）；`applyRemote` 改三态：**全部实例都应答且都没有**才判死，有实例不可达则本轮跳过 |
| B | 启动即全量判死 | 滚动发版时先重启的那台会把另一台在跑的任务全杀 | 只处理 `claimed_by = 本节点` 或 `IS NULL`；别的节点持有的一律不动。本节点标识含 PID、重启后匹配不上，由租约回收与对账兜底——原写法的错在于把"主系统重启"当成"AI 重启" |
| C | 租约只登记不续约 | 租约到期后仍在解析的行被放回 QUEUED → 同一份文件二次解析 | 「事件即心跳」：阶段/产物/事件上报成功后顺手续约（`renewQuietly`），`finish` 已自带清空；回收动作放进 `syncPendingTasks` 入口（不加定时器） |

#### 二、M1 回调改稳定域名（必须 https + trust-all）

- 默认值 `http://host.docker.internal:8180/api/ai/query` → **`https://app.lhim.com:8180/api/ai/query`**
  （`application.yml`、`AiProperties`、`.env.example`、两个 compose 全联动）。
- 为什么必须 trust-all：网关 `:8180` **只收 HTTPS**（明文 400）；证书**自签** `CN=lhim.com` 且**无 SAN**——
  自签会让默认 truststore PKIX 失败，`CN≠app.lhim.com` 又让 hostname 校验失败。AI 侧 `BizQueryClient`
  同时放开 `sslContext` 与 `endpointIdentificationAlgorithm`（只放开前者是"看起来配了却没生效"）。
- 错误文案带 SSL/certificate 关键字：证书问题不能再说成"系统数据没查到"。

#### 三、main 端 least-loaded

- `AiInstanceRegistry`：`acquire` 取 in-flight 最小（并列按配置顺序）；失败被动摘除
  `AI_INSTANCE_DOWN_SECONDS`（默认 30s）后半开；全部摘除时回退到最早到期的一台，而不是直接失败。
- `AiRestClients` 按实例预建两套 client（问答长超时 / 其它短超时），不靠"绝对 URI 覆盖 baseUrl"这种没把握的写法。
- `on()` 统一处理「名额配对 + 只有不可达才摘除 + 可重试才换台」；**`submitParse` 不可重试**（multipart 流已消费）。
- `/api/ai/health` 增 `instances[]`（url / in_flight / requests / failures / down），"这次是哪台在答"页面可见。

#### 四、M4 重建单写者 + `/admin` 鉴权

- AI 侧 `ReindexLock`：OpenSearch `PUT /pm-ai-locks/_doc/reindex?op_type=create` 原子抢占（409=已有），
  TTL 3600s 自愈；`start()` 抢锁、任务 `finally` 释放、启动失败立刻释放。
- 主系统新增 `POST/GET /api/ai/admin/reindex` 代理（`@RequireRole(ADMIN)`，**固定转发同一台**——
  jobId 与进度只在启动它的进程里）+ 操作留痕（`AI_REINDEX` / `AI_REINDEX_CANCEL`）。
- AI `/admin/**` 校验 `Bearer ${AI_TOKEN}`（常量时间比较）；空 token 不校验（保持兼容），
  **上双副本前必须配**。
- 顺带修正：重建冲突由 400 改 **409**（"现在不行"不是"请求写错了"，调用方据此决定"等一会"而非"改参数"）。

#### 五、部署与实测（86/87，2026-11-05 10:20~10:36）

| 项 | 结果 |
| --- | --- |
| 出包 | `v3.7.21`（158MB）/ `v1.2.15`（130MB），均 arm64 |
| 迁移 | **V21 在真库执行并登记**，日志"迁移检查完毕，共 21 个脚本" |
| 两台服务 | 86/87 main v3.7.21 健康；87 AI v1.2.14→v1.2.15；**86 首次起 AI 实例 v1.2.15**（MS3） |
| 多实例识别 | 两台日志均 `[ai] 多实例负载均衡已启用（least-loaded，2 台）` |
| `/admin` 鉴权 | 无 token → **401**，带 token → **200**（两台一致） |
| 跨实例锁 | 一台占锁后另一台 POST → **409 + 已有重建任务在其它实例上运行** |
| 重建 | 删锁后 POST → 200，2 份文档 / 54 切片（41 写 13 跳过），**DONE 且锁自动释放（404）** |
| 配置合并 | `env-merge` 自动补 4（87）/ 7（86）个键；`AI_TOKEN` 与主系统 `AI_SERVICE_TOKEN` 同源（162 字符，不回显） |

#### 六、踩到的两个坑（都已修）

1. **`AiRestClients` 两个 public 构造让 Spring 无法选择** → 启动报 `No default constructor found`，
   87 容器 unhealthy。修：生产构造加显式 `@Autowired`。**这类问题纯单测覆盖不到**（项目没有
   `@SpringBootTest`），是部署时才暴露的——已登记为已知盲区。
2. **compose 漏透传 4 个新变量**：`application.yml` 有默认值不等于容器里读得到，
   `AI_SERVICE_BASE_URLS` 必须在 compose 的 environment 里显式透传。修：两个 compose 补齐
   （只改编排、不重建镜像）。

#### 七、验证

- 主系统 `mvn -o test` **282 例全绿**（新增 `AiInstanceRegistryTest` 5 例 + 缺陷 A 的两条三态用例）。
- AI 侧 `mvn -o test` **304 例全绿**（1 skipped）。
- 顺手修了两组既有测试盲区：`AiChatServiceTest` 未给 `selectPage` 打桩（V20 起一直是红的，
  只是没人跑）、`AiTaskServiceTest` 仍按旧的 `listTasks()` 打桩。

#### 八、未做（如实登记）

- **缺陷 A/C 的真机回归需要一次"上传/重新解析"**（要登录界面点），本次只到单测覆盖；
  建议验收时点一次「重新解析」，看 `claim_expires_at` 是否随时间前移、终态是否 DONE。
- **负载分布**（方案 §8.8 第 13 条）要登录后连发 20 次问答看 `instances[].requests`，
  本次只验证了"识别到 2 台 + 选实例逻辑有单测"。
- 40 题质量回归未跑（需要 AI 与登录态）；`pm.sh` 输出里"AI 服务没有入站鉴权"是旧提示，未更新。

### v3.7.22 — AI 入口从抽屉改跳转 + 范围回显修复 + 问答界面改版（2026-11-05）

**起因**（用户反馈）：① 从项目详情点 AI 图标，范围只回显项目 **id**（截图里是 `67`）；
② 不该再用抽屉；③ 界面要参照主流 agent 工具（左栏会话 + 右栏对话）。

**改了什么**：
1. **入口**：`AiChatDrawer` 从“侧边抽屉”改为“悬浮按钮 → 跳 `/ai?projectId=xx`”。
   抽屉把对话压在页面上、会话列表还要再开一层；跳转直接复用 `/ai` 的工作台，
   **对话实现仍只有一份**（`AiChatPanel`）。已在 `/ai` 时不重复跳（避免重置正在进行的对话）。
2. **范围回显**：`useAiScope` 支持 `?projectId=`（否则跳过去范围会掉成“全部”）；
   `AiScopePicker` 在“当前项目不在前 500 条列表里”时补查一次项目详情拿真名。
   根因：项目列表接口默认只返回**顶层**项目，**子项目不在其中**，`Select` 找不到 option
   就把 value（id）原样渲染出来。
3. **图标**：换自绘 SVG 机器人（渐变底 + 天线 + 笑脸），不引外部资源、不受图标库版本影响。
4. **视觉**：工作台改白底、输入区改圆角卡片 + 圆形发送钮（聚焦有蓝色描边）、提示语居中；
   悬浮窗（`panel`）保持原紧凑样式，两套外观共用同一份渲染。
5. **文案**：引用三标识全空时不再说“可能已被删除”，改为“没有可定位的附件标识”，
   并在控制台打出 `attachmentId/docId/filename`——下次出现可直接定位是哪一条。

**验证**：`tsc --noEmit`（含 `--noUnusedLocals --noUnusedParameters`）**0 错**；`vite build` 通过；
入口跳转与范围回显需用户刷新页面确认（前端交互按约定不由 AI 跑浏览器验证）。

**未做（如实登记）**：
1. **子项目提问检索不到父项目附件**：`AiScopeResolver.listByProject` 只**向下**收子项目、
   不**向上**收父项目，所以在 67（66 的子项目）里提问会提示“项目内没有可用于问答的文档”。
   向上包含涉及权限语义（父子项目可能分属不同人），需要单独评估，本轮未改。
2. **“项目名重复”**：代码里**没有**名称唯一性校验（前后端都没有，`project.name` 也是普通索引），
   只有项目编号 `code` 唯一；需用户提供报错原文再定位。

### ai-1.2.16 — 无状态化收尾：元数据链 + work/ 残留回收（2026-11-05）

**起因**（用户指令）："重新检查 AI 服务无状态化与真负载均衡改造方案有没有全部落地、还有没有潜在问题，
一起落地修复，多从全局出发、多想想设计模式"。

**核对方式**：不采信文档自称，按"**每份本地状态在双副本下的 读 / 写 / 删 三面行为**"逐路径读代码。

**已落地（复核确认，非本轮新增）**：A 解析产物 OS 持久化（`persistToOs` 接 4 处 + `get` 本地优先 OS 回源）、
B 检索 OS 驱动（`chunksOfScope` + `AI_RETRIEVAL_SOURCE` + 候选上界）、C 任务去本地（删 `tasks.json`/`persist()`，
改内存淘汰）、D doc_id 确定性（三段哈希）、M1 回调 https、M2 清单/reindex OS 驱动、M4 reindex 单写者、§8.1 缺陷 A/B/C。

**本轮补漏（方案没写到的三处）**：

1. **元数据写入链三面皆漏**（最危险，`work/doc-meta.json`）：
   - **写**：全仓唯一入口 `PUT /documents/{id}/meta`，而主系统 `AiServiceClient` 从不推 meta ⇒ `project_id` 恒空。
     生产问答目前下发 `docIds` 所以尚未暴露，但一旦走四维作用域就是**全量 0 命中**（`SearchScope` 缺失即越界）。
     → 改成**解析时自证**：`UploadTaskService` 在 `persistToOs`/`indexPrepared` **之前**写它确定知道的四个字段
     （顺序是硬约束，后两处都要读 doc-meta 才有 `project_id`）；`POST /documents` 直传同样自证。
   - **合并**：重解析整体覆盖会抹掉主系统补录的 `phase_code/doc_type/security_level` ⇒ 文档从问答静默消失。
     → 新增 `DocMeta.fillMissing`（**唯一实现点**，三处调用共用）：只补空、不覆盖；要整体重置必须显式 `{"replace": true}`。
   - **删**：`DELETE /documents/{docId}` 不清 side-car ⇒ 键只增不减、`doc_meta_entries` 指标失真。
     → 补第五处清理并回报 `meta_removed`；`DocMetaStore` 另加 `RemoteMetaSource` 窄接口 + `resolveAll` 批量回源写回
     （`all()` 刻意不回源：全库 `_search` 不能挂检索热路径）。
2. **`work/tmp`、`work/pages` 残留从不回收**：`finally` 兜不住 kill -9，一次 500MB 附件 / 1GB 页图永久占盘，
   最终症状是"所有解析失败"且报错指向不了真凶。→ 新增 `WorkDirJanitor`（`@PostConstruct`）按**年龄**（12h）清这两处；
   按年龄而非清空（不误伤在跑任务）、幂等（不需定时器）、只清这两处（其余是可回源产物）。
3. **`work/` 的性质写错**：原文档按"共享卷"描述，实际 `AI_WORK_DIR=./work` 是**每机 bind mount**。
   问题不是"互相覆盖"而是"**局部冒充全局**"。已更正方案 §1.1，并把"重启后任务列表为空是**正确**语义"写进 §3.C
   （否则下一个人会去"修复"它，反而造出陈旧快照幽灵任务）。

**护栏**：新增 26 例（`PipelineRevTest` +4 = 10、`DocMetaTest` 6、`DocMetaStoreRemoteTest` 6、`WorkDirJanitorTest` 4），
钉住 doc_id 三态、补空不覆盖、回源/降级/删除级联、只清超龄文件。AI 侧全量 **324 例 0 失败 0 错误 1 跳过**。

**未做（如实登记）**：① 本轮零迁移、零新配置项，但**未出包未部署**（按约定不主动重建镜像）；
② §10.4 的 6/7/8 三条验收（带 `project_ids` 命中 / 删除后指标回落 / 残留被清）需部署后实测；
③ `WorkDirJanitor` 只删"超龄且已空"的目录，空目录可能留到下次（零字节，不影响磁盘）。

### v3.7.23 — least-loaded 平手裁决修复 + 真机全流程回归（2026-11-05）

**起因**（用户指令）：对"AI 服务真负载均衡"与"附件解析全流程"做回归测试；**并授权必要时重部署、重启**。
所以这一轮不是补单测，而是**先把两台真机跑一遍**，再拿真机数字回头对方案。

**真机暴露的缺陷（本轮最重要）**：`least-loaded` 在**低并发**下退化成"永远压第一台"。

| 场景（86 主系统，v3.7.22） | 实测 | 判定 |
| --- | --- | --- |
| 顺序 20 次 `GET /api/ai/documents` | `requests` **87:22 / 86:0** | ❌ 第二台只在第一台"正在飞"时才接手，实际是备机 |
| 并发 20 次 | **87:35 / 86:9（3.9:1）** | ❌ 超 §8.8 第 13 条的 3:1 门槛 |

根因：`acquire()` 只在 `inFlight` **更小**时换人，相等就保留先遍历到的（列表第一台）。本系统的真实形态是
"几个经办人零星提几次问"，`in-flight` 几乎恒为 0 —— 判据没有区分度。**单测与并发场景都没盖住它**，
所有既有用例都是"并发下分流"或"一台忙时选另一台"，恰好绕开了"两台都空闲"。

**改了什么**（`AiInstanceRegistry`）：
1. `acquire()` 增加平手裁决：`in-flight` 相等时取 `lastPicked` 最小（= 最久没被选中）的那台。
   低频自然轮流，高频仍由 `in-flight` 主导，两种形态都不偏。
2. `lastPicked` 用**注册表级单调序号**（`AtomicLong pickSeq`）而**不是时间戳**——第一版用 `currentTimeMillis()`，
   同一毫秒内连发两次时间戳相等，裁决又退回"按列表顺序"，新单测当场报 `expected 3 but was 5`。改成序号后 6:0 → 3:3。

**护栏**：`AiInstanceRegistryTest` +1（共 6）、`AiLoadBalanceIntegrationTest` +1（共 9，真 socket 桩 + 真实 `AiServiceClient`），
都钉"顺序调用两台各半"。backend 全量 **295 例 0 失败 0 错误**（ai 侧维持 **325 例**）。

**部署**：`v3.7.23` 先上 86，随后**补升 87**（此前两台版本不一致，87 仍带同一缺陷）——现在两台 main 均为 `v3.7.23`、
`pm.sh upgrade main` 自动切 `IMAGE_TAG` 且健康探测第 1 次即 200。
⚠️ `make-release.ps1` 在 PS 5.1 下会被 `docker buildx` 的 stderr 进度输出判成 `NativeCommandError`（`$ErrorActionPreference='Stop'`）：
绕过办法是手工 `docker buildx build --platform linux/arm64 --load`，再 `SKIP_BUILD=1` 只让脚本打包。

**真机验收（全过）**：

| 项 | 修复前 | 修复后 |
| --- | --- | --- |
| 顺序 20 次（86 主系统） | 87:22 / 86:0 | **11:11** |
| 并发 20 次（86 主系统） | 35:9（3.9:1） | **22:22** |
| 顺序 / 并发 20 次（87 主系统） | — | **20:20 / 增量 10:12（1.2:1）** |
| 摘除与半开 | — | `docker stop` 后 5 次请求**全 200**、`down=true` 且不再进流量；`start` + 等 35s 后 6 次全 200、`down=false`；日志有「实例被摘除 30s」/「实例已恢复」 |

**附件解析全流程真机回归**：新增 `scripts/ai-flow-e2e.mjs`（扮演用户，真实上传 + 真实 AI 服务，不伪造任何一步），
断言"传得上去 → 五阶段到终态 → 有切片 → 文档库查得到 → 问得出来 → 引得到本附件那一页 → 不串到同项目别的文档"。

- 电子版样本（`合成样本1-资金批复`）：4.7s 答出「8,645,500.00 元」，引用 P1，snippet 与原文原句逐字一致；
- 扫描件表格（`合成样本3-支付报销单`）：平台 OCR 路径 6.1s、2 切片，答出合计 7,982,300.00 并逐节点拆分（30%/40% 金额自洽）；
- 跨实例一致性：**87 主系统问 86 解析的文档**，同一 `docId`、同一页、同一组数字；
- **12 项断言全过**（含附件维度作用域隔离）。

**坑（写进脚本注释了）**：附件索引状态的终态是 `READY`（`NOT_PARSED/PARSING/READY/FAILED`），
不是任务级的 `DONE`；按 `DONE` 轮询会空转到超时。两个枚举一个是"这次运行成功"、一个是"现在可检索"。

**未做（如实登记）**：① 项目维度隔离在真机上无法构造对照（两台共用库，全库只有 1 个项目），已改测更严的附件维度；
② 真机只覆盖 pdf（文本层 + 扫描件），图片附件与 `forceOcr` 对比未跑；③ 本轮未改动前端，故未跑 `tsc`。

### v3.7.24 — 修复"引用无可定位附件标识"误报（2026-11-06）

**起因**（用户多次反馈，原话）："还是有报：这条引用没有可定位的附件标识（历史数据未留存 doc_id 或附件 id），
无法打开原文……为什么一个这种问题这么多次没解决，原因都没找到"。

**根因不在引用、不在附件、不在数据**，而是项目详情页一个无条件的 URL 参数处理：

```ts
// ProjectDetailPage：本意是"从 AI 跳转过来时自动打开该附件"
const aid = params.get(AI_PREVIEW_ATTACHMENT_PARAM);   // 普通访问时 = null
void aiPreview.open({ attachmentId: Number(aid) });    // Number(null) = 0

// useAttachmentPreview.open
let id = attachmentId ?? null;   // 0 ?? null 仍然是 0（0 不是 null！）
if (!id) { ... }                 // !0 = true → 去兜底映射，也拿不到
const hasIdentifier = Boolean(attachmentId || docId || filename);   // Boolean(0||null||null) = false
message.warning('这条引用没有可定位的附件标识…');   // ← 于是每进一次详情页弹一次
```

**为什么前几轮都没修掉**：这条 toast 的文案里有"引用/附件标识"，所有排查都落在「doc_id → attachment_id 映射」
和「引用数据是否完整」上（也确实修过映射兜底、引用字段、文案），但触发点其实在**与引用完全无关的页面初始化逻辑**里。
换个入口（/ai 工作台、悬浮窗）就复现不了，只有进项目详情页才出现——用户描述的"从项目详情点图标进去"正好命中它。
**教训**：定位提示类问题要先定位"谁在调用这个提示"，而不是先假设提示的语义。

**改了什么**：
1. `ProjectDetailPage`：无参数直接 return；`Number(raw)` 非有限数 / ≤0 也 return（`abc`、0、负数都不是合法附件 id）。
2. `useAttachmentPreview.open()`：把 0 / NaN / 负数统一当"没给"（纵深防御，防止别的调用方再踩同一个坑）。
3. 文案去掉误导性的"历史数据未留存 doc_id 或附件 id"，改为"没有可定位的附件信息"。

**验证**：`tsc --noEmit --noUnusedLocals --noUnusedParameters` **0 错**；`vite build` 通过；
仅前端改动 ⇒ `make-release.ps1 v3.7.24 -Only frontend -ReuseTag v3.7.23`（后端二进制与 v3.7.23 相同）；
86/87 均升级到 `v3.7.24` 且健康探测第 1 次通过；**直接抓线上 bundle 校验**：入口 `assets/index-Bd2hiOAX.js`
含新文案、**不含**旧文案（只看版本号不算验证）；升级后重跑 `ai-flow-e2e.mjs` 全流程 **11 项断言仍全过**。

**未做**：交互效果（进详情页不再弹窗、AI 引用仍能打开原文）需用户刷新页面确认——按约定不由 AI 操作浏览器。

**数据处置**：本轮**未清库**。全库仅 1 个项目（#66 演示项目）+ 2 份测试用合成 PDF，引用字段完整；
根因是前端代码，清空重来不会减少报错。（后续 `v3.7.25` 按用户要求做了附件链路重置，见下一节。）

### v3.7.25 — 可见范围收敛 + 附件中心去重 + 附件链路重置（2026-11-06）

**起因**（用户两条反馈 + 一条明确指令）：① 附件中心「项目附件」与「总项目公用附件」出现**完全相同的文件**；
② 合同附件传了但合同页签显示"附件 0"，而文件跑到「阶段：未知阶段」；③ **子项目不应该展示父项目的合同**；
④ 要求把附件相关内容（含向量、缓存、数据库附件、解析历史）全部删掉，只留项目与子项目基本信息。

**查下来的事实（不是猜的，都是接口/数据实证）**：
1. **重复是后端查重了**：`AttachmentController.listByProject` 主查询用 `project_id IN (自己 + 全部祖先)`，
   随后又单独追加一遍祖先的 `PROJECT` 型附件并打上「总项目公用附件」标记 ⇒ 同一文件两次。
   实测子项目 67 返回 **7 行**，去重后应为 **4 份**（其中 3 份是父项目的公用件）。
2. **合同附件上传本身没坏**：实测向合同 105 传文件，落库 `bizType=CONTRACT, bizId=105`，`bizName` 正确回填，
   合同页签立刻能取到。那份 `5、施工合同(水印).pdf` 是 11-03 从**阶段入口**传的
  （`PROJECT_PHASE` + `bizId=593`），而阶段 593 在重灌演示数据后已不存在 ⇒ 既不在合同下、也认不出阶段。
   属于**陈旧指向的历史数据**，不是上传逻辑缺陷。
3. **父子可见范围是"设计如此"但没有边界**：`visibleContractIds()` 沿父链收集，被合同列表、付款列表、
   合同数指标共用 ⇒ 子项目看到父项目合同，还会看到父合同的 4 笔付款（"没合同却有付款"），
   子项目的 `contract_amount` 也停在 3725.63 万（合同改挂父项目后没清零）。

**改了什么**：
1. `ContractController.listByProject` / `PaymentController.listByProject` / `ProjectMetricsService.contractCount`
   全部改为**本项目自身**口径（付款只认 `payment.project_id`）。父项目合同只出现在父项目页。
   ⚠️ **AI 检索作用域仍保留向上可见**——那是"查资料"的语义，与页面展示口径是两件事。
2. `AttachmentController.listByProject` 主查询改 `project_id = 本项目`；父级只走"总项目公用附件"一个分支。
3. 前端阶段分组文案：`未知阶段` → `未匹配（阶段可能已删除）`。
4. 新增 `scripts/reset-attachments.sql`：物理删 `attachment` / `attachment_upload_task` / `attachment_ai_task` /
   `ai_pipeline_*` / `ai_ask_log`，并把"无合同关联却仍有合同额"的项目清零。

**执行的数据重置（用户明确要求，2026-11-06）**：
先 `DELETE /api/ai/documents/{docId}` 逐个删 AI 文档（级联清 OpenSearch 切片、OBS 产物、doc-meta），
再跑 SQL 物理清库，最后清两台 AI 容器 `work/`（chunks/clean/docs/vectors/tasks.json）并重启。
结果：AI 文档 **0**、解析任务 **0**、项目 66/67 附件 **0**、子项目合同额 37,256,300 → **0**；项目与子项目本身保留。
⚠️ **未清**：OBS 里已删除附件的**孤儿对象**（DB 行删掉后没有 key 可定位，服务器也没有 obsutil）——
不可见、只占存储，后续可用"按前缀批量删除"的运维脚本处理。

**验证**：后端 **295 例 0 失败**（`AiQueryServiceTest` 的合同数断言同步改为自身口径）、前端 `tsc --noEmit`
（含 `--noUnusedLocals --noUnusedParameters`）**0 错**；86/87 均升 `v3.7.25` 且健康探测第 1 次通过；
线上实测 `67/attachments` 7→4（重复 id 0）、`67/contracts` 0、`67/payments` 0，父项目 66 保持 1 份合同 4 个附件。

### v3.8.0 — 删除全链路收口 + 合同要素抽取（待人工确认）（2026-11-06）

**起因**（用户三条明确要求）：
① "删除要全流程：数据库、缓存、OBS 文件、OpenSearch 索引都要清"；
② "合同数据自动收集不应该从入口限制，只要文件是合同/补充协议就该解析并更新合同信息"；
③ "合同要做一次人工确认；但解析完成和上传有时间差，可能不好实现"。

#### 一、删除：把"哪几层"收口成一处

查代码发现两条删除路径**各写了一半**：

| 路径 | 改造前 | 问题 |
| --- | --- | --- |
| 删附件 | 逻辑删行 + 物理删存储对象 + 级联删 AI 文档（OS 切片/产物/向量/meta） | 基本齐，但 `work/chunks`、`work/clean` 不删 |
| **删项目** | 阶段/付款/分工/合同关联 + 逻辑删项目 | **完全没碰附件** ⇒ 附件行、OBS 对象、OS 切片全留，"文档库有、点开说附件已删" |

新增 `AttachmentPurgeService`，**分层顺序固定且每层 best-effort**：
AI 文档（要在伪删除前，靠附件反查项目做权限）→ 对象存储 → 解析历史 + 上传记录 → 附件行（逻辑删）。
删项目时先收子树 id，再 `purgeByProjectIds`，结果汇总写操作日志；失败不阻断项目删除（否则"项目已删"变成"删除失败"）。
AI 侧 `DELETE /documents/{docId}` 补删 `work/chunks/<id>.json`、`work/clean/<id>.json`。
前端：附件删除确认文案改为"文件、解析产物与检索索引将一并清除，且不可恢复"（原来写"保留文件"，与行为相反），
删除成功后调 `clearDocAttachmentCache()` 失效 docId→附件映射。

#### 二、合同抽取：不按入口，按"是不是合同材料"

`ContractExtractService`：判定只看 ① 是否挂在合同上（`bizType=CONTRACT`）或 ② 文件名/类别含"合同/协议/contract/agreement"，
**与从哪个按钮上传无关**。归属合同：挂合同→用它；否则项目主合同；再否则"项目下唯一合同"；多份且无主合同时**不猜**（猜错=把 A 合同金额写到 B 上）。

**复用解析结果，不重跑 OCR（对用户"能不能节省时间"的答复）**：

| | 走 `/analyze` 传文件 | 走 `POST /documents/{docId}/extract`（现方案） |
| --- | --- | --- |
| OCR | **重新跑一遍**：扫描件 1.3~1.7s/页，30 页 ≈ 45s+ | 不跑（读已存分页全文） |
| 传输 | 再传一次几十 MB | 只传 docId + 提示词 |
| 计费 | 平台 OCR 再计一次 | 只剩一次大模型调用 |
| 总耗时 | OCR + 模型 | 模型（5~15s） |

#### 三、人工确认：用"建议"绕开时间差

用户担心"解析完成和上传有时间差，弹窗不好做"——**确实不能做同步弹窗**。改成事件驱动的待办：

```
上传 → 解析（异步，可能几分钟）→ finish 回调 → 异步抽取 → 落 contract_extract_suggestion(PENDING)
                                                                    ↓
                                          合同页显示「待确认 N 项合同信息」
                                                                    ↓
                                   弹窗：字段 / 现值 / 解析值 → 勾选 → 保存（只写勾选项）
```

- **V22 新表** `contract_extract_suggestion`（19 → 20 张表）：fields_json 整存一组字段（newValue/oldValue），
  状态 PENDING/APPLIED/REJECTED；采纳/忽略都留痕，后续可统计抽取准确率。
- 接口：`GET /contracts/{id}/suggestions`、`POST .../{sid}/apply {keys}`、`POST .../{sid}/reject`。
- 抽取在**独立单线程池**里跑（有界队列、满了丢弃并记 WARN）：不能挂在 finish 的请求线程上，
  否则堵住 AI 服务正在等的响应、触发它自己的超时重试。

**验证**：backend **297 例 0 失败**（新增 `AttachmentPurgeServiceTest` 8 例；删除原 `AttachmentDeleteCascadeTest`
——它测的是控制器里那套内联编排，逻辑已搬到服务层）；ai **325 例 0 失败 1 跳过**；
前端 `tsc --noEmit --noUnusedLocals --noUnusedParameters` **0 错**；`vite build` 通过。

**未做（如实登记）**：① 待确认列表是"每份合同一次请求"（1~5 次），量大了要加批量接口；
② 抽取只做"建议+勾选"，**没有做字段级冲突自动裁决**（如合同金额与付款合计不符的提示）；
③ OBS 里已删除附件的**孤儿对象**仍无法按 key 定位（DB 行删后 key 就丢了），需要按前缀批量清理的运维脚本。

### v3.8.4 — 合同抽取真机三处缺陷 + 「从 AI 解析加载」按钮（2026-11-06）

**起因**：`v3.8.0` 上线后真机上传合同附件，解析完成却**一条建议都没有**。逐层排查后发现是三个独立问题叠在一起：

| # | 现象 | 根因 | 修法 |
| --- | --- | --- | --- |
| ① | 后端日志连"收到解析完成信号"都没有 | 触发点只挂在 `AiPipelineReportService.finish`，而本次 `READY` 是**对账路径**（`AiTaskService.applyRemote`）写进去的——两条写入者，只挂了一条 | 改挂唯一写入点 `AiAttachmentIndexWriter.write`（READY + docId 才会触发），并加幂等（已有 PENDING 就跳过） |
| ② | 拿到 `IllegalStateException：违反 L1→L2 获取顺序` | AI 侧 `PipelineGate` 要求 LLM 调用必须持 L1 permit；新接口没走准入 | 与 `/analyze` 同口径补 `gate.admitInteractive()` |
| ③ | 返回了 JSON，但字段名对不上（`项/内容/来源`） | 复用了审计报告用的 `SYSTEM_PROMPT`，模型按"文件概要/关键信息"自拟结构 | 该接口改用专用 `EXTRACT_SYSTEM_PROMPT`（只输出约定字段的 JSON） |

修完后真机实测（86）：扫描件合同解析 6s → 抽取 12s → 待确认建议 1 条，字段
**合同金额 7,982,300 / 质保金 798,230（10%，自洽）/ 质保期 12 个月 / 签订日期 2025-06-20**。

**顺带补的第二个入口**（用户要求）：合同编辑弹窗加「从 AI 解析加载」按钮 →
`GET /contracts/{id}/extract-preview`（同步返回字段，只填表单不落库，保存仍走普通更新）。
两个入口共存，**共用同一套字段白名单与解析逻辑**：

- **自动建议**：适合"一次传一堆合同"，零操作；解析完成即生成 PENDING，合同卡片显示「待确认 N 项」；
- **手动按钮**：适合"逐份精修"，当场看到现值/抽取值并直接改，不依赖异步时间差。

**踩坑记录（会再犯的）**：两台主系统版本必须同步——本轮一度 86=v3.8.3 / 87=v3.8.0，
`READY` 是 87（旧版）写进去的，86 因"状态没变"跳过写入，表现为"代码看起来对、日志一条没有"。
排查结论：**多副本系统里，任何"写入钩子"都要考虑另一个副本先写的情况**，钩子要挂在数据层而不是某条业务路径上。

**数据**：本轮所有验证附件（1344~1349）已全部删除（级联清 AI 文档/索引/向量/建议/解析历史），
库内附件 0、待确认建议 0、AI 文档 0。


### ai-1.2.19 — 按 docId 抽取（含 1.2.17~1.2.19 三次真机修正）（2026-11-06）

**做的是什么**：新增 `POST /documents/{docId}/extract`，读**已解析文档**的分页全文做要素抽取
（`AnalyzeService.analyzeParsed`），不再接收文件、**不重跑 OCR**。合同信息回填走这条：
上传阶段已经解析过一次，为抽几个字段重跑 30 页扫描件 OCR 是纯浪费（1.3~1.7s/页）。

**三次真机修正**（每次都是"接口能调通但拿不到可用结果"）：

1. `1.2.17` 首版：删除文档时补删 `work/chunks/<docId>.json`、`work/clean/<docId>.json`
   —— 原先只删 `docs/` 与 `vectors/`，切片原文与清洗对照会永久留盘；
2. `1.2.18`：补 **L1 交互式准入**（`gate.admitInteractive`）。AI 侧 `PipelineGate` 的硬约束是
   "LLM 调用必须发生在持有 L1 permit 的线程上"，新接口直接调模型会抛
   `IllegalStateException：违反 L1→L2 获取顺序`——主系统只看到"未抽到可识别的 JSON"，很容易误判成模型问题；
3. `1.2.19`：改用 **专用严格系统提示词** `EXTRACT_SYSTEM_PROMPT`。复用通用 `SYSTEM_PROMPT` 时，
   模型会按"一、文件概要 / 二、关键信息"自拟结构输出（字段名变成 `项/内容/来源`），
   与调用方约定的 `contractAmount/signDate` 完全对不上。

**验证**：AI 侧 **325 例 0 失败 1 跳过**；真机（86）对扫描件合同抽取，返回
`contractAmount=7982300 / warrantyAmount=798230 / warrantyMonths=12 / signDate=2025-06-20`。


### v3.8.5 — 修「解析已完成、清洗/切分仍显示进行中」（2026-11-06）

**现象**：任务流显示「已完成」，但 CLEAN / CHUNK 两段一直停在「进行中」，产物却齐全（5 个）。

**定位过程**（值得记的是"产物齐 ≠ 阶段上报成功"）：

1. 接口取 `run-121` 明细：CLEAN/CHUNK `status=RUNNING`、`attempts=1`、`finished_at=null`；
   PARSE/EMBED/INDEX `attempts=2`（RUNNING + DONE 两次上报）。⇒ **只有 DONE 那次没落库**。
2. AI 侧日志无任何「上报失败」WARN ⇒ 请求发出去了，问题在接收端。
3. 主系统日志抓到真凶：
   `YAS-02359 column OUTPUT_DIGEST exceeds maxsize 500 CHARS` + `未捕获异常`（HTTP 500）。
4. 产物为什么是齐的：`stageDone()` 与 `artifact()` 是**两次独立请求**，后者只写摘要不写 digest 列，
   所以前者 500、后者成功 —— 界面于是呈现"阶段在进行中，产物却有 5 个"。

**为什么以前没触发**：`outputDigestOf` 拼 20 个 `chunk_key`（每个约 60 字符）；
小文档切片少、摘要短，一直没超 500。这次 30 页 → 41 片，同时 CLEAN 的逐页 sha1 也到 600 字符，
两条一起越界。

**三层修法**：
1. **AI 侧治本**：CLEAN/CHUNK 摘要改为「概要 + 整体 16 位哈希」，长度恒定（内容仍在产物里）；
2. **主系统防御**：`input_digest` / `output_digest` 写库前统一按 500 截断——摘要语义是"是否变化"，
   截断不损语义，但绝不能让一条上报把状态卡死；
3. **兜底收口**：`finish()` 进入终态后，把该 run 仍处 `PENDING/RUNNING` 的阶段置为 **SKIPPED** 并打 WARN。
   语义上**不用 DONE**——不知道它是否真成功，不能编一个"已完成"。

**历史数据**：`scripts/fix-dangling-stages.sql` 一次性把"任务已终态、阶段仍非终态"的行收口为 SKIPPED
（`run-121` 的 CLEAN/CHUNK 已变「已跳过」）。

**验证**：重新解析附件 1350 → 五阶段 `PARSE DONE(30 页) → CLEAN DONE(30) → CHUNK DONE(46) → EMBED DONE(46) → INDEX DONE(46)`，
`staleStageKeys` 为空；后端 **298 例 0 失败**（新增「摘要超长被截断到 500 而不是让整条上报失败」）。

**顺带发现（未改，如实登记）**：附件 1350 的合同抽取被跳过——它是历史附件 `project_id` 为空，
无法反查所属项目 ⇒ 归属合同为空。**新上传的附件都会带 `project_id`**，不受影响；历史行要补只能人工补 `project_id`。


### ai-1.2.20 — CLEAN/CHUNK 摘要改为定长哈希（2026-11-06）

**为什么改**：两个摘要函数都往 `ai_pipeline_stage.output_digest`（VARCHAR2(500)）里写，
长度却随文档规模线性增长：

| 阶段 | 原实现 | 30 页 / 41 切片时长度 |
| --- | --- | --- |
| CLEAN | `pages=30; ...; p1=<sha1 12 位>; p2=...`（逐页） | ≈600 字符 |
| CHUNK | `chunks=41; keys=<20 个 chunk_key>` | ≈1200 字符 |

超过 500 就被崖山拒绝（`YAS-02359`），主系统那次阶段上报整体 500、状态停在 RUNNING。

**改法**：只保留"能比对是否变化"的最小信息——
`pages=N; after_chars=..; removed_lines=..; rules=[..]; digest=<16 位哈希>`、
`chunks=41; keys_digest=<16 位哈希>`。具体内容仍在 `clean_diff` / `chunk_manifest` 产物里，
摘要不承担"可读报告"的职责。

**验证**：AI 侧 **325 例 0 失败 1 跳过**；真机重解析 30 页合同，CLEAN/CHUNK 均落入 DONE。


### v3.9.0 — 上传合同文件即自动建合同 + 合同表单分组（2026-11-06）

**用户原话**：「合同文件上传本身就是为了自动创建合同，你依赖合同是什么逻辑？明显有问题啊，
我是要简化操作，不是要你重复工作。」——这条批评是对的，之前的设计把因果关系搞反了。

**改造前为什么"上传了但没反应"**（真机日志逐条对应）：

| 附件 | 日志 | 原因 |
| --- | --- | --- |
| 施工合同(水印).pdf | 「像合同材料，但**找不到可归属的合同**，已跳过」 | 传到子项目 67，而 67 名下**没有任何合同**，`resolveContractId` 返回 null 就直接 return |
| 中标通知书 / 中标结果公告 | 「**不像合同材料**，跳过」 | 关键词只有「合同/协议」，中标类材料被排除 |
| 概算批复 / 双活批复 | 「不像合同材料」 | 同上（这两份确实不是合同，跳过合理） |
| —— | 前端没有按钮 | 按钮只在「编辑已有合同」时渲染，没有合同就没有入口 |

**新链路**（上传即建合同）：

```
上传合同类附件（挂项目/阶段都行，不看入口）
  → 解析完成（READY）
    → 异步抽取（复用解析全文，不重跑 OCR）
      → 项目下【没有任何合同】→ 直接用抽取结果创建合同 + 关联项目 + 写备注来源
      → 项目下【已有合同】    → 生成「待确认/待归属」建议（避免重复建档）
```

**V23 迁移**：`contract_extract_suggestion.contract_id` 允许为空 + 新增 `project_id`
（一行 SQL 语义：建议可以"暂无所属合同"，等着被认领）。

**新增接口**（都是"项目"粒度，因为此时合同还不存在）：
`GET /projects/{id}/extract-preview`、`GET /projects/{id}/contract-suggestions`、
`POST /projects/{id}/contract-suggestions/{sid}/apply`。

**前端**：
1. 合同表单按合同要素分组——**基本信息 / 金额 / 工期 / 质保与验收 / 收款与备注**
   （`useFormModal` 加 `section` 支持，只改版式不改数据）；
2. 「从 AI 解析加载」在**新建合同**时也可用（走项目维度，取本项目已解析的合同类附件）；
3. 项目已有合同时，顶部出现「有 N 项合同信息尚未归属」提示，点开可指定归属合同后写入。

**真机验证**（子项目 67，原本 0 份合同）：重新解析「施工合同(水印).pdf」→ 自动创建合同 **106**：
名称=抽取的合同名、金额 **37,256,300**、签订日期 **2025-12-29**、质保 **36 个月**，
备注写明"由附件「施工合同(水印).pdf」自动创建（AI 抽取），请核对金额与日期后确认"。
后端 **298 例 0 失败**，前端 `tsc` 0 错。

**关于"合同该展示什么"的结论**（顺带回答用户提问）：政府采购/IT 合同的核心要素是
**主体（甲乙方）、标的与金额构成（合同/中标/变更/结算/质保金）、工期（签订/生效/起止）、
质保与验收、收款账户、变更与附件**。展示原则：列表/卡片只给"金额 + 工期 + 状态 + 附件数"这几项，
明细才展开全部；且**表单、卡片、AI 抽取三处共用同一份字段清单**，避免各写一套导致"抽了但看不到"。


### docs-1.11 — AI Agent 能力设计与落地路线（只写方案，不改源码）（2026-11-06）

**起因**（用户提出）：合同附件里能读到的信息远不止合同本身——资金情况的付款、流程进展的节点推进、
项目基本信息、分工进度，理论上都能从附件里抽出来。目标是**简化录入**：上传后能读到的就不该人工填。
同时希望做成 Agent：按钮触发 / 对话指令 / 对话框传文件都能完成管理动作，并且要能持续扩展新的 Agent。

**产出**：[`docs/AI-Agent能力设计与落地路线.md`](docs/AI-Agent能力设计与落地路线.md)。要点：

1. **可行性结论**：地基够（解析、按 docId 抽取且不重跑 OCR、建议-确认、问答带引用、受控查询 RPC），
   真正缺的是①把抽取从"合同一个场景"泛化；②**写操作通道**；③工具编排与多 Agent 抽象。
2. **附件→信息映射**（本文最有实用价值的一节）：批复/中标/合同正本/支付凭证/验收报告/工期表/
   会议纪要/招标文件/台账 → 目标表字段、价值、风险，并给出实现顺序（**付款优先**）。
3. **架构**：入口 → Agent Runtime → 原子工具 → 领域服务 → 存储；**模型不直连库**，
   工具在主系统（权限/审计/事务单一路径），AI 服务保持无状态（多副本能力不退化）。
4. **写操作三段式**：Plan → Confirm（Diff，必须带「附件第 N 页」依据）→ Apply；
   写草稿与"确认后执行"分离，模型无权直接落库。
5. **抽象**：`ExtractSchema`（代码常量，含字段类型/校验/冲突策略）+ 独立归一化（金额/日期/枚举）+
   建议表 + 幂等键；Agent 注册表（agent_key / 工具白名单 / write_policy / 提示词版本）。
6. **路线**：P0 通用抽取 6~8 人天（只做按钮入口，不碰对话）→ P1 工具层 + 项目管理 Agent（只读 + 草稿）
   8~10 人天 → P2 写执行/批量/审计 Agent 6~8 人天；每阶段给验收口径。
7. **取舍**：为什么先按钮后对话、为什么金额必须确认、为什么 Schema 不进数据库（与"清洗规则清单回代码"同口径）。

**未做**：本轮只写方案，**没有改任何源码、没有新增迁移**（V24 三张表在设计稿里，实施时才建）。


### v3.9.1 — 问答四项修复 + Agent 方案补充（2026-11-06，未发包）

用户在同一轮报了四个问题，逐条定位后发现都是**具体缺陷**，不是"能力不够"：

| # | 现象 | 根因（代码级） | 修法 |
| --- | --- | --- | --- |
| ① | 「每次对话都是新的」 | `conversationId` 只在组件 state，关掉悬浮窗/刷新即丢，后端新开一条 | 按范围存 localStorage；重开自动拉回消息并接上（`AiChatPanel`） |
| ② | 库里**有**发票号，问答说"没有该字段" | 受控查询 `payments` 投影只有 11 列，**没有 invoiceNo/voucherNo/payMethod/handler/payee\*** | 投影补齐 + 带出合同 `vendorName`（乙方）；实体描述写明"返回哪些列" |
| ③ | 答案里的表格不按 md 渲染 | 只装了 `react-markdown`，**没配 `remark-gfm`**（表格是 GFM 扩展） | 引入 `remark-gfm`，三处渲染点统一 + `.md-body` 表格样式 |
| ④ | 引用"有时能跳、有时不能" | 引用映射只用"本次作用域内附件"建 docId→附件；范围外/历史文档映射不到 → attachmentId=null | 按 `attachment.ai_doc_id` 反查兜底（只补 null，不覆盖） |

**关于"受控查询是不是太严格、要不要改黑名单"**（用户追问）：结论是**分层处理**——
行级（能看哪些项目）不能放宽；列级（能看哪些字段）该放宽；操作级（能写什么）按草稿+确认分级放开。
纯黑名单不安全（默认允许，新增敏感列漏配即泄露），推荐"字段由表结构派生 + 敏感列显式屏蔽 + 派生失败即不暴露"。
本轮先补最痛的一处：付款投影字段。

**方案补充**：`docs/AI-Agent能力设计与落地路线.md` 新增
§12 多轮与反问（协议 `NEED_INPUT` + `clarify` + `resume`，落库 `ai_agent_turn`）、
§13 权限模型评估、§14 对话面板 UI 方案（双栏布局 + 组件映射 + 交互细节 + U1~U3 分期）、§15 下一步。

**UI 第一版（本期完成，用户明确要求）**：

| 位置 | 改动 |
| --- | --- |
| 左栏 | 整栏可折叠（264 ↔ 48 窄轨）；项目分组可点标题收起；分组标题带会话数 |
| 顶部状态条 | 范围 Tag（项目名/全部）+ 轮数与字符数 + 模型（`Select`，来自 `/api/ai/health` 自述）+ **上下文占用环**（>80% 变橙） |
| 对话记录 | 复用 `GET /api/ai/conversations`（按项目分组），点击载入消息（既有 `openThread`） |
| 模型信息 | AI 侧 `/health` 增 `model{chat,max_input_chars,max_tokens,thinking}`；主系统 `AiHealthVO` 透传 `chatModel/maxInputChars`；**拿不到就显示"未上报"，不编模型名** |

上下文占用口径：按**字符**估算（对话总字符 / AI 侧 `maxInputChars`），hover 说明"非 token、超预算后端会截断早期页面"——不伪造 token 数。

**同时引入 Tailwind CSS 并美化（对齐 ChatGPT / DeepSeek 形态）**：`tailwindcss 3.4 + postcss + autoprefixer`，
**关闭 preflight**（否则全局 reset 会打乱 antd 组件）；消息区改为"用户右侧浅灰气泡 + AI 无气泡带头像"、
留白 24px、行高 1.7；左栏改浅灰底 + 圆角会话项 + hover；外层容器改圆角细边 + 轻阴影。
构建验证：`vite build` 通过且 `dist` 中确实生成 tailwind 工具类。

**协议层与权限底座（V24，同一未发布批次）**：

- **迁移 V24**：新建 `ai_agent_turn`（挂起轮次快照：messages/pending/expire）、`ai_agent_draft`
  （写操作草稿：payload/evidence/状态机/result_id）；`ai_ask_log` 加 `agent_key`、`turn_id` 两列。
- **能力边界**（`module/ai/capability`）：`AiCapabilityPolicy` 接口 + `DefaultAiCapabilityPolicy` 实现，三层语义
  ① **表级白名单**（9 张业务表；`sys_user` 永不在列）② **列级默认全量 + 敏感列清单**（`payment.payee_account` 脱敏保留后四位）
  ③ **动作级白名单**（6 个写动作，全部 `requiresConfirm=true`）。**模型没有任何直接写库权限。**
- **为什么抽成接口**：能力边界将来会变（接新表/按租户定制），先定协议再定实现，换实现时调用方不改。
- 单元测试 4 例：未登记表不可读、未登记动作拒绝、账号脱敏、非敏感列原样（后端 **302 例全绿**）。

**状态**：后端 302 例全绿、前端 `tsc` 0 错、`vite build` 通过；**未出包/未部署**（四项未全部完成，按用户要求不做分批上线）。


### v3.10.0 — 反问（选项式澄清）+ 协议层 + 能力边界 + 面板美化（2026-11-06，已上线）

**这一批解决的是"AI 不能反问"这个本质缺陷**：以前信息不足时模型只能猜或说"无法回答"，
现在它会停下来问一句，用户点选项后继续——这是 Agent 与"单轮问答"的分水岭。

#### 一、反问协议（端到端）

```
用户提问
  → AI 侧：信息不足以唯一确定时，只输出 ```clarify JSON（question/options/reason）
  → 主系统：status=NEED_INPUT + turnId，并落 ai_agent_turn（快照 30 分钟过期）
  → 前端：渲染选项卡片（选项 + 可自由输入）
  → 用户点选 → POST /ai/chat/resume {turnId, optionKey}
  → 主系统：校验 turn（存在/未处理/未过期/会话匹配）→ 置 ANSWERED（防重复消费）
           → 用"原问题 + 用户补充"带同一 conversationId 继续 → 返回答案
```

设计取舍：
- **用代码块而不是直接返回 JSON**：正常答案本身就是 markdown，直接返回 JSON 会让"作答/反问"无法区分；
- **resume 不复用 /chat**：否则变成"新问题"，挂起轮的防重与过期校验全失效；
- **不用 messages 快照喂模型**：会话历史由库里组装，少一套状态同步。

#### 二、协议层（迁移 V24）

| 表 | 用途 |
| --- | --- |
| `ai_agent_turn` | 挂起轮次快照（messages/pending/expire），resume 的恢复点 |
| `ai_agent_draft` | Agent 写操作草稿（payload/evidence/状态机/result_id） |
| `ai_ask_log` | 加 `agent_key`、`turn_id`（只加列） |

#### 三、能力边界（权限）

`AiCapabilityPolicy` 接口 + `DefaultAiCapabilityPolicy`：**表级白名单（9 张，`sys_user` 永不在列）
+ 列级默认全量 + 敏感列（账号脱敏保留后四位）+ 动作白名单（6 个写动作，全部 `requiresConfirm`）**。
策略尚未接线到查询层（现有投影是显式列），改动需单独回归。

#### 四、UI（Tailwind + 主流版式）

引入 `tailwindcss 3.4 + postcss + autoprefixer`，**关闭 preflight**（避免打乱 antd）；
消息区改"用户浅色气泡 / AI 无气泡带头像"、留白 24px、行高 1.7；左栏浅灰底 + 圆角会话项 + hover；
顶部状态条（范围/轮数/模型/上下文占用环）；左栏可折叠、项目分组可收起。

#### 五、部署与验证

86/87 均升 **v3.10.0 + ai 1.2.21**；V24 两台登记（共 24 脚本）；健康检查首轮通过。
真机验证：`/api/ai/chat` 正常返回 `status=ANSWERED`；`/api/ai/chat/resume` 对不存在的 turnId 返回 404（校验生效）；
前端产物含反问卡片文案。后端 **302 例全绿**、前端 `tsc` 0 错、`vite build` 通过。

#### 六、未做（如实登记）

**流式输出未做**。原因：AI 侧 `LlmClient` 目前只有同步 `chat`，没有 SSE 能力；
真正的流式需要「AI 侧 LLM 流式解析 → 主系统 SSE 透传 → 前端增量渲染 + 停止生成」三层一起改，
且工具调用轮次如何与流式交错需要单独设计。硬塞进来会带病上线，所以单独一批。


### v3.10.1 — 系统数据范围与检索范围对齐（+ 反问健壮性）（2026-11-06，已上线）

**用户反馈**：库里明明有发票号，问答却说"未找到/字段为空"，怀疑受控查询权限范围没生效。

**排查结论：不是权限被拒，是两条链路用了两套项目集合。**

| 链路 | 用的项目集合 | 结果 |
| --- | --- | --- |
| 文档检索（`resolveForChat`） | `scopeProjectIds`：自身 + 祖先 + 直接子项目 | 能检索到子项目的附件 |
| 系统数据（`issueScope` → `scope_token`） | **写死 `List.of(scope.projectId())`** | 付款只查了总项目自己那 4 条 |

**数据事实**（实测）：项目 66 名下 4 条付款是合同 105 的**计划付款**，`invoice_no` 全为 null；
发票 `26347000000037577444` 在**子项目 67** 的付款 275（合同 106，经办人严嘉诚）上。
所以在 66 的页面问"这个项目的发票号"，旧口径必然答"没有"。

**修法**：`issueScope` 改用 `scopeResolver.scopeProjectIds(...)`，与检索口径统一。
实测付款记录由 4 条变 **5 条**，答案给出四期明细表并正确带出发票号。单元测试同步改为断言
"点名项目时授权「自身+子项目」"，锁住这条一致性。

**顺带修的两个反问问题**（真机暴露）：
1. 模型先输出一个**空** ```clarify 块再输出 JSON，旧解析器只取第一个块 → 解析为空 → 当成普通答案（此刻用户看到的就是一段裸 JSON）。
   改为"扫全部围栏块 + 去掉围栏整段兜底"，只要有一个能解析出 `question` 就按反问处理；
2. 规则过激：连"各期发票号分别是什么"这种**可列举**的问题也反问。改为
   **能列举就直接答；只有必须唯一确定一个值（改/删/归属）时才反问**。

**验证**：86/87 均 main **v3.10.1** + AI **1.2.22**；后端 302 例、AI 325 例全绿；
真机复测输出四期表格 + 发票号，不再出现"未找到"。


### v3.10.2 — 上传失败可诊断（+120MB 实测）（2026-11-06，已上线）

**用户反馈**：约 100MB 的附件，进度条走到 100% 后弹「上传失败」。

**排查（全部证据为空，这本身就是问题）**：

| 检查 | 结果 |
| --- | --- |
| `attachment_upload_task` 最近记录 | 8 条全 SUCCESS（200~500KB），**没有失败行**；按时间窗（16:20 后）查为 **0 行** |
| 后端 ERROR/异常日志 | 该时段无（唯一两条是排查中我自己触发的） |
| nginx 413 / `client_max_body_size` | 无 413；配置 600m |
| 容器 | 无重启、无 OOM，内存占用 8% |
| 实测 120MB PDF | **正常**：31.6s，任务 865 → 附件 1360（已删除，未留脏数据） |

结论：大小不是原因；**请求没有进到业务层**（或进了但被 BizException 拒掉，而那条路径不留任何日志）。

**修法（只加可观测性，不改上传行为）**：入口先记一行「收到上传：文件名/大小/项目/归属类型/归属 id/用户」，
每一类拒绝（无项目权限、空文件、归属类型非法、项目不存在、扩展名不支持）各记 WARN 并带原因，
受理后记录 taskId。这样下次失败一定能落到具体一环：**没日志=没到后端（网络/代理/重启）**，
**有 WARN=被校验拒（原因直接可见）**，**有 taskId+FAILED=存储侧失败（errorMsg 可见）**。

**顺带说明**：100~500MB 区间实际以 Spring `max-file-size=500MB` 为准，且它是**收完整个 body 才拒绝**；
实测 510MB 花了 122 秒才被拒（体验缺陷，暂未改）。nginx 600m 只兜 >600MB 的情况。


### v3.10.3 — 「上传 413」定位到入口网关（2026-11-06，已上线）

**用户反馈**：约 100MB 附件，进度走完弹 `Request failed with status code 413`，附件记录也没有。

**定位（三步定死）**：

| 步骤 | 结果 |
| --- | --- |
| 直接打本机 nginx：`127.0.0.1:8180` 传 120MB | **200**（我们这层没问题） |
| 走域名：`https://app.lhim.com:8180` 传 120MB | **413** |
| 二分阈值 | 50 / 80 / 100MB 通过，**110MB 被拒** ⇒ 网关上限 ≈ **100MB** |

`app.lhim.com` 解析到 **10.254.208.80 / 10.254.208.60**（外层网关，TLS 终结后转发到 86/87:8180），
不是我们的 nginx。所以：**413 由网关返回，请求从未到达后端**，任务表与后端日志自然双双为空。

**为什么以前没暴露**：历史上传都是几百 KB 的扫描件；这是第一次传 ~100MB 的大文件。

**本轮修法（前端兜住，不改后端行为）**：
1. 上传弹窗按入口自适应上限：`.lhim.com` → **100MB**，直连 → 500MB；超限当场提示并给出直连地址；
2. 全局拦截器对 **413** 给专属文案（原先是 axios 默认英文，用户完全不知道该做什么）。

**根治（需运维配合）**：让网关管理员把 `client_max_body_size` 调到 **≥600m**（与后端 `max-request-size` 对齐），
或对 `/api/attachments/upload` 单独放宽。**临时可用路径**：内网直连 `http://10.254.208.86:8180`（或 87），实测 120MB 正常。


### v3.11.0 — 重复上传去重（V25）（2026-11-09，**未部署**）

**问题**：同一份文件上传两次 → 两个附件 → 两个 `doc_id` → **两套切片与向量**。
检索时同一内容会命中两次（挤占 top-k、引用指向两个不同附件），存储也翻倍。
（注：同一附件重复解析不会重复，`docId` 含 `attachmentId + 内容哈希 + pipelineRev`，写同一 id 是幂等覆盖。）

**为什么不去重是安全的边界**：
- 只在**同一项目内**判定重复。跨项目同一份文件是合法场景（合同复印件进多个项目，各自归属、各自可删）；
- **不能**让两条附件共享同一个 `ai_doc_id`：引用会挂错附件，且删一条会级联清掉另一条的切片
  （`PipelineRev#docIdOf` 的注释已把这个坑写死）。

**实现**：

| 层 | 内容 |
| --- | --- |
| 迁移 V25 | `attachment.content_sha1 VARCHAR(64)` + `(project_id, content_sha1)` 索引 |
| 上传受理 | 复制到临时区时用 `DigestInputStream` **单趟**算 SHA-1；同项目命中则不建任务、不解析，删临时文件并返回 `reused=true` |
| 新接口 | `GET /attachments/check-duplicate?projectId&sha1` → 命中的附件信息或 null |
| 前端 | 选文件后 WebCrypto 算 SHA-1 → 预检 → 命中弹「复用已有 / 仍然上传」；`dedupe=new` 走强制新建 |
| 复用后 | 不进任务列表、不触发解析（否则会凭空多一条"已完成"的假任务） |

**取舍**：
- 指纹用 **SHA-1** 而非 SHA-256 —— 服务端流式计算成本低，且与 AI 侧 `content_hash` 口径一致；只用于"是否同一份文件"，不承担安全职责；
- 预检失败**不影响上传**（宁可多传一次，也不能因为查重接口故障传不了文件）；
- 存量附件 `content_sha1` 为空 → 不参与查重（历史重复需一次性扫描回填，本轮未做）。

**验证（未部署）**：后端 **305 例全绿**（新增 3 例查重测试）、前端 `tsc` 0 错、`vite build` 通过。


### v3.12.0 — Agent 工具层骨架 + 工具目录（2026-11-09，**未部署**）

**为什么要先搭骨架而不是直接写工具**：工具会越加越多，如果每个工具的权限、审计、异常处理各写一套，
早晚出现"新工具忘了校验"。所以先把**四条公共约束**固化在骨架里：

| 组件 | 作用 | 关键取舍 |
| --- | --- | --- |
| `AiTool` | 工具契约：名字 / 说明 / 种类 / 声明表 / 参数 Schema / 动作键 | `action()` 与 `name()` 分离：工具名给模型看，动作键是业务语义（`payment.create`） |
| `AiToolRegistry` | 收齐实现并与 Agent 白名单求交 | **重名启动即失败**（否则"调 A 执行 B"）；未实现的工具只 warn，不阻断启动 |
| `AiToolPolicy` | 读：逐表校验可读白名单；写：动作白名单 + 角色 | 所有判定集中一处，工具内部不许再写 |
| `AiToolExecutor` | 查表 → 权限 → 执行 → 结构化结果 | `NOT_FOUND / DENIED / ERROR` 都不抛异常给模型；**拒绝也打 WARN 留痕** |
| `AiAgentCatalog` | qa（只读 3 个）/ pm（读 + 起草） | 具名白名单：新工具默认没人能用，要人主动放进去 |

**已实现的 3 个读工具**：`get_project`（基本信息 + 阶段/合同/付款/附件计数）、`list_attachments`、
`list_payments`（含发票号/凭证号/经办人/收款户名，**不含收款账号**）。
三者都做了"列表上限 + 裁剪字段 + 缺省当前项目 + 缺参返回 BAD_ARGS"。

**完整工具目录**（[`docs/AI-Agent能力设计与落地路线.md`](docs/AI-Agent能力设计与落地路线.md) §16）：
**读 19 个、写草稿 9 个、动作 2 个、草稿操作接口 4 个**，每个都标注了涉及表、过滤条件、是否需确认、所需角色，
以及"新增动作/表还缺什么登记"。

**验证**：后端 **310 例全绿**（新增 5 例：重名失败、Agent 白名单过滤、未授权表拒绝、未登记动作/角色不足拒绝、未知工具 NOT_FOUND）。


### v3.13.0 — 草稿服务 + 首个写工具 + 读工具扩容（2026-11-09，**未部署**）

**这批第一次把"对话办事"的闭环跑通**：起草 → Diff → 人工确认 → 写入业务表。

#### 一、草稿服务（`module/ai/draft`）

| 组件 | 职责 | 关键取舍 |
| --- | --- | --- |
| `DraftActionHandler` | 一个动作的落库逻辑 + 变更前快照 | 按动作注册，不写大 switch：新增动作只加一个类 |
| `DraftActionRegistry` | 动作 → handler | 重名启动即失败 |
| `AiAgentDraftService` | 起草 / 列表 / 详情 / 确认 / 拒绝 | **先抢占状态再执行**：`WHERE status='DRAFT'` 条件更新，避免并发各插一条 |
| `PaymentCreateDraftHandler` | `payment.create`：把草稿落成 payment | 项目归属只认草稿上的 projectId，**不接受 payload 覆盖**（防串项目） |

状态机：`DRAFT → CONFIRMED | REJECTED`，只前进；重复确认直接返回既有结果（幂等），已拒绝再确认返回 409。

#### 二、首个写工具 `draft_payment`

金额 / 日期 / **依据（附件 id + 页码）** 必填——没有出处的草稿等于让用户盲签。
它只调 `draftService.create`，**不写业务表**。

#### 三、前端交互（对齐主流 Agent）

- 入口：AI 面板顶部「待确认草稿」+ 数字徽标；
- 抽屉 760px 双栏：左=待办列表（动作名 + 关键字段摘要 + 时间），右=Diff 详情；
- 字段三列对照（字段 / 变更前 / 变更后），新增行"变更前"显示 `—`；
- 依据灰块展示附件/页码/片段；
- 确认走**二次弹窗**，成功后提示写入的业务 id；拒绝可填原因。

设计依据见文档 §17（对照 Copilot 的 diff 视图、Cursor 的 accept/reject、M365 的可撤销）。

#### 四、验证

后端 **316 例全绿**（新增 6 例：未登记动作/角色不足拒绝、确认执行并回写 resultId、**重复确认不二次执行**、已拒绝不能再确认、拒绝留痕）；
前端 `tsc` 0 错、`vite build` 通过。


### v3.13.1 — 写动作补齐到 9 个 + 草稿过期（2026-11-09，**未部署**）

#### 一、8 个新增动作处理器

| 动作 | 做法 | 关键点 |
| --- | --- | --- |
| `payment.update` | 按 paymentId 改金额/日期/发票/凭证/状态/经办 | **只改 payload 里出现的字段**，避免顺手清空 |
| `phase.update` | 改阶段状态/完成度/实际起止/说明 | 阶段推进是 Agent 最高频动作 |
| `contract.create` | 建合同 + `ContractLinkService` 关联项目 | 不直接写 `project.contract_id`（多对多只能走关联服务） |
| `contract.update` | 改金额/编号/工期/状态 | before 给现值 |
| `division.update` | 改进度/状态/备注 | — |
| `project.update` | 改批复号/批复金额/日期/资金来源/计划工期 | **项目归属只认草稿上的 projectId**，不接受 payload 覆盖 |
| `contract_suggestion.apply` | 复用 `ContractExtractService.apply` | 不重写字段映射，避免两套口径 |
| `attachment.link` | 改附件 bizType/bizId | 不动 AI 索引（docId 带 attachmentId，改归属不影响检索） |

统一用 `DraftPayload` 做宽松解析：金额去千分位/「元」、日期截前 10 位、id 兼容字符串；
**解析失败返回 null 而不猜值**——让用户在两列 diff 里看到空，比塞错值安全。

#### 二、草稿过期

`ai.draft.expire-days`（默认 7）控制有效期；`list`/`get` 入口执行**一条 SQL** 批量把超期 DRAFT 置 EXPIRED 并写备注。
选懒过期而不是定时任务：草稿只需"有人打开时准"，少一个调度组件，也不会因停机漏跑。

#### 三、未完成：工具接入对话

`/chat` 目前仍只注册文档类工具（+ 条件注册的 `query_business_data`）。接入需要同时改请求契约、
`BizQuerySpec`（4 参 record，9+ 处构造点）、`ToolAgent` 分发与主系统工具网关，**必须真机验证**，
因此单列一批。原因与两套实施方案见文档 §16.7。

**验证**：后端 **316 例全绿**（含草稿状态机 6 例）；前端未改动。


### v3.13.2 — 修「附件多的项目 AI 问答一直失败」（2026-12-18，**未部署**）

#### 一、现象与真因

用户新建的 114 工程项目上传大量附件后，AI 问答一直报"调用失败"。排查结论：

- **不是超时**：AI 服务侧检索正常（每次重排 58~67 对、2.4~2.8s），`chat` 超时预算 150s、调用方 180s，远未触线；
- **是写留痕炸库**：`AiChatService.recordAskLog` 把 `scope.docIds()` 逗号拼接写进 `ai_ask_log.doc_ids`，该列 V13 定义为 `VARCHAR(2000 CHAR)` 且**无截断**（旁边 question/notice/digest 都截了，唯独这条漏了）。附件一多就超 2000 → 崖山 `YAS-02359 column DOC_IDS exceeds maxsize 2000 CHARS` → `DataIntegrityViolationException` → 500；
- **时序最坑**：`recordAskLog` 在 `ai.chat()` **成功返回之后**调用——AI 其实答完了，是答完后的写留痕把整单变成失败。

线上实测（VPN 连通后）：`pm-backend:v3.10.3`（86/87），近 30 天 86=25 次 / 87=5 次，最近一次 2026-12-10 17:01；数据库 `DOC_IDS` 实测 `VARCHAR CHAR_LENGTH=2000`、`ATTACHMENT_IDS=1000`，`SCHEMA_VERSION` 只到 V24；线上镜像反编译确认 `recordAskLog` 无截断。

#### 二、为什么不改原列类型

原计划加 V26 把 `doc_ids` 改 CLOB。在临时表实测崖山（Oracle 模式）：

- `ALTER TABLE t MODIFY (col CLOB)` → `YAS-04379 invalid alteration of datatype`；
- `ALTER TABLE t MODIFY (col VARCHAR(8000 CHAR))` → `YAS-02395 None-storeAsLob column can not be converted to storeAsLob column`。

`MODIFY` 改类型不支持，且 DDL 隐式提交不可回滚。**改原列类型这条路走不通**。但 `ADD COLUMN CLOB` 在临时表验证通过（一次加两列、写入 9900 字符、读回长度均正常），故改走"加 CLOB 列"路线。

#### 三、修法（V26 加列，单一事实源）

一度考虑把完整值塞进已有的 `answer_payload` CLOB + 加截断标记，但**否决了**：标记与全量同住 payload，序列化失败时两者一起丢，退回"有截断却无标记"的最坏态；且同一份作用域数据存在两处（列 + payload），是双事实源。采用彻底方案：

| 措施 | 实现 |
| --- | --- |
| 加列（V26） | `ai_ask_log` 新增 `doc_ids_full` / `attachment_ids_full` 两个 CLOB 列，存**完整值**，是审计的**唯一事实源** |
| 旧列降级为预览 | `doc_ids` 截到 2000、`attachment_ids` 截到 1000，且按**逗号边界**切（不留半截 docId），仅作向后兼容/快速浏览 |
| payload 不碰 | 保持 V21 原结构（ver=1），不再塞任何作用域数据——消除双事实源 |
| VO 兼容 | `AiAskLogVO` 优先读 `docIdsFull`/`attachmentIdsFull`；存量行 full 列为 null 时回退旧列（V26 前旧列即全量），前端无感 |

**审计口径**：事后复核权限范围，**一律以 `doc_ids_full` 为准**；`doc_ids` 列只是预览，不再作为判定依据。

#### 四、验证

- 崖山临时表实测：`ADD` 两列 CLOB 成功、写入 9900 字符读回正常；临时表已删除，未污染生产库；
- 后端编译通过；
- 新增回归用例 `超长doc_ids全量进CLOB列旧列按逗号边界截断不留失败`：300 个 docId（约 9900 字符），断言不抛异常、`doc_ids_full` 存全量、旧列是全量前缀且结尾为完整 docId（无半截）、payload 保持 ver=1 且不含作用域字段；
- `AiChatServiceTest` **14 例全绿**；backend **全量 327 例全绿**。

#### 五、待办

- 本版**未部署**。发版需重建 pm-backend 镜像并升 `pm-backend` 到 v3.13.2；**V26 会在应用启动时自动执行**（加两列，存量行 NULL 兼容）；
- 历史已因该 bug 失败的问答无法补回（AI 答了但没落库），如需统计可按日志中的 `YAS-02359` 核对次数；
- 同类字段（`ATTACHMENT_IDS=1000`）已一并加 full 列保护。


## 功能完成度

| 功能 | 状态 | 说明 |
| --- | --- | --- |
| 登录 / 角色（三角色只读控制） | ✅ | admin / jingban01（经办人）/ lingdao01（领导，只读） |
| 项目管理（列表/卡片/筛选/分页/新建/编辑/删除） | ✅ | 删除仅管理员；列表为**可折叠树**（顶层展开子项目明细） |
| **总项目 / 子项目体系** | ✅ | v1.3：`project.parent_id`，子项目独立进度/合同/付款，总项目为汇总容器 |
| **合同管理（一个项目多份合同）** | ✅ | v3.5.0（**V12**）：`project_contract` 关联表为权威关联——施工主合同 / 监理服务 / 第三方测评 / 预算编制 / 方案评估各自独立签订；**v1.4 的"一份合同只挂一个(子)项目"规则保留**；政府合同常见字段（V10）与类型/状态字典+配色；`project.contract_id` 收窄为「主合同」指针 |
| **合同附件** | ✅ | v3.5.0：`bizType=CONTRACT` **独立归属到具体合同**（合同正本 / 法务意见书 / 合同会签表 / 授权委托书 / 履约保函 / 中标通知书…），按业务分组展示与上传；历史挂在项目/阶段的合同类附件已由 V11 归位 |
| **资金情况（以付款为主线）** | ✅ | v3.5.0（**V11**）：一条记录 = 一笔付款；付款过程留痕（付款方式 / 经办人 / 发票号 / 记账凭证号 / **收款账户快照**）；状态·合同·关键词筛选 + **风险提示条**（未关联合同的付款、已付款但凭证不齐） |
| **报销凭证缺件提醒** | ✅ | v3.5.0：所需附件清单走字典 `PAY_REQUIRED_ATTACH`（可自行调整），界面按项显示已传/缺失，已付款缺件红标并可直接上传 |
| **项目分工（模块 → 子模块）** | ✅ | v3.4.0（**V10**）：`project_division` 记录负责方（甲/乙/双方）、甲乙负责人、计划开发/调试/上线、进度 0–100、状态、备注；树形表格 + 级联删除 + 防循环引用 |
| 阶段模板与自动生成阶段实例 | ✅ | HW 9 / SW 11，按核算单元生成；多套模板（`phase_tpl`） |
| 阶段推进 + 整体进度自动计算 | ✅ | 权重口径见设计稿 §9 |
| 项目详情页签 | ✅ | 最多 **8 个**：流程进展 / 项目信息 / 子项目（仅容器）/ 资金情况 / 合同管理 / 项目分工 / 附件中心 / 操作日志（容器项目隐藏"流程进展""资金情况"） |
| 付款记录 CRUD + 资金汇总 | ✅ | 管理员录入；凭证附件预览/全屏；与合同进度联动 |
| 附件存储（本地盘 ↔ 华为 OBS） | ✅ | v3.1：`AttachmentStorage` 抽象，`app.storage.type=local\|obs`；切换对前端透明、元数据零迁移 |
| 附件**后台上传** + 上传记录中心 | ✅ | v3.2.0（V9）：暂存服务端 + 登记任务即返回，后台线程池推存储；v3.3.0 入口独立为全局 `UploadTaskProvider` + `UploadTaskCenter`（可关窗不中断、带进度与历史） |
| 附件上传/下载/在线预览/全屏/逻辑删除 | ✅ | 图片/pdf/文本内嵌；md 用 react-markdown、docx 用 docx-preview、xls/xlsx 用 SheetJS；doc/ppt/pptx/ofd 提示下载 |
| 文件类型字典 / 上传白名单 / 大小上限 | ✅ | V5 FILE_TYPE 字典；后端白名单强校验；单文件 **500MB**（三处联动，见 v3.3.0） |
| 工作台（汇总/待办/验收/逾期/最近更新） | ✅ | v0.7，v1.3 口径 = 核算单元（叶子） |
| 项目统计（ECharts，筛选联动） | ✅ | 状态·类型构成、流程阶段分布、年度资金（预算/合同/实付，合同去重） |
| 系统管理（用户/字典/阶段模板/日志） | ✅ | v0.8：仅管理员，写操作全留痕 |
| 一键启动/停止 / 开发机重建 | ✅ | `deploy/windows`、`deploy/docker`、根目录 `start-dev.cmd`；**开发机一键重建** `.\scripts\dev-reload.ps1`（v3.3.1 起，`docs-1.2` 由 `.sh` 转 Windows 原生 `.ps1`） |
| 列表/附件筛选多选 | ✅ | v1.5：列表（类型/状态/年度）与附件中心（类别/归属）多选 |
| 金额口径实时同步 | ✅ | 后端查询时实时汇总（合同 + 付款），列表/详情/资金页/统计口径一致 |
| 部署方案 | ✅ | v3.0~v3.1：Docker（backend + frontend nginx，数据库为**外部崖山主备**）；服务器**不存源码**，只放 compose + `.env`；发版 `.\scripts\make-release.ps1` / 升级 `pm-upgrade.sh`（自动切 `IMAGE_TAG`） |
| 数据库国产化（崖山 Oracle 模式） | ✅ | v3.0 起替代 MySQL + Flyway；自研 `YashanMigrationRunner`；`db/migration-yashan/` **V1~V20**（V13~V15 = AI 集成与流水线租约，V16 = 用户项目范围，V17~V20 = 问答审计与附件归属修正）；主键 identity；驱动级 primary + TAF 高可用 |
| 演示数据脚本 | ✅ | `seed-demo.mjs`（父子项目 + 每核算单元 2~5 份合同 + 付款里程碑 + 项目分工）、`seed-attachments.mjs`（阶段/合同/付款三类附件，含缺件场景）、`demo-reset.sql`（物理清空，v3.5.1） |
| 开发机数据库工具 | ✅ | v3.5.1：`scripts/db-sql.ps1` + `scripts/jdbc/RunSql.java`（无 yasql 客户端时手工查/改库，口令不打印不落盘）；脚本清单见 `scripts/README.md` |
| 文档维护约定 | ✅ | v1.1 起：每次迭代同步更新本文档（总表 **+ 各迭代明细**）、设计稿（§0/受影响章节/§13）、README；v3.5.1 起补：**每次迭代必须用演示数据体现新功能**、涉及脚本须同步 `scripts/README.md` |
| 附件智能处理（OCR / 大模型抽取 / 向量检索） | 🚧 进行中 | **AI 能力服务已全量 Java 化**：`ai-backend`（Spring Boot 3.3.5 / Java 17，独立构建与部署，默认 8100），接口 `/analyze`、`/ocr/pdf-info`、`/ocr/file`、`/documents`、`/upload-tasks`、`/chat`。平台 OCR + 千问对话 + Qwen3-VL Embedding/Reranker **全部在真实内网网关上验证通过**（扫描件 OCR 1.3~1.7s、抽取 ≈8s、问答 ≈10s、向量化 4096 维且余弦 0.3245 与 Python 基线**逐位一致**、PDF 文本层与 PyMuPDF **逐字节一致**）；`/chat` 自 **ai-1.1.0** 起返回**结构化引用** `citations`（可跳到附件第 N 页），并支持**受控查询**（工具 `query_business_data`：项目/合同/付款/统计口径，条件注册、超时 20s）；**JUnit 用例 129 例全绿**（v3.7.0）；Docker 镜像已构建并起容器实测通过。原 Python 版已删除（知识资产迁入 `ai-backend/docs/`）。**下一步**：OpenSearch 集群部署后实测 kNN 在线路由（适配层已实现、**路由已接但未实测**）+ **给 AI 服务加服务间鉴权**（当前无入站鉴权，仅靠网络隔离） |
| **合同要素抽取（v3.8.0）** | 🚧 首版 | 解析完成后按**文档类型**（不看到上传入口）异步抽取合同编号/甲乙方/金额/日期/质保等 14 个字段，落成 V22 `contract_extract_suggestion`（PENDING）；合同页显示「待确认 N 项」，弹窗对比现值/解析值后勾选保存。抽取**复用解析结果**（`POST /documents/{docId}/extract`，不重传不重 OCR）。**未做**：字段级冲突裁决、批量建议接口 |
| **AI 与知识库（并入主系统，v3.6.0 起）** | 🚧 P0/P2 已完成 | 前端：`/ai` 菜单（文档库／任务队列／服务自检）+ **全局悬浮问答**（引用可点击跳原文第 N 页）+ 附件索引状态标签与重新解析 + **上传后自动触发解析**（`AI_AUTO_PARSE`，默认开；AI 失败不影响上传，只显示"解析失败+原因"）+ **v3.7.0「系统数据」区块**（值 + 口径 + 数据时间，与文档引用视觉区分）；后端：代理层 `module/ai/**`（权限与作用域在主系统收口、`ai_ask_log` 审计留痕）+ **迁移 V13/V14** + **v3.7.0 受控查询 4 个 RPC**（`/api/ai/query/{entity}`，scope_token 上限 300s、越权在 mapper 之前拒绝）。验证：前端 `npm run build` 0 错、后端 `mvn -o test` **147 例全绿**、ai-backend **129 例全绿**、评测集 `eval/smoke-30.json` 35 题 + `--list-truth` 20/20。**待办**：P1 检索调试与问答留痕页（`GET /api/ai/ask-logs` 已建表未开接口）、**V13/V14 待下次启动/部署应用**、AI 服务入站鉴权、9 道文档题页码待人工标注 |
| 设计稿 Q1–Q15 评审回写 | ⏳ 待办 | 待业务反馈 |
| **AI 无状态化与多副本（MS1~MS3）** | ✅ MS1~MS3 均已上线（`v3.7.23` 收尾） | **MS1**（`code-1.44`）：86/87 main v3.7.19 + 87 ai v1.2.14，V20 两台登记，`.env` 自动补 3 键；实测 4/4（OS 驱动检索 / reindex 48 切片 + `pm-ai-docs` count=2 / 会话 CRUD / 86→87 端到端问答）。**MS2**（**v3.7.21**）：三个会写坏数据的缺陷已修（对账扇出所有实例、启动不再全量判死、租约「事件即心跳」续约）+ 回调改 `https://app.lhim.com:8180`（AI 侧 trust-all 自签）+ main 端 least-loaded + 重建单写者（OS 原子锁，跨实例 409）+ `/admin` 鉴权；实测：双实例识别、401/200、跨实例 409、重建 DONE 且锁自动释放。**MS3**（**v3.7.21**）：86 首次起 AI 实例，两包同发，真双副本生效。✅ `88% 进度缺口` 与「对话工作台」均已在 `code-1.45` 修完/落地，并随 **v3.7.21** 上线。**v3.7.23 收尾**：真机暴露"低并发永远压第一台"（顺序 20 次 87:22/86:0、并发 3.9:1）→ 平手改按"最久未被选中"裁决（单调序号），修复后 86 顺序 11:11 / 并发 22:22、87 顺序 20:20；86+87 同升 `v3.7.23`；附件解析全流程真机 12 项断言全过（文本层 4.7s / 扫描件 OCR 6.1s / 跨实例同一 docId / 附件维度不串） |

## 运行方式速查

```powershell
# 一键启动：见 deploy/README（Windows: start-dev.cmd / 双击；Docker: deploy/docker；生产见 docs/部署与发布全流程手册.md）
# 数据库：崖山 YashanDB（Oracle 模式）主备；后端连接用环境变量（见 README/deploy/README）：
#   export YASHAN_MASTER_IP=10.254.212.106 YASHAN_STANDBY_IP=10.254.212.107
#   export YASHAN_DB=PM YASHAN_USER=pm YASHAN_PASSWORD=xxx
cd backend  && mvn spring-boot:run         # :8080（自研 Runner 自动执行 db/migration-yashan 建库，现 V1~V20）
cd frontend && npm install && npm run dev  # :5173
# Docker 本机（前端 nginx 对外端口见 deploy/docker/.env 的 WEB_PORT，本机约定 8088）

# —— AI 与知识库（v3.6.0；AI 是**独立部署**的服务，主系统只代理它）——
# 主系统侧配置（都有默认值，本机默认指向 http://127.0.0.1:8100）：
#   AI_ENABLED=true（总开关） / AI_SERVICE_BASE_URL / AI_SERVICE_TOKEN（当前对方不校验） / AI_CHAT_TIMEOUT=180 / AI_TIMEOUT=10
#   PM_AI_QUERY_CALLBACK_URL（v3.7.0 受控查询回调地址，留空 = 不带 biz_query、工具不注册、行为与旧版一致）
#   PM_AI_SCOPE_TOKEN_TTL_SECONDS=300（scope 令牌有效期，代码里 MAX_TTL_SECONDS=300 只许配小不许配大）
cd ai-backend && mvn spring-boot:run       # :8100（需 .env 里的平台网关 LLM_BASE_URL/LLM_API_KEY，见 ai-backend/README.md）
# 主系统前端 → /api/ai/* → 主系统后端（权限/作用域/留痕）→ AI 服务 8100（仅内网，浏览器永不直连）
# 自检与端到端：.\ai-backend\scripts\verify-e2e.ps1 -SkipBuild   # 含 citations 断言
# 容器化重建 AI 服务 / 出 AI 发布包（v3.6.2 起，与主系统同一套脚本形状）：
#   .\scripts\dev-reload.ps1 -Project ai              # 本机重建并重启（:8100）
#   .\scripts\make-release.ps1 v1.0.0 -Project ai     # 出 dist/pm-ai-release-v1.0.0/

# —— 服务器侧统一入口（v3.6.3 起；发布包里 pm.sh 落在部署根 /home/lhim/pm/）——
#   cd /home/lhim/pm
#   bash pm.sh start [main|ai|all]     # 先起 ai 再起 main（默认 all）
#   bash pm.sh status | logs <main|ai> | stop [main|ai|all]
#   bash pm.sh upgrade main main/releases/pm-images-aarch64-<版本>.tar.gz   # load + 切 IMAGE_TAG + 重启 + 健康检查
#   bash pm.sh upgrade ai   ai/releases/pm-ai-images-aarch64-<版本>.tar.gz  # 切 AI_IMAGE_TAG
# 布局：/home/lhim/pm/{pm.sh, main/, ai/}；每个项目目录含 compose + .env + releases/ 镜像包。

# —— 演示数据（走真实 API；详见 scripts/README.md）——
.\scripts\db-sql.ps1 scripts\demo-reset.sql   # 可选：物理清空演示数据（从干净基线开始）
node scripts/seed-demo.mjs                      # 项目/合同/付款/分工（默认 http://127.0.0.1:8088）
node scripts/seed-attachments.mjs               # 阶段/合同/付款三类附件
.\scripts\db-sql.ps1 scripts\demo-ai-conversations.sql   # AI 会话演示数据（code-1.43；须在新版启动跑完 V20 后执行）

# —— AI 链路回归（v3.7.23 起；两个视角都要跑，详见 scripts/README.md §2.5）——
node scripts/ai-flow-e2e.mjs --base http://10.254.208.86:8180 --project 66 \
  --file "ai-backend/work/samples/合成样本3-支付报销单(扫描件表格).pdf" \
  --question "这份支付报销单的报销金额合计是多少？请给出原文出处。" --expect "7,982,300"
#   ↑ 真实上传→五阶段→切片→文档库→问答→引用回指本附件；--attachment <id> 续跑（不动既有数据）、默认跑完自动清理
#   ⚠️ 是写操作，只对测试/演示环境跑；AI 只解析 pdf/图片（txt/csv 会在 PARSE 报"不支持的格式"）
node scripts/pipeline-demo.mjs --dry            # 另一视角：AI 服务侧写契约（去掉 --dry 需 AI_SERVICE_TOKEN）

# —— 开发机辅助（Windows 原生 PowerShell，**不需要 Git Bash**；5.1 与 7 都能跑）——
.\scripts\dev-reload.ps1 [all|backend|frontend]   # 主系统：重建镜像 + 重启（自测用；不主动执行，按需）
.\scripts\dev-reload.ps1 -Project ai              # AI 服务：重建 + 重启 + :8100 健康检查
.\scripts\db-sql.ps1 <sql文件>                    # 手工查/改库（无需 yasql 客户端）
.\scripts\make-release.ps1 <版本>                 # 主系统发布包（两端镜像）
.\scripts\make-release.ps1 <版本> -Only backend   # 只重建后端；前端复用现有镜像（打印复用来源 tag）
.\scripts\make-release.ps1 <版本> -Project ai     # AI 服务发布包（独立发版）
```

> ⚠️ 本系统删除一律是**逻辑删除**（`deleted = 1`），而 seed 走 API 删项目 → 反复重跑会堆积历史行；
> 直接翻数据库时请先按 `deleted = 0` 过滤。

> ⚠️ **AI 相关功能的启用条件**（v3.6.0）：`ai-backend` 未启动时主系统**不报"未找到"**，而是明确提示
> "AI 服务不可用"（自检页与附件状态标签会直接说明）；附件解析需要 AI 服务可达 + 平台网关
> （`LLM_BASE_URL`/`LLM_API_KEY`）可用。

## 后续待办（Backlog）

1. **设计稿 Q1–Q15 评审**：按业务反馈修订流程模板/字段/口径并回写文档。
2. **合同与付款的勾稽校验**：各期付款合计 vs 合同金额、比例合计 100% 的自动核对提示；合同变更/结算流程化。
3. **合同附件必传校验**：按合同类型规定必备件（如主合同必须有法务意见书、会签表、履约保函），缺失时提示或拦截。
4. 附件体验增强：pdf/图片缩略图、批量上传与打包下载；OFD 在线预览单独评估（转图片 + OCR 保底）。
5. **附件保留策略**：删除项目后附件元数据与物理文件的治理（当前刻意逻辑保留以便审计追溯）。
6. 工程化：前端按路由代码分包（当前单包较大）、后端 profile（dev/prod）、数据库每日备份、操作日志导出。
7. 阶段逾期提醒增强：已具备基础版，可补列表页逾期角标与全局提醒。
8. **AI 能力服务（`ai-backend`）**：已全量 Java 化并验证（与主系统同栈、独立部署、**129 例 JUnit 全绿**（v3.7.0）、Docker 镜像起容器实测通过）。
   **下一步**：① **给 AI 服务加服务间鉴权**（当前**无任何入站鉴权**，主系统已发 `Bearer` 但对方不校验，安全性完全依赖网络隔离——这是当前最该补的安全项）→ ② **OpenSearch 集群部署后实测 kNN 在线路由**（适配层已实现、路由已接但未实测；集群不可达/配错时**显式报错**而非静默降级）→ ③ 扩充评测集规模（当前 `eval/smoke-30.json` 35 题为**结构化问答**冒烟集；100~200 QA 的检索 recall@5 / MRR 基线仍待做）→ ④ 检索编排两项调整（**待负责人批准**）：检索改**服务端预取**（工具保留用于追问）、诊断字段（`retrieval`/`reranked`）只落日志不下发模型 —— 依据与验收口径见 [`docs/AI工具集与检索编排评估.md`](docs/AI工具集与检索编排评估.md) §4。
9. **AI 与知识库 P1/P2**：**P0 与 P2 已完成**（P2 = 受控查询，见 v3.7.0）。**待做**：P1 = `/ai` 页补**检索调试**（召回→融合→精排分数，判断"答不出来"是解析还是检索问题）与**问答留痕页**（`GET /api/ai/ask-logs`，表与写入已就绪）；P2 遗留 = 👍/👎 反馈收进评测集、**9 道文档题页码待人工标注**、受控查询的真机端到端（见 v3.7.0 未验证清单）。
10. **V13/V14 的落地验证**：迁移脚本已在库外通过评审（多列 `ALTER TABLE … ADD (…)` 与 V1~V12 已成功应用的写法一致），但**未在真实崖山库执行**——下次 `pm-backend` 启动/部署时由 `YashanMigrationRunner` 应用并登记；应用后请核对 `attachment_ai_task` / `ai_ask_log` 两表、`attachment` 三列（V13）与 `ai_ask_log` 的 `biz_query_count`/`biz_entities` 两列（V14）。部署顺序：**先 restart 主系统（跑 V13/V14），再确认 `ai-backend` 为 ai-1.1.0**（否则前端引用为空列表、受控查询工具不注册）。
11. **演示路径**（设计稿 §14.6 要求）：`node scripts/seed-attachments.mjs`（上传即自动触发解析，受 `AI_AUTO_PARSE` 开关控制）→ `/ai` 页看文档库与任务队列 → 悬浮窗提问 → 点引用跳附件第 N 页。
12. **收尾清理（已登记，不在本轮做）**：① P0+P1 验收通过后删除 `ai-backend/static/index.html` 整个 `static/` 与 Dockerfile 里的 `COPY static/`（方案 §8.4）；② 前端小口子：范围选择器只拉前 500 个项目（无分页懒加载）、无"全部重新解析"入口、缺浏览器级人工验收。
    ~~③ `make-release.ps1` 的 gzip 产物需验证 `docker load` 闭环~~ —— **已于 v3.6.2 实机验证通过**（主系统包与 AI 包都验了）。
13. **评测集（v3.7.0 已落地第一版，继续扩）**：**已交付** `eval/smoke-30.json`（35 题，覆盖结构化真值 / 文档 / 混合 / 负例 / 越权）+ `scripts/eval-ai.mjs`（`--dry` 体检 / `--list-truth` 真值 / `--write-truth` 漂移快照 / `--scope-token` 交叉校验），真值取自**页面接口**并在真机后端上 **20/20 解析成功、与 SQL 逐位一致**。**待做**：① **9 道文档题的引用页码人工标注**（标注前引用命中率恒 `n/a`，这是当前评测集最大的缺口）；② 扩到跨文档对比 / 金额求和 / "查不到必须说未找到"更多样本；③ 👍/👎 反馈回流成题。有了它才能比较切片策略、混合检索配比、**以及"要不要引入 LangChain4j/Spring AI"这种框架级问题**（论证见 [`docs/AI工具集与检索编排评估.md`](docs/AI工具集与检索编排评估.md) §7.4）。若确要做框架对比，再开**限时 spike**（独立分支，不碰主线）：同文档同问题对比代码行数 / 延迟 / **引用页码准确率** / 依赖体积 / **审计明细是否还拿得到**。
14. ~~**P2 会话管理（若做）**~~ —— **已随 code-1.43（MS1 批 2）落地**：会话没有独立建表，
    `ai_ask_log.conversation_id`（V20）就是会话归属（「删除会话」= 置 NULL 撤归属、审计留痕保留），
    history 由主系统从共享库组装后随 `/chat` 传入，AI 服务仍然无状态（与 §7.2 的边界一致）。
15. **AI 无状态化 MS2/MS3** —— ✅ **已完成（`v3.7.21` / `v1.2.15`，2026-11-05 部署验收）**，
    以下保留原计划备查（依据 [`docs/AI服务无状态化与真负载均衡改造方案.md`](docs/AI服务无状态化与真负载均衡改造方案.md)
    **§八 = MS2 定稿**、§九 = MS3 预告；MS1 = code-1.43 已完成并部署验收）：
    **前置（已完成，2026-11-05）**：v3.7.19 / v1.2.14 已上线 86 + 87；`AI_RETRIEVAL_SOURCE=os` 已开；
    V20 已登记（共 20 个迁移脚本）；`pm-ai-docs` count=2；`demo-ai-conversations.sql` 已灌。**MS2 无需再补这一步。**
    **MS2 = 批 3（5~6.5 人天，出包 v3.7.21 / v1.2.15）**，顺序固定：
    ① **先修三个缺陷**（与是否上双副本无关，现在就在写坏数据）：**A** 任务对账只问一个实例
    （`AiTaskService.syncPendingTasks` 单次 `listTasks()` → 另一台正常任务被判 `FAILED` 并改 `ai_index_status`）→
    扇出所有实例按 `task_id` 合并 + `applyRemote(null)` 改三态；**B** `markInterruptedAsFailed` 启动全量判死 →
    只处理 `claimed_by = 本节点` 或 `IS NULL`；**C** 租约只登记不续约（`registerPushedClaim` 写一次，
    AI 侧从不 heartbeat，回收唯一调用点 `claim()` 无调用方）→ **"事件即心跳"**（在 stages/artifacts/events 三个入口 renew，
    零新线程）+ 回收挂到 `syncPendingTasks()` 入口，租约默认提到 600s。
    ② **M1 回调改 `https://app.lhim.com:8180`** —— **不只是改 URL**：网关该端口只收 HTTPS、证书是自签且 `CN=lhim.com` 不含 `app.lhim.com`（无 SAN），
    故 `BizQueryClient` 必须补 trust-all `SSLContext` + 开关 `AI_CALLBACK_INSECURE_TLS`（默认 true），否则全挂；
    错误文案须带 `SSLHandshakeException`/`certificate` 关键字（避免"证书问题"被说成"没数据"）。
    ③ **main 端 least-loaded**：`AI_SERVICE_BASE_URLS` + `AiInstanceRegistry`（per-instance `inFlight`、
    被动 30s 半开摘除、**不新增探活定时器**）；可按实例重试一次，**`submitParse` 不可重试**（multipart 流已消费）。
    ④ **M4 reindex 单写者（三层）**：AI 侧用 OpenSearch `op_type=create` 抢占（**409 = 已有**，`finally` 删锁 + `expires_at` 自愈；
    **明确不建 `ai_reindex_job` 表**，否则 AI 要连主库、破坏边界）→ main 代理端点 `/api/ai/admin/reindex`（`@RequireRole(ADMIN)`）→
    AI `/admin/**` 入站 `Bearer ${AI_TOKEN}`（**上双副本前必须配**）。
    ⑤ 回归按 §8.8 **15 条验收口径**逐条实测。
    ⚠️ **三处推翻原计划**：租约**不需要新建列**（V15 已有 `claimed_by`/`claim_expires_at` + 索引，缺的是"续约/启动清理/对账"）；
    M1 必须 https + AI 侧 trust-all；多副本真正的阻塞点不是"缺指派"，而是**对账只问一台会把另一台任务判死**。
    ✅ ~~**`88% 进度缺口` 口径待确认**~~ —— **已确认并修复（`code-1.45`）**：指"任务队列里已完成的那一行仍显示 88%"，
    根因是 `finish()` 终态 UPDATE 不写 `progress` + 对账只覆盖 `QUEUED/RUNNING` + 前端非 RUNNING 直渲存量值
    （施工合同 32 页对账到 29 页 → `0.20+0.75×29/32 = 88.0`，正落 ocr 段）。四层修法（写侧 / 对账侧 / 读取侧归一 / 前端）
    已落地，**因此 ①②③④ 里不再包含这一项**。出包号也随之下移：`code-1.45`（88% 修复 + 对话工作台重构，含 `V21`）
    占 **v3.7.20**，MS2 改为 **v3.7.21 / v1.2.15**。
    **MS3 = 双副本上线（1~1.5 人天）**：第二 AI 实例放 **86**（正式改掉"86 只跑主系统"），
    `AI_SERVICE_BASE_URLS` 两台互列（含自身，避免邻居优先偏斜）；验收 = 40 题各跑一半 / 86 解析 87 能答 /
    杀一台不中断 / 只配一台等价 MS2 前行为。
16. **RAG 全链路补强（依据 `docs-1.8` 的评估，见 [`docs/RAG流程完整性评估.md`](docs/RAG流程完整性评估.md) §4/§5）** ——
    ⚠️ **这条在沟通中被称为「MS4」，但方案文档里从未正式编号**（`docs/AI服务无状态化与真负载均衡改造方案.md` §七 止于 MS3）。
    **建议正式定名 MS4 = 本条**，待负责人确认；`code-1.45`（对话工作台留痕）是它的**前置**——没有 citations/toolTrace 落库，
    评估侧连"引用准不准"都拿不到数据。
    **P0（建议按此顺序）**：① 修 `RetrievalService.java:440-442` 查询侧**每次检索全量 `_bulk`**（估算 ≈575 MB/问）；② 把请求级 `doc_ids` 下推到检索层（`SearchPort.searchInScope` + `SearchScope` 已就绪，只差 `QaService`/`Tools` 传参）；③ **补评测的尺子**——9 道文档题页码标注 + 检索级 `recall@5`/MRR 基线（**没有它，后续切片/召回/降配改动一律无判据**）；④ 建**独立清洗阶段**（先做四件低风险项：跨页重复行=页眉页脚、纯页码行、空白/不可见字符归一、行尾断行合并），并落盘"清洗前后对照"供抽检；⑤ 补 `/chat` 的**上下文预算**与**答案侧机器校验**（数字可溯源 + `[cite]` 编号合法性）、⑥ 混合型 PDF 的**逐页 OCR 回退**、⑦ **AI 服务入站鉴权**。
    **P1**：表格整块成切片（不截断）、重叠窗口与父子块（先做"同页邻块"）、融合改 RRF/归一（`OPENSEARCH_HYBRID` 开启的前置）、非 PDF 格式（docx/xlsx）解析、解析质量抽检基线、密级纳入 `SearchScope`、重解析幂等（内容指纹 + 清理旧 doc/向量）、质量类在线指标（零命中率/空引用率/降级次数/拒答率）、查询改写（history-aware，前置是页码与 recall 基线）。
    **触发点**（任一出现即必须动，见该文档 §5.2）：切片 ≥4,000 必须换 `opensearch` 后端、问答需求 >0.16 QPS、向量规模触顶（该文档 §5.2 T3：**估算约 30~50 万向量**，取决于堆与 HNSW 开销）、需要第 2 个 AI 实例、文档数 >500、任何质量改动前必须先有基线。
17. **对话工作台重构（`code-1.45`）——✅ 代码已落地，待出包 v3.7.20 部署验收**：依据
    [`docs/AI前端与集成方案.md`](docs/AI前端与集成方案.md) **§13**。已完成：
    **① 布局**——废弃「会话」「历史」两个 Drawer，改 **左栏 264px（项目分组 → 线程）+ 右栏对话**，
    「问答留痕」提升为 `/ai` 的独立页签，`/ai` 新增「问答」工作台并**设为默认页签**；`AiChatPanel` **只加了
    `layout?: 'panel'|'workbench'` 变体**（悬浮窗继续 `panel`，仍是同一份实现）；`openThread(conversationId)`
    让历史与实时走**同一套渲染路径**，`openCitation`/`openTrace` 一行未改。
    **② 数据**——迁移 **V21**（`ai_ask_log.answer_payload CLOB NULL`）已写、`recordAskLog` 已落库、
    `AiAskLogVO` 已反序列化；接口**只增不改、零新接口**（新建会话 = 前端置空 `conversationId`）。
    **③ 演示数据**——`scripts/demo-ai-answer-payload.sql`（含"未留存明细"的边界行）。
    **待办**：出包 **v3.7.20** 部署到 86/87，验证 ①左栏分组与切换 ②历史线程里引用可点、可溯源
    ③留痕页"回到对话" ④V21 在真库登记（脚本数 20 → 21）⑤存量记录显示"该轮未留存结构化明细"。
    **④ 为什么单独出包**——本批含**唯一一次 DDL**，与 MS2 的"零迁移"混包会把两种风险绑定（出问题分不清是 DDL 还是 LB，也退不了一半）。
    ⚠️ 前置条件是 MS2 之前（与 MS2 缺陷 A/B/C 仅 `AiTaskService` 同文件，冲突面为零）。
18. **AI 链路回归的剩余缺口（`v3.7.23` 已有脚本，未覆盖的场景）**：
    ✅ 已覆盖：负载分布（顺序/并发，86+87）、实例摘除与半开、文本层 PDF、扫描件表格（平台 OCR）、
    附件维度作用域隔离、跨实例一致性（87 问 86 解析的文档）、引用页码回指。
    **待补**：① **项目维度隔离**缺真实对照——两台共用库、全库只有 1 个项目，需造第二个项目（或换独立库）后再验一次；
    ② **图片附件**（png/jpg 直传走 OCR）未跑；③ `forceOcr` 下文本层与 OCR 的差异对比未跑；
    ④ 大文件（数十页 / 百兆级）解析与超时边界未跑；⑤ 解析失败路径（坏 PDF / 无文本层空页）没有固定素材，
    建议在 `ai-backend/work/samples/` 补 1 份"故意损坏"的样本，让 `--expect` 断言 FAILED 而不是靠人工造。
19. **合同正本 → 合同字段自动抽取（新需求，尚未实现）**：用户 2026-11-06 反馈"上传了合同，为什么合同界面很多数据没有解析出来"。
    事实：当前**没有**这个功能——附件的"解析"产出的是文本/切片/向量（供检索问答），**从不回填合同业务字段**；
    合同页上的中标金额 / 变更金额 / 结算金额 / 质保金 / 质保期 / 验收标准为空，是因为登记时没填。
    若要实现，现有能力已够：平台 OCR（扫描件）+ LLM 结构化抽取（`/analyze` 已有雏形）→ 抽取结果以**建议值**回填表单，
    必须**人工确认后保存**（金额/日期类字段不允许直接落库，误差代价太高）。建议单独立项，先定字段清单与置信度门槛。

## 变更记录说明

> 本机评审/迭代改动已整理并合入正式迭代（见上方「迭代总表」**v1.5**），对应提交 `9a8e387`、`6f02c99`（均已推送）。按维护约定，所有已实现并验证的迭代均须同步更新本文档、设计稿（§0/§13）

### 编号规则（2026-11-05 定稿）

「迭代」列是**唯一编号**，按交付物分四类，语义互不重叠：

| 前缀 | 含义 | 何时用 | 当前序列 |
| --- | --- | --- | --- |
| `v3.x` | **主系统（main 工程）发布版本** | 改动要出主系统镜像 | v3.7.19 |
| `ai-x.y` | **AI 能力服务发布版本** | 改动要出 AI 镜像 | ai-1.2.14 |
| `docs-x.y` | **纯文档轮** | 只写文档与脚本，不出镜像 | docs-1.10 |
| `code-x.y` | **开发批次**（可跨工程，不必然是发布版本） | 仅 2026-10-13 ~ 11-05 的过渡编号 | code-1.45 |

三条约定：

1. **`code-*` 不再新增。** 它是 2026-10-13 引入的过渡编号，实际混装了三类内容（只动 AI／只动主系统／只写文档），
   所以"看编号猜不出发了哪个包"——这正是 2026-11-05 集中清理的原因。历史行保留原名，
   与 40 余条 commit message 里的 `(code-x.y)` 保持一致（改名会让文档与提交历史对不上，追溯反而更难）；
   **新迭代一律按交付物编号**：要出包用 `v3.x` / `ai-x.y`，不出包用 `docs-x.y`。
2. **一轮只写一个编号。** 同一轮同时动主系统与 AI 时，取**实际出包的主系统版本号**，
   在「工程」列标 `main+ai`，不拼成 `v3.x+ai-x.y` 这种复合编号。
3. **「工程」列是事实，不是编号。** 按实际改动文件判定：`main`（backend / frontend / db）、`ai`（ai-backend，历史目录 `ai-service`）、
   `tooling`（deploy / scripts / `pm.sh`，不出镜像）、`docs`（`docs/` 与根 `.md`）；两侧都改为 `main+ai`。
   判错只改这一列，不动编号。

### 每轮记什么、不记什么

- **「交付摘要」只写三件事**：做了什么（模块 / 迁移号）+ 关键结论或数字 + 出包版本，**控制在 150 字内**。
- **不写进总表**：根因分析、排查过程、踩坑与教训、未做 / 未验证清单、验收步骤——一律放「各迭代明细」对应段落。
  总表是**索引**（查"哪一轮引入的""对应哪个包"），明细是**档案**（用来复盘）。
- 两处必须**数量、编号、顺序**一一对应；改完跑 `node scripts/check-docs.mjs`（含结构与顺序校验）。
与 README 后一并提交，**不再保留"待提交/半成品"章节**。

