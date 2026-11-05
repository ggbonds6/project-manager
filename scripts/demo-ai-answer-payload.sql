-- ============================================================================
-- demo-ai-answer-payload.sql —— AI 问答「结构化明细」演示数据（V21 / code-1.45 配套 mock）
-- ----------------------------------------------------------------------------
-- 作用：给 demo-ai-conversations.sql 灌的那批会话补上 `answer_payload`（引用 / 工具轨迹 /
--       系统数据），让「问答留痕」页与左栏历史线程能演示「出处可点击、可溯源、内容对得上」。
--       没有这批数据，历史线程只能回放纯文本，新功能在演示环境里看不出来。
--
-- 边界样例（刻意保留，不要"补全"）：
--   * conv-demo-attachment-missing 的 4 条、conv-demo-degraded 的 1 条 **不写 payload**，
--     用来验证「该轮未留存结构化明细」的如实提示（V21 之前的存量形态）。
--   * payload 里的引用只带 filename + pageNo，**不带 attachmentId / docId**：
--     演示数据没有真实的附件绑定，点击会如实提示"附件已删除"。这是刻意的——
--     不能为了让演示好看而伪造一个指向别的文档的 attachmentId（那才是真的误导）。
--
-- 用法：bash scripts/db-sql.sh scripts/demo-ai-answer-payload.sql
-- 顺序：seed-demo → seed-attachments → demo-ai-conversations → 本脚本。
-- 幂等：纯 UPDATE，可重复执行。
-- ============================================================================

-- ── 会话一 · 第 1 轮：合同总金额（引用 2 条 + 受控查询 1 次）─────────────────
UPDATE ai_ask_log
   SET answer_payload = '{"ver":1,"citations":[{"index":1,"filename":"施工合同.pdf","pageNo":3,"snippet":"合同总价为人民币贰佰捌拾陆万伍仟元整（¥2,865,000.00），含税。","score":0.93},{"index":2,"filename":"施工合同.pdf","pageNo":12,"snippet":"价格调整条款：主要材料价格波动超过 ±5% 时按实调整。","score":0.81}],"toolTrace":[{"name":"search_documents","summary":"检索合同金额与价格条款，命中 2 段","elapsedMs":820,"hitCount":2},{"name":"query_business_data","summary":"contracts：合同金额合计 2,865,000.00 元（1 份）","elapsedMs":95}],"systemData":[{"label":"合同总金额","value":"2865000.00","unit":"元","caliber":"含税，按主合同登记金额","dataTime":"2026-11-03 09:12","scope":"当前项目"}],"degraded":false,"notice":null}'
 WHERE conversation_id = 'conv-demo-budget-audit'
   AND create_time = TIMESTAMP '2026-11-03 09:12:00';

-- ── 会话一 · 第 2 轮：已付款与执行率（引用 1 条 + 计算工具）─────────────────
UPDATE ai_ask_log
   SET answer_payload = '{"ver":1,"citations":[{"index":1,"filename":"付款申请单.pdf","pageNo":2,"snippet":"第 3 期付款申请金额 572,000.00 元，累计已付 1,720,000.00 元。","score":0.9}],"toolTrace":[{"name":"query_business_data","summary":"payments：已付 3 笔合计 1,720,000.00 元","elapsedMs":88},{"name":"calculate","summary":"执行率 = 1720000 ÷ 2865000 = 60.03%","elapsedMs":12}],"systemData":[{"label":"已付款合计","value":"1720000.00","unit":"元","caliber":"系统已登记付款，含税","dataTime":"2026-11-03 09:13","scope":"当前项目"},{"label":"资金执行率","value":"60.03","unit":"%","caliber":"已付 ÷ 合同总额","dataTime":"2026-11-03 09:13","scope":"当前项目"}],"degraded":false,"notice":null}'
 WHERE conversation_id = 'conv-demo-budget-audit'
   AND create_time = TIMESTAMP '2026-11-03 09:13:25';

-- ── 会话一 · 第 3 轮：下一期付款条件（引用 3 条，跨页跨文档）─────────────────
UPDATE ai_ask_log
   SET answer_payload = '{"ver":1,"citations":[{"index":1,"filename":"施工合同.pdf","pageNo":9,"snippet":"第 4 期款为合同总价的 20%，于竣工验收合格并完成备案后支付。","score":0.94},{"index":2,"filename":"施工合同.pdf","pageNo":10,"snippet":"承包人提交完整结算资料后 28 日内完成审核。","score":0.86},{"index":3,"filename":"竣工验收报告.pdf","pageNo":1,"snippet":"竣工验收结论：合格。","score":0.78}],"toolTrace":[{"name":"search_documents","summary":"检索付款里程碑与验收条款，命中 3 段","elapsedMs":910,"hitCount":3},{"name":"query_business_data","summary":"contracts + payments：合同 2,865,000.00 元 / 已付 1,720,000.00 元","elapsedMs":102}],"systemData":[{"label":"下一期应付金额","value":"573000.00","unit":"元","caliber":"合同总额 × 20%","dataTime":"2026-11-03 09:15","scope":"当前项目"}],"degraded":false,"notice":null}'
 WHERE conversation_id = 'conv-demo-budget-audit'
   AND create_time = TIMESTAMP '2026-11-03 09:15:02';

COMMIT;
