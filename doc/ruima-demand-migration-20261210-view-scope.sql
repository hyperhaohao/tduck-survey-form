-- 瑞玛需求模块：单据查看权限（本部门/全部）与需求部门标识快照。
-- 已有库执行一次；只新增列并回填部门标识，不重建表、不改写既有授权。
-- 1) 成员授权与部门授权增加查看范围；部门授权默认仅部门主管。
ALTER TABLE rm_demand_acl ADD COLUMN view_scope VARCHAR(16) NOT NULL DEFAULT 'NONE';
ALTER TABLE rm_demand_acl_dept ADD COLUMN view_scope VARCHAR(16) NOT NULL DEFAULT 'NONE';
ALTER TABLE rm_demand_acl_dept ADD COLUMN view_leader_only BOOLEAN NOT NULL DEFAULT TRUE;
-- 2) 需求增加提交时部门标识快照，供「本部门」范围判断。
ALTER TABLE rm_demand ADD COLUMN department_keys TEXT NULL;
-- 3) 回填存量需求的部门标识：按提交人当前有效部门聚合；匿名或已停用提交人保持空值。
UPDATE rm_demand d
JOIN (
  SELECT ud.user_id,
         CONCAT('["', GROUP_CONCAT(DISTINCT ud.dept_key ORDER BY ud.dept_key SEPARATOR '","'), '"]') AS keys_json
  FROM rm_demand_user_dept ud
  JOIN rm_demand_dept pd ON pd.dept_key = ud.dept_key AND pd.active = TRUE
  GROUP BY ud.user_id
) m ON m.user_id = d.submitter_id
SET d.department_keys = m.keys_json
WHERE d.department_keys IS NULL;

-- 核对（按需手工执行）：
-- SELECT COUNT(*) FROM rm_demand WHERE department_keys IS NULL;
-- SELECT form_key,dept_key,view_scope,view_leader_only FROM rm_demand_acl_dept WHERE view_scope<>'NONE';
