-- 清理「编造的」AI 演示会话（2026-11-05）
--
-- 为什么删：demo-ai-conversations.sql 里的金额是编的（合同 286.5 万 / 已付 172 万 / 执行率 60.03%），
-- 而项目 66 的真实数据是 **合同 3725.63 万 / 已付 0 / 执行率 0%**（contract id=105）。
-- 两者相差 13 倍，留在库里会让演示与审计口径互相矛盾——这不是"演示数据"，是"假数据"。
--
-- 只删 conversation_id 以 conv-demo- 开头的 6 条（脚本可随时重灌，非业务数据）。
-- 11-04 的 357 条评估跑批记录**不删**：它们是真实问答（审计数据），只是没有会话归属。
DELETE FROM ai_ask_log WHERE conversation_id LIKE 'conv-demo-%';

COMMIT;
