-- V20：AI 问答会话化（MS1 批 2，2026-11-04）
-- 背景：《AI服务无状态化与真负载均衡改造方案》§6.1 —— 会话历史落 main 的共享库，
--       任何 main 实例都能从库里组装出相同的 history（实例只是无状态处理节点）。
-- 契约：
--   * conversation_id = 会话 id（前端随 /chat 请求往返；后端写进 ai_ask_log 并据此
--     组装「最近 6 轮」传给 AI 服务的 history 参数）。
--   * 存量行为 NULL：V20 之前的问答不属于任何会话（历史回看仍走 /api/ai/ask-logs，
--     会话列表只显示有 conversation_id 的记录）。
--   * 「删除会话」= 把该会话的 conversation_id 置 NULL（问答留痕本身是审计数据，
--     不允许物理删除也不允许加可变删除标记——把"会话归属"撤掉，记录仍在。
ALTER TABLE ai_ask_log ADD (conversation_id VARCHAR(64) NULL);

CREATE INDEX idx_ai_ask_log_conv ON ai_ask_log (conversation_id);
