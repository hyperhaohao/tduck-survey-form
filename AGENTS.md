# 瑞玛问卷系统后端 Agent 工作约定

本仓库负责需求征集、经办处理、采纳实施、本人回复及公示的后端扩展。**接手先核对Git状态和实际需求，以服务端权限与原功能兼容为前提完成任务。** 本文件可供独立克隆本仓库的Agent使用，不依赖父目录或聊天记录。

## 阅读目录

- [仓库与阅读入口](#仓库与阅读入口)
- [业务与产品约定](#业务与产品约定)
- [GitHub与协作流程](#github与协作流程)
- [修改与安全边界](#修改与安全边界)
- [架构与修改入口](#架构与修改入口)
- [构建与验证](#构建与验证)
- [240部署边界](#240部署边界)
- [交付与接续](#交付与接续)

## 仓库与阅读入口

- 当前仓库：[hyperhaohao/tduck-survey-form](https://github.com/hyperhaohao/tduck-survey-form/tree/haoX/tduck-demand-loop)；配套前端：[hyperhaohao/tduck-front](https://github.com/hyperhaohao/tduck-front/tree/haoX/tduck-demand-loop)。
- origin：`https://github.com/hyperhaohao/tduck-survey-form.git`；upstream：`https://github.com/TDuckCloud/tduck-survey-form.git`。
- 开始先读[需求闭环说明](doc/瑞玛需求闭环.md)，涉及部署再读[240部署说明](deploy/test240/README.md)。仓库README的上游介绍仅供来源参考，当前项目约定以本文件和瑞玛说明为准。

## 业务与产品约定

- 中文名“瑞玛问卷系统”，英文名“RUIMA Survey”；保持Vue 2 / Element UI现有视觉风格。公司红色圆标用于页头和网站图标，维护登录页左侧使用问卷图表插画，不放大圆标。
- 默认登录填写；只有收集单显式允许时才可选匿名。匿名记录不关联登录账户，查询码只在领取时提供，不能出现在URL、日志和截图中。
- 填报者、经办人、单据管理员能力取并集。平台能力为两项：单据管理（`form.manage`，含新建收集单、设计发布与 AI 协作）、用户管理（`org`，含部门、成员与部门主管；即原组织架构），由全局管理员按用户授予。全局管理员（原系统超级管理员、`ruima.demand.admin-ids`）看全部收集单；非全局管理者从「单据管理」页工作，仅看本人创建或 `can_manage` 的收集单。单据成员权限“管理”（`can_manage`）只能管理本收集单，不能新建收集单、设计发布或使用 AI。后台管理仅全局管理员可见。「用户管理」页 `/demand/users` 承载组织架构，原 `/manage/user` 页面已隐藏并重定向；旧 `user.manage` 仅兼容保留，不在权限矩阵展示。「部门主管」为 `rm_demand_dept_leader` 多值表（`rm_demand_dept.leader_id` 兼容首主管），支持多选和同级或签；当前不自动授予其他权限，用于逐级审批链解析。
- “平台权限授权”与全局配置仅全局管理员可操作；存量 `rm_demand_admin` 用户迁移为单据管理能力，用户管理（组织架构）需另行授予；撤销平台权限不自动回收各收集单的 `can_manage`。原表单后台（我的项目）入口、原表单数据、报表、回收站等仍仅全局管理员可用；拥有单据管理能力的用户通过“新建收集单/设计与发布”进入原表单设计器。表单级提交、回收、通知、分享、数据推送设置随该收集单的管理权限开放。
- 收集单可作废/恢复：作废后停止新填报并从员工入口隐藏，已有需求与处理记录保留；删除原表单仍按原回收站规则，不自动清理需求数据。单据管理员或全局管理员可删除单条需求：删除需求、消息、已读和公示，原答卷保留在原表单数据中。
- 收集单可设为“只收集”：不进入正式回复、采纳与公示；需求未读时计入待我处理，打开详情标记已读后移出待办，角标同步减少。详情隐藏全部处理区，仍可查看提交内容；`read` 与删除保留，回复/采纳/分派/追问/发布接口拒绝。
- 收集单可配置「必填人」与「本轮截止」：轮次模式为「不启用轮次」（内部 `SINGLE`，只使用整单截止时间）或 `PERIODIC`（每天/每周/每月/每季度，到期自动开下一轮）；`roundDay` 正数从周期开始、负数从周期结束倒数，历史空锚点保持原按月/季推进。必填来源统一为成员/部门 ACL 的 `required`（含下级部门）和可选的 `requireMembers` 批量规则，必填成员始终自动补 `can_fill=TRUE`（不限填报范围）。匿名提交允许但不计入必填完成；提醒按单据选择 `NONE`（不提醒）、`DEFAULT`（截止前 1 天与当天）或 `STRONG`（每日），本期站内并按配置推送钉钉。旧 `rm_demand_required` 与 `/required-members` 保留兼容双写。
- 站内消息中心：`rm_demand_notice` 记录 `PUBLICATION/NEW_DEMAND/REPLY/RESULT/ASSIGN/FOLLOWUP/REQUIRED/APPROVAL/APPROVAL_RESULT` 事件；发布公示按可见范围扇出并排除操作人，回复/结果通知填报者，分派通知经办人，追问通知经办人与管理员，新需求通知单据管理员（提交人是唯一管理员时也通知本人），正文含单据、填报人、部门与时间；`/notices` 提供列表、单条已读与全部已读，`capabilities` 增加 `noticeUnread`。打开需求/公示详情时同步清除对应消息未读；钉钉工作通知/待办见 `doc/瑞玛钉钉推送方案.md`，应用凭证由全局管理员在 `/demand/dingtalk` 配置页维护。
- 审批方式：`rm_demand_form.approval_mode`（`NONE/DIRECT/HIERARCHY`，默认 `NONE`）；提交时 `DemandApproval` 固化步骤、部门与候选人快照，同级或签，逐级从填报人部门到所有上级并跳过无主管部门；当前级有效审批人=固化候选人 ∪ 该步骤部门当前在职主管（排除填报人），新增主管对在途当前级即时生效、原主管保留；聚合 `PENDING` 保持到最后一层通过，中间级不进入普通待办；任一级驳回终止并通知填报人；整链无主管直接进入处理。审批中/驳回时分派/采纳/回复/追问/公示接口返回 409；开启审批时自动关闭匿名。`requires_leader_approval` 与 `leader_id` 保留兼容双写。驳回后需求归入已完结（`status=closed`），不计入未完结与待办汇总；采纳结果筛选中 `APPROVAL_REJECTED` 与 `PENDING` 互斥，列表/详情/导出的采纳结果显示“已驳回”。审批记录对已处理步骤在固化候选人后补充实际处理人（按 `userId` 去重），“主管”可显示提交时未选中的后续新增主管，多人时前端标“或签”。
- 提交附件校验：`DemandSubmission.before` 调用 `DemandFormFields.brokenAttachments` 递归扫描 `upload`/`image_upload` 字段，发现只有 `name`、没有有效 `url` 的文件时返回业务码 409「附件未上传成功，请重新上传：…」，阻止坏附件写入答卷；前端 `submitForm` 对需求收集单同样在调用接口前拦截。历史坏附件仍按原样展示“未上传成功”，不做数据修复。
- 收集单首页可见范围跟随填报与成员权限：`LOGIN` 对所有登录用户可见可填；`SELECTED` 对 `can_fill`、`can_handle`、`can_manage` 任一成员可见，但只有 `can_fill` 能填报；非填报成员卡片显示“查看需求”，进入待我处理或获授权总表。
- 需求导出：保留清单列；单收集单按题目追加 `填报-<label>` 列、`填报人部门` 和 `其他填报内容`；跨收集单追加 `填报内容` 文本；内容之后、需求编号之前固定新增「附件」列，逐行列出全部附件“文件名（下载地址）”，坏附件标“未上传成功”；答案只从当前 scope 行批量读取原答卷，选择类显示 `xxxlabel`，旧题键进入其他填报内容；公示导出保持审核快照。
- 公示由全局管理员或该收集单的单据管理员审核后发布快照，公示前必须已有明确采纳结果（采纳/暂缓/不采纳），正式回复为选填，内部备注和草稿不能替代，私有处理进展不自动覆盖已发布内容；“不公示”记录 `publication_skipped` 并移出待办，之后可重新发布。本人数据、内部备注和附件均按实际权限隔离。登录填报者可在详情中追问本人非匿名需求，追问后需求重新进入经办人/单据管理员待办，只有新的正式回复才清除；匿名需求暂不支持在线追问。首页收集单由全局管理员拖动保存全局顺序，所有用户按该顺序看到；新建收集单默认最前，需求收集页不启用拖动。
- 保留首页可见收集单、我的需求、待我处理、需求公示、后台管理；保留侧栏收缩、手机抽屉和未读数量角标。
- 用户界面只显示“登录”；统一登录的技术配置仅出现在运维与代码说明中。

## GitHub与协作流程

- 开发分支固定为 `haoX/tduck-demand-loop`；`origin`为hyperhaohao的用户Fork，`upstream`为TDuckCloud原项目，只作为来源。
- 接手先检查分支、工作区和远端差异；保留他人修改，前后端分别提交、分别推送。只暂存本任务明确修改的文件。
- 不执行强制推送、硬重置、覆盖远端或自动合并主分支；不向上游发布。远端领先或有冲突时先分析合并范围，不能用本地版本覆盖。
- 推送及部署按当前会话的任务授权执行；本说明不授予其他系统的永久管理权限，也不要求对已经授权的步骤重复确认。
- 推送后读回远端分支和文件，交付仓库、分支、提交号及测试结果。提交成功、远端同步、部署成功分别报告。
- 无认证或网络不可用时完成可做的本地工作，明确报告未推送及原因；不能虚构GitHub成功。

```bash
git status --short
git branch --show-current
git remote -v
git fetch origin
git rev-list --left-right --count HEAD...origin/haoX/tduck-demand-loop
```

## 修改与安全边界

- 以最小必要修改完成任务，先读相关实现再编辑，保留原功能；避免无关重构、批量格式化、自动升级依赖或修改锁文件。
- 保留内部依赖名、Java包名、接口路径及开源许可证和版权来源；产品品牌替换不等于技术标识整体重命名。
- 原答卷为正文正本，扩展表保存处理信息；不通过测试脚本覆盖真实问卷内容、员工或权限。
- 密钥、密码、令牌、查询码和认证输入不进入Git、普通文档、聊天、日志、截图或临时明文文件；使用运行配置或环境注入，不输出完整配置或认证响应。
- 不提交node_modules、dist、target、测试认证状态、构建日志、私有配置或本机工具。真实环境测试需标识合成记录，按确切ID清理自己创建的数据。
- 文档使用中文、一个一级标题、最多三级标题、代码围栏注明语言；先写结论。规则和行为变更同步相关说明，历史实测保留日期。

## 架构与修改入口

- Java 8、Spring Boot 2.7.8、Maven多模块、MyBatis Plus/MySQL；当前运行实例使用EHCache，不因旧文档默认新增Redis。
- 扩展入口为 `tduck-api/src/main/java/com/tduck/cloud/api/demand/`：DemandForms收集单、DemandAccess权限、DemandPermissions平台能力、DemandScope列表与待办口径、DemandSubmission提交关联、DemandWorkflow处理、DemandExport导出、DemandGuard管理约束、DemandDepartments部门目录/成员名册/多主管、DemandFormFields填报人部门快照与提交附件校验、DemandFileGuard附件保护、OidcController/OidcIdentityService登录；本轮新增 DemandRounds轮次推进、DemandRequired必填人、DemandNotices站内消息、DemandReminderJob每日提醒、DemandApproval三模式与逐级审批、DemandDingTalkProperties/Client/Directory、DemandPush/PushSettings、DemandDingTalkController。
- 只收集与成员可见性：`rm_demand_form.collect_only`；`DemandScope.pending` 分为普通未办结、只收集未读、追问，全局管理员跨 ACL 看待办；`DemandAccess.canFill` 是唯一填报闸门，`visible` 仅决定列表可见；`DemandWorkflow.requireWorkflow` 拒绝只收集的处理写操作，详情/列表返回 `collectOnly`。
- AI 建表与设计器协作在 `tduck-ai`：`AiController`（`/ai/status`、`/ai/gen-form-chat/stream`、旧 GET 兼容）、`AiConfiguration` 从 `sys_env_config.deepSeekEnvConfig` 构建普通/深入思考服务、`AiHistoryBuilder` 裁剪多轮历史并注入当前表单/方案、`AiStreamParser` 解析 `content`/`reasoning_content`。流式接口支持 `mode=create/revise`、`stage=clarify/plan/generate` 与 `planJson`；提示词为 `form-prompt-clarify.md`、`form-prompt-plan.md`、`form-prompt-deepseek.md`、`form-prompt-revise.md`。配置、模型、权限、配图与排障见 `doc/AI建表与协作说明.md`；Nginx 的 `/ai/` location 必须关闭缓冲并放宽读超时。
- `/demand-api/*`为业务接口，`/demand/*`为前端页面；原提交接口与需求索引应保持同一事务，处理与分派保留版本校验、行锁及冲突拒绝。批量操作由前端逐条调用单条接口，不新增服务端批量事务。
- 新增表定义见 `doc/ruima-demand-schema.sql`；仅首次初始化执行一次，后续使用增量迁移。单据管理员与不公示升级使用 `doc/migration-20261114-form-manager.sql`，只执行一次。部门快照、收集单排序与部门题移除使用 `doc/ruima-demand-migration-20261119-demand-delete-dept-sort.sql`，只执行一次；旧的 `doc/migration-20261119-dept-field.sql` 已被该迁移取代，新环境不再执行。只收集模式使用 `doc/ruima-demand-migration-20261120-collect-only.sql`，只新增 `rm_demand_form.collect_only`。公示归档/删除状态使用 `doc/ruima-demand-migration-20261119-publication-state.sql`，只新增 `rm_demand_publication` 列。平台能力细分使用 `doc/ruima-demand-migration-20261125-capability.sql`，新建 `rm_demand_permission` 并迁移存量后台管理员；部门主管标识使用 `doc/ruima-demand-migration-20261125-dept-leader.sql`，只新增 `rm_demand_dept.leader_id`；必填人与消息中心使用 `doc/ruima-demand-migration-20261125-required-round-notice.sql`，新增轮次列、`rm_demand_required` 与 `rm_demand_notice`；部门主管审批使用 `doc/ruima-demand-migration-20261125-leader-approval.sql`，只新增审批字段；多主管与逐级审批使用 `doc/ruima-demand-migration-20261126-multi-leader-approval.sql`，新增多主管表、审批模式、步骤/候选人表与通知级别并回填旧主管。不得向已有业务库重导会删表的官方初始化SQL，不重复执行独立索引创建语句。
- 功能开关为 `ruima.demand.enabled`。存在私有数据时不能通过直接关开关并开放旧静态附件路径回退。
- 登录保留授权码、PKCE、签名、issuer、audience、nonce、组织及禁用状态校验，使用issuer与subject映射身份，不通过邮箱/姓名合并或信任上游声明直接授予管理员。
- 私有附件通过需求授权下载接口读取，保留旧静态路径绕过防护。新接口不能只依靠前端菜单隐藏保护。`DemandRateLimit` 对匿名查询与附件下载限速：认证用户按 `userId`、匿名按 Nginx 写入的 `X-Real-IP` 分桶（不能直接用 `remoteAddr`，反代后均为回环地址），查询 30 次/分钟、附件 120 次/分钟。

## 构建与验证

在本仓库根目录运行，先确认 `java -version` 与 `mvn -version` 使用Java 8。完整本地工作区的父目录.tools可能有JDK和Maven；独立克隆时自行配置等效工具，不依赖该目录。

```bash
mvn -B -pl tduck-api -am test
mvn -B -pl tduck-api -am package
```

- 产物：`tduck-api/target/tduck-api.jar`。外部配置示例为 `tduck-api/src/main/resources/application-demand.example.yml`；真实运行配置必须留在忽略文件或服务器受限目录。
- 测试覆盖：DemandWorkflowTest和OidcIdentityServiceTest使用隔离H2及合成登录服务。按变更覆盖越权、匿名、经办结果、备注隔离、公示快照、角标、冲突及附件；本轮另覆盖需求删除级联、部门快照与旧键过滤、采纳结果拒绝待评估、无正式回复可公示、全局排序与新建收集单置顶；本轮新增只收集待办已读清零、拒绝处理写操作、详情 flags、配置/列表、SELECTED 成员可见与填报闸门、全局管理员待办、坏附件提交拒绝。只运行必要检查，不使用真实库当单元测试库。
- 2026-11-14 单据管理员、导出与批量改造：后端25项隔离测试通过；已部署240并完成数据库增量迁移，线上接口冒烟通过，合成数据已清理；尚未推送 GitHub。历史基线：2026-11-13后端18项隔离测试、240真实API16项及员工本人登录通过；2026-11-14品牌页面另有10项隔离和10项真实浏览器检查。不是本次文档修改重新执行的结果。
- 2026-11-14 公示前置正式回复：手工发布与自动发布入口统一要求已有 `REPLY`，新增1项隔离测试；`mvn -B -pl tduck-api -am test` 26项通过（DemandWorkflowTest 22、OidcIdentityServiceTest 4）。尚未部署、尚未推送。
- 2026-11-14 后台管理员分级：`rm_demand_admin` 仅获后台入口与建单能力，后台列表/总表/汇总/导出按本人创建或 `can_manage` 过滤；`/admin/roles` 仍仅全局管理员，原表单数据/报表/回收站仍仅全局管理员。后端 29 项隔离测试、240真实浏览器4项通过（DemandWorkflowTest 25、OidcIdentityServiceTest 4）；已部署240（应用镜像 `sha256:b6bf2581c2e19a6b398a0deccea16ee2a2a9b9379d545221c490dc73fd9c1059`），无数据库变更；尚未推送 GitHub。
- 2026-11-15 AI 建表修复与设计器协作：修复无配置时 NPE 与静默失败，模型默认迁移到 `deepseek-v4-flash`/`deepseek-v4-pro`，新增状态接口、POST 流式会话、深入思考、历史裁剪、错误分类与管理员权限；后端 51 项隔离测试通过。已部署 240（应用镜像 `sha256:8c59736095ae1f4b7a3a7719a408fa69c1cfab0f0fecf8fe62b5639e2d05305e`，Nginx 新增 `/ai/` 无缓冲 location），配置前验证通过；尚未推送 GitHub。
- 2026-11-15 方案模式与右侧平铺补充：流式接口新增 `stage=clarify/plan/generate` 与 `planJson`，新增澄清/方案提示词；设计器改为右侧可拖拽平铺。后端 52 项隔离测试通过（原有 29 + AI 23）。已再次部署 240（应用镜像 `sha256:023c3c601808a14d0be8e58e8723ca228b60ec24dc1f1ca53b9413279ace9b08`，JAR `b3c132ce…`），1024×768 真实浏览器核对平铺、拖拽、方案模式与配置页通过；真实 Key 联调通过（测试连接 453ms、创建流程 5 题、设计器合成表单方案/生成/应用成功且未改题目保留 ID、合成数据清零）；网关无独立 Pro/Reasoner，深入思考同模型并展示 `reasoning_content`；方案卡滚动修复静态 `index.html` `4fd3cbca…`。尚未推送 GitHub。详见 `doc/AI建表与协作说明.md`。
- 2026-11-15 最高管理员绑定：仅向 240 的 `rm_demand_identity` 插入 Casdoor `ruima-admin`（`f3ce4605-…`）→ 本地 `ac_user.id=1` 一条映射，未改代码、未重建镜像、未重启容器；插入 1 行并复核，其余身份映射不变。真实登录后的管理员能力待用户核验，尚未推送 GitHub。
- 2026-11-16 ruima-admin 密码重置：经 Casdoor 管理接口更新 Casdoor 库中密码（bcrypt），旧密码校验通过；新密码明文仅存 240 的 `secrets/ruima-admin-account.json`（root 0600）。该账号亦用于 OpenViking，其他系统需同步更新。尚未推送 GitHub。
- 2026-11-16 收集单作废与表单级通知权限：`DemandGuard` 放行后台管理员的 `/user/form/wx/`；新增 `rm_demand_form.voided` 与 `/demand-api/admin/forms/{key}/void`，作废后停止新填报、从员工入口隐藏、已有需求保留且可恢复。后端 53 项、前端 34 项回归通过；已部署 240（应用镜像 `sha256:734380e3…`，JAR `9ff0256d…`，最终 `index.html` `5ec77ce0…`），1024×768 真实浏览器核对作废/已作废/恢复通过，合成数据清零，AI 状态仍已就绪；首次部署因验收清理脚本表名错误自动回滚，修正后重试成功。尚未推送 GitHub。
- 2026-11-16 超级管理员删除与全局回收站：新增 `/demand-api/admin/forms/deleted`、`/{key}/delete`、`/{key}/restore`、`/{key}/purge`，删除为逻辑删除并保留需求、答卷与附件；彻底删除仅限零需求表单；`rm_demand_form` 新增 `voided_by/voided_at/deleted_by/deleted_at`。后端 54 项、前端 36 项回归通过；已部署 240（应用镜像 `sha256:13a0f3c6…`，JAR `5f86c82e…`，`index.html` `7190d6b8…`），真实接口与 1024×768 浏览器删除/恢复/彻底删除验证通过，合成数据清零；尚未推送 GitHub。
- 2026-11-16 237 新环境部署：在 `ai-server` 新建 `ruima-survey` Compose（app `127.0.0.1:18001`、MySQL 内部、Nginx `18000`、UFW 放行 18000），迁移 240 的 6 个表单、2 条需求、3 份答卷与 AI 配置；Casdoor 新建 `app-ruima-survey-237`（公网 `http://wanghao.yun:93` + 内网回调）；内网真实 Casdoor 登录、AI 测试 743ms、删除/回收站合成验证通过，其他 8 个 Compose 项目未重启；外网 `http://wanghao.yun:93` 登录与真实表单提交验证通过，240 保留；已全量同步 Casdoor 104 个用户（100 新建、4 已有、104 身份映射），成员选择器 104；同步脚本已上传，日更 cron 已安装（19:17 UTC）。尚未推送 GitHub。详见 `deploy/237/README.md`。
- 2026-11-18 部门成员名册：新增只读 `GET /demand-api/admin/departments/members`，按有效部门返回 `{userId,name,deptKey}`，未归属或仅归属停用部门的成员返回一条 `deptKey=null`；后端 67 项隔离测试、前端 44 项回归通过；已前后端一起部署 237（应用镜像 `sha256:f295d41f…`，JAR `0e96521f…`，旧 JAR 备份 `application.jar.20261117`，旧镜像标签 `ruima/survey:20261118-pre-tree`，静态 `index.html` `2e37daf8…`），新接口未登录返回 401、虚构路径 404，其他容器未重启；尚未推送 GitHub。
- 2026-11-18 组织架构与填报人部门：新增部门/成员 CRUD、`PUT /admin/users/{userId}/departments`、`POST /admin/forms/{key}/dept-field`；`DemandFormFields` 在填写详情注入部门题并锁定，提交前用服务端部门覆盖；后端 69 项、前端 48 项回归通过；已部署 237（应用镜像 `sha256:8cbcef3a…`，JAR `dfcebb9a…`，旧 JAR 备份 `application.jar.20261118-pre-org`，旧镜像 `ruima/survey:20261118-pre-org`，静态 `index.html` `93b6b12f…`），无数据库结构变更，其他容器未重启；尚未推送 GitHub。
- 2026-11-19 需求详情标签与部门题补题：详情按表单字段顺序显示中文标签，选择类字段只显示 `xxxlabel` 显示值；`DemandFormFields.persistDepartmentField` 在首次填写与新建收集单时落库补题，`DemandWorkflow.detail` 对未落库题目补充标签；新增 `doc/migration-20261119-dept-field.sql` 回填存量收集单。后端 69 项、前端 49 项回归通过；已部署 237（应用镜像 `sha256:7b40d52c…`，JAR `662c700c…`，静态 151 个文件，`index.html` `d6b7032a…`，备份 `deptfix-20261119-pre`），回填仅 `D5zmF3Hq`，4 个活跃收集单各 1 条部门题，详情与 `/s/D5zmF3Hq` 1024×768 真实浏览器核对通过；尚未推送 GitHub。
- 2026-11-19 公示归档/删除与测试表单清理：`rm_demand_publication` 新增 `archived_at/archived_by/deleted_at/deleted_by`；新增 `POST /demand-api/publications/{id}/archive|delete`，仅 `requireManage`（单据管理员或全局管理员）；公示列表/详情/未读/导出排除已归档、已删除和已删除收集单；`DemandScope.pending` 仅把未删除的已发布公示视为已公示。后端 70 项、前端 52 项回归通过；已部署 237（应用镜像 `sha256:00e65ed0…`，JAR `86642248…`，静态 151 个文件，`index.html` `82aeccba…`，备份 `publication-state-20261119-pre`），迁移已执行，公示列表与未读为 0，归档/删除路由冒烟 404，1440/1024 真实浏览器列宽与无溢出核对通过；同日按精确 ID 彻底删除 `EpA5AG0f`「需求征集（测试）」的 2 条需求、2 份答卷、2 条消息、2 条已读、2 条 ACL 和 1 条公示，其他收集单计数不变，备份 `testform-purge-20261119-pre`（`42a58e40…`），回收站不再显示该表单；尚未推送 GitHub。
- 2026-11-19 填报者追问：`rm_demand` 新增 `followup_at`，新增 `POST /demand-api/requests/{id}/followup`（仅登录的填报者本人、非匿名、收集单未删除）；写入 `FOLLOWUP` 消息，`DemandScope.pending` 增加“未答复追问”分支（不受办结/公示/跳过限制），只有 `REPLY` 清除 `followup_at`，`NOTE`/`EVENT`/`DRAFT` 不清除；`summary` 的 pending 列按 scope 区分。后端 75 项、前端 57 项回归通过；已部署 237（应用镜像 `sha256:9bd25ac3…`，JAR `1f2046cb…`，静态 151 个文件，`index.html` `8c287709…`，备份 `followup-20261119-pre`），迁移已执行，真实接口与 1024/1440 浏览器追问/回复/空状态/按钮对齐通过，合成数据已清理；尚未推送 GitHub。
- 2026-11-19 需求删除、部门快照、结果必填与全局排序：新增 `POST /requests/{id}/delete`（清理消息、已读、公示，原答卷保留）；移除填报人部门题目并改为 `rm_demand.department` 提交快照，详情固定显示；`outcome` 拒绝待评估，采纳结果/说明及条件进度、完成说明显示必填星号，正式回复改为选填，公示前置由“正式回复”改为“明确采纳结果”；`rm_demand_form.sort_no` 与 `POST /admin/forms/sort` 支持全局管理员首页全局排序，新建收集单默认最前。后端 79 项（DemandWorkflowTest 52）、前端 60 项回归通过，生产构建通过；已部署 237（迁移已执行，JAR `bd46db6e…`，镜像 `sha256:fa76fbce…`，静态 152 个文件，`index.html` `38600e88…`，备份 `demand-state-20261120-pre`），真实浏览器验收通过，合成数据已清理；已推送 GitHub。
- 2026-11-20 只收集与成员可见性：新增 `rm_demand_form.collect_only` 与 `doc/ruima-demand-migration-20261120-collect-only.sql`；`DemandScope.pending` 增加只收集未读与全局管理员分支，`DemandAccess` 拆分 `canFill`/`visible`，`DemandWorkflow` 拒绝只收集处理写操作并返回 `collectOnly`；前端后台开关、首页标签/查看需求、待办已读重载、详情隐藏全部处理区。后端 85 项（DemandWorkflowTest 58、Oidc 4）、前端 65 项回归通过，生产构建通过；已部署 237（迁移已执行，7 个收集单 `collect_only` 0 空值、0 非零，JAR `e6a71739…`，镜像 `sha256:9372520a…`，静态 152 个文件，`index.html` `811532ca…`，备份 `collect-only-20261120-pre`，报告 `reports/collect-only-deployment-20261120.json`），API `SYN-API-2AAC4DE4` 与 1440/1024 浏览器 `SYN-UI-0FAA144E` 验收通过，合成数据已清理；已推送 GitHub。
- 2026-11-20 需求导出填报内容与只收集未读提示：`DemandExport` 单收集单追加 `填报-<label>`、`填报人部门`、`其他填报内容`，跨收集单追加 `填报内容` 文本；导出列顺序为提报时间/收集单/填报者→填报内容→需求编号/标题/经办人/结果/进度/回复时间；`DemandFormFields` 兼容 `xxxlabel`、旧键、附件和复杂题型；`DemandWorkflow.exportAnswers` 按需求 ID 分块读取原答卷；前端待办/后台总表只收集行显示未读，读后清除。后端 87 项、前端 67 项通过；已部署 237（最终导出顺序镜像 `sha256:ced50294…`、JAR `ae1ea085…`、静态 152 个文件、`index.html` `4b4b080e…`、备份 `export-order-20261120-pre`），`导出全部` 11 列表头顺序实测通过；MySQL 导出答案 SQL 已改为 `DECIMAL(20,0)`；旧镜像 `f4f18b91` 保留为 `ruima/survey:20261120-before-export-order`；已推送 GitHub（后端 `3614203`）。
- 2026-11-25 平台权限细分与部门主管：新增 `rm_demand_permission` 与 `rm_demand_dept.leader_id`；`DemandPermissions` 前端展示单据管理、用户管理（`org`，原组织架构）两项，`user.manage` 仅兼容保留不展示；`DemandAccess.documentManager` 支持 `form.manage`、`org` 或任一 `can_manage` 进入单据管理页；`/demand/admin` 仅全局管理员；成员、收集配置与收集单生命周期按单据管理权放行；`/demand/users` 用户管理页承载组织架构，原 `/manage/user/**` 页面隐藏并重定向，接口保留 `user.manage` 校验且忽略更新中的密码字段；`AuthorizationInterceptor` 将 `/mange/user/**` 交由控制器按能力校验。后端 96 项隔离测试通过（DemandWorkflowTest 69、Oidc 4、AI 23）。已提交并推送（`b0a01f5`）；已部署 237（镜像 `8687626d…`、JAR `3595ad8f…`、静态 152 个文件、`index.html` `c9d70326…`；4 个存量后台管理员迁移 `form.manage`，组织架构/用户管理 0；备份 `backups/permission-20261125-pre`，报告 `reports/permission-deployment-20261125.json`）；240 未更新。
- 2026-11-25 用户管理页调整（第二次部署）：组织架构迁移到 `/demand/users`，原 `/manage/user` 隐藏并重定向；权限矩阵收敛为 2 项，旧 `user.manage` 隐藏。后端 96 项、前端 77 项回归通过；JAR `78716d…`、镜像 `sha256:e59fd230…`、静态 154 个文件、`index.html` `eb33cf…`；旧镜像 `8687626d…` 保留为 `ruima/survey:20261125-pre-users-page`；备份 `backups/users-page-20261125-pre`，报告 `reports/users-page-deployment-20261125.json`；数据库迁移跳过；权限定义 2 项、授权用户 4 个、org 2 行、旧 user.manage 2 行；代码提交后端 `5b3e3d8`、前端 `7cb18f0`；240 未更新。
- 2026-11-25 必填人与消息中心：新增 `DemandRounds`、`DemandRequired`、`DemandNotices`、`DemandReminderJob`，收集配置增加轮次/提醒/必填开关，新增 `/notices` 列表与已读、`/admin/forms/{key}/required-members`、`/admin/forms/{key}/round/next`；`@EnableScheduling` 与 `ruima.demand.reminder-cron/zone/reminder-enabled` 配置。后端 108 项隔离测试通过（DemandWorkflowTest 81、Oidc 4、AI 23）；迁移 `doc/ruima-demand-migration-20261125-required-round-notice.sql` 尚未执行；尚未部署、尚未推送。
- 2026-11-25 部门主管审批：新增 `DemandApproval`、`rm_demand_form.requires_leader_approval`、`rm_demand` 审批字段、`scope=approval`、`POST /requests/{id}/approval`、处理门禁与 `APPROVAL/APPROVAL_RESULT` 消息。后端 115 项隔离测试通过（DemandWorkflowTest 88、Oidc 4、AI 23）；迁移 `doc/ruima-demand-migration-20261125-leader-approval.sql` 已执行；已部署 237，真实浏览器验收通过（合成主管通过/驳回、消息与时间线、清理一致）；代码本地提交 `6c14993`，GitHub 网络不可用未推送。
- 2026-11-25 多主管与逐级审批：新增 `rm_demand_dept_leader`、`approval_mode`、步骤/候选人表与通知级别；支持 NONE/DIRECT/HIERARCHY、或签、逐级跳过、自审批排除、多部门起点、提交固化和聚合 PENDING；用户管理多选主管，收集配置三模式，待我审批当前级，详情审批记录。后端 123 项隔离测试通过（DemandWorkflowTest 96、Oidc 4、AI 23）；前端生产构建通过、92 项页面回归通过；237 部署与三级合成验收通过，技术中心成员细分为直属 4/机械 14/电气 8/软件 3。
- 2026-11-26 消息中心导航与钉钉推送规划：消息中心移到首页下方顶级菜单；前端 93 项页面回归通过，已部署 237 静态（156 个文件，`index.html` `d03cde0f…`，备份 `backups/static-message-center-nav-20261126-pre`），后端未改。钉钉推送方案见 `doc/瑞玛钉钉推送方案.md`；只读核对邮箱 101/104、手机号 0、237 出口 200。钉钉代码随后完成并在 240 部署（见下一条）。
- 2026-11-26 钉钉工作通知与待办：新增 `DemandDingTalkProperties/Client/Directory/Push/PushSettings/DemandDingTalkConfig/DemandDingTalkController`，`DemandNotices` 发布事件、`DemandPush` outbox 派发；审批步骤完成和必填提交完成待办，删除时取消；迁移 `doc/ruima-demand-migration-20261126-dingtalk-push.sql`。新增独立配置页 `/demand/dingtalk`，AppKey/AppSecret/AgentId/链接基址和部署总开关由全局管理员维护，写入服务器 `/data/runtime/dingtalk.json`（0600，容器只挂载该目录）；接口不回显 AppSecret；待办创建人可从已确认映射中选择。后端 133 项（DemandPushTest 10）、前端 94 项回归通过；同日修复测试发送部分成功、同步冲突写 user_id、旧映射派发、FAILED/SENDING 待办遗漏；240 新构建已部署（JAR `cb457116…`、镜像 `0fc5bb37…`、`index.html` `e43a8a75…`），测试发送、通讯录同步、审批和待填报待办闭环已验证；237 未迁移。
- 2026-11-28 列表三页签与按单据列配置：`rm_demand_form.column_config`（迁移 `doc/ruima-demand-migration-20261128-column-config.sql`）保存每个收集单的显示列；新增 `DemandColumnConfig`、`/admin/forms/{key}/column-config` 读写接口（创建人/单据管理员/全局管理员），`DemandWorkflow.list/exportRows` 按配置批量读取答卷并返回 `fieldValues`，`decorate` 输出 `departmentText`；`/requests`、`/export/requests` 增加 `status=all|open|closed`（已完结=进度完成或采纳结果为不采纳）。后端 111 项隔离测试通过（DemandWorkflowTest）。已部署 240（`columnConfig` 迁移 applied，其余跳过；13 个页面 200；管理员能力与 `/admin/forms/{key}/column-config` 冒烟通过；备份 `backups/column-config-20261128-140818`，回退标签 `ruima/survey-test:pre-20261128-140818`）；尚未推送。
- 2026-11-29 评审修复与 240 部署：ROW_SELECT 增 `d.department,d.anonymous` 使 `departmentText` 有值；`exportRows` 不再调用 `applyColumnValues`，导出只读一次答卷；员工端列配置改读 `/demand-api/forms/{key}` 的 `columnConfig`；状态页签仅下钻后显示并位于标题与工具栏之间，进入收集单后隐藏顶部范围切换；后台恢复「填报人部门」列；设计器仅离开 `/project/form` 时兜底保存，发布前轮询 `updateTime` 确认落库；构建加载器增加替换命中断言。后端 152 项通过（DemandWorkflowTest 112）。已部署 240：JAR `ddd33a07…`、镜像 `sha256:f9cdc55e…`、`index.html` `161ee715…`（首次 `10f33c5c…`，补充静态 `static-hide-scope-20261129-230124`）；回退标签 `ruima/survey-test:pre-20261129-224002`，备份/报告 `review-fix-20261129-224002`；13 个页面、`status`/`departmentText`/info 列配置/导出与 1024 浏览器页签位置通过；尚未推送，237 未更新。
- 2026-11-29 待我处理与获授权总表合并：`/requests`、`/export/requests` 增加 `pendingOnly`，在 `scope=table` 上复用 `DemandScope.pending`，与 `scope=pending` 结果一致；待办页改为统一下钻页签「待我处理/未完结/已完结/全部」，默认待我处理；卡片汇总改用 `scope=table`（需求总数/待办数）；待办列继续跟随收集单配置；`scope=pending` 保留兼容。后端 153 项通过（DemandWorkflowTest 113）。已部署 240：JAR `8ea6967c…`、镜像 `sha256:791221fb…`、`index.html` `0ebe2977…`；回退标签 `ruima/survey-test:pre-20261129-232337`，备份/报告 `merge-tabs-20261129-232337`；`pendingOnly` 与 `pending` 11=11、导出 xlsx、1024 页签顺序/默认/列配置通过；尚未推送，237 未更新。
- 2026-11-29 经办人仅待办、总表限管理员：`scope=table` 非全局仅允许创建人（`f.user_id`）或单据管理员（`canManage`），经办人 table 列表/汇总/导出为空；`DemandAccess.table` 保留详情、元数据与附件，不影响经办人处理分派需求；撤销上一轮 `pendingOnly`，待办页签改用 `scope=pending`。后端 153 项通过（DemandWorkflowTest 113）。已部署 240：JAR `a3a5c5ec…`、镜像 `sha256:ca8ae36e…`、`index.html` `1eaec3ac…`；回退标签 `ruima/survey-test:pre-20261129-234819`，备份/报告 `handler-only-20261129-234819`；全局 table 12/pending 11、导出 200；1024 四页签与列配置通过；尚未推送，237 未更新。
- 2026-11-30 经办人经办范围与三页签：新增 `scope=handled`（`d.handler_id=本人` 且 `form_key IN handleForms`，不限状态），列表/汇总/导出复用；`scope=table` 仍仅创建人/单据管理员/全局；`DemandAccess.table` 保留详情与处理。前端待办页取消「待我处理」页签，仅未完结/已完结/全部，默认未完结；经办人三项 `scope=handled`，管理员/全局 `scope=table`；卡片 handled+table 合并。后端 154 项通过（DemandWorkflowTest 114）。已部署 240：JAR `e8d20a23…`、镜像 `sha256:b24f3cd1…`、`index.html` 最终 `aebaf67b…`（首次 `ab2b7c19…`，静态修复 `handled-fix-static-20261130-075856`）；回退标签 `ruima/survey-test:pre-20261130-075318`，备份/报告 `handled-tabs-20261130-075318`；全局三页签/接口/导出通过；尚未推送，237 未更新。
- 尚未完成整栈异机恢复、异机备份、多人并发压测及业务试点完整验收；不能据此宣称已正式投产。

- 2026-12-04 主管调整对在途审批生效：`DemandApproval` 新增有效审批人合并（固化候选人 ∪ 步骤部门当前在职主管，排除填报人），`DemandScope`/`DemandAccess`/`DemandWorkflow` 同步列表、角标与详情鉴权；`steps` 仅对 `PENDING` 步骤合并展示并通知下一级有效审批人。新增 4 项隔离测试（新增主管可见可审、逐级下一级任务、自审批排除、其他部门隔离），后端 158 项通过；无迁移、无前端变更。

- 2026-12-04 驳回归入已完结与审批记录处理人：`DemandWorkflow` 的 `status=closed` 纳入 `approval_status='REJECTED'`，`status=open` 与 pending 汇总排除驳回单；采纳结果筛选新增 `APPROVAL_REJECTED`，`PENDING` 排除驳回单；`DemandExport` 审批驳回单显示“已驳回”；`DemandApproval.steps()` 对已处理步骤补充实际处理人并去重，供前端展示“主管：宋娇娇、孙祯荣 · 处理人：孙祯荣（或签）”。DemandWorkflowTest 新增 1 项覆盖驳回后 open 为空、closed/all 各 1、待办汇总为 0、`APPROVAL_REJECTED`/`PENDING` 筛选互斥与审批记录同时含提交时主管和实际处理人；后端 159 项（DemandWorkflowTest 119）通过，前端生产构建通过、需求回归 106/106 通过。已部署 237（JAR `bb7297c2…`、镜像 `d81a3e89…`、静态 158 个文件、`index.html` `483c3854…`，备份/报告 `reject-fix-20261204-095323`）；代码未提交、未推送。
- 2026-12-04 附件限流分桶与导出「附件」列：`DemandRateLimit` 改为认证用户 `user:<userId>`、匿名 `X-Real-IP` 分桶（查询 30 次/分钟、附件 120 次/分钟），解决 Nginx 反代后共用 `127.0.0.1` 额度导致的 429；新增 `DemandRateLimitTest` 3 项（不同用户不共享额度、第 121 次附件请求 `code=429`、匿名按 `X-Real-IP` 隔离）。`DemandFormFields.attachmentSummary` 递归收集 `upload`/`image_upload` 字段并输出“文件名（地址）”，坏附件标“未上传成功”；`DemandExport` 在内容列后新增「附件」列，单收集单与跨收集单一致。后端 164 项（DemandWorkflowTest 121、DemandRateLimitTest 3）通过。已部署 240 与 237（237：JAR `dc63f924…`、镜像 `sha256:6ae9dd3c…`、静态 157 个文件、`index.html` `e894cf6b…`，备份/报告 `attachment-ui-20261204-152051`）；代码未提交、未推送。

## 240部署边界

- 测试入口 `http://192.168.1.240:18000`；原15000实例和其他应用保持。应用仅回环18001，MySQL不发布主机端口。
- Compose及受限报告位于 `/data/apps/ruima-survey-test/`；静态页面位于 `/www/wwwroot/ruima-survey-test`；持久化数据位于 `/data/appdata/ruima-survey-test/{mysql,upload,logs}`。
- 外部配置位于服务器受限secrets目录，只通过已配置且获授权的运维连接访问必要项，不将其复制到普通目录或Git。独立登录应用为 `admin/app-ruima-survey`，组织ruima。钉钉应用凭证可在全局管理员 `/demand/dingtalk` 配置页维护，写入同一个受限运行时目录（`runtime/dingtalk.json`，0600）；页面不回显 AppSecret。
- 浏览器授权入口为 `http://jnrmdq.cn:9999/login/oauth/authorize`，令牌issuer为 `http://192.168.1.237:13004`，回调为 `http://192.168.1.240:18000/auth/oidc/callback`。不能混用浏览器入口和内部签发地址，不能复用其他应用密钥。
- 最高管理员：统一登录环境下，Casdoor 组织 `ruima` 的 `ruima-admin` 已通过 `rm_demand_identity` 映射到本地 `ac_user.id=1`（2026-11-15）；不新增代码路径、不采信 Casdoor 角色声明。回退为删除该映射行，无需重启应用。
- 部署前重新核对当前服务、挂载、授权和回退材料；只处置本次目标。静态资源先更新资源文件、后更新index.html；核对传输前后SHA256，不能用校验不一致的包部署。已有库先备份并执行增量迁移，再部署新后端和前端；回退时先前端后后端，不删除新增列。
- 验收后清理本次合成数据，核对既有服务基线，记录备份、保留依据、剩余风险及实际验证范围。异机备份、整栈恢复和业务验收不能由构建通过代替。

- 2026-12-04 附件提交校验与 240 静态补齐：`DemandSubmission.before` 在权限校验后调用 `DemandFormFields.brokenAttachments`，递归检查 `upload`/`image_upload` 字段，只有 `name` 无有效 `url` 时返回 409；前端 `submitForm` 对需求单提交前同样拦截。新增后端用例覆盖坏附件、合法附件、普通 `name` 对象和子表单嵌套；后端 160 项（DemandWorkflowTest 120）、前端全量 e2e 114 项通过。240 部署 JAR `55086c04…`、镜像 `sha256:ab0134b4…`、静态 157 个文件、`index.html` `cee9151f…`；旧镜像保留 `ruima/survey-test:pre-attachment-guard-20261204-183550`，备份/报告 `attachment-guard-20261204-183550`；13 个页面 200，真实浏览器上传携带 token 且返回 200，合成文件已删除；`EpA5AG0f/upload_files` 坏附件接口返回 409，答卷 8→8、无残留；数据计数前后一致。237 未重新部署，代码未提交、未推送。
- 2026-12-04 240 登录入口修复：`wanghao.yun` 在 240 无法解析、办公网返回空响应，导致点击登录跳到 `http://wanghao.yun:9999` 后空白或 502；将 240 的 `ruima.oidc.authorization-endpoint` 改为 `http://jnrmdq.cn:9999/login/oauth/authorize`，保留 `redirect-uri=http://192.168.1.240:18000/auth/oidc/callback`、`frontend-base=http://192.168.1.240:18000` 和 issuer `http://192.168.1.237:13004`。备份 `secrets/application-test.yml.bak-oidc-20261204`，报告 `reports/oidc-entry-20261204.json`；重启后 13 个页面 200，`/auth/oidc/start` 返回 jnrmdq.cn，真实浏览器进入 Casdoor 登录表单，页面错误 0。

- 2026-12-04 附件缩略图、下载与导出附件列：`DemandRateLimit` 改为按认证用户 `userId`（匿名按 `X-Real-IP`）分桶，附件 120 次/分钟、查询 30 次/分钟，修复反代后所有用户共用 `127.0.0.1` 桶导致的 429 与点击无反应；`DemandExport` 在内容列后新增「附件」列，`DemandFormFields.attachmentSummary` 汇总文件名与地址，坏附件标“未上传成功”；前端详情改为缩略图卡片、点击下载并保留图片预览，Blob 按 URL 缓存，axios 解析 blob 业务错误。后端 164 项（DemandWorkflowTest 121、DemandRateLimitTest 3）、前端全量 e2e 115 项通过。已部署 240（JAR `dc63f924…`、镜像 `326d00de…`、静态 157 个文件、`index.html` `e894cf6b…`，备份/报告 `attachment-ui-20261204-212242`）；13 个页面 200，两个附件下载各 2,413,550 字节，导出含「附件」列，限流分桶实测通过；237 未更新，代码未提交、未推送。

### 237新环境

- 内网入口 `http://192.168.1.237:18000`；外网计划 `http://wanghao.yun:93`，路由器公网端口 93 映射到 `192.168.1.237:18000`（已映射并验证）；已全量同步 Casdoor 104 个用户，成员选择器可用；每日同步 cron 已安装（19:17 UTC）。
- 项目 `/data/apps/ruima-survey`，静态 `/www/wwwroot/ruima-survey`，数据 `/data/appdata/ruima-survey`；Nginx vhost `ruima-survey.conf`，UFW 放行 18000；Casdoor 应用 `admin/app-ruima-survey-237`。
- 2026-11-25 权限细分与部门主管已部署 237：应用镜像 `sha256:8687626d…`、JAR `3595ad8f…`、静态 152 个文件、`index.html` `c9d70326…`；旧镜像 `ced50294…` 保留为 `ruima/survey:20261125-pre-permission`；迁移已执行，4 个存量后台管理员迁移为 `form.manage`，组织架构/用户管理需补授；备份 `backups/permission-20261125-pre`，报告 `reports/permission-deployment-20261125.json`；240 未更新。
- 2026-11-25 用户管理页调整已部署 237：应用镜像 `sha256:e59fd230…`、JAR `78716d…`、静态 154 个文件、`index.html` `eb33cf…`；旧镜像 `8687626d…` 保留为 `ruima/survey:20261125-pre-users-page`；组织架构迁移到 `/demand/users`，原 `/manage/user` 隐藏并重定向，权限矩阵 2 项；备份 `backups/users-page-20261125-pre`，报告 `reports/users-page-deployment-20261125.json`；240 未更新。
- 2026-11-25 必填人、消息中心与部门主管审批已部署 237：迁移 `doc/ruima-demand-migration-20261125-required-round-notice.sql` 与 `doc/ruima-demand-migration-20261125-leader-approval.sql` 已执行；应用镜像 `sha256:37ce4705…`、JAR `c01e6264…`、静态 156 个文件、`index.html` `45d2ef7c…`；旧镜像 `e59fd230…` 保留为 `ruima/survey:20261125-pre-approval`；备份 `backups/approval-20261125-pre`，报告 `reports/approval-deployment-20261125.json`；14 个页面含 `/demand/approvals`、`/demand/messages` 均 200，`/notices`/`scope=approval`/审批路由冒烟通过；真实浏览器验收（合成主管通过/驳回、消息与时间线、清理后计数一致）报告 `reports/approval-acceptance-20261125.json`；代码本地提交 `6c14993`，GitHub 网络不可用未推送；240 未更新。
- 2026-11-25 多主管与逐级审批已部署 237：迁移 `doc/ruima-demand-migration-20261126-multi-leader-approval.sql` 已执行；应用镜像 `sha256:cc28f767…`、JAR `9855dbd5…`、静态 156 个文件、`index.html` `8ed0ab2f…`；旧镜像 `37ce4705…` 保留为 `ruima/survey:20261125-pre-multi-approval`；备份 `backups/multi-approval-20261125-pre`，报告 `reports/multi-approval-deployment-20261125.json`；14 个页面 200，表单 `approvalMode` 与部门 `leaderIds/leaders` 通过；技术中心细分为直属 4/机械 14/电气 8/软件 3，成员关系 117 不变；真实浏览器合成验收报告 `reports/multi-approval-acceptance-20261125.json`；240 未更新。
- 240 测试实例保留；237 只新增 `ruima-survey` Compose，其他 8 个 Compose 项目、Nginx 其他 vhost 和数据库均不改动。详见 `deploy/237/README.md`。
- 2026-11-26 通知完善、轮次模型、必填 ACL 与钉钉推送已部署 237：迁移 `ruima-demand-migration-20261126-dingtalk-push.sql`、`ruima-demand-migration-20261127-round-model.sql`、`round-backfill`、`required-acl`（定向加列并统一 `rm_demand_required` 排序规则）、`required-backfill` 全部 applied；7 个收集配置由 `NONE` 统一为 `SINGLE`，必填旧表 0 行。JAR `3b7c643d…`，应用镜像 `sha256:dd7f05cf…`，旧镜像 `cc28f767…` 保留为 `ruima/survey:pre-notify-20261126-133852`；静态 158 个文件，`index.html` `1d4af960…`，web `b3ada305…`；15 个页面 200（含 `/demand/messages`、`/demand/dingtalk`），DingTalk status 200 且 `enabled=false/configured=false`；备份 `backups/notify-20261126-20261126-133852`，报告 `reports/notify-deployment-20261126-20261126-133852.json`；数据计数 forms 7、demands 4、ACL 15、部门 ACL 1、部门 15、用户 104、用户部门 117 不变；其他容器未重启。钉钉运行时配置已加载，测试连接通过；通讯录同步已支持按姓名唯一匹配（JAR `70c989d9…`、镜像 `4a5adcc5…`、回退标签 `pre-notify-20261126-140911`）：users=100/departments=13/matched=100/pendingConfirm=1/unmatched=0，确认后 confirmed=100；石博文已建档（Casdoor `shibowen`、本地 910116、市场部、Outline 部门-市场部/所有人，初始密码见 HAO 涉密资料）；王浩已绑定本地 910004；推送总开关与 `NEW_DEMAND` 已开，待办创建人未配置。代码未提交、未推送。

- 2026-11-30 列配置、评审修复、三页签与经办范围已部署 237：迁移 `columnConfig` applied（`roundBackfill`/`requiredBackfill` applied，其余 skipped）；JAR `e8d20a23…`、镜像 `64f31adc…`（旧 `4a5adcc5…` 保留为 `ruima/survey:pre-demand-20261130-003249`）、静态 158 个文件、`index.html` `aebaf67b…`、web `51d33459…`；备份 `backups/demand-20261130-20261130-003249`，报告 `reports/demand-deployment-20261130-20261130-003249.json`；15 个页面 200、column-config 200；1024 三页签（未完结默认）/`scope=table`/卡片无错误；后端 154、前端 101/101；其他容器未重启。
- 2026-11-30 钉钉待办创建人配置：运行时 `runtime/dingtalk.json` 增加 `creatorUserId=910004`、`creatorUnionId`（王浩，映射 CONFIRMED），备份 `runtime/dingtalk.json.bak-20261130-creator`；重启 `app` 后已加载运行时配置，容器 healthy，`/demand/dingtalk` 200；推送表无 `NO_CREATOR` 记录，未发送测试待办。
- 2026-12-04 部门新增主管对在途审批生效（仅后端）：JAR `fa9850889db19d7077ac04438822ed251899264b38e3998417f3e6cf078916c9`、应用镜像 `sha256:13b0ed04…`、旧镜像保留 `ruima/survey:pre-leader-sync-20261204-044450`；无迁移、无静态更新；备份 `backups/leader-sync-20261204-044450`，报告 `reports/leader-sync-deployment-20261204-044450.json`；6 个页面 200，未登录审批接口业务 `code=401`，demands 12、部门主管 16、审批步骤 8、候选人 8 前后一致，运行时 JAR SHA256 与产物一致；售后管理部 5 条在途单有效审批人为宋娇娇 910063、孙祯荣 910067；首次部署因断言误判自动回滚，修正后重试成功；240 未更新。
- 2026-12-04 审批驳回、审批记录与附件上传鉴权已部署 237（前后端，无迁移）：JAR `bb7297c2…`、镜像 `13b0ed04…` → `sha256:d81a3e89…`、旧镜像保留 `ruima/survey:pre-reject-fix-20261204-095323`；静态 158 个文件、`index.html` `483c3854…`；备份 `backups/reject-fix-20261204-095323-pre`，报告 `reports/reject-fix-deployment-20261204-095323.json`；13 个页面 200，API 实测驳回 5 条全部移出未完结并进入已完结、`scope=approval` 0 条、已完结导出 xlsx；真实浏览器显示“已驳回”、审批记录“宋娇娇、孙祯荣（或签）· 处理人孙祯荣”、坏附件“未上传成功”，`D5zmF3Hq` 上传携带 token 并返回 200，合成上传文件已删除；数据计数前后一致，其他容器未重启。
- 2026-12-04 附件缩略图、点击下载与导出附件列已部署 237（前后端，无迁移）：JAR `dc63f924…`、镜像 `d81a3e89…` → `sha256:6ae9dd3c…`、旧镜像保留 `ruima/survey:pre-attachment-ui-20261204-152051`；静态 157 个文件、`index.html` `483c3854…` → `e894cf6b…`；备份 `backups/attachment-ui-20261204-152051`，报告 `reports/attachment-ui-20261204-152051.json`；13 个页面 200，维护账号接口正常，导出含「附件」表头，bundle 含 `attachment-thumb`，附件限流 429/403 分桶通过，demands 12、forms 8、users 105、fm_user_form 10 前后一致；237 无已上传附件，真实下载与缩略图以 240 验收和单元测试为准；首次探针误把业务异常 HTTP 200 当失败并自动回滚，修正为读取 JSON `code` 后重试成功；其他容器未重启，代码未提交、未推送。

## 交付与接续

- 先说明完成了什么，再列修改、实际运行的检查及结果、未验证项、提交号和部署状态。
- 本文与关联说明中的日期、测试数量和环境状态是历史证据；接手时重新检查源码与环境，不保证未来仍保持相同数量或运行状态。
- 修改业务规则、构建命令、品牌或部署方式后，同步本文件及相应运行说明。CLAUDE.md只维护入口，不复制另一套项目规则。

- 2026-11-26 轮次与必填：收集配置默认「不启用轮次」（隐式单轮，只有整单截止），周期支持 DAILY/WEEKLY/MONTH/QUARTER 与 `roundDay` 正负锚点；提醒方式增加 NONE。必填统一到 `rm_demand_acl.required`/`rm_demand_acl_dept.required`，旧 `rm_demand_required` 与 `/required-members` 兼容双写，`requireMembers` 批量规则保留。迁移 `ruima-demand-migration-20261127-round-model.sql`、`ruima-demand-migration-20261127-required-acl.sql`；另加可重复执行的回填 `ruima-demand-migration-20261127-round-backfill.sql`、`ruima-demand-migration-20261127-required-backfill.sql`，修复历史单轮 `round_end_time`、轮次起点为空和 ACL 半途未回填。成员/部门授权改为字段缺省时保留原值，单据管理员校验排除停用账户，周期保存不把本轮截止提升为整单截止。后端 143 项测试通过（DemandWorkflowTest 105、DemandPushTest 11、Oidc 4、AI 23）；前端 89 项需求页回归通过。已部署 240（JAR `6d7f026f…`、镜像 `1d2c36fb…`、`index.html` `1dd4e709…`，13 个页面 200；两个回填迁移 applied，required API `roundStarted=true`，1024/390/320 实际浏览器通过；独立备份 `backups/round-fix-20261126-151719`）；代码未提交、未推送，237 未迁移。
- 2026-11-26 必填成员始终可填报：`rm_demand_acl`/`rm_demand_acl_dept` 的 required 行在成员/部门保存、兼容 `/required-members`、收集配置保存和两个回填迁移中统一 `can_fill=TRUE`，不再区分 `LOGIN/SELECTED`。后端 144 项测试通过（DemandWorkflowTest 106、DemandPushTest 11、Oidc 4、AI 23）。240 已部署 JAR `73c0f0a8…`、镜像 `508120a7…`、`index.html` `a4fae3d5…`，required 行 `can_fill=false` 计数为 0；代码未提交、未推送，237 未迁移。
- 2026-11-26 通知正文与钉钉姓名匹配：新需求正文固定三行（单据 / 填报人+部门 / 时间），审批路径直接读数据库 `CONCAT('', create_time)` 取 `yyyy-MM-dd HH:mm`，修复审批后时间早 8 小时；钉钉通讯录同步在邮箱缺失/未命中时按姓名唯一匹配，重名标 `CONFLICT` 待手工处理。后端 150 项测试通过（DemandWorkflowTest 110、DemandPushTest 13、Oidc 4、AI 23）。240 部署 JAR `70c989d9…`、镜像 `7e79d62b…`、`index.html` `1d4af960…`，备份 `backups/round-fix-20261126-220621`；237 部署同 JAR、镜像 `4a5adcc5…`、回退标签 `ruima/survey:pre-notify-20261126-140911`，同步 100 人 matched=100、确认后 confirmed=100（石博文已建档、Outline 已归组），备份 `backups/notify-20261126-20261126-140911`；代码未提交、未推送。
