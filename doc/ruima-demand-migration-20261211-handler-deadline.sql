-- 瑞玛需求模块：经办人处理时限、催办、临期/超期提醒与延期审批。
-- 已有库执行一次；只新增列，不重建表、不改写既有需求与授权。
-- 1) 收集单增加时限默认值、临期阈值与自动提醒方式。
ALTER TABLE rm_demand_form ADD COLUMN handle_days INT NULL;
ALTER TABLE rm_demand_form ADD COLUMN due_warn_hours INT NOT NULL DEFAULT 24;
ALTER TABLE rm_demand_form ADD COLUMN handle_reminder_mode VARCHAR(16) NOT NULL DEFAULT 'DEFAULT';
-- 2) 需求增加处理时限、延期与催办字段；due_warn_at 在分派时按收集单阈值快照。
ALTER TABLE rm_demand ADD COLUMN due_at TIMESTAMP NULL;
ALTER TABLE rm_demand ADD COLUMN due_warn_at TIMESTAMP NULL;
ALTER TABLE rm_demand ADD COLUMN due_set_by BIGINT NULL;
ALTER TABLE rm_demand ADD COLUMN due_set_at TIMESTAMP NULL;
ALTER TABLE rm_demand ADD COLUMN extension_status VARCHAR(16) NOT NULL DEFAULT 'NONE';
ALTER TABLE rm_demand ADD COLUMN extension_due_at TIMESTAMP NULL;
ALTER TABLE rm_demand ADD COLUMN extension_reason VARCHAR(2000) NULL;
ALTER TABLE rm_demand ADD COLUMN extension_apply_at TIMESTAMP NULL;
ALTER TABLE rm_demand ADD COLUMN extension_decided_by BIGINT NULL;
ALTER TABLE rm_demand ADD COLUMN extension_decided_at TIMESTAMP NULL;
ALTER TABLE rm_demand ADD COLUMN extension_comment VARCHAR(2000) NULL;
ALTER TABLE rm_demand ADD COLUMN urge_count INT NOT NULL DEFAULT 0;
ALTER TABLE rm_demand ADD COLUMN urged_at TIMESTAMP NULL;
-- 3) 提醒任务与列表筛选按截止时间扫描。
CREATE INDEX idx_rm_demand_due ON rm_demand(due_at);

-- 核对（按需手工执行）：
-- SELECT COUNT(*) FROM rm_demand WHERE due_at IS NOT NULL;
-- SELECT form_key,handle_days,due_warn_hours,handle_reminder_mode FROM rm_demand_form;
