# 237 瑞玛问卷新环境部署说明

**237（`ai-server`）当前部署 2026-12-15 需求闭环合并版本（查看权限、完整工单与简要公示、经办历史与时限、必填统计与提醒、主管默认查看、显示列命名等）：JAR `0b165299…`、镜像 `sha256:be34dbc7…`；静态 162 个文件、`index.html` `414944ae…`。** 内网入口 `http://192.168.1.237:18000`；外网 `http://wanghao.yun:93`（路由器公网端口 93 已映射并验证）。

## 目录

- [一、运行架构](#一运行架构)
- [二、数据迁移](#二数据迁移)
- [三、Casdoor](#三casdoor)
- [四、验证记录](#四验证记录)
- [五、外网映射与验证](#五外网映射与验证)
- [六、维护命令](#六维护命令)
- [七、回退](#七回退)
- [八、用户同步（默认全量创建）](#八用户同步默认全量创建)
- [九、未验证项](#九未验证项)

## 一、运行架构

- Compose：`/data/apps/ruima-survey/compose.yaml`，项目名 `ruima-survey`。
- 容器：`ruima-survey-app-1`、`ruima-survey-db-1`；应用仅绑定 `127.0.0.1:18001:8999`，MySQL 不发布主机端口。
- 数据：`/data/appdata/ruima-survey/{mysql,upload,logs}`；静态页面 `/www/wwwroot/ruima-survey`。
- 受限配置：`/data/apps/ruima-survey/secrets`（root 0700）；MySQL 密码文件 999:999 0400，应用配置与维护账号 root 0600。
- Nginx：`/www/server/panel/vhost/nginx/ruima-survey.conf`，监听 18000，SPA 回退；`/ai/` 关闭缓冲；API 反代到 `127.0.0.1:18001`。
- UFW：新增 `18000/tcp ALLOW Anywhere`；未改其他规则。
- 资源：app 1.5 CPU / 1400MiB，db 0.75 CPU / 512MiB；不影响 237 其他 8 个 Compose 项目。

## 二、数据迁移

- 从 240 `ruima_survey` 数据库迁移：6 个表单（其中 2 个已删除、2 个活跃收集单）、2 条需求、3 份答卷、0 个附件；迁移后计数一致。
- `sys_env_config` 更新：`fileEnvConfig.domain=http://wanghao.yun:93/u`、`systemInfoConfig.webBaseUrl=http://wanghao.yun:93`；`jwtEnvConfig` 已生成 237 独立新密钥；`deepSeekEnvConfig` 随库迁移，AI 仍指向 236 的 New API 网关。
- 迁移转储含 AI Key 与密码哈希，仅在受限目录临时保存，导入后已删除；未写入普通目录或 Git。
- `rm_demand_identity` 的 issuer 仍为 `http://192.168.1.237:13004`，`ruima-admin` 到本地 `ac_user.id=1` 的映射继续有效。
- 2026-11-25 权限细分与部门主管已部署：迁移顺序为 `doc/ruima-demand-migration-20261125-capability.sql`（新建 `rm_demand_permission` 并迁移存量后台管理员为 `form.manage`）→ `doc/ruima-demand-migration-20261125-dept-leader.sql`（新增 `rm_demand_dept.leader_id`）→ 后端 → 前端。部署后 `/demand/admin` 仅全局管理员，存量后台管理员改用 `/demand/manage`「单据管理」页；组织架构与用户管理需在“平台权限授权”另行授予。回滚保留 `rm_demand_admin` 与 `user_id=0` 锁行，新表不删除。

### 2.1 增量迁移清单

按部署顺序执行；237 已 applied 至第 24 项（2026-12-15）。`migration-20261119-dept-field.sql` 已被 `demand-delete-dept-sort` 取代，新环境不执行。

| 顺序 | 文件 | 用途 |
|---|---|---|
| 1 | `migration-20261114-form-manager.sql` | 单据管理员、不公示 |
| 2 | `ruima-demand-migration-20261116-voided.sql` | 收集单作废 |
| 3 | `ruima-demand-migration-20261116-delete.sql` | 全局回收站 |
| 4 | `ruima-demand-migration-20261117-dept-acl.sql` | 部门授权 |
| 5 | `ruima-demand-migration-20261119-publication-state.sql` | 公示归档/删除 |
| 6 | `ruima-demand-migration-20261119-followup.sql` | 填报者追问 |
| 7 | `ruima-demand-migration-20261119-demand-delete-dept-sort.sql` | 需求删除、部门快照、排序 |
| 8 | `ruima-demand-migration-20261120-collect-only.sql` | 只收集 |
| 9 | `ruima-demand-migration-20261125-capability.sql` | 平台能力两项 |
| 10 | `ruima-demand-migration-20261125-dept-leader.sql` | 部门主管 |
| 11 | `ruima-demand-migration-20261125-required-round-notice.sql` | 轮次、必填、消息 |
| 12 | `ruima-demand-migration-20261125-leader-approval.sql` | 部门主管审批 |
| 13 | `ruima-demand-migration-20261126-multi-leader-approval.sql` | 多主管、逐级审批 |
| 14 | `ruima-demand-migration-20261126-dingtalk-push.sql` | 钉钉推送 |
| 15 | `ruima-demand-migration-20261127-round-model.sql` | 轮次模型 |
| 16 | `ruima-demand-migration-20261127-required-acl.sql` | 必填 ACL |
| 17 | `ruima-demand-migration-20261127-round-backfill.sql` | 轮次回填（可重复） |
| 18 | `ruima-demand-migration-20261127-required-backfill.sql` | 必填回填（可重复） |
| 19 | `ruima-demand-migration-20261128-column-config.sql` | 按收集单列配置 |
| 20 | `ruima-demand-migration-20261210-publication-mode.sql` | 公示方式（完整工单/简要公示） |
| 21 | `ruima-demand-migration-20261210-view-scope.sql` | 单据查看权限（本部门/全部）与需求部门标识快照 |
| 22 | `ruima-demand-migration-20261211-handler-deadline.sql` | 经办人处理时限、催办、延期与到期索引 |
| 23 | `ruima-demand-migration-20261211-handler-history.sql` | 经办历史表与当前经办人回填 |
| 24 | `ruima-demand-migration-20261213-assign-push.sql` | 分派事件钉钉工作通知默认开启 |

- 2026-12-10 公示改为公开完整工单：部署时先执行第 20 项迁移，再更新后端与前端；Nginx 需在通用 `/demand-api` 正则之前插入 `location ~ ^/demand-api/requests/[^/]+/publication/brief$`（`proxy_buffering off`、`proxy_http_version 1.1`、`proxy_read_timeout 600s`），模板已同步 `deploy/237/nginx.conf`。本次尚未部署。

## 三、Casdoor

- 新建独立应用 `admin/app-ruima-survey-237`，组织 `ruima`，未修改其他应用登录配置。
- 回调：`http://wanghao.yun:93/auth/oidc/callback`（主）、`http://192.168.1.237:18000/auth/oidc/callback`（内网备用）。
- 应用配置：issuer `http://192.168.1.237:13004`，authorization endpoint `http://wanghao.yun:9999/login/oauth/authorize`，`redirect-uri` 与 `frontend-base` 为公网地址。
- 内网临时切换到内网回调后，真实浏览器 Casdoor 登录成功（`ruima-admin` → 维护管理员，后台管理菜单可见）；随后已切回公网回调。

## 四、验证记录

- 应用健康 `healthy`；`/`、`/demand/admin`、`/demand/mine`、`/project/my`、`/login/entry` 均 200。
- 维护账号本地登录成功；`capabilities` 返回 `admin/global/handle/manage=true`；后台收集单列表 4 个活跃表单（另 2 个为已删除）。
- `/ai/status` 已配置，`/ai/test-connection` 成功 743ms。
- 真实 Casdoor 浏览器登录：内网回调完成，落在 `/demand/home`，`localStorage.token` 存在，页面显示“维护管理员”和后台管理菜单；页面错误与失败请求为 0。
- 公网 OIDC 启动 URL 已核对：redirect_uri 为 `http://wanghao.yun:93/auth/oidc/callback`，client_id 存在。
- 删除/回收站：合成收集单提交 1 条需求后删除，回收站显示需求 1/答卷 1，彻底删除被拒，数据保留，恢复成功；按精确 `form_key` 清理后剩余 0 行。
- 其他 237 服务保持运行：casdoor 200、outline 200，8 个原有 Compose 项目未重启；`nginx -t` 通过。
- 镜像 `sha256:13a0f3c618dc68bcdd1e60a143832bed13e870d7b316847ad397f91ca751b02d`；静态 `index.html` SHA256 `7190d6b86907d238adc3f2a9ed26f02879f2c9af385962dbf034d22db580590f`（224 个文件）。
- 外网 `http://wanghao.yun:93` 与 `http://58.56.114.138:93` 均 200；Casdoor 公网登录落在 `/demand/home`，后台管理 4 个活跃收集单；真实表单 `EpA5AG0f` 通过公网提交成功（需求编号 `REQ-20261116-821E5395`），按精确需求 ID 与数据 ID 清理后，237 数据恢复为 6 个表单、2 条需求、3 份答卷；页面错误与失败请求为 0。
- 2026-11-18 前端静态更新：后台管理「原表单后台」仅全局管理员显示；151 个文件，`index.html` SHA256 `bab5b34e2ff5949b2a80273594b66dbca32488bdfe6dbd7c5483ee949f28db86`；`/`、`/demand/home`、`/demand/admin`、`/project/my`、`/login/entry` 均 200；备份 `/data/apps/ruima-survey/backups/static-20261118-063500-pre`；其他容器未重启。
- 2026-11-18 需求模块 UI 统一静态更新：顶栏/侧栏/页面面板/筛选栏/表格/卡片对齐原系统；151 个文件，`index.html` SHA256 `8462e0a526c604b90238e38382871f0715b43c13b9b2fdb0579bbbbba1fb28e0`；`/`、`/demand/home`、`/demand/admin`、`/project/my`、`/login/entry` 均 200；备份 `/data/apps/ruima-survey/backups/static-20261118-082604-pre`；其他容器未重启。
- 2026-11-18 成员与权限合并搜索框静态更新：一个输入框同时搜索部门与成员，选中即加入权限表；151 个文件，`index.html` SHA256 `0e210e450a789bd701c2d8ba70d4f1b0ff34d9983a1db6bcd11e847d171b8534`；`/`、`/demand/home`、`/demand/admin`、`/project/my`、`/login/entry` 均 200，线上 `index.html` 与本地哈希一致，新业务 chunk 返回 200；备份 `/data/apps/ruima-survey/backups/static-20261118-091106-pre`；其他容器未重启。
- 2026-11-18 成员与权限部门树（前后端一起部署）：新增只读接口 `GET /demand-api/admin/departments/members`；后端 JAR SHA256 `0e96521f8d48686cc0bdbedfb75e2358860fd3964655d7b39e2c07a6f4d4619a`，应用镜像 `sha256:f295d41f71c23495af59a727bf92336429938b27dff36771d67fc85d6fb79aba`；旧 JAR 备份 `/data/apps/ruima-survey/build/application.jar.20261117`（`179e9c94…`），旧镜像标签 `ruima/survey:20261118-pre-tree`（`7908f77dff0e`）。app 容器重建后 `healthy`，`/demand-api/capabilities` 返回 `enabled:true`；`/`、`/demand/home`、`/demand/admin`、`/project/my`、`/login/entry` 均 200；新接口未登录返回 `code:401`（路由已注册，虚构路径为 404）。静态 151 个文件，`index.html` SHA256 `2e37daf86f59de5708ab5ad34f35dabc04d12a5486a2c8f388bdc68aa8859753`，线上哈希与本地一致；备份 `/data/apps/ruima-survey/backups/static-20261118-100220-pre`；MySQL 与其他 Compose 项目未重启。
- 2026-11-18 卡片标题填报、组织架构维护与填报人部门（前后端一起部署）：新增部门/成员 CRUD、`PUT /admin/users/{userId}/departments`、`POST /admin/forms/{key}/dept-field`；后端 69 项隔离测试、前端 48 项页面回归通过；应用镜像 `sha256:8cbcef3a1c3f4c9c6579fe212495fb7c4ab0c352cb16b61af9e7fb4e7baa7f3e`，JAR SHA256 `dfcebb9a0149c37bb3fe5bae2a009af3bf09682d9ac07155c9de9e1b8a9030df`，旧 JAR 备份 `application.jar.20261118-pre-org`（`0e96521f…`），旧镜像 `ruima/survey:20261118-pre-org`（`f295d41f…`）；app 容器重建后 `healthy`，页面 200，新增部门与补题接口未登录返回 `code:401`、虚构路径 404。静态 151 个文件，`index.html` SHA256 `93b6b12f139256edf2c39c557b1fb9199c5deb834b30022c03394ce95c3b2419`，备份 `/data/apps/ruima-survey/backups/static-20261118-111557-pre`；MySQL 与其他 Compose 项目未重启。
- 2026-11-19 需求详情标签与部门题补题（前后端一起部署）：详情按表单字段顺序显示中文标签与选项文字；`DemandFormFields.persistDepartmentField` 在首次填写/新建收集单时落库，`migration-20261119-dept-field.sql` 回填存量。后端 69 项、前端 49 项回归通过；应用镜像 `sha256:7b40d52c51b6eee42d0d27d72c3f43bcdd05e426648cb900c6ed05c570055778`，JAR SHA256 `662c700c5c17bc5158fa9ce275195d3fb782e2795eaa7f5dad509ea975a956a0`，旧镜像 `ruima/survey:20261118-pre-org`（`8cbcef3a…`）；app `healthy`，`/`、`/demand/mine`、`/demand/pending`、`/demand/publications`、`/demand/admin`、`/project/my`、`/login/entry` 均 200。回填前仅 `D5zmF3Hq` 缺部门题，回填后 4 个活跃收集单各 1 条；详情接口返回 `demandDeptlabel` / 填报人部门，`/s/D5zmF3Hq` 部门题 `disabled=true` 且含“无”选项；1024×768 真实浏览器核对详情首行「填报人部门 瑞玛电气 / 技术中心」、优先级中文选项与填报页只读部门题通过，页面错误与失败请求为 0。静态 151 个文件，`index.html` SHA256 `d6b7032a7caa51de70e74deeb64500532c07b60b6670bf676776f87167898ea2`，备份 `/data/apps/ruima-survey/backups/deptfix-20261119-pre`（含 `fm_user_form_item`/`rm_demand_form` 转储、旧 JAR 与旧静态包）；MySQL 与其他 Compose 项目未重启。
- 2026-11-19 公示归档/删除与测试表单彻底删除（前后端一起部署）：`rm_demand_publication` 新增 `archived_at/archived_by/deleted_at/deleted_by`，新增 `migration-20261119-publication-state.sql`；新增 `/demand-api/publications/{id}/archive|delete`（仅单据管理员或全局管理员），公示列表/详情/未读/导出过滤已归档、已删除和已删除收集单。后端 70 项、前端 52 项回归通过；应用镜像 `sha256:00e65ed02b9fbf071a8db53073c08343ff70ff2335bfe297b06105b581bf0578`，JAR SHA256 `866422488cd74196e7823709bced9ddb88396556a96093b1408c0bf9bed11653`，旧镜像 `ruima/survey:20261118-pre-org`（`7b40d52c…`）；app `healthy`，7 个页面均 200，迁移已执行，`/demand-api/publications` 返回 0 条、`publicationUnread=0`，归档/删除路由对虚构 ID 返回 404（路由已注册），其他容器未重启。静态 151 个文件，`index.html` SHA256 `82aeccbac98d208221b6bb2fdba6bf47449893277d97243075d94edccb72350c`，备份 `/data/apps/ruima-survey/backups/publication-state-20261119-pre`（含 `rm_demand_publication`/`rm_demand_form` 转储、旧 JAR 与旧静态包）。随后按精确 `form_key='EpA5AG0f'` 彻底删除「需求征集（测试）」：2 条需求、2 份答卷、3 个题目、2 条消息、2 条已读、2 条 ACL、1 条公示和 1 条收集配置全部清零，其他收集单计数不变；备份 `/data/apps/ruima-survey/backups/testform-purge-20261119-pre`（`42a58e40…`），报告 `reports/testform-purge-20261119.json`；回收站接口不再返回该表单。1440×900 与 1024×768 真实浏览器实测三张主表需求列 360px / 178px / 218px、无内部横向滚动，公示页为空，页面错误与失败请求为 0。
- 2026-11-19 填报者追问与详情体验（前后端一起部署）：`rm_demand` 新增 `followup_at`，新增 `POST /demand-api/requests/{id}/followup`（登录填报者本人、非匿名、收集单未删除）；追问写入 `FOLLOWUP`，进入经办人/单据管理员待办，只有正式回复清除；详情空状态与操作行右对齐上线。后端 75 项、前端 57 项回归通过；应用镜像 `sha256:9bd25ac3960d4cc1f1b7c560ebba0c91f9474114b53bc1e80e3bc5e9752417e7`，JAR SHA256 `1f2046cb203005075ed6013184499739c5b8a241e712b7466592d69565f77b0c`，旧镜像 `ruima/survey:20261118-pre-org`（`00e65ed0…`）；app `healthy`，7 个页面均 200，迁移已执行，维护账号对他人需求 `canFollowUp=false`、`followupPending=false`，虚构需求追问路由返回 403，现有 `followup_at` 全为空，其他容器未重启。静态 151 个文件，`index.html` SHA256 `8c2877095ab6ef4773c4e281bbf14f542fbe9da4f5d49a74dc0d656976f74048`，备份 `/data/apps/ruima-survey/backups/followup-20261119-pre`。合成需求线上验收：追问后本人/staff 可见 `FOLLOWUP`、`followupPending=true`、管理总表行带追问标记；正式回复后 `followup_at` 清空、`followupPending=false`、填报者未读 +1；1024/1440 浏览器完成追问提交、staff 提示、回复清除、内部备注/操作记录空状态与 5 个操作行右对齐（均为 24px 边距），页面错误与失败请求为 0；合成需求、消息和答卷已按精确 ID 清理，剩余真实需求 1 条、消息 3 条，其他数据不变。
- 2026-11-19 详情统一时间线（仅静态更新）：正式回复/进度更新/填报者追问/内部备注/操作记录合并为一条时间线，内部项标「仅内部」；回复与内部备注共用填写区并支持模式切换。仅更新 151 个静态文件，`index.html` SHA256 `9d2f6ba6fa945e9838f2585c2d0763e7fc6b342da8103b78c6b5d3692314d68e`，旧 `8c287709…`，备份 `/data/apps/ruima-survey/backups/static-20261119-120109-pre`；`/`、`/demand/home`、`/demand/admin`、`/project/my`、`/login/entry` 均 200，应用镜像与后端未变，其他容器未重启；合成需求 1024/1440 浏览器核对时间线、内部备注填写与「仅内部」标签、追问/回复、5 个操作行右对齐（24px）通过，页面错误与失败请求为 0，合成数据已清理。
- 2026-11-19 公示表单自动预填（仅静态更新）：内部公示打开时摘要预填采纳/完成说明、正文预填最近一次正式回复，审核人可修改后发布；前端 58 项回归通过。仅更新 151 个静态文件，`index.html` SHA256 `736937e4490d84ce80e7822c10294ac12fbd2b3633c8e85affd805c586b7edd8`，旧 `9d2f6ba6…`，备份 `/data/apps/ruima-survey/backups/static-20261119-121920-pre`；5 个页面均 200，应用镜像与后端未变，其他容器未重启；合成需求 1024/1440 浏览器核对公示预填、时间线、内部备注、追问/回复与操作行对齐通过，页面错误与失败请求为 0，合成数据已清理。
- 2026-11-20 需求删除、部门快照与全局排序（前后端一起部署）：`rm_demand.department` 与 `rm_demand_form.sort_no` 上线，迁移 `doc/ruima-demand-migration-20261119-demand-delete-dept-sort.sql` 已执行；2 条存量需求部门快照回填、0 空值，4 条部门题删除，5 个收集单排序初始化、0 重复/0 空值。新增 `POST /requests/{id}/delete`（清理消息、已读、公示，原答卷保留）与 `POST /admin/forms/sort`（仅全局管理员）；采纳结果拒绝待评估，正式回复选填，公示前置改为明确采纳结果。后端 79 项、前端 60 项回归通过；应用镜像 `sha256:fa76fbcebbc153905238669da070647665044d672bf7a6ab8f5465f5c4cae38e`，JAR SHA256 `bd46db6eae5d660b466caae3e11034b78e024600f6a8e88eb17c8fd37a87a441`，旧镜像 `ruima/survey:20261116`（`9bd25ac3…`）；静态 152 个文件，`index.html` SHA256 `38600e8899b09253b5018bf9b033de44c2b03b4599094b1057fd12e3974c083f`，旧 `736937e4…`；备份 `/data/apps/ruima-survey/backups/demand-state-20261120-pre`（七张表、旧 JAR/镜像/静态），报告 `reports/demand-state-deployment-20261120.json`。9 个页面均 200，app `healthy`，其他容器未重启；详情首行部门快照、旧 `demandDept` 已过滤，排序路由虚构 key 409、删除路由虚构 ID 403，首页顺序未变。合成 API 验收：PENDING 结果被拒、DEFERRED 成功、无正式回复可公示、删除级联、原答卷保留，合成需求 `de135d7b-4fdf-4519-8d36-9f4d4711961c`（`SYN-DEMAND-DE135D7B`）与答卷已清理；真实浏览器 1440 核对首页 4 个拖拽手柄、后台删除入口、详情部门/必填星号/回复选填，并从后台删除合成需求 `0623d98d-0724-46cc-9a02-568f04acd894`（`SYN-UI-0623D98D`），页面错误与失败请求为 0；线上基线 2 需求、3 答卷、7 消息、5 已读、1 公示、32 题目，无合成残留；两条真实需求保留。

- 2026-11-20 只收集与成员可见性（前后端一起部署）：`rm_demand_form.collect_only` 上线，迁移 `doc/ruima-demand-migration-20261120-collect-only.sql` 已执行；7 个收集单 `collect_only` 0 空值、0 非零。`DemandScope.pending` 增加只收集未读与全局管理员分支，`DemandAccess` 拆分 `canFill`/`visible`，`DemandWorkflow` 拒绝只收集处理写操作并返回 `collectOnly`；前端后台开关、首页标签/查看需求、待办已读重载、详情隐藏全部处理区。后端 85 项、前端 65 项回归通过；应用镜像 `sha256:9372520aea4c09e4b9465350f6556e29bbc86e6129805c5f03b4a2d205ecd022`，JAR `e6a71739a849a7bf7efd96f320dbbf81ff0dd753e8e6609c43c963f0ba7790c1`，旧镜像 `ruima/survey:20261116`（`fa76fbce…`）；静态 152 个文件，`index.html` `811532ca43f6c2435b2e69aebe6360765a4cded271243958e679ac28b7f29322`，旧 `38600e88…`；备份 `/data/apps/ruima-survey/backups/collect-only-20261120-pre`，报告 `reports/collect-only-deployment-20261120.json`。app `healthy`，9 个页面均 200，其他容器未重启。API 合成验收 `SYN-API-2AAC4DE4`：只收集表单字段、经办/管理可见但不可填、加 `can_fill` 后可填、撤权隐藏、未读待办 1 条、已读后 0 条、详情处理标志全 false、5 个处理接口 409、`collectOnly` 配置保存；1440/1024 真实浏览器 `SYN-UI-0FAA144E` 核对首页“只收集/指定人员”、后台开关、待办已读移除、后台“查看”与 1024 详情无溢出，页面错误与失败请求为 0；合成数据已清理，基线 1 需求、5 消息、4 已读、1 公示、7 收集配置、8 答卷、12 ACL，无合成残留。

- 2026-11-20 需求导出填报内容与只收集未读提示（前后端一起部署）：`DemandExport` 单收集单在 9 列清单后追加 `填报人部门`、`填报-<label>` 题目列和 `其他填报内容`；`formKey` 为空时追加 `填报内容` 文本；`DemandFormFields` 兼容 `xxxlabel`、旧键、附件和复杂题型；`DemandWorkflow.exportAnswers` 按需求 ID 分块读取答案。前端待我处理/后台总表的只收集行显示红色「未读」，打开详情标记已读后清除。后端 87 项、前端 67 项回归通过；应用镜像 `sha256:512eff2aa500a3a87a4ec939ae704065327869566566e4653bae4e253851c721`，JAR `b3d544c8f63b61b8b926df6c539bdff52580099b18bc5943b0cc6f92d0664215`，静态 152 个文件，`index.html` `4b4b080e18c4b9c93421c09710d8eb7d5b5e8a4e40c28c3d5654228e5dffe74d`，旧 `811532ca…`；备份 `/data/apps/ruima-survey/backups/export-content-20261120-pre`（旧 JAR、旧静态、需求表），静态备份 `/data/apps/ruima-survey/backups/export-content-static-20261120-pre`，静态报告 `reports/export-content-static-20261120.json`。app `healthy`，9 个页面均 200；`collect_only` 迁移列已存在，本次未改库。导出实测：`/demand-api/export/requests?scope=managed&formKey=8g3v4SkO` 表头 25 列（9 清单 + 部门 + 14 题目 + 其他），跨收集单 11 列（9 清单 + 部门 + 填报内容）；合成浏览器 `SYN-UI-C8BA0232` 核对首页标签、后台开关、待办未读/已读移除、后台未读清除、只读详情与 1024 无溢出，页面错误和失败请求为 0，合成数据已清理；基线 0 需求、0 消息、0 已读、0 公示、9 答卷、7 收集配置、12 ACL，其他容器未重启。**首次脚本在部署后用已删除的旧需求 `617a9f43…` 做详情校验返回 403，触发回滚；重建替换了同标签镜像，旧镜像 `9372520a…` 已不存在，回滚未能恢复旧镜像。新后端已健康，随后仅上传新静态完成一致部署；旧 JAR/静态在备份中，如需回退旧版需用备份 JAR/静态重建镜像与页面。** 代码尚未提交、尚未推送。

- 2026-11-20 导出答案 SQL 修复（仅后端）：MySQL 不支持 `CAST(... AS BIGINT)`，导出答案解析 SQL 改为 `CAST(d.data_id AS DECIMAL(20,0))`；H2 87 项测试通过。JAR `b0cb28090609a058db2a0a9228aab65c2719d34570833f4459fc18e790d84101`，应用镜像 `sha256:f4f18b91d9d40c56372752eb4588065a64bbebbdbf02c331f53673319d08fb32`，旧镜像 `512eff2a…` 保留为 `ruima/survey:20261120-before-export-fix`；静态不变 `4b4b080e…`；备份 `/data/apps/ruima-survey/backups/export-fix-20261120-pre`（旧 JAR/旧镜像 ID），报告 `reports/export-fix-deployment-20261120.json`。app `healthy`，9 个页面均 200；真实需求 `3de9d19d…`（`7LUUmV1A`）导出：单收集单 16 列、2 行；全部 11 列、2 行；导出接口返回 xlsx，不再出现 MySQL 语法错误。未改静态、未改库；代码尚未提交、尚未推送。

- 2026-11-20 需求导出列顺序调整（仅后端）：需求导出列顺序改为 `提报时间/收集单/填报者/填报人部门/填报题目或填报内容/其他填报内容/需求编号/需求标题/经办人/采纳结果/实施进度/回复时间`；单收集单保留逐题列，跨收集单保留 `填报内容` 文本。后端 87 项测试通过；JAR `ae1ea085e8484a8f908821da55a6bcd8f88e35fb9ad6a3bc65570170e830228c`，应用镜像 `sha256:ced5029421d5e31c891e4c5c35487739e98b72444bbc8d2c8a8f0d8f38fc6634`，旧镜像 `f4f18b91…` 保留为 `ruima/survey:20261120-before-export-order`；静态不变 `4b4b080e…`；备份 `/data/apps/ruima-survey/backups/export-order-20261120-pre`，报告 `reports/export-order-deployment-20261120.json`。app `healthy`，9 个页面均 200；当前库内 0 条需求，`导出全部` 表头 11 列顺序实测为新顺序，单收集单 16 列顺序由 H2 测试覆盖。首次部署脚本因校验变量作用域失败已自动回滚到 `f4f18b91`，修正后重试成功；未改静态、未改库。代码已提交并推送：后端 `3614203`、前端 `e4a8f41`。

- 2026-11-24 全局管理员授权（马少卿）：`ruima.demand.admin-ids` 新增本地用户 `910051`（马少卿）；配置备份 `backups/application-test.yml.20261124-025929-pre-ma-shaoqing-global-admin`（`c65adbcf…`），新配置 `d3f95d6c…`；app 重启后 `healthy`，`/`、`/demand/home`、`/demand/admin`、`/project/my`、`/login/entry` 均 200。授权已配置，本人登录核验结果未记录。
- 2026-11-25 全局管理员授权（RMAdmin）：`ruima.demand.admin-ids` 增加本地用户 `910005`（Casdoor `RMAdmin` 身份映射的“Outline Admin”），名单为 `[910051, 910005]`；配置备份 `backups/application-test.yml.20261125-035041-pre-rmadmin-global-admin`（`d3f95d6c…`），新配置 `cf96d5cf…`；app 重启后 `healthy`，5 个页面均 200；RMAdmin 登录核验全局管理员入口通过。
- 2026-11-25 权限细分与部门主管（前后端一起部署）：`rm_demand_permission` 新建并迁移 4 个存量后台管理员为 `form.manage`（missing=0）；`rm_demand_dept.leader_id` 新增，12 个部门主管为空。后端 96 项隔离测试、前端全量 77 项页面回归通过。JAR SHA256 `3595ad8f0b7968d29542d0ad054be86c65a6dd4253c11b12e4cf94f01ab92b8a`，应用镜像 `sha256:8687626d6ef5940ef67896be118dce7fc5fef1ddc1126374b10b6fee7ef31740`，旧镜像 `ced50294…` 保留为 `ruima/survey:20261125-pre-permission`；静态 152 个文件，`index.html` SHA256 `c9d70326384b843ab069b5c5d3b909bb60d60cbb1f35dd24e6965ac4941389d5`，web SHA256 `e32f26ebeac1d7b2f932ed55c9c0c52fd2cd9e470213cd41713492349d324da0`；备份 `/data/apps/ruima-survey/backups/permission-20261125-pre`（旧 JAR、镜像 ID、旧静态、12 张相关表；备份前 4 需求、7 收集配置、4 后台管理员、12 部门、117 用户部门关系、15 成员 ACL、1 部门 ACL），报告 `reports/permission-deployment-20261125.json`。app `healthy`，`/`、`/demand/home`、`/demand/forms`、`/demand/mine`、`/demand/pending`、`/demand/publications`、`/demand/manage`、`/demand/admin`、`/project/my`、`/manage/user`、`/login/entry` 均 200；维护账号 `capabilities` 的 global/permissionApi/documentAccess/formManage/org/userManage 均为 true，权限定义 3 项、授权用户 4 个，`/mange/user/page` 200，`scope=managed` 200。组织架构/用户管理当前 0 个授权，需全局管理员在“平台权限授权”补授；240 未更新。代码提交后端 `b0a01f5`、前端 `db07938`。
- 2026-11-25 平台权限补授：王浩（`910004`）、冯鑫（`910017`）在保留 `form.manage` 的基础上增加 `org`、`user.manage`，现为三项能力；马少卿（`910051`）已是全局管理员，实际拥有全部能力（其 `form.manage` 行由迁移写入，不再额外补授）；赵盛斌（`910104`）保持 `form.manage`。补授通过维护账号调用 `/demand-api/admin/permissions/{userId}` 完成，接口返回 200，权限表核对一致。
- 2026-11-25 用户管理页调整（前后端一起部署）：组织架构从单据管理/后台管理页签迁移到 `/demand/users` 用户管理页；原 `/manage/user` 页面隐藏并重定向到 `/demand/users`；平台权限矩阵收敛为单据管理、用户管理（`org`）两项，旧 `user.manage` 仅兼容保留、不在矩阵展示（王浩/冯鑫的 `user.manage` 行保留但隐藏）。后端 96 项隔离测试、前端全量 77 项页面回归通过。JAR SHA256 `78716dea0ee7c8e422b928375c6d6b0ca5e770ab81ec8cc6411624a5bdef38fe`，应用镜像 `sha256:e59fd2302cfd2be4c6bb145d0e522e5c3f2cc687c124c71499b5734f162e6e2e`，旧镜像 `8687626d…` 保留为 `ruima/survey:20261125-pre-users-page`；静态 154 个文件，`index.html` SHA256 `eb33cff78f3c7dd615f57146e1a4e9911b17e0dd19026f1b3384724d49ddd128`，web SHA256 `0208598bcf2d319cf83fd5fb92e5867efa2a827a5ff767b66eee5ac91195501b`；备份 `/data/apps/ruima-survey/backups/users-page-20261125-pre`（旧 JAR、镜像 ID、旧静态、13 张相关表；备份前权限表 8 行、4 后台管理员、12 部门、117 用户部门关系、15 成员 ACL、1 部门 ACL），报告 `reports/users-page-deployment-20261125.json`；数据库迁移已存在，本次跳过。app `healthy`，`/`、`/demand/home`、`/demand/forms`、`/demand/mine`、`/demand/pending`、`/demand/publications`、`/demand/manage`、`/demand/users`、`/demand/admin`、`/project/my`、`/manage/user`、`/login/entry` 均 200；维护账号 `capabilities` 的 global/permissionApi/documentAccess/formManage/org/userManage 均为 true，权限定义 2 项、授权用户 4 个，组织架构 2 行、旧 user.manage 2 行，`/mange/user/page` 200，`scope=managed` 200。代码提交后端 `5b3e3d8`、前端 `7cb18f0`；240 未更新。
- 2026-11-25 必填人、消息中心与部门主管审批（前后端一起部署）：迁移 `doc/ruima-demand-migration-20261125-required-round-notice.sql` 与 `doc/ruima-demand-migration-20261125-leader-approval.sql` 已执行；新增轮次/必填人列、`rm_demand_required`、`rm_demand_notice`、`rm_demand_form.requires_leader_approval` 与 `rm_demand` 审批字段。后端 115 项隔离测试、前端全量 89 项页面回归通过。JAR SHA256 `c01e62644e0fb4bf65111a5bd41620764b65ed287d42b4f31df70987a2654a4e`，应用镜像 `sha256:37ce4705c3925dc9c8efce0f654f0046ced93827ca639a71a3472f4083165449`，旧镜像 `e59fd230…` 保留为 `ruima/survey:20261125-pre-approval`；静态 156 个文件，`index.html` SHA256 `45d2ef7c981406b4d442fc46cd7fadb8e2f58a93024d3e6ad4b07ba2e818f951`，web SHA256 `6e725b0155f40358ea40f8cd39cadf8a9ececb599edfeaefd442993b426ab991`；备份 `/data/apps/ruima-survey/backups/approval-20261125-pre`（旧 JAR、镜像 ID、旧静态、17 张相关表），报告 `reports/approval-deployment-20261125.json`。app `healthy`，`/`、`/demand/home`、`/demand/forms`、`/demand/mine`、`/demand/pending`、`/demand/approvals`、`/demand/publications`、`/demand/messages`、`/demand/manage`、`/demand/users`、`/demand/admin`、`/project/my`、`/manage/user`、`/login/entry` 均 200；维护账号 `capabilities` 含 `noticeUnread/approvalPending/approver`，7 个收集配置返回 `requiresLeaderApproval/roundMode`，`/notices` 200、未登录 401，`scope=approval` 200，虚构审批 403；12 个部门主管为空、必填与消息表 0 行。真实浏览器验收（1440×900，合成部门/主管/收集单）：提交 2 条需求后主管在 `/demand/approvals` 通过 A、驳回 B，状态 `APPROVED/REJECTED`、意见与时间正确；主管收到 2 条待审批消息，填报者收到 2 条审批结果，时间线含通过与驳回记录；清理后表计数与部署前一致（4 需求、5 消息、7 已读、7 收集配置、12 部门、117 用户部门、15 ACL、104 用户、9 表单、14 答卷），合成表单/部门/用户无残留；报告 `reports/approval-acceptance-20261125.json`。代码已本地提交（后端 `6c14993`、前端 `b0dc50a`），GitHub 网络不可用未推送。
- 2026-11-25 多主管与逐级审批（前后端一起部署）：迁移 `doc/ruima-demand-migration-20261126-multi-leader-approval.sql` 已执行，新增 `rm_demand_dept_leader`、`rm_demand_form.approval_mode`、`rm_demand.approval_mode/approval_step`、`rm_demand_approval_step/approver`、`rm_demand_notice.step_no`；旧单主管回填 11 行，7 个收集配置与 4 条存量需求均为 `NONE`，步骤与候选人 0 行。后端 123 项隔离测试（部署时 122，补充多主管 CRUD 用例后 123）、前端全量 92 项页面回归通过。JAR SHA256 `9855dbd501bf52a916d026fc66c936ce8a15a21903c528375ffc7e9b90567811`，应用镜像 `sha256:cc28f767f67bf932f1a386caf336286ba2c868ad0e01837be54d90cf5bcf3e8a`，旧镜像 `37ce4705…` 保留为 `ruima/survey:20261125-pre-multi-approval`；静态 156 个文件，`index.html` SHA256 `8ed0ab2fc4662ea1168f33f9129c161a245b2c7b1e3a58e02c11e581b9bc4724`，web SHA256 `63881ffeabac1809d7ab1f2d20eec1da3fad73e93dd26653d26c24a06db0e429`；备份 `/data/apps/ruima-survey/backups/multi-approval-20261125-pre`（旧 JAR、镜像 ID、旧静态、17 张相关表），报告 `reports/multi-approval-deployment-20261125.json`。14 个页面均 200；维护账号 `capabilities` 正常，表单返回 `approvalMode/requiresLeaderApproval`，15 个部门返回 `leaderIds/leaders/leaderNames`，`/notices` 200、未登录 401，`scope=approval` 200，虚构审批 403。技术中心成员细分在部署后执行：技术中心直属 4、机械 14、电气 8、软件 3，`rm_demand_user_dept` 总数 117 不变，主管行未改动；备份 `backups/tech-split-20261125-pre`，报告 `reports/tech-split-20261125.json`。真实浏览器合成验收（根部门无主管→技术中心主管→机械两名主管；4 条需求）：机械主管或签通过 C/D，技术主管通过 C、驳回 D；A/B 通过 API 覆盖两级通过和二级驳回；通知 `APPROVAL 12/APPROVAL_RESULT 4/NEW_DEMAND 2`，步骤状态与聚合状态正确；1440×900 与 1024×768 无横向溢出，截图 `multi-approval-237-*.png`；清理后逐表计数与部署前基线一致，报告 `reports/multi-approval-acceptance-20261125.json`；240 未更新。
- 2026-11-26 消息中心导航（仅静态部署）：消息中心从「需求中心」子菜单移到首页下方顶级菜单，与首页同级；前端生产构建通过，93 项页面回归通过（新增顶级菜单顺序 1 项，1024/390）；后端、数据库、容器均未改动。静态 156 个文件，`index.html` SHA256 `d03cde0f054deb7ea05ba7b028ccbf42b1a3ce0d1c785fbcb9fbd82817d17ac6`，web SHA256 `5ce8b19d3ef70a37ba92887d4bf7fa1b83a3e139bf19c0dd9163c48dad5c2a87`；旧 `index.html` `8ed0ab2f…`；备份 `/data/apps/ruima-survey/backups/static-message-center-nav-20261126-pre`，报告 `reports/message-center-nav-20261126.json`；`/`、`/demand/home`、`/demand/messages`、`/demand/admin`、`/login/entry` 均 200；真实浏览器 1440 核对首页 → 消息中心顶级顺序、消息中心不在需求中心子菜单内且可打开。
- 2026-11-26 钉钉工作通知与待办代码先在测试环境部署；237 后续已部署，见下条。
- 2026-11-26 通知完善、轮次模型、必填 ACL 与钉钉推送已部署 237（前后端一起）：迁移 `dingtalk-push`、`round-model`、`round-backfill`、`required-acl`（定向加列并转换 `rm_demand_required` 排序规则）、`required-backfill` 全部 applied；7 个收集配置 `round_mode` 由 `NONE` 统一为 `SINGLE`，`round_start_time/round_no` 补齐，必填旧表 0 行。JAR SHA256 `3b7c643d3966940f1e1d46748cea043ae3e0ee9c4850184e4d5cea44a6fd355d`，应用镜像 `sha256:dd7f05cf22784bc152e3dbafa36c33b5f4412a4f8fd26120565ba619302d49ff`，旧镜像 `cc28f767…` 保留为 `ruima/survey:pre-notify-20261126-133852`；静态 158 个文件，`index.html` SHA256 `1d4af960a02f3de3106a332f86e79e2edd57a96f8a3949c6ce9405775fb8e77e`，web SHA256 `b3ada305f9181798b8b23977576e6c0d891498a9d3665693d7749fb5df501a9f`；15 个页面 200（含 `/demand/messages`、`/demand/dingtalk`），`capabilities` 正常，required 接口 200，DingTalk status 200 且 `enabled=false/configured=false`（237 未配置钉钉凭证，页面可打开）；数据计数 forms 7、demands 4、ACL 15、部门 ACL 1、部门 15、用户 104、用户部门 117 不变，新表 0 行。备份 `backups/notify-20261126-20261126-133852`，报告 `reports/notify-deployment-20261126-20261126-133852.json`；其他容器未重启。代码未提交、未推送。
- 2026-11-26 钉钉运行时配置：237 Compose 增加 `./runtime:/data/runtime`（compose 备份 `backups/compose.yaml.20261126-134512-pre-dingtalk`，0600），`runtime` 目录 0700、`runtime/dingtalk.json` 0600；应用重启后日志显示已加载 `/data/runtime/dingtalk.json`，`/demand/dingtalk` 200，测试连接成功（`workToken=true`、`todoToken=true`、620ms）。推送总开关已开启（`rm_demand_push_setting.enabled=true`、`event.NEW_DEMAND.work=true`）。通讯录同步增加「姓名唯一匹配」回退（`DemandDingTalkDirectory.sync`，重名标 CONFLICT）：users=100、departments=13、matched=100、pendingConfirm=1、unmatched=0、conflict=0、invalid=0；`confirm-matched` 确认 1 个，最终 mapping confirmed=100、UNMATCHED=0。石博文已创建 Casdoor `shibowen`、本地 `ac_user` 910116、加入市场部 `market`，unionId 写入 Casdoor `dingtalk`/`phone`，Outline 账号已预建并加入 `部门-市场部`、`所有人`；初始密码记录在 HAO 涉密资料「市场部」表；首次扫码未验证。王浩已绑定本地 910004。代码 JAR `70c989d977fe9b805534adaed10c3c3c11beb5b9b6a584845f331f1b4517a93f`、镜像 `sha256:4a5adcc543c0b80ef5923f5fc541a96ba688416f11c965d72177db42d1a20fee`、回退标签 `ruima/survey:pre-notify-20261126-140911`，备份 `backups/notify-20261126-20261126-140911`、报告 `reports/notify-deployment-20261126-20261126-140911.json`。待办创建人未配置，待办推送会跳过；当前未发送任何钉钉消息。密钥只保存在上述 0600 文件，未写入文档或 Git。
- 2026-11-27 登录失效跳转修复（仅静态）：`src/api/index.js` 的 401 重新登录在 `/demand` 页面改跳 `/login/entry`，并修复过期标记复位误用 `this.$store`；生产构建 158 个文件，`index.html` SHA256 `1a5a2f5ff5c9d1b2800a881893878690930562b51b4f0a200a7397b740905015`，新 `js/app.593f1573.js` SHA256 `42f95a714a65a8505a0c69d26a0a129c8648ea7324e2b1d7683959e99e67754c`。先传 JS 后换 `index.html`，传输前后 SHA256 一致；旧 `app.335a0451.js` 保留供缓存页面回退。备份 `backups/login-redirect-20261127-pre`（旧 index、旧 app、SHA256SUMS），报告 `reports/login-redirect-deployment-20261127.json`。内网 `/`、`/demand/home`、`/demand/mine`、`/demand/forms`、`/demand/admin`、`/login/entry`、`/login`、`/project/my` 与公网 `/`、`/login/entry` 均 200，线上 `app.js` 含新跳转逻辑；后端、数据库、容器未改动；真实浏览器（无效令牌打开 `/demand/mine`）确认弹窗确认后落在 `/login/entry`，跨 Casdoor 完整登录由本人操作验证（部署前已打开的旧标签页仍运行旧脚本，需刷新）。

- 2026-11-30 列配置、评审修复、三页签与经办范围（前后端一起部署）：迁移 `ruima-demand-migration-20261128-column-config.sql` applied（round/required 回填 applied，其余 skipped）；JAR `e8d20a230c8eaa9d2c14002dd5dd8dd996432e0f201ed3cd39b9a720ee3ba6ca`，应用镜像 `4a5adcc5…` → `64f31adc…`，旧镜像保留 `ruima/survey:pre-demand-20261130-003249`；静态 158 个文件、`index.html` `aebaf67b…`、web `51d33459…`；备份 `backups/demand-20261130-20261130-003249`，报告 `reports/demand-deployment-20261130-20261130-003249.json`；15 个页面 200，column-config 200；后端 154 项、前端全量 101/101；1024 三页签（未完结默认）/`scope=table`/卡片无页面错误；其他容器未重启。
- 2026-11-30 钉钉待办创建人配置：运行时 `/data/runtime/dingtalk.json` 增加 `creatorUserId=910004`、`creatorUnionId`（王浩，通讯录映射 CONFIRMED，姓名 HEX 校验 `E78E8BE6B5A9`），原文件备份 `runtime/dingtalk.json.bak-20261130-creator`（0600）；重启 `app` 后日志显示已加载运行时配置，容器 healthy，`/demand/dingtalk` 200；推送表无 `NO_CREATOR` 历史记录（SENT 9、NO_MAPPING 5、NOTICE_READ 2），未发送测试待办；其他容器未重启。
- 2026-12-04 部门新增主管对在途审批生效（仅后端）：JAR `fa9850889db19d7077ac04438822ed251899264b38e3998417f3e6cf078916c9`，应用镜像 `64f31adc…` → `sha256:13b0ed04d34f647ac6801df8e5fb6691e25bfd4cf7bf3cf111e8a21491fe4268`，旧镜像保留 `ruima/survey:pre-leader-sync-20261204-044450`；无迁移、无静态更新；备份 `backups/leader-sync-20261204-044450`，报告 `reports/leader-sync-deployment-20261204-044450.json`；6 个页面 200，未登录审批接口返回业务 `code=401`，数据计数 demands 12、部门主管 16、审批步骤 8、候选人 8 前后一致，容器 healthy，运行时 JAR SHA256 与构建产物一致。售后管理部 `service` 当前 5 条在途审批单的有效审批人为宋娇娇 910063、孙祯荣 910067（原固化仅宋娇娇）；首次部署因未登录接口按 HTTP 200 返回业务 401 的断言误判并自动回滚，修正断言后重试成功。其他容器未重启；240 未更新。
- 2026-12-04 审批驳回状态、审批记录处理人与附件上传鉴权（前后端一起部署，无迁移）：JAR `bb7297c2f27fcce1581a37d3c738a0d71c52aca5fa988f59bd024037089927f0`，应用镜像 `13b0ed04…` → `sha256:d81a3e890f0eac74764fa5949006315319c6b1801afa4c36a3ccf6cf30879e14`，旧镜像保留 `ruima/survey:pre-reject-fix-20261204-095323`；静态 158 个文件，`index.html` `0805fcb5…` → `483c3854f3cfbcfc74d2a736ea5783516c4ed7ad7586b1e7316b0001c65d5f80`；备份 `/data/apps/ruima-survey/backups/reject-fix-20261204-095323-pre`（旧 JAR、镜像 ID、compose、静态包），报告 `reports/reject-fix-deployment-20261204-095323.json`。13 个页面 200，app healthy，运行时 JAR 与构建产物一致；API 实测 demands 12、open 5、closed 7、驳回 5，5 条驳回需求全部不在未完结、全部在已完结，`scope=approval` 为 0，已完结导出返回 xlsx。真实浏览器 1440 验收 `REQ-20261202-017FDE42`：未完结不出现、已完结行与详情显示“已驳回”，审批记录显示“主管：宋娇娇、孙祯荣 或签 · 处理人：孙祯荣”，附件 `IMG20261121160742.jpg` 显示“未上传成功”；在开启直属主管审批的 `D5zmF3Hq` 填报页选择 1×1 PNG，上传请求携带 `token`、返回 200 与 `http://jnrmdq.cn:93/u/...png`，未提交表单；合成上传文件已按精确路径删除，上传目录 0 个文件。数据计数与部署前一致（demands 12、驳回 5、步骤 8、候选人 8、用户 105），其他容器未重启；代码已本地提交（后端 `fad063d`、前端 `43806a5`），未推送。
- 2026-12-04 附件缩略图、点击下载与导出附件列（前后端一起部署，无迁移）：JAR `dc63f924c4c197c3af0662dfd64dcc2270b16f24003917e1167ef10e0db373a8`，应用镜像 `d81a3e89…` → `sha256:6ae9dd3cfbfecfcc59cb92702edd2f0f35458cc34573f9ec7481e33c5bf356cb`，旧镜像保留 `ruima/survey:pre-attachment-ui-20261204-152051`；静态 157 个文件，`index.html` `483c3854…` → `e894cf6b5513ab0adc32b205e058256fae38bcbcc587b79b16e5f753b2d85f42`；备份 `/data/apps/ruima-survey/backups/attachment-ui-20261204-152051`（旧 JAR、镜像 ID、静态包），报告 `reports/attachment-ui-20261204-152051.json`。13 个页面 200，app healthy；维护账号登录、capabilities、`admin/forms`、`scope=approval`、`notices` 正常；线上 bundle 含 `attachment-thumb`；导出 xlsx 含「附件」表头；未登录附件接口返回业务 `code=403`；限流实测 `10.255.255.1` 第 121 次业务码 429、`10.255.255.2` 首次 403；数据计数一致（demands 12、forms 8、users 105、fm_user_form 10）。237 无已上传附件（`fm_user_form_data` 含 `/u/` 为 0），真实附件缩略图、下载与预览已在 240 浏览器验收及单元测试覆盖。首次部署因按 HTTP 状态判断业务码（后端业务异常统一 HTTP 200 + JSON `code`）而误判并自动回滚，修正探针后重试成功；其他容器未重启；代码已本地提交（后端 `fad063d`、前端 `43806a5`），未推送。

- 2026-12-06 单据管理员录入、批量导入与核对预览必填（前后端一起部署，无迁移）：JAR `f36c000a66b00d7904e70bdb07e4ea05b044d817aafb9fc804868ceefc5ef4cf`，应用镜像 `6ae9dd3c…` → `sha256:eb7783306e658bedc4877ad906c94c4c9a0de8ce2f92148bbca0fd8ceed3ead8`，旧镜像保留 `ruima/survey:pre-entry-20261206-005932`；静态 160 个文件，`index.html` `e894cf6b…` → `aad49fd6…`；备份 `/data/apps/ruima-survey/backups/entry-20261206-005932`，报告 `reports/entry-20261206-005932.json`。14 个页面 200，app healthy，运行时 JAR 与产物一致；维护账号能力 `global/formManage/org` 正常。录入只读冒烟（`D5zmF3Hq` 质量提升建议表）：schema 8 题（8 可录入、6 可批量），空行预览 `valid=false` 且 `missing` 为 5 个必填标签，按选项与文本补齐后 `valid=true`、`missing` 为空；模板 5,507 字节，表头与 `xl/sharedStrings.xml` 一致，`sheet1.xml` 含 `dataValidation`；填报人搜索 105 人。1024×768 真实浏览器：粘贴 2 行后 1 行“待补充”且复选框禁用、展开列出 5 条“请填写”，第 2 行“待导入”并默认勾选，确认按钮显示“确认导入（1 条）”；编辑第 2 行时“机械/电气”两项均选中；操作列按钮与相邻文本中心差 0.25px；页面错误与失败请求 0，未执行导入。数据计数前后一致（demands 13、forms 8、users 105、fm_user_form 10、fm_user_form_data 28、notices 29、publications 0、ACL 34、部门 ACL 1）。前两次尝试分别因模板表头误按 `sheet1.xml` 校验、报告字段作用域错误触发自动回滚，应用与数据均已恢复旧版，第三次成功；其他容器未重启；代码已提交并推送（后端 `a7b6209`、前端 `8155df0`）。
- 2026-12-15 需求闭环合并部署（前后端一起，服务器 UTC 记录 `2026-12-14 17:23`）：将 2026-12-10 至 2026-12-15 已在 240 验证的全部需求闭环改动发布到 237。执行第 20–24 项迁移（逐列/逐表/逐索引存在性检查，全部 applied）：`rm_demand_publication.mode` 存量 5 条全为 `FULL`；`rm_demand.department_keys` 回填后 18 条中 17 条有值（1 条无有效部门保持空）；`rm_demand_handler_history` 建表并回填 7 行，等于当前有经办人的需求数 7、无缺失；`rm_demand_push_setting` 由 2 行增至 3 行，`event.ASSIGN.work=true`（237 已配置钉钉运行时，分派事件将按新默认发送钉钉工作通知，可在 `/demand/dingtalk` 关闭）。Nginx 在通用 `/demand-api` 正则前插入简要公示 SSE location 并 `nginx -t`、reload；其他 vhost 未改。JAR SHA256 `0b1652992ea07726b617c707c3ad41fb3702f8d0d36f7866ac02153ec9eff584`（240 验证版，后端 218 项测试通过）；应用镜像 `sha256:eb778330…` → `sha256:be34dbc780acab56a46a4d055f8d59c26df42ce8ca78acd513720279d9c1ba8c`，旧镜像保留 `ruima/survey:pre-closedloop-20261214-171309`；静态 162 个文件（web 包 `ae226754…`），`index.html` `aad49fd6…` → `414944ae1327abc27640b86db69b7503384cba6f9e617d75334840476fae412d`，先非入口资源、最后原子替换 `index.html`，逐个 SHA256 校验通过。备份 `backups/closedloop-20261214-171309`（旧 JAR、旧镜像 ID、旧静态包、旧 Nginx 配置、全库 dump，0700/0600），报告 `reports/closedloop-20261214-171309.json`。验证：app healthy，运行时 JAR 哈希一致；15 个页面 200，HTTP 返回 `/` 哈希与 `414944ae…` 一致，marker 资源 `js/chunk-442d583f.15ab3c90.js` 200；`capabilities` 含 `formSort=true`；`scope=involved` 10、`pending` 10、`handled` 0、`scope=ledger` 18、公示 5、admin/forms 5；5 个已配置收集单 `column-config` 均 `title` 首列且含 `defaultLabel`；5 个收集单 `required-members` 返回 200（237 当前必填成员 0 人）；`POST /demand-api/requests/nonexistent/publication/brief` 返回业务码 401（非 404），未登录删除需求返回 401；部署前后既有业务表计数一致（demands 18、forms 8、users 105、fm_user_form 10、fm_user_form_data 38、notices 596、publications 5、acl 37、acl_dept 1、permission 9、user_dept 118、dept 15、required 0、identity 105、approval_step 11、approval_approver 14），仅 `ruima-survey-app-1` 重启，db 与其他容器未变，compose/secrets/runtime 与其他 vhost 哈希不变。生产未写入合成数据；真实账号浏览器点击、真实中文输入法与钉钉实际推送由 240 验收及单元测试覆盖，本次未在 237 人工验证。代码已提交并推送（后端 `fd05edf`、前端 `15396e2`，`origin/haoX/tduck-demand-loop`）。

## 五、外网映射与验证

1. 路由器已将公网端口 93 转发到 `192.168.1.237:18000`（TCP）。
2. 外网 `http://wanghao.yun:93` 与 `http://58.56.114.138:93` 均返回 200。
3. Casdoor 公网登录完整回调到 `http://wanghao.yun:93/auth/oidc/callback`，`ruima-admin` 登录后进入 `/demand/home`，后台管理可见 4 个活跃收集单。
4. 公网打开真实表单 `/s/EpA5AG0f`，填写标题与说明后提交成功，返回需求编号 `REQ-20261116-821E5395`；合成需求与答卷已按精确 ID 清理，未残留。
5. 当前为 HTTP 明文；后续建议补 HTTPS 证书。若运营商或浏览器拦截低端口 93，改用其他公网端口，并同时更新 `fileEnvConfig.domain`、`application-test.yml` 的 `redirect-uri/frontend-base`、Casdoor 应用回调。

## 六、维护命令

```bash
cd /data/apps/ruima-survey
sudo docker compose ps
sudo docker compose logs -f app
sudo docker compose restart app
sudo docker compose down
sudo nginx -t && sudo nginx -s reload
```

- 备份：数据库用容器内 `mysqldump` 导出，密码从受限配置读取，不写入命令历史；静态目录、JAR 与镜像标签一并归档到 `/data/apps/ruima-survey/backups/<日期-事项>-pre`，记录 SHA256。恢复前先核对备份完整性，不在未备份时执行迁移。

## 七、回退

- 回退使用 `backups/` 中的旧 JAR、镜像标签与静态包。
- 237 回退：`sudo docker compose -f /data/apps/ruima-survey/compose.yaml down`；删除 `ruima-survey.conf`；删除 UFW 18000 规则；恢复 `backups/nginx-pre` 中的 Nginx 配置并 reload；数据目录保留排查。
- 新项目为独立数据库与目录，回退不涉及其他 Compose 项目。

## 八、用户同步（默认全量创建）

- 登录流程：员工首次 Casdoor 登录时才创建本地 `ac_user` 和 `rm_demand_identity`；成员权限搜索只查本地 `ac_user`，未登录员工原本不可选。
- 2026-11-16 已执行全量同步：Casdoor 组织 `ruima` 共 104 个活跃用户，新建 100 个本地账户、保留 4 个已有账户，身份映射 104 条；成员权限选择器现在返回 104 人。
- 同步脚本：`/data/apps/ruima-survey/scripts/sync-casdoor-users.py`，幂等；再次执行返回 `created=0, skipped=104`。一次性名称修复：`repair-synced-user-names.py`（首次同步因 psql 输出按本地编码解码导致中文双编码，已修复为 UTF-8；100 个名称已校正）。
- 手动同步：`sudo /usr/bin/python3 /data/apps/ruima-survey/scripts/sync-casdoor-users.py`。
- 每日同步已安装：`/etc/cron.d/ruima-survey-user-sync`，以 root 运行，`flock` 防止重叠；主机时区为 UTC，`19:17 UTC` = 次日 `03:17 Asia/Shanghai`。日志 `/data/appdata/ruima-survey/logs/casdoor-user-sync.log`（root 0600，仅计数，无凭据）。
  ```cron
  17 19 * * * root flock -n /run/ruima-survey-user-sync.lock /usr/bin/python3 /data/apps/ruima-survey/scripts/sync-casdoor-users.py >> /data/appdata/ruima-survey/logs/casdoor-user-sync.log 2>&1
  ```
- 手工执行同一条命令已验证：`created=0, skipped=104`，104 个身份映射保持不变。
- 未登录员工首次 Casdoor 登录仍会自动创建；新员工如需提前出现在成员列表，等待每日同步或在需要时手动执行脚本。
- 同步只创建普通本地账户，不授予平台能力、单据管理员或任何收集单权限；权限仍由「平台权限授权」和「成员权限」单独配置。

## 九、未验证项

- HTTPS：当前仅 HTTP 明文，证书与跳转未配置。
- 异机备份：尚未执行；现有备份在 `/data/apps/ruima-survey/backups/`。
- 整栈恢复：未演练。
- 多人并发压测：未执行。
- 业务试点验收：未完成。
