-- V19 悬空附件修复（2026-11-04）
-- 背景：V18 回填时，归属阶段已被重建的附件推导不出项目（project_id 仍为 NULL）。
-- 处理：按文件名把施工合同附件显式挂到其所属项目（业务确认：本质属于该子项目）。
-- 注意：这是演示数据的一次性修复；通用机制 = 上传时写 project_id + 悬空标红（见设计文档）。

UPDATE attachment SET project_id = 66,
       biz_type = 'PROJECT', biz_id = 66
WHERE file_name LIKE '%施工合同%' AND project_id IS NULL AND deleted = 0;
