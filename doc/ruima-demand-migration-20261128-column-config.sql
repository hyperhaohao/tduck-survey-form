-- 需求列表按收集单配置显示列；只新增一列，可重复执行性按现有迁移惯例由部署脚本判断。
ALTER TABLE rm_demand_form ADD COLUMN column_config TEXT NULL;
