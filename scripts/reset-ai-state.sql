-- ============================================================================
-- reset-ai-state.sql —— 清空 AI 问答与解析状态（2026-11-05，用户确认执行）
-- ----------------------------------------------------------------------------
-- 为什么清：线上出现「引用点击后提示查不到附件」。数据侧已逐项核对——
--   附件 1339/1340 的 ai_doc_id 与 OS 索引里的两篇文档一一对应、89 个切片都带
--   doc_id + filename；活体问答（/api/ai/chat，projectId=66）返回的两条引用
--   attachmentId/docId/filename 也全齐。剩下的可疑面只有**历史留痕**（377 条，
--   含 11-04 的 357 条评估跑批，其中引用的 doc_id 已被后续重建/删除）。
--   用户明确接受「清空后重新上传解析」，所以这里一次性把 AI 侧恢复到干净基线。
--
-- 范围（**只清 AI 侧，不动业务数据**）：
--   · ai_ask_log            —— 问答留痕（含评估跑批、演示与真实问答）
--   · ai_pipeline_stage / ai_pipeline_artifact / ai_pipeline_event
--                           —— 流水线过程记录（按 task 记录产物摘要与事件）
--   · attachment_ai_task    —— 解析任务（含 1 条 doc_id 为空的 DONE 僵尸行）
--   · attachment.ai_*       —— 解析状态与 doc_id（回到"未解析"）
--
-- 不动：project / contract / payment / project_phase / attachment 文件本身。
--   项目、合同、付款是业务数据，重录成本高；AI 解析产物可以重算，业务数据不能。
--
-- ⚠️ ai_ask_log 是审计表（正常"只追加不删"）。本次是用户明确要求的演示环境重置，
--    执行前已确认；生产环境不要照抄这个脚本。
-- ⚠️ 本脚本只清**数据库**。OS 索引（pm-ai-docs / pm-ai-chunks）须同步清空，
--    否则重新解析会在旧文档上叠加：见 scripts/README.md 的配套步骤。
-- ============================================================================

DELETE FROM ai_pipeline_event;
DELETE FROM ai_pipeline_artifact;
DELETE FROM ai_pipeline_stage;
DELETE FROM attachment_ai_task;
DELETE FROM ai_ask_log;

UPDATE attachment
   SET ai_index_status = 'NOT_PARSED',
       ai_doc_id = NULL,
       ai_indexed_at = NULL;

COMMIT;
