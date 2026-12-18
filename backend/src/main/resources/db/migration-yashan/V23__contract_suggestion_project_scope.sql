-- V23：合同抽取建议支持"项目级待归属"（2026-11-06）
--
-- 背景（真机）：用户把「施工合同(水印).pdf」传到**子项目**的阶段上，而该子项目名下
-- 一份合同都没有 ⇒ 抽取逻辑判断"找不到可归属的合同"直接跳过，用户看到的是
-- 「上传了、也解析了，但合同什么也没变」，而且没有任何提示。
--
-- 结论：**抽取不应该以"合同已存在"为前提**。把结果先落成"项目级待归属建议"
-- （contract_id 为空、project_id 有值），进合同页时提示"解析到 N 项合同信息，请选择归属合同"，
-- 用户选一份合同或先登记合同再归属即可。
--
-- 因此这里做两件事：
--   1) contract_id 允许为空（原先是 NOT NULL，逼得代码只能"有合同才抽"）；
--   2) 新增 project_id，用于按项目查"未归属建议"。
ALTER TABLE contract_extract_suggestion ADD (project_id NUMBER(19) NULL);
ALTER TABLE contract_extract_suggestion MODIFY (contract_id NULL);

-- 合同页只看"本项目 + 未归属 + PENDING"，索引照这个组合建
CREATE INDEX idx_ces_project_status ON contract_extract_suggestion (project_id, status);
