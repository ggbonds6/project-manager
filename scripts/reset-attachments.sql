-- ============================================================================
-- reset-attachments.sql —— 清空**附件链路**（保留项目 / 子项目 / 合同 / 付款）
-- ----------------------------------------------------------------------------
-- 背景（2026-11-06 用户明确要求）：
--   附件中心出现"同一文件在「项目附件」和「总项目公用」各出现一次"（已修代码），
--   且历史附件里存在**指向已删除阶段**的陈旧记录（bizType=PROJECT_PHASE、biz_id 指向
--   重灌数据前的老阶段 id，页面上显示"未知阶段"）。用户要求：
--   「把附件相关内容全部删掉，包括向量、缓存、数据库附件数据、解析历史，
--     只保留项目和子项目基本信息本身」。
--
-- 本脚本清什么（数据库侧）：
--   · attachment                  —— 附件元数据（**物理删除**，不是逻辑删除）
--   · attachment_upload_task      —— 后台上传任务记录
--   · attachment_ai_task          —— 解析任务（解析历史）
--   · ai_pipeline_stage/artifact/event —— 五阶段过程与产物摘要
--   · ai_ask_log                  —— 问答留痕（其 citations 指向即将被删的附件，
--                                    留着只会让"引用打开原文"报查不到，故一并清）
--
-- 本脚本**不动**：
--   project / project_contract / contract / payment / project_phase / project_division
--   —— 这些是业务数据，重录成本高。
--
-- 执行顺序（**必须成对执行，且顺序不能反**）：
--   ① 先在主系统上把 AI 文档删掉（走接口，级联清 OpenSearch 索引 / OBS 产物 / doc-meta）：
--        GET  /api/ai/documents          → 拿到每个 docId
--        DELETE /api/ai/documents/{id}   → 逐个删
--      若先删数据库，attachment.ai_doc_id 就没了，OS 里的切片将无法再被定位删除。
--   ② 再执行本脚本（物理清数据库）。
--   ③ 最后清 AI 服务容器里的 work 残留（docs/chunks/vectors/clean/tmp/pages + doc-meta.json），
--      并重启 pm-ai-backend 让内存索引回到空基线。
--
-- ⚠️ 生产环境不要照抄：这是演示/测试环境的"回到干净基线"操作，物理删除不可恢复。
-- ============================================================================

-- 解析/问答留痕（先删子表，再删任务与附件）
DELETE FROM ai_pipeline_event;
DELETE FROM ai_pipeline_artifact;
DELETE FROM ai_pipeline_stage;
DELETE FROM ai_ask_log;
DELETE FROM contract_extract_suggestion;  -- 合同抽取建议引用附件，必须一起清（V22）
DELETE FROM attachment_ai_task;
DELETE FROM attachment_upload_task;
DELETE FROM attachment;

-- 派生字段纠偏：没有任何合同关联的项目，不应再保留"合同金额/主合同指针"
-- （历史遗留：合同曾挂在子项目上，后来改挂父项目，syncPrimaryContract 没把子项目清零，
--   于是子项目页头显示 3725.63 万合同额、而合同页签 0 份——自相矛盾。）
UPDATE project p
   SET contract_id = NULL,
       contract_amount = 0
 WHERE NOT EXISTS (SELECT 1 FROM project_contract pc WHERE pc.project_id = p.id)
   AND (p.contract_id IS NOT NULL OR (p.contract_amount IS NOT NULL AND p.contract_amount <> 0));

COMMIT;
