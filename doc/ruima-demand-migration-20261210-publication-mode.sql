-- 公示改为公开完整工单（可随时发布，可选 AI 简要公示）。
-- 只新增 mode 列；存量公示按 FULL 处理，打开时直接展示实时工单。
ALTER TABLE rm_demand_publication
 ADD COLUMN mode VARCHAR(16) NOT NULL DEFAULT 'FULL';
