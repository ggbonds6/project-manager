-- 一次性修数（2026-11-06）：把"任务已终态、阶段还挂在 PENDING/RUNNING"的行收口成 SKIPPED。
-- 成因：ai_pipeline_stage.output_digest 是 VARCHAR2(500)，CLEAN/CHUNK 的摘要超长导致上报 500。
-- 代码已修（摘要定长 + 主系统截断 + 终态收口），这里只清理历史残留。
UPDATE ai_pipeline_stage s
   SET status = 'SKIPPED', finished_at = CURRENT_TIMESTAMP
 WHERE s.status IN ('PENDING', 'RUNNING')
   AND EXISTS (SELECT 1 FROM attachment_ai_task t
                WHERE ('run-' || TO_CHAR(t.id)) = s.run_id
                  AND t.status IN ('DONE', 'PARTIAL', 'FAILED', 'CANCELLED', 'DEAD'));
COMMIT;
