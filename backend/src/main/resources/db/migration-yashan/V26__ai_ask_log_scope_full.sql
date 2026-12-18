-- ============================================================
-- V26  ai_ask_log 作用域 ID 完整值（2026-12-18）
--
-- 背景：doc_ids 是 VARCHAR(2000 CHAR)、attachment_ids 是 VARCHAR(1000 CHAR)，
--   附件多的项目（如 114 工程）问答时 scope.docIds() 逗号拼接超 2000，
--   崖山报 YAS-02359 column DOC_IDS exceeds maxsize 2000 CHARS →
--   写留痕 INSERT 失败 → AI 已答完却整单 500。
--
-- 为什么不改列类型：崖山 Oracle 模式实测不支持 VARCHAR→CLOB 的 MODIFY
--   （YAS-04379 invalid alteration of datatype），加长到 8000 也被拒
--   （YAS-02395 None-storeAsLob 无法转 storeAsLob）。DDL 隐式提交不可回滚，
--   故不动原列，改用「加 CLOB 列存全量」——ADD COLUMN CLOB 已在临时表验证通过。
--
-- 设计：原列保留并按逗号边界截断（预览/向后兼容），完整值只存 *_full 列，
--   审计以 *_full 为唯一事实源。不往 answer_payload 里塞作用域数据，
--   避免"同一份数据两个地方存"的双事实源问题。
-- ============================================================

ALTER TABLE ai_ask_log ADD (
    doc_ids_full          CLOB NULL,
    attachment_ids_full   CLOB NULL
);

COMMENT ON COLUMN ai_ask_log.doc_ids_full        IS '实际传给 AI 的 doc_id 完整列表（审计事实源；doc_ids 列仅截断了的前 2000 字符预览）';
COMMENT ON COLUMN ai_ask_log.attachment_ids_full IS '前端请求附件的完整 id 列表（attachment_ids 列仅截断了的前 1000 字符预览）';
