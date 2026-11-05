-- ============================================================================
-- demo-ai-conversations.sql —— AI 会话（V20）演示数据（MS1 批 2 配套 mock）
-- ----------------------------------------------------------------------------
-- ⚠️ **2026-11-05 起不要在真实项目库里灌**：本脚本的金额是编造的
--    （合同 286.5 万 / 已付 172 万 / 执行率 60.03%），而项目 66 的真实数据是
--    **合同 3725.63 万 / 已付 0 / 执行率 0%**（contract id=105），相差 13 倍——
--    同时存在会让演示与审计口径互相矛盾，用户已明确反馈"要保证业务真实性"。
--    两种正确做法：① 演示用**真实问答**生成（调 /api/ai/chat，答案/引用/系统数据都是真的）；
--    ② 若确需批量灌，先把下面的金额改成真实值。
--    清理已灌的：scripts/cleanup-demo-ask-logs.sql。
-- ============================================================================
-- 作用：给 ai_ask_log 灌 3 个带 conversation_id 的多轮会话，让「历史会话」抽屉
--       （载入/续聊/删除）与「继续追问带 history」在演示环境里有真实形态。
--       含边界场景：失败轮次（answer 为空，不进 history）、降级轮次、跨项目范围。
--
-- 用法：bash scripts/db-sql.sh scripts/demo-ai-conversations.sql
--       （口令从本机 .env 取，不打印不落盘；脚本可重复执行——先删同前缀旧数据）
-- 顺序：seed-demo → seed-attachments → 本脚本。
-- ============================================================================

-- 幂等：先清掉本脚本的旧演示会话（只动 conv-demo- 前缀，不碰真实数据）
DELETE FROM ai_ask_log WHERE conversation_id LIKE 'conv-demo-%';

-- ── 会话一：某项目预算与付款审计（3 轮，项目范围，含受控查询轮次）────────────
INSERT INTO ai_ask_log (user_id, user_name, question, project_id, doc_ids, cited_count,
                        elapsed_ms, degraded, notice, answer_digest, biz_query_count,
                        biz_entities, conversation_id, answer, create_time)
SELECT u.id, u.name,
       '这个项目的合同总金额是多少？',
       (SELECT MIN(id) FROM project),
       NULL, 2, 9120, 0, NULL,
       '合同总金额为 286.50 万元，来自施工合同（第 3 页），含税总价…',
       1, 'contracts', 'conv-demo-budget-audit',
       '> 合同总金额为 **2,865,000.00 元（286.50 万元）**，来自《施工合同》第 3 页：' || CHR(10) || CHR(10)
       || '> ……合同总价为人民币贰佰捌拾陆万伍仟元整（¥2,865,000.00），含税。' || CHR(10) || CHR(10)
       || '出处：[1] 施工合同.pdf 第 3 页　[2] 施工合同.pdf 第 12 页（价格调整条款）',
       TIMESTAMP '2026-11-03 09:12:00'
FROM sys_user u WHERE u.account = 'admin';

INSERT INTO ai_ask_log (user_id, user_name, question, project_id, doc_ids, cited_count,
                        elapsed_ms, degraded, notice, answer_digest, biz_query_count,
                        biz_entities, conversation_id, answer, create_time)
SELECT u.id, u.name,
       '目前已经付了多少？占合同额的比例？',
       (SELECT MIN(id) FROM project),
       NULL, 1, 10430, 0, NULL,
       '已付 3 笔合计 172.00 万元，占合同额 60.03%（口径：已登记付款，含税）…',
       3, 'payments,stats', 'conv-demo-budget-audit',
       '已登记付款 **3 笔、合计 1,720,000.00 元（172.00 万元）**，占合同总金额 286.50 万元的 **60.03%**。'
       || CHR(10) || CHR(10)
       || '口径：系统已登记付款（含税）；数据时间：2026-11-03 09:12。'
       || CHR(10) || CHR(10)
       || '出处：[1] 付款申请单.pdf 第 2 页；系统数据：payments 统计。',
       TIMESTAMP '2026-11-03 09:13:25'
FROM sys_user u WHERE u.account = 'admin';

INSERT INTO ai_ask_log (user_id, user_name, question, project_id, doc_ids, cited_count,
                        elapsed_ms, degraded, notice, answer_digest, biz_query_count,
                        biz_entities, conversation_id, answer, create_time)
SELECT u.id, u.name,
       '按合同约定的付款节点，下一笔应该付多少？还差哪些条件？',
       (SELECT MIN(id) FROM project),
       NULL, 3, 11890, 0, NULL,
       '下一笔为第 4 期款 20%（57.30 万元），条件是竣工验收合格并完成备案；尚缺…',
       2, 'contracts,payments', 'conv-demo-budget-audit',
       '按《施工合同》付款里程碑（第 9 页），**第 4 期款为合同额 20% = 57.30 万元**，'
       || '支付条件：竣工验收合格并完成备案、提交完整结算资料。' || CHR(10) || CHR(10)
       || '当前缺口：结算资料中缺《监理质量评估报告》，建议先补齐后再发起付款申请。'
       || CHR(10) || CHR(10)
       || '出处：[1] 施工合同.pdf 第 9 页　[2] 施工合同.pdf 第 10 页　[3] 竣工验收报告.pdf 第 1 页',
       TIMESTAMP '2026-11-03 09:15:02'
FROM sys_user u WHERE u.account = 'admin';

-- ── 会话二：附件缺件核查（2 轮，全部范围，其中一轮是失败轮次的边界样例）────
INSERT INTO ai_ask_log (user_id, user_name, question, project_id, doc_ids, cited_count,
                        elapsed_ms, degraded, notice, answer_digest, biz_query_count,
                        biz_entities, conversation_id, answer, create_time)
SELECT u.id, u.name,
       '哪些项目的付款还缺付款凭证附件？',
       NULL, NULL, 1, 8630, 0, NULL,
       '检出 2 笔已付款缺凭证：项目 12 第 2 期款、项目 18 第 1 期款（见附件中心的缺件提醒）…',
       2, 'payments,attachments', 'conv-demo-attachment-missing',
       '按系统统计，**2 笔已付款缺付款凭证附件**：' || CHR(10) || CHR(10)
       || '- 项目 #12 第 2 期款（42.00 万元）：缺银行回单' || CHR(10)
       || '- 项目 #18 第 1 期款（15.60 万元）：缺付款申请单' || CHR(10) || CHR(10)
       || '口径：已付款且附件中心无 PAYMENT 类附件；数据时间：2026-11-03 10:20。',
       TIMESTAMP '2026-11-03 10:20:41'
FROM sys_user u WHERE u.account = 'admin';

-- 失败轮次（answer 为空）：会话里可见「问答失败」，但组装 history 时会被跳过——边界样例
INSERT INTO ai_ask_log (user_id, user_name, question, project_id, doc_ids, cited_count,
                        elapsed_ms, degraded, notice, answer_digest, biz_query_count,
                        biz_entities, conversation_id, answer, create_time)
SELECT u.id, u.name,
       '把缺件清单导出成 Excel 发给我',
       NULL, NULL, 0, 1240, 0, '问答失败', NULL,
       0, NULL, 'conv-demo-attachment-missing',
       NULL,
       TIMESTAMP '2026-11-03 10:21:08'
FROM sys_user u WHERE u.account = 'admin';

INSERT INTO ai_ask_log (user_id, user_name, question, project_id, doc_ids, cited_count,
                        elapsed_ms, degraded, notice, answer_digest, biz_query_count,
                        biz_entities, conversation_id, answer, create_time)
SELECT u.id, u.name,
       '那缺件的付款记录在系统里怎么补传？',
       NULL, NULL, 1, 7350, 0, NULL,
       '资金情况 tab 打开对应付款行 → 展开 → 付款凭证区上传；上传后缺件提醒自动消除…',
       1, 'attachments', 'conv-demo-attachment-missing',
       '在**项目详情 → 资金情况**里找到对应付款行，展开后在「付款凭证」区上传附件'
       || '（类别选 PAYMENT），上传完成后缺件提醒会自动消除。',
       TIMESTAMP '2026-11-03 10:22:15'
FROM sys_user u WHERE u.account = 'admin';

-- ── 会话三：检索降级的边界样例（1 轮，degraded=1，notice 说明原因）──────────
INSERT INTO ai_ask_log (user_id, user_name, question, project_id, doc_ids, cited_count,
                        elapsed_ms, degraded, notice, answer_digest, biz_query_count,
                        biz_entities, conversation_id, answer, create_time)
SELECT u.id, u.name,
       '施工合同里关于工期延误的违约责任是怎么约定的？',
       (SELECT MIN(id) FROM project),
       NULL, 1, 6410, 1, '向量服务不可用，本次仅用关键词召回',
       '工期延误每日按合同额 0.5‰ 计违约金，上限 5%（第 14 页）…',
       0, NULL, 'conv-demo-degraded',
       '《施工合同》第 14 页约定：承包人工期延误，**每延误一日按合同总价 0.5‰ 支付违约金**，'
       || '累计上限为合同总价的 5%；延误超过 30 天发包人有权解除合同。' || CHR(10) || CHR(10)
       || '出处：[1] 施工合同.pdf 第 14 页。'
       || CHR(10) || CHR(10)
       || '⚠️ 本次检索处于降级状态（仅关键词召回），结论请以原文为准。',
       TIMESTAMP '2026-11-02 16:40:00'
FROM sys_user u WHERE u.account = 'admin';

COMMIT;
