-- ============================================================
-- V17 (yashan) 问答历史：ai_ask_log 存完整答案
--
-- 背景（2026-11-03 需求）：问答助手要能回看历史对话。
--   V13 的 ai_ask_log 只存 answer_digest（前 200 字摘要，审计够用），
--   但"历史对话回看"需要完整答案——用户点开一条历史要能看到当时 AI 的完整回答与引用说明。
--
-- 方案：加 answer CLOB 列，AiChatService 每次问答与 digest 同步写入完整答案；
--   查询走新接口 GET /api/ai/ask-logs（当前用户自己的提问，倒序）。
--
-- 兼容：列可空，存量行 answer=NULL（前端按"无全文，仅摘要"兜底显示）。
-- ============================================================

ALTER TABLE ai_ask_log ADD (
    answer CLOB NULL
);

COMMENT ON COLUMN ai_ask_log.answer IS '完整答案原文（V17）：问答历史回看用；V17 之前的存量行为 NULL，只有 answer_digest 摘要';
