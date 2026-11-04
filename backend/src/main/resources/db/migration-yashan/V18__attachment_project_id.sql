-- V10__attachment_project_id.sql
-- 附件与项目的直接关联（2026-11-04，附件归属与 AI 检索范围设计）
-- 背景：阶段重建/合同重挂会让 bizType+bizId 的间接归属悬空，问答检索范围因此丢文档。
-- 方案：加 project_id 冗余列（上传时写入；本脚本按业务归属回填存量），scope 解析改按该列收附件。

ALTER TABLE attachment ADD (project_id NUMBER(19));

UPDATE attachment a SET a.project_id = (
  SELECT CASE a.biz_type
           WHEN 'PROJECT' THEN a.biz_id
           WHEN 'PROJECT_PHASE' THEN ph.project_id
           WHEN 'PAYMENT' THEN p.project_id
           WHEN 'CONTRACT' THEN pc.project_id
         END
  FROM dual LEFT JOIN project_phase ph ON a.biz_type = 'PROJECT_PHASE' AND ph.id = a.biz_id
            LEFT JOIN payment p        ON a.biz_type = 'PAYMENT' AND p.id = a.biz_id
            LEFT JOIN (SELECT biz_id, MIN(project_id) AS project_id FROM project_contract GROUP BY biz_id) pc
                       ON a.biz_type = 'CONTRACT' AND pc.biz_id = a.biz_id
  WHERE ROWNUM = 1
)
WHERE a.deleted = 0;

CREATE INDEX idx_attachment_project ON attachment(project_id);
