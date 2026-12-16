-- 瑞玛需求模块 2026-12-16 增量迁移：单条需求删除改为可恢复的回收站（软删除）。
-- 仅执行一次；执行前停止 app 容器并完成数据库与静态备份。
-- 部署脚本可先查询 information_schema 确认列不存在再执行。

ALTER TABLE rm_demand ADD COLUMN deleted_by BIGINT NULL;
ALTER TABLE rm_demand ADD COLUMN deleted_at TIMESTAMP NULL;
CREATE INDEX idx_rm_demand_deleted ON rm_demand(deleted_at);

-- 执行后核对：
-- SHOW COLUMNS FROM rm_demand LIKE 'deleted_%';
-- SELECT COUNT(*) FROM rm_demand WHERE deleted_at IS NOT NULL;
