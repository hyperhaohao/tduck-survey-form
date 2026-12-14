-- 瑞玛需求模块：经办历史，用于“待我处理”追溯本人处理过、但后来被改派的需求。
-- 已有库执行一次；只新增历史表并回填当前经办人，不改写需求本身。
CREATE TABLE IF NOT EXISTS rm_demand_handler_history (
  id BIGINT NOT NULL AUTO_INCREMENT,
  demand_id VARCHAR(36) NOT NULL,
  handler_id BIGINT NOT NULL,
  assigned_by BIGINT NULL,
  assigned_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_rm_handler_history_demand (demand_id, handler_id),
  KEY idx_rm_handler_history_handler (handler_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 回填当前经办人；本次上线前已发生的多次改派无法还原。
INSERT INTO rm_demand_handler_history (demand_id, handler_id, assigned_by, assigned_at)
SELECT d.id, d.handler_id, d.due_set_by, COALESCE(d.due_set_at, d.update_time, d.create_time)
FROM rm_demand d
WHERE d.handler_id IS NOT NULL
  AND NOT EXISTS (
    SELECT 1 FROM rm_demand_handler_history h
    WHERE h.demand_id = d.id AND h.handler_id = d.handler_id
  );

-- 核对（按需手工执行）：
-- SELECT COUNT(*) FROM rm_demand_handler_history;
-- SELECT COUNT(*) FROM rm_demand WHERE handler_id IS NOT NULL;
