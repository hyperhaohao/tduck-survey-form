-- 瑞玛需求模块：分派提醒默认开启钉钉工作通知。
-- 已有库执行一次；新建环境由代码默认值（event.ASSIGN.work=true）生效。
-- 管理员仍可在「钉钉配置」页关闭分派工作通知。
INSERT INTO rm_demand_push_setting(setting_key,setting_value)
VALUES('event.ASSIGN.work','true')
ON DUPLICATE KEY UPDATE setting_value='true',update_time=CURRENT_TIMESTAMP;

-- 核对（按需手工执行）：
-- SELECT setting_key,setting_value FROM rm_demand_push_setting WHERE setting_key='event.ASSIGN.work';
