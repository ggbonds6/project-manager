-- V25：附件内容指纹（2026-11-09）
--
-- 背景：同一份文件重复上传会产生**两个附件 → 两个 doc_id → 两套切片与向量**。
-- 检索时同一内容可能命中两次（挤占 top-k、引用指向两个附件），存储也翻倍。
--
-- 为什么加在 attachment 而不是复用 attachment_ai_task.content_hash：
--   ① 那一列只在"提交解析任务"时才有值，未解析/解析失败的附件没有指纹，查重会漏；
--   ② 去重是**附件层**的语义（同项目内是否已有同一份文件），与解析任务的生命周期无关。
--
-- 为什么只做"同项目内"去重、不共享 doc_id：
--   attachment.ai_doc_id 是"附件→文档"的唯一映射；两条附件共用同一个 doc_id 会让
--   引用挂错附件，且删掉其中一条会级联清掉另一条的切片（见 PipelineRev#docIdOf 的说明）。
--   政府采购里"同一份合同复印件进多个项目"是常见且合法的，去重范围必须限定在项目内。
ALTER TABLE attachment ADD (content_sha1 VARCHAR(64) NULL);

-- 查重就在这个组合上做：同项目 + 指纹 + 未删除
CREATE INDEX idx_att_project_sha1 ON attachment (project_id, content_sha1);
