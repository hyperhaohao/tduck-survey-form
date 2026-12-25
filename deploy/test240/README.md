# 240 独立测试实例部署说明

**瑞玛需求征集已在 http://192.168.1.240:18000 部署，沿用原填鸭界面风格，默认登录填写、可选匿名。** 本目录保留无凭据部署模板；实际配置由服务器受限运行目录维护，不复制到仓库。

**2026-12-25 240 当前为附件图片缩放、提交人催办与「我的需求」一键催办版：无数据库迁移、Nginx 与配置未改；后端 JAR `8dd4c9a2…` → `2a593ce2…`、应用镜像 `sha256:28ac29bd…` → `sha256:045ee18c…`，静态 164 个文件、`index.html` `fe439ce9…` → `903c6136…`（web 包 `f42125b7…`）；仅重建 `ruima-survey-test-app-1`，16 个页面 200、只读 API 与 2 条合成催办验收通过并清理，部署前后 9 张表计数一致，详见第五十五节；上一版回收站独立页面见第五十四节。240 是 237 的前置测试环境：先在 240 验证，通过后再迁移 237。** 钉钉应用凭证尚未配置，240 上 `ruima.demand.dingtalk.enabled` 默认关闭，不会向真实员工发送消息；验证真实待办/工作通知前需在 240 受限 secrets 增加钉钉配置并重启 app。

## 一、运行配置

- Compose：`/data/apps/ruima-survey-test/compose.yaml`，项目名 `ruima-survey-test`。
- 新增应用与 MySQL 两个容器，独立网络；应用仅绑定 `127.0.0.1:18001`，数据库不发布端口。
- 18000 由 Nginx 提供静态页面及接口代理，Nginx 与 UFW 均限制 `192.168.1.0/24`。原 15000 实例保持运行。
- 页面：`/www/wwwroot/ruima-survey-test`；配置：`/www/server/panel/vhost/nginx/ruima-survey-test.conf`。
- 数据：`/data/appdata/ruima-survey-test/mysql`、`upload`、`logs`。数据库512MiB，应用1400MiB；EHCache 无需新增 Redis。
- 外部配置：`/data/apps/ruima-survey-test/secrets/application-test.yml`，配合 `SPRING_CONFIG_ADDITIONAL_LOCATION`；目录root0700。
- MySQL 密码文件单独只读挂载，归容器 mysql UID、0400；不能将root0700的整目录挂进 mysqld 运行用户的路径。

## 二、登录与表单

- 独立应用 `admin/app-ruima-survey`，组织 `ruima`，回调精确为 `http://192.168.1.240:18000/auth/oidc/callback`。
- 浏览器授权入口使用 `http://jnrmdq.cn:9999/login/oauth/authorize`，签发者仍为 `http://192.168.1.237:13004`；令牌和公钥接口走内网。二者不能混淆，否则上游登录可能提示回调域名错误。
- 员工界面只显示“登录”。客户端密钥仅存本实例必要运行配置，禁止复用其他应用密钥或入库。
- 登录不会自动授予管理员；本次成功登录账户已显式开通测试管理员，并授权样例收集单的填报和经办能力。
- 保留“需求征集（测试）”样例收集单 `EpA5AG0f`。原表单组件的 `scheme` 必须包含 `config`；附件 `accept` 采用数组，与当前生成器一致。
- 存储配置 `domain` 为 `http://192.168.1.240:18000/u`，上传目录 `/application/upload`。私有附件必须经授权下载接口读取。

## 三、维护与回退

```bash
cd /data/apps/ruima-survey-test
sudo docker compose ps
sudo docker compose up -d
sudo nginx -t
```

部署镜像由经过测试的 JAR 和固定原填鸭基础镜像构建。本次构建用 JAR 保留在 `release/application.jar`；重新构建时先复制到 `build/application.jar`。静态资源采用文件名摘要，先更新资源再更新 `index.html`，无需重启其他站点。

受限报告位于 `reports/`，本机备份位于 `backups/`；数据库备份不包含 `CREATE DATABASE/USE`，恢复时必须明确指定新建的隔离数据库。备份内含运行凭据和业务数据，保持root专用，不上传Git。

回退只处理本实例的镜像、配置及静态资源。不要对含私有数据的实例直接关闭需求开关并开放旧附件路径；不要将官方初始化脚本导入已有业务数据库。

## 四、验证与后续事项

- 后端隔离测试18项，前端隔离页面测试9项；240真实API检查16项，真实浏览器检查6项，员工本人登录成功。
- 真实浏览器覆盖首页、附件上传、原表单填写提交、回执进入详情、390px手机菜单；页面运行错误和本地接口失败均为0。
- 本次合成测试用户、答卷与附件按确切归属清理，保留空样例收集单及员工权限。原有服务基线与备份验证结果以服务器 `reports/closeout.json`、`backup-verification.json` 为准。
- 本机数据库原生导入及表行数比对不等于整栈恢复；尚未完成异机备份、整栈恢复、并发压测和业务试点验收。

后续事项：237 已正式切换为生产环境，240 继续作为测试/回退环境；后续配置独立备份目标并持续收集使用反馈。

## 五、2026-11-14品牌更新

界面品牌统一为“瑞玛问卷系统 / RUIMA Survey”，使用公司红色圆标。前端 `src/config/brand.js` 为名称、页脚与带版本图标链接的统一配置，`public/favicon.ico` 包含16、32、48、64、128、256像素，另有180像素手机收藏图标。

仅替换用户可见品牌及旧默认名称，保留开源许可、内部依赖及接口路径。生成器中可见文案通过随仓库维护的构建适配替换，不编辑node_modules。原15000实例保持运行。

发布时备份本实例静态目录及相关显示配置；自定义问卷内容不迁移。后续品牌修改从集中配置更新，并递增图标版本。

本轮最终验证：生产构建通过、10项隔离页面回归通过；240真实浏览器10项检查通过，另核对后台、设计器、预览、维护登录及404页面，无可见旧品牌与页面运行错误。22个既有容器基线保持；本次两条合成答卷和两份附件已清理，保留发布前回退材料。

## 六、2026-11-14 按收集单分类更新

- 后端新增 `/demand-api/requests/summary` 汇总接口，公示返回所属收集单；前端“我的需求 / 待我处理 / 需求公示”改为收集单卡片下钻。
- 构建校验：后端 JAR SHA256 `d122a9df81446fc8f5a2ae02ac31c212b58a99188bffac4cf47ae9669a352e39`；前端 150 个静态文件，`index.html` SHA256 `5a1e60999f4bfeb420d33c528778ba430089db6a113609f34959b3e2ecdab714`，先更新资源后更新入口。
- 部署范围：仅重建 `ruima-survey-test-app-1`；数据库、Nginx 配置及其它容器未改动，22 个既有容器与 15000 等入口保持正常。
- 验证结果：后端 19 项隔离测试、前端 12 项页面回归通过；240 真实接口与浏览器 7 项检查通过，无页面运行错误与失败请求；合成需求与公示按 ID 清理，相关表剩余 0 行。
- 回退材料：`backups/groups-20261114-pre/` 保留原 JAR、静态目录和 `image-before.txt`；旧镜像标记为 `ruima/survey-test:rollback-20261114-groups`。

## 七、2026-11-14 单据管理员、导出与批量更新

- 数据库增量迁移已执行：`rm_demand_acl.can_manage`、`rm_demand.publication_skipped` 均已存在；创建人回填为单据管理员，当前显式管理员 1 行。
- 构建校验：后端 JAR SHA256 `f8269bb3a28bd79d0441f4733eed33dac282ec7c3b658feced58112416d0795d`；前端 150 个静态文件，`index.html` SHA256 `eb0472d41903023730f043024cfa2f114213f9d5c5632d8fe28fe468688547f9`，先更新资源后更新入口。
- 运行状态：`ruima-survey-test-app-1` 健康，镜像 `sha256:aa5f141d24fae6d180bd4cbb500ccbb9b7d0dedd4d89630354062cec6a9339b2`；入口、我的需求、待我处理、需求公示、后台和登录页均返回 HTTP 200。
- 线上冒烟：管理员能力包含 `manage`，可经办成员 1 人；需求导出与公示导出均返回 xlsx；合成需求完成“跳过公示 → 自动公示 → 按 ID 清理”，相关表剩余 0 行。
- 首次全量部署因冒烟断言使用布尔身份比较、未接受数据库返回的非布尔真值而自动回滚；随后复用已构建镜像和已上传静态资源完成部署，未重复迁移，也未重复传输 159MB 包。
- 回退材料：`backups/manager-20261114-pre/` 保留迁移前数据库转储（SHA256 `5f6b4dcb1db457b9fb57e55e57de9038cb91ed88523984797085b5bad4648b3c`）、原 JAR（`d122a9df…`）、静态目录和原镜像 ID（`79028f9c…`）；旧镜像标记为 `ruima/survey-test:rollback-20261114-manager`。回退时先恢复前端，再切回旧镜像；数据库新增列保留，不做破坏性删除。
- 本次未推送 GitHub；对应本地提交为后端 `293de7d`、前端 `7f179a2`。

## 八、2026-11-14 后台管理员分级上线

- 本次无数据库变更，未执行迁移；仅重建 `ruima-survey-test-app-1`，数据库、Nginx 配置及其它容器未改动，其他容器保持运行。
- 构建校验：后端 JAR SHA256 `f617f75cad89170c7dbe5c962555562ecfb70afb705ea9e50b0e723a0ea64b4c`；前端 150 个静态文件，`index.html` SHA256 `c33049de6d74a553ad8a05e9bdd3851471f949360d5ab78b9a228c513325e9fb`；应用镜像 `sha256:b6bf2581c2e19a6b398a0deccea16ee2a2a9b9379d545221c490dc73fd9c1059`，部署前镜像 `sha256:aa5f141d24fae6d180bd4cbb500ccbb9b7d0dedd4d89630354062cec6a9339b2`。
- 验证结果：维护账户 `capabilities` 的 `admin/global/manage` 均为 true；后台收集单列表正常；`scope=managed` 导出返回 xlsx；合成需求验证“未回复时自动公示返回 409、正式回复后可发布”，跳过/自动公示及公示导出通过；`/`、`/demand/mine`、`/demand/pending`、`/demand/publications`、`/demand/admin`、`/project/my`、`/login/entry` 均 HTTP 200。真实浏览器 4 项（首页、后台、我的项目、设计器）通过，页面运行错误与失败请求均为 0；受限管理员路径由后端隔离测试与前端合成角色回归覆盖。合成需求、公示、消息与原始数据按 ID 清理，剩余 0 行。
- 回退材料：`backups/admin-scope-20261114-pre/` 保留数据库转储、原 JAR、静态目录和原镜像 ID；旧镜像标记为 `ruima/survey-test:rollback-20261114-admin-scope`。回退时先恢复静态目录，再切回旧镜像；本次无数据库变更。
- 部署来源为本地未提交工作区（后端 HEAD `72ec30f`、前端 HEAD `a974195`，各有 13 个修改文件）；尚未推送 GitHub。

## 九、2026-11-15 AI 建表与设计器协作上线

配置、接口、权限与排障见 [AI 建表与协作说明](../../doc/AI建表与协作说明.md)；本节只记录部署与验证。

- 本次无数据库结构变更，不执行迁移；`deepSeekEnvConfig` 由管理员在后台保存时自动创建。部署前镜像 `sha256:b6bf2581c2e19a6b398a0deccea16ee2a2a9b9379d545221c490dc73fd9c1059`，部署后镜像 `sha256:8c59736095ae1f4b7a3a7719a408fa69c1cfab0f0fecf8fe62b5639e2d05305e`；应用健康，其他容器保持运行。
- 构建校验：后端 JAR SHA256 `2dd1b0f5fccb4773d0df2908e800c95bc08f1be53080009546d340d8d3a07b83`；前端 150 个静态文件，`index.html` SHA256 `8e72e3160e117a148ae444d741febe4bd9b2dc5da71cef1739db28eda3133805`（部署前 `c33049de6d74a553ad8a05e9bdd3851471f949360d5ab78b9a228c513325e9fb`）；先更新资源后更新入口，逐文件 SHA256 校验通过。
- Nginx：在 `/www/server/panel/vhost/nginx/ruima-survey-test.conf` 通用正则之前插入 `location ^~ /ai/`，关闭 `proxy_buffering`/`proxy_cache`/`gzip`，`proxy_http_version 1.1`、`Connection ""`、读写超时 600 秒；`nginx -t` 与 reload 通过。仓库模板 `backend/deploy/test240/nginx.conf` 已同步。
- 配置前验证：维护账户 `/ai/status` 返回 `configured=false` 及明确中文原因；`POST /ai/gen-form-chat/stream` 返回 `text/event-stream` 和 `AI_NOT_CONFIGURED` 错误事件，不再出现 `AiChatUtils` NPE；未登录访问 `/ai/test-gen-form` 返回 401；`/`、`/demand/mine`、`/demand/pending`、`/demand/publications`、`/demand/admin`、`/project/my`、`/login/entry` 均 HTTP 200。
- 真实浏览器（1024×768）：`/project/my` 的 AI 抽屉显示「AI 服务不可用」和「AI 服务未配置」、发送禁用、无横向溢出；设计器 `?ai=1` 自动打开 AI 协作抽屉并显示同一提示；`/manage/system?tab=deepSeekEnvConfig` 打开 AI 配置，默认普通模型 `deepseek-v4-flash`、深入思考模型 `deepseek-v4-pro`。页面运行错误与失败请求均为 0。
- 回退材料：`backups/ai-20261115-pre/` 保留部署前 JAR、静态目录、镜像 ID、`index.html` 哈希和 Nginx 配置（root 0600）；旧镜像标记为 `ruima/survey-test:rollback-20261115-ai`。回退时先恢复 Nginx 和静态目录，再切回旧镜像；本次无数据库变更。
- 未创建合成业务数据；AI 未配置探测未调用上游模型。真实生成、深入思考与设计器修正需管理员在「系统配置 → AI 配置」填写 Key 后联调。尚未推送 GitHub。

## 十、2026-11-15 方案模式与设计器右侧平铺

方案模式流程、配图、已知限制与设计取舍见 [AI 建表与协作说明](../../doc/AI建表与协作说明.md)。

- 本次无数据库变更；应用重建一次（方案模式阶段接口与提示词），随后仅做前端静态资源最小替换（响应式修复），未重启应用、未改 Nginx。`/ai/` location 沿用第九节配置。
- 应用镜像：部署前 `sha256:8c59736095ae1f4b7a3a7719a408fa69c1cfab0f0fecf8fe62b5639e2d05305e`，部署后 `sha256:023c3c601808a14d0be8e58e8723ca228b60ec24dc1f1ca53b9413279ace9b08`。
- 构建校验：JAR SHA256 `b3c132ce2a4b76bd1fd4d03577f6599db9482db836835ad7e784dc17691bbbb0`；前端 150 个静态文件，首次 `index.html` SHA256 `d8fa69dbcf02446c82638fe400af160ea0a4c4d4b973a8f02abb1e5f3e013972`，随后响应式修复替换为 `9d54ac2378a7de164ddd851c033df5ea39c002ae9f1bb433f46d51a86ef3003a`；逐文件哈希校验通过。
- 配置前验证：7 个页面均 HTTP 200；`/ai/status` 仍返回 `configured=false` 和明确原因；流式接口仍返回 `AI_NOT_CONFIGURED` 事件；未登录旧接口 401；其他容器保持运行。
- 1024×768 真实浏览器：建表页方案模式/快速生成切换、方案记录空态、未配置横幅与发送禁用；设计器 AI 面板右侧平铺，无遮罩，默认 340px、画布 594px，拖拽后 383px，页面无横向溢出；配置页默认 `deepseek-v4-flash`/`deepseek-v4-pro`；页面运行错误与失败请求为 0。
- 回退材料：`backups/ai-workflow-20261115-pre/` 保留方案模式上线前的 JAR、静态目录、镜像 ID、`index.html` 哈希和 Nginx 配置；`backups/ai-static-20261115-pre/` 保留静态替换前的完整静态目录。旧镜像标记为 `ruima/survey-test:rollback-20261115-ai-workflow`。回退时先恢复静态目录，再切回旧镜像；本次无数据库变更。
- 未创建合成业务数据；真实 Key 下的澄清、方案、生成、深入思考与设计器应用联调待管理员填写 Key 后进行。尚未推送 GitHub。

## 十一、2026-11-15 最高管理员绑定 Casdoor 账号

- 员工入口只保留统一登录；原系统超级管理员是本地 `ac_user.id=1`，原先只能由旧账号密码登录。本次将 Casdoor 组织 `ruima` 的 `ruima-admin`（Casdoor 用户 id `f3ce4605-714e-42af-9038-bdc825052550`）显式绑定到本地 `ac_user.id=1`，使其经统一登录后即拥有系统配置、用户管理、模板和全部收集单权限。
- 变更仅一条映射：`rm_demand_identity` 新增 `identity_hash=SHA-256(issuer + "\n" + subject)`、issuer `http://192.168.1.237:13004`、subject 为该 Casdoor 用户 id、`user_id=1`。未改代码，未重建镜像，未重启容器，未改 Nginx。
- 备份：`backups/identity-20261115-pre/identity-and-user.sql`（root 0600，SHA256 `c8d11e317befc463c5c5feafad87e9b488081a76f31605cccba1937acd8b3d62`），保留 `rm_demand_identity` 与 `ac_user` 两表。
- 验证：预检 `rm_demand_identity` 无 `user_id=1`、无目标哈希；插入影响 1 行；复核 `user_id=1` 恰 1 行，其余两条身份映射不变。真实 Casdoor 登录后的管理员能力待用户登录核验。
- 回退：`DELETE FROM rm_demand_identity WHERE identity_hash='fda2520e48cf1c99d453630cb15ef2e5cdc9a6773c0851a79e7a18a0825b7efd';`；必要时用上述备份还原两张表。回退无需重启应用。
- 未关闭旧账号密码登录，本地 `admin@tduckcloud.com` 保留为应急维护通道，凭据仅在服务器受限 secrets 目录。尚未推送 GitHub。
- 2026-11-16 密码重置：经 Casdoor 管理接口重置 `ruima-admin` 密码，Casdoor 库内密码已更新为 bcrypt 哈希并通过旧密码校验；新密码明文仅存 240 的 `secrets/ruima-admin-account.json`（root 0600）。该账号同时用于 OpenViking，其他系统需同步更新。真实浏览器登录后的管理员菜单仍待核验。
- 真实 Key 联调（2026-11-15 23:40）：管理员配置的内网 New API 网关 Base URL 原为 `http://192.168.1.236:3000//v1`（多一个斜杠），网关返回 HTML，测试连接解析失败、流式请求超时；保留 Key 不变，仅把 Base URL 规范为 `/v1` 并保存即时生效。测试连接 453ms 成功；创建流程澄清无需提问、方案 5 题、生成 5 题；设计器合成表单方案 3 题、确认生成并应用成功，最终题目为多选“您常用的沟通方式”、多行文本“您对远程办公的建议”、数字“每周远程办公天数”，未改动的多行文本保留原 `formItemId`；合成表单与题目按 ID 清理，剩余 0 行。
- 网关当前只提供 `deepseek-flash`、`deepseek-v4-flash` 等模型，没有独立 Pro/Reasoner；深入思考开关使用配置的 `reasoningModelName`，当前与普通模型相同，不会切换到更强模型；网关返回的 `reasoning_content` 仍会在面板展示。若需更强推理，请在网关新增模型后修改 AI 配置。
- 方案卡出现时自动滚动到卡片顶部，保证「确认并生成」可见；该滚动修复已静态替换，最终 `index.html` SHA256 `4fd3cbca60190cb1d75ba7911e4669524cd572dd658601599a1ef8c63835beb0`，备份 `backups/ai-static-scroll-20261115-pre/`，未重启应用、未改 Nginx。尚未推送 GitHub。

## 十二、2026-11-16 收集单作废与表单级通知权限

- 背景：后台管理员在「后台管理 → 收集单」找不到删除/作废入口；打开通知设置时提示“仅全局管理员可执行此操作”，但设置本身仍能保存。
- 修复：`DemandGuard.consoleFormAllowed` 放行 `/user/form/wx/`（通知二维码、提醒人查询与删除），控制器仍通过 `FormAuthUtils.hasPermission` 校验该收集单的管理权限；新增 `rm_demand_form.voided` 与 `POST /demand-api/admin/forms/{key}/void`，作废后停止新填报、从员工入口隐藏，已有需求与处理记录保留，可恢复。原表单删除仍走「我的项目 → 删除表单 → 回收站」。
- 数据库：`rm_demand_form` 新增 `voided BOOLEAN NOT NULL DEFAULT FALSE`；执行前保存 `backups/void-20261116-pre/rm_demand_form.sql`（root 0600）。首次执行迁移，重试部署时检测为已存在并跳过。
- 构建：后端 53 项隔离测试通过；前端生产构建及 34 项页面回归通过（新增作废、已作废→恢复 2 项）。
- 部署：应用镜像 `sha256:023c3c60…` → `sha256:734380e3bc1e92e5c1a5a2353d1aaf4eebf7e93bbc8e9b6824f57a7d8abdea2a`；JAR SHA256 `9ff0256dab7849cca9a544c8ac4881cf6abaf9b549b5e51d5fd33f4a363deaf4`；前端 150 个静态文件，`index.html` `4fd3cbca…` → `5ec77ce000c939a4a16a8c85198be15eb0cede18acd41517475fb74f810521fc`；先资源后入口，逐文件 SHA256 校验通过；未改 Nginx，其他容器保持运行。
- 真实验证（1024×768）：合成收集单作废后 `/demand-api/forms` 不再返回、公开详情 `voided=true`/`allowAnonymous=false`、后台列表 `voided=true`；公开提交返回“该收集单已作废”；恢复后重新可见。浏览器合成表单卡片显示“作废”，确认后出现“已作废”标签与“恢复”按钮，恢复成功；页面运行错误 0。`/user/form/wx/notify-qrcode` 对维护账户返回 HTTP 200/code 200（非全局后台管理员路径由 53 项隔离测试覆盖，未在线上用独立非全局账户复测）。`/ai/status` 仍为已就绪。
- 首次部署因验收清理脚本使用了错误的表名 `fm_user_item` 触发自动回滚，应用恢复旧镜像；修正为 `fm_user_form_item` 并重试成功。`voided` 列保留，未做破坏性回退。
- 清理：合成表单、配置、权限与需求按确切 `form_key` 清理，剩余 0 行；未触碰真实收集单。
- 回退材料：`backups/void-20261116-pre/` 保留部署前 JAR、静态目录、镜像 ID、`index.html` 哈希与 `rm_demand_form` 转储；旧镜像标记为 `ruima/survey-test:rollback-20261116-void`。回退时先恢复静态目录，再切回旧镜像；`voided` 列保留，不回滚删除。
- 部署来源为本地未提交工作区（后端 HEAD `5176015352771032ccdccafe73d4e3bc4052a78b`、前端 HEAD `5c3cb9dd478540e565d08a9dda7cf5d89a3495fd`；后端 36、前端 29 个修改文件）；尚未推送 GitHub。

## 十三、2026-11-16 超级管理员收集单删除与全局回收站

- 权限：超级管理员（本地 `ac_user.id=1`）可删除任意收集单、恢复任意回收站收集单、彻底删除无需求表单；后台管理员仍限本人创建或 `can_manage` 的收集单。作废权限沿用第十二节。
- 删除语义：`fm_user_form.is_deleted=TRUE` 逻辑删除并记录 `deleted_by/deleted_at`；`rm_demand`、`fm_user_form_data`、附件和公示保留；收集单从后台列表与员工入口隐藏，可在全局回收站恢复。彻底删除仅允许 `rm_demand` 与 `fm_user_form_data` 均为 0 的表单，事务清理原表单关联表及 `rm_demand_form`/`rm_demand_acl`。
- 作废审计：`voided_by/voided_at` 记录操作人；恢复作废清空。
- 数据库：`rm_demand_form` 新增 `voided_by`、`voided_at`、`deleted_by`、`deleted_at`；执行前备份 `backups/delete-20261116-pre/rm_demand_form.sql`。
- 构建：后端 54 项隔离测试通过；前端生产构建及 36 项页面回归通过（新增删除/回收站恢复/彻底删除 2 项）。
- 部署：应用镜像 `sha256:734380e3…` → `sha256:13a0f3c618dc68bcdd1e60a143832bed13e870d7b316847ad397f91ca751b02d`；JAR `5f86c82ef8faafbd605197baa1820b0f58b1b7cb12512648c71af92b465aec7d`；前端 150 个静态文件，`index.html` `5ec77ce0…` → `7190d6b86907d238adc3f2a9ed26f02879f2c9af385962dbf034d22db580590f`；未改 Nginx，其他容器保持运行。
- 真实验证：空收集单作废审计 `voided_by=1`、删除审计 `deleted_by=1`、员工列表隐藏、公开详情 `deleted=true`、提交返回“该收集单已删除”、回收站可见、彻底删除后关联行 0；有 1 条需求与 1 份答卷的收集单删除后回收站显示 1/1，彻底删除被拒，数据保留，恢复后重新可见。1024×768 浏览器删除、恢复、彻底删除（输入名称确认）通过，页面错误 0。合成数据按精确 key 清理，剩余 0 行。
- 说明：全局回收站同时列出历史上已删除的原表单（截图中的两条“未命名问卷”），非本次验收创建，未清理。
- 回退材料：`backups/delete-20261116-pre/`；旧镜像 `ruima/survey-test:rollback-20261116-delete`；新增列保留，不回滚删除。
- 部署来源为本地未提交工作区（后端 HEAD `5176015352771032ccdccafe73d4e3bc4052a78b`、前端 HEAD `5c3cb9dd478540e565d08a9dda7cf5d89a3495fd`）；尚未推送 GitHub。

## 十四、2026-11-26 当前版本与钉钉推送（待配置）

- 240 从旧版本升级到当前构建：JAR SHA256 `02905be22910b2a2e96c326027dee86433d3e603273bf35501cd12d525eace47`，应用镜像 `sha256:c68275e3c1d8f919efcbb9cf1659268cd1844db7a6f4f3d40bff4063ef6f2019`（此前钉钉构建 `ac3bc416…`/`81d238ac…`、`2be711ca…`/`7953417a…`），旧镜像 `ec612908…` 保留为 `ruima/survey-test:20261126-pre-dingtalk`，`81d238ac…` 保留为 `ruima/survey-test:20261126-pre-readskip`；读后跳过修正备份 `backups/read-skip-20261126`、报告 `reports/read-skip-deployment-20261126.json`；最终后端备份 `backups/final-dingtalk-20261126`、报告 `reports/dingtalk-final-backend-20261126.json`；静态 156 个文件，`index.html` `ba184e97ac4d77c4d11dce46b969fdf03cbe1d500a235a6512ad1d4e713c379e`，旧 `index.html` `7190d6b8…`。备份 `backups/dingtalk-20261126-pre`（全库转储、旧 JAR、旧镜像 ID、旧静态），报告 `reports/dingtalk-deployment-20261126.json`。
- 迁移：240 缺失的部门 ACL、部门快照/排序、追问、公示归档、只收集、平台权限、部门主管、必填/消息、单级审批、多主管、钉钉 outbox 已按顺序执行；已有作废/删除/成员管理迁移跳过。升级前计数 2 条需求、2 条已配置收集单、5 个本地用户、6 个原表单。
- 验证：12 个页面（含 `/demand/approvals`、`/demand/messages`、`/demand/admin`）均 200；维护账号 `capabilities` 为全局管理员，后台 4 个收集配置返回 `approvalMode`；`/admin/departments`、`/notices`、`scope=approval` 和 `/admin/dingtalk/status` 均 200。真实浏览器 1024/390 打开后台「钉钉推送」页签，状态、映射、设置区正常且无横向溢出；当前显示“部署总开关未开启或应用凭证缺失”，符合预期。
- 测试：后端 129 项隔离测试通过（DemandWorkflowTest 96、DemandPushTest 6、Oidc 4、AI 23）；前端生产构建通过，94 项页面回归通过。
- 钉钉真实发送未验证：240 的 `secrets/application-test.yml` 尚无 `ruima.demand.dingtalk` 配置，`admin/dingtalk/status` 返回 `configured=false`，没有外呼。需要在 240 secrets 中增加 `ruima.demand.dingtalk`（app-key/app-secret/agent-id/creator-union-id、`link-base: http://192.168.1.240:18000`、`todo-enabled: true`），重启 app 后同步通讯录、确认管理员映射，再只向管理员本人发送测试；不向全体员工发送。若 240 链接只在内网可用，验收时需确认钉钉手机端可达，或使用 237 的公网链接做最终验收。
- 237 尚未迁移钉钉推送：240 真实钉钉测试通过后再按 237 迁移/部署流程执行。
- 回退：恢复旧静态、旧 JAR/镜像并重启 app；新增表和列保留，不做破坏性删除。

## 十五、2026-11-26 钉钉配置页、凭证与 240 真实验证（进行中）

- 钉钉配置独立成全局管理员顶级页 `/demand/dingtalk`，不再放在后台管理页签；页面包含 AppKey、AppSecret、AgentId、链接基址、部署总开关、待办创建人、推送事件/待办开关、安静时段、通讯录同步、映射确认/绑定、测试连接、测试发送和推送日志。AppSecret 只写服务器受控运行时文件，接口不回显。
- 240 新构建已部署：JAR SHA256 `699e4ed43d2f609439193279fc245bef7b8af855d504d42a187f17dd6b5e84f9`，应用镜像 `sha256:a87415ae6cb24fa11287c66a5c6120a2037c5a53e309ba3ae0ee457a41d929de`，静态 `index.html` `5bf0da135a65f0598bc9eabc5e18c5e834fc4e354e0f2d7ab59ae6cb51212368`（旧 `ba184e97…`）；13 个页面（含 `/demand/dingtalk`）200，后端 129 项、前端 94 项回归通过。部署备份 `backups/dingtalk-20261126-pre`，报告 `reports/dingtalk-deployment-20261126.json`。
- 运行时配置：compose 的 app 增加 `./runtime:/data/runtime`，宿主目录 `/data/apps/ruima-survey-test/runtime` 为 0700；配置写入 `/data/runtime/dingtalk.json`（0600），启动时覆盖 secrets 默认值，保存后立即生效并清空 token 缓存。compose 变更前备份 `backups/runtime-config-20261126-pre/compose.yaml`。
- 应用凭证与开关：AppKey、AgentId `5165258519`、链接基址 `http://192.168.1.240:18000` 已保存；部署总开关和推送总开关已开启；状态返回 `configured=true`、`masterEnabled=true`、`enabled=true`，`creatorConfigured=false`，映射 0；测试连接返回 `workToken=true`、`todoToken=true`，耗时约 603ms。配置报告 `reports/dingtalk-config-20261126.json`。
- 通讯录同步：240 调用钉钉通讯录失败，应用返回 `60011 应用尚未开通所需的权限：[qyapi_get_department_list]`；未生成任何映射，也没有向真实员工发送消息。需要在钉钉开发者后台为该应用开通通讯录部门列表、部门成员/用户读权限，并确认应用可见范围覆盖员工；随后在「钉钉配置」页重新同步。
- 真实浏览器检查：1024×768 与 390px 打开 `/demand/dingtalk` 通过，应用配置、应用状态、人员映射、推送设置均显示，配置开关为已选中、状态标签“已启用”，无页面运行错误和横向溢出；截图 `.tools/dingtalk-240-config-1024.png`、`.tools/dingtalk-240-config-390.png`。
- 待办创建人和真实发送尚未设置/验证：同步成功后需在页面确认管理员映射、点击「设为创建人」保存创建人 unionId，再只向管理员本人发送测试工作通知和待办。当前 240 本地用户 5 个，维护管理员本地 ID 为 1；通讯录同步后可将其邮箱匹配项或手工绑定项设为创建人。
- 237 尚未迁移钉钉推送；240 真实发送、审批/待填报待办闭环验证通过后再迁移。另：本次修复了 `DemandPush.nextAttempt` 的时区换算，按 Asia/Shanghai 转绝对时间，避免容器 UTC 时首次派发被推迟 8 小时；后端 129 项测试覆盖。

## 十六、2026-11-26 钉钉代码复核对齐修复

- 测试发送部分成功：工作通知发送成功后，待办创建失败不再整体报错；接口返回 `taskId`、`todoStatus=FAILED` 和 `todoError`，前端提示“工作通知已发送、待办失败”，避免管理员误以为全部失败而重复发送。待办未启用、未配置创建者或缺 unionId 时返回 `SKIPPED` 及原因。
- 通讯录同步冲突：邮箱唯一命中的本地账户已被其他钉钉账号占用时，先释放 `INVALID/停用` 的旧映射；仍被有效映射占用则标记 `CONFLICT` 且不再写 `user_id`，避免 `UNIQUE(user_id)` 导致整次同步回滚。
- 派发重新解析映射：工作通知与待办创建在派发时按当前 `CONFIRMED` 映射重新解析，不再使用入队快照；解绑后已排队消息跳过并标记 `NO_MAPPING`，确认映射后重试可正常发送。派发同时把当前 `dingtalk_user_id/union_id` 回写推送行。
- 完成/取消覆盖更多状态：`completeApprovalStep`、`completeRequired`、`cancelDemand`、`cancelForm` 现在覆盖 `PENDING/SENT/FAILED/SENDING`；未创建待办的失败行直接取消，已创建或正在创建的行写 COMPLETE/DELETE，派发时若父待办仍未创建则按父状态重试或跳过，避免遗留待办。
- 测试：后端 133 项通过（DemandPushTest 10，新增测试发送部分成功、FAILED/SENDING 完成、解绑后派发跳过、同步冲突不绑定；DemandWorkflowTest 96、Oidc 4、AI 23）；前端生产构建与钉钉页测试通过。新 JAR 已部署 240，部署后复验测试发送、解绑后派发和同步冲突。
- 2026-11-26 修复版部署与复验：JAR SHA256 `cb4571162e107a9f3143e206c49f24f5e3aaf6255541e6a73f57e960053e2af1`，镜像 `sha256:0fc5bb372cdfebd0210387852e049de25d7b84e44ab3b3aca7679b070228bcc1`，`index.html` `e43a8a75e74a644fd19b05124b655dfa68fbc2816f66eab37328453bc159b111`；13 个页面 200，钉钉状态 200、`configured=true`。通讯录同步返回 users=3、departments=2、matched=2、pendingConfirm=0、unmatched=1、conflict=0、invalid=0；测试发送返回 `taskId=3457214392467`、`todoTaskId=task6e894e85295d1eb184fef3d16cfb4298`、`todoStatus=SENT`。冲突/解绑/FAILED 分支由 133 项隔离测试覆盖。

## 十七、2026-11-26 轮次模型与必填统一部署

- 240 已部署：JAR `30a12b5aa90ffd75fd4edb4f742e15f80a5b30e10355146e7b0314494e91dbb9`，镜像 `sha256:68a4b0c5f0f68296a44c692f148cadb6018f0fc09f5743645d35aa4c7596827c`，`index.html` `f54e8935c398ec0677ed936abf72effaa4698972386d20cc00bc13bc6c71eadc`，13 个页面 200。迁移 `roundModel` 首次执行成功；`requiredAcl` 首次在 `rm_demand_required` 与 ACL 的排序规则 JOIN 处失败，补 `ALTER TABLE rm_demand_required CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci` 后按条件跳过已完成部分；`required` 列已存在，240 旧必填数据为空，无需回填。
- 必填统计接口在 MySQL 下因 ACL 用户与部门字段排序规则不同触发 1267，已改为两条独立查询合并；240 重新部署后 `/admin/forms/EpA5AG0f/required-members` 返回 `roundMode=SINGLE`、`roundDeadline=null`、`reminderMode=DEFAULT`、`subjects=[]`、`stats.total=0`，接口正常。
- 1024/390 真实浏览器打开「1」收集单的收集配置和成员权限：轮次模式「不启用轮次/周期」、周期「每天/每周/每月/每季度」、每周几、提醒「不提醒」；成员权限显示「全选必填」「可填报成员全部必填」「本轮截止」；1024 和 390 均无横向溢出。截图 `.tools/collection-240-config-1024.png`、`collection-240-members-1024.png`、`collection-240-members-390.png`。
- 后端 136 项（DemandWorkflowTest 99、DemandPushTest 10、Oidc 4、AI 23）、前端 88 项需求页回归通过。237 尚未迁移本轮改动。
- 2026-11-26 复核修复与再次部署：历史单轮只写 `round_end_time` 时 `roundDeadline` 回退并在此后保存时迁入 `end_time`；`SELECTED` 保存配置时补齐 required ACL 的 `can_fill`；历史周期 `round_day=NULL` 在前端显示「不指定（沿用原周期）」并保存 `null`，不再重置进行中的轮次；切换周/月/季时校正越界锚点；`formDue` 按轮次模式取整单或本轮截止；桌面成员表压缩列宽，移动端改为名称单元格内 2×2 权限复选。
- 新增幂等迁移 `ruima-demand-migration-20261127-round-backfill.sql`、`ruima-demand-migration-20261127-required-backfill.sql`，部署脚本在列存在时也执行回填，修复 `requiredAcl` 半途失败后无法补跑的问题。240 执行结果 `roundBackfill=applied`、`requiredBackfill=applied`；核对两个 SINGLE 表单均为 `round_no=1`、`round_start_time` 已回填、`round_end_time=NULL`，`single_missing_start=0`，`selected_required_not_fillable=0`。
- 修复版部署：JAR SHA256 `e818592675081f2fa60c5535dee2fcb0b7de90a7f29d3f60178ef69005b49cfd`，镜像 `sha256:fbe477f621fe7896d97f74e704c722d8c280756bbc85f434758db9175333f3de`，`index.html` `1dd4e709c8090ebbc304ed51a3b18037bd6f08e14c3e5049c53755dcdba2eeb2`，13 个页面 200。后端 140 项（DemandWorkflowTest 102、DemandPushTest 11、Oidc 4、AI 23）、前端 89 项需求页回归通过。
- 真实浏览器复验：required API 返回 `roundMode=SINGLE`、`roundStarted=true`；历史周期空锚点选中「不指定（沿用原周期）」；1024 成员表操作列右边界 1000px、完整可见；390/320 成员名称单元格显示 4 项权限复选，页面无横向溢出。截图 `.tools/collection-240-config-1024.png`、`collection-240-members-1024.png`、`collection-240-members-390.png`、`collection-240-members-320.png`。代码未提交、未推送；237 未迁移。
- 2026-11-26 成员授权与轮次补丁再次部署：`rm_demand_acl`/`rm_demand_acl_dept` 部分更新未传 `canFill/canHandle` 时保留原值；`hasOtherManager` 排除停用账户；周期收集配置保存时不再把 `round_end_time` 提升为整单截止；不启用轮次的手工下一轮改为更新整单截止并清空 `round_end_time`。最终 JAR `6d7f026fe646d9bf809c73a7a8b26e7ed8211e26ae5b0c2f3f670f8ca34e3e13`，镜像 `sha256:1d2c36fbc7b999230cc740d77d7dad6d07b17bdf1f2790d8c46b27a5aaade112`，`index.html` 不变 `1dd4e709…`，13 个页面 200；后端 143 项测试通过，required API 复验 200 且 `roundStarted=true`。部署脚本改为每次使用独立备份目录与回退标签（本次 `backups/round-fix-20261126-151719`、`ruima/survey-test:pre-20261126-151719`），避免二次部署覆盖首次回退材料。

## 十八、2026-11-26 消息默认未读、必填联动与仅微信表单防抖

- 消息中心默认「未读」，可切换「全部」。
- 成员/部门权限勾选必填时同步勾选并锁定填报，批量「全选必填」同样联动；后端 `DemandForms`/`DemandDepartments`/`DemandRequired` 与兼容 `/required-members` 统一把 required 行写成 `can_fill=TRUE`，两个回填迁移同步修复历史行。240 核对 `rm_demand_acl`/`rm_demand_acl_dept` 中 `required=TRUE AND can_fill=FALSE` 为 0。
- `/s/Dzd7Wxjt` 闪烁根因：该表单 `fm_user_form_setting.settings.onlyWxWrite=true`、`recordWxUser=true`，桌面端 `/wx/jsapi/authorization/url` 返回 `data:null`，旧代码执行 `location.href=''` 导致页面反复刷新。修复为仅在微信环境尝试授权、等待有效地址、非微信或空地址显示「请在微信客户端打开链接」，只有有效且不同于当前页的地址才 `location.replace`。该表单仍保持仅微信填写；如需桌面填写需在填写设置中关闭「仅在微信中打开」。
- 前端 91 项需求页回归（新增批量必填联动、仅微信表单防抖 2 项）、后端 144 项通过。240 部署 JAR `73c0f0a87fc0cd3412efad8f710d6515ad732e4aef0160dcf70337f8d2e370da`、镜像 `sha256:508120a7b45ec6cf9fcf2f3c083e7993c65c8dd262be84b2ee9d57e94b102be9`、`index.html` `a4fae3d56e91913f1eca1eecb6217c2405b6c7ba679fc184aba661da9e8f259f`，13 个页面 200，备份 `backups/round-fix-20261126-160829`。

## 十九、2026-11-26 Dzd7Wxjt 关闭仅微信填写（仅该表单）

- 原因：`Dzd7Wxjt` 的 `fm_user_form_setting.settings.onlyWxWrite=true`，填写设置页开启「微信答题次数限制」会自动同时打开 `onlyWxWrite` 和 `recordWxUser`；桌面端授权地址为空时旧代码刷新循环，前次已修复为提示「请在微信客户端打开链接」。按用户选择，仅修正该表单，不改设置页联动或产品默认。
- 变更：通过 `POST /user/form/setting/save` 提交 `{formKey:"Dzd7Wxjt", onlyWxWrite:false, recordWxUser:false, wxWriteCountLimitStatus:false}`；后端按 `settings.putAll` 合并，33 个设置键中仅这三项变化，其他字段不变。关闭微信次数限制是因为该表单原 `wxWriteCountLimit=1`，桌面提交的 `wxOpenId` 为空，第一次提交后第二条会被「该微信已经提交过数据」拦截。变更前完整设置保存于 `.tools/dzd7wxjt-setting-before-20261126.json`。
- 验证：`GET /user/form/setting/Dzd7Wxjt` 三项均为 `false`，其他键数量与值不变；`GET /user/form/public/settings/Dzd7Wxjt` 返回 `onlyWxWrite:false`、`recordWxUser:false`；`GET /user/form/setting-status?formKey=Dzd7Wxjt&type=1&wxOpenId=` 连续两次返回 `data:true`。
- 真实浏览器（维护管理员登录）1024×768 与 390×844 打开 `/s/Dzd7Wxjt`：主框架导航次数 1，无刷新循环；显示标题「员工满意度与体验反馈调查」和两道题，不出现「请在微信客户端打开链接」，无页面错误；未提交真实答卷。截图 `.tools/form-240-flicker-1024-5s.png`、`.tools/form-240-flicker-390-5s.png`。
- 注意：设置页联动未改，以后重新开启「微信答题次数限制」或「获取微信用户个人信息」时 `onlyWxWrite` 会再次变为 true；如需桌面填写需再次关闭，或另行修改联动。本次未改代码、未重新构建，240 应用版本不变（JAR `73c0f0a8…`、`index.html` `a4fae3d5…`）。

## 二十、2026-11-26 唯一管理员自己填报后的新需求提醒

- 现象：910004 于 18:56 提交 `Dzd7Wxjt`，`rm_demand` 已生成 `f9c79c57-9604-4963-a476-3fd30759c17e`，但 `rm_demand_notice` 没有对应消息。该收集单 `rm_demand_acl` 只有 910004（`can_fill=1, can_manage=1`），而 `DemandNotices.newDemand` 原本只通知除提交人以外的单据管理员，收件人为空，因此站内消息与钉钉推送都没有产生。
- 修复：`DemandNotices.newDemand` 先取管理员集合；仅当提交人是唯一管理员时保留本人，否则继续排除提交人。存在其他管理员时行为不变；审批中的需求仍在审批完成后才发 `NEW_DEMAND`。新增 2 项隔离测试，后端 146 项通过（DemandWorkflowTest 108、DemandPushTest 11、Oidc 4、AI 23）。
- 部署：240 JAR SHA256 `8474016ffb305d4b1fbebe47e35922da5260c5ca9620a98412a5e72432678f2a`，镜像 `sha256:b21edfe76d072d31dfdb02c4f52ebda89d6a7755368253bf3e46217232996350`，`index.html` 不变 `a4fae3d56e91913f1eca1eecb6217c2405b6c7ba679fc184aba661da9e8f259f`，13 个页面 200；备份 `backups/round-fix-20261126-190625`，回退标签 `ruima/survey-test:pre-20261126-190625`；迁移结果为 skipped/applied 的幂等组合。
- 历史数据：对 `f9c79c57-9604-4963-a476-3fd30759c17e` 回填一条 `NEW_DEMAND` 站内消息给 910004，`read_at IS NULL`，标题十六进制核对为「有新的需求待处理」。回退：`DELETE FROM rm_demand_notice WHERE demand_id='f9c79c57-9604-4963-a476-3fd30759c17e' AND kind='NEW_DEMAND';`
- 注意：钉钉工作通知仍受「钉钉配置」中 `NEW_DEMAND` 开关控制，默认关闭，本次未改默认；消息中心页面需以 910004 登录确认。代码未提交、未推送；237 未迁移。
- 钉钉补充（2026-11-26 19:17）：240 的 `rm_demand_push_setting` 原先只有 `enabled=true`，`event.NEW_DEMAND.work` 未开启；`rm_demand_dingtalk_user` 中「王浩的浩」（`2742276725909073187`）原绑定维护管理员用户 1，910004 没有映射，因此即使生成站内消息也不会推送。已通过 `/demand-api/admin/dingtalk/settings` 开启 `NEW_DEMAND` 工作通知，并把该钉钉账户改绑 910004（`match_source=MANUAL`、`CONFIRMED`）。用维护管理员向 `Dzd7Wxjt` 提交一条测试答卷（`fm_user_form_data.id=211768`，需求 `efea2c02-9511-47df-ba46-b66de886d1a7`），19:17:58 工作通知状态 `SENT`，标题「【瑞玛问卷】有新的需求待处理」、内容「非常满意」、链接到该需求；910004 的站内消息同时生成。该测试需求可按需在待我处理中删除。
- 免打扰：默认 `quiet.start=20:00`、`quiet.end=08:00`；`nextAllowed` 支持 `quiet.bypass.<kind>`，但设置接口 `allowedKey` 目前只允许 `quiet.bypass.APPROVAL`，因此 20:00 后产生的 `NEW_DEMAND` 工作通知会延迟到次日 08:00。白天验收不受影响。
- 通知内容完善（2026-11-26 19:39 部署）：`NEW_DEMAND` 站内消息与钉钉工作通知改为三行——单据（`fm_user_form.name`）、填报人/部门/时间、单号/内容；匿名只显示「填报人：匿名」，不显示姓名和部门。部门取 `rm_demand.department` 的提交时快照，240 当前尚未建部门，因此显示「部门：无」。JAR `604704f8816825bb09c23d5a971cc7c8844c0114450162c843055a44715f111d`、镜像 `sha256:607dae16729fb02df3d4423659afffe32db3be9495bc41f14706200d0be7e62c`、`index.html` `1d4af960a02f3de3106a332f86e79e2edd57a96f8a3949c6ce9405775fb8e77e`，备份 `backups/round-fix-20261126-193648`、回退标签 `ruima/survey-test:pre-20261126-193648`；后端 148 项、前端 92 项回归通过。维护管理员测试答卷 `211769`、需求 `048488fd-e668-4527-97f4-c3c86cfd67ac`，19:40:20 工作通知 `SENT`，内容为三行；该测试需求可按需删除。
- 换行调整（2026-11-26 19:57 部署）：正文拆为四行（单据 / 填报人+部门 / 时间 / 单号+内容），钉钉 action_card 把每行渲染为 Markdown 列表项，避免多行被合并成一长段；站内消息桌面 clamp 4、移动端 5。JAR `1f2188b777f5e08d0aad37e660e5dbeec38f1b5d583da839f89ac61ee47723af`、镜像 `sha256:2cfd74a728419277d0cbc76f73a8a43a4145c639e68464c7b3c0773d517d3be5`、`index.html` `19907867a6ee8a09ab164ce974057327555a92c2c599db82e1edaee43d65a11c`，备份 `backups/round-fix-20261126-195517`、回退标签 `ruima/survey-test:pre-20261126-195517`；后端 148 项通过。维护管理员测试答卷 `211770`、需求 `9c5a6dd2-a451-4019-b235-72798cd93f4e`，19:58:26 工作通知 `SENT`，正文为四行；该测试需求可按需删除。
- 删除最后一行（2026-11-26 20:21 部署）：按用户要求去掉「单号+内容」行，正文固定三行——单据 / 填报人+部门 / 时间；钉钉仍按 Markdown 列表逐行显示，站内消息桌面 clamp 3、移动端 4。JAR `ae614c7b86a67b0fdaed72c042eae7367d418f0e5de107a756e0142ee61e8dee`、镜像 `sha256:57770c74f64762c23a375568806e4d2b6e87d931ea6cc45091bebdd1ed3414b6`、`index.html` 回到 `1d4af960a02f3de3106a332f86e79e2edd57a96f8a3949c6ce9405775fb8e77e`，备份 `backups/round-fix-20261126-201918`、回退标签 `ruima/survey-test:pre-20261126-201918`；后端 148 项、前端多行用例通过。维护管理员测试答卷 `211771`、需求 `e65ac884-6ad5-4f43-8648-730e99267124`，站内正文已核对为三行；因进入 20:00–08:00 免打扰，工作通知为 `PENDING`，计划 08:00 发送，删除该测试需求会同时取消。
- 验收与审批路径时间修复（2026-11-26 21:29 部署）：13 项通知场景（普通成员、多管理员、匿名、部门继承、审批通过/驳回、只收集/作废、回复/分派/追问/结果/公示、无映射、免打扰、必填提醒、消息中心）全部通过，测试需求、部门、账号已清理，`EpA5AG0f` 配置与 ACL 已恢复。验收发现审批通过后补发的 `NEW_DEMAND` 时间比实际早 8 小时（05:01 vs 21:01），原因是审批路径把数据库 `create_time` 当 Timestamp 再做 Asia/Shanghai 换算；改为查询 `CONCAT('', create_time)` 取 `yyyy-MM-dd HH:mm`，提交与审批路径统一。JAR `3b7c643d3966940f1e1d46748cea043ae3e0ee9c4850184e4d5cea44a6fd355d`、镜像 `sha256:a34421a6e6ddc4e40a5711ff544c7ef80bc219dd2a70c7147e4233162f2a83a6`、`index.html` 不变 `1d4af960…`，备份 `backups/round-fix-20261126-212658`、回退标签 `ruima/survey-test:pre-20261126-212658`；后端 148 项通过。复跑 13 项场景全部通过，N6 审批后 `NEW_DEMAND` 时间已为实际提交时间 21:30。
- 钉钉姓名匹配（2026-11-26 22:08 部署，仅后端）：`DemandDingTalkDirectory.sync` 在邮箱缺失/未命中时按姓名唯一匹配，重名双方标 `CONFLICT` 待手工处理；新增 `DemandPushTest` 两项（唯一姓名匹配、重名冲突），后端 150 项通过（DemandWorkflowTest 110、DemandPushTest 13、Oidc 4、AI 23）。240 JAR `70c989d977fe9b805534adaed10c3c3c11beb5b9b6a584845f331f1b4517a93f`、镜像 `sha256:7e79d62b21b06d4a180141e67d4fca11589dcd6455dc04c0fb2d7f6c8389f4fd`、`index.html` 不变 `1d4af960…`，备份 `backups/round-fix-20261126-220621`、回退标签 `ruima/survey-test:pre-20261126-220621`；237 随后部署同 JAR、镜像 `sha256:4a5adcc543c0b80ef5923f5fc541a96ba688416f11c965d72177db42d1a20fee`、回退标签 `ruima/survey:pre-notify-20261126-140911`，同步 100 人 matched=100、pendingConfirm=1、unmatched=0，确认后 confirmed=100（石博文已创建 Casdoor/本地账户并加入市场部）；代码未提交、未推送。

## 二十一、2026-11-29 评审修复部署

- 部署内容：列表补 `departmentText`（ROW_SELECT 增加 `d.department,d.anonymous`）、导出不再重复读取答卷、员工端列配置改读 `/demand-api/forms/{key}`、状态页签仅在收集单下钻后显示并移到标题与工具栏之间、后台恢复「填报人部门」列、设计器仅离开 `/project/form` 时兜底保存并在发布前确认保存落库、构建加载器增加替换命中断言。
- 构建校验：后端 JAR SHA256 `ddd33a0730a5bf40d4fa631adb487e036e377ad5da7e287ee68579cc6abd5d9b`；前端 158 个静态文件，`index.html` SHA256 `10f33c5c68a4f454c22b596ef0f51c14028387f3edcea1c9cb2102b6e46c4ee5`（旧 `621c0dff…`）；应用镜像 `sha256:f9cdc55e0f2766a6654eafca8546097efabae2a93239ce95c5c5b8dadd70539c`（旧 `346ced68…`）。
- 迁移：除幂等回填 `roundBackfill`、`requiredBackfill` 为 applied 外均 skipped，`columnConfig` skipped。
- 验证：13 个页面 200；维护账号 `scope=managed` 列表 total 12，`status=open` 12、`closed` 0，行含 `departmentText`；`/demand-api/forms/{key}` 返回 7 列 `columnConfig`；导出 xlsx 返回 200、4902 字节。1024×768 浏览器：卡片总览无状态页签，下钻后页签位于收集单标题与筛选工具栏之间，「我的需求」无错误提示、页面错误 0；截图 `.tools/tabs-240-overview-1024.png`、`.tools/tabs-240-drill-1024.png`、`.tools/mine-240-1024.png`。
- 观察：该收集单配置 8 列，1024 下表格内部横向滚动，页面本身无溢出；如要求 1024 不横向滚动，需压缩列宽或减少显示列。
- 回退：标签 `ruima/survey-test:pre-20261129-224002`；备份 `backups/review-fix-20261129-224002`，报告 `reports/review-fix-20261129-224002.json`。回退时先恢复静态，再切回旧镜像；新增列保留。
- 2026-11-29 补充静态部署：进入收集单后隐藏顶部「待我处理/获授权总表」范围切换，避免在表单内误点范围后退回列表、再次进入看不到状态页签；仅更新静态（158 个文件，`index.html` `161ee715a677751fc88167dfa9adb278ed151ad2424c14a79df64329f82ecb49`，旧 `10f33c5c…`），未重启应用、未改 Nginx；备份 `backups/static-hide-scope-20261129-230124`，报告 `reports/static-hide-scope-20261129-230124.json`。1024 核对：总览保留范围切换且无页签；获授权总表下钻仅状态页签、连续进入稳定；待我处理下钻不显示范围切换与页签；页面错误与失败请求 0。
- 部署来源为本地未提交工作区（含 11-28 改动与本次评审修复）；尚未推送 GitHub；237 未更新。

## 二十二、2026-11-29 待我处理与获授权总表合并

- 变更：待办页移除「待我处理/获授权总表」范围切换，改为统一下钻页签「待我处理 / 未完结 / 已完结 / 全部」，默认待我处理；后端 `/requests`、`/export/requests` 增加 `pendingOnly`，在 `scope=table` 上复用 `DemandScope.pending`，与 `scope=pending` 结果一致；卡片汇总改用 `scope=table`（显示需求总数与待办数）；待办页签的表格列继续跟随收集单列配置。
- 构建：后端 JAR SHA256 `8ea6967cdbd45ea0a3c385ad038adcc6e06f633b5a5961bc2ae28ef5233268d7`；前端 158 个静态文件，`index.html` SHA256 `0ebe2977514bc427a9358e38e14d13635d0df09ee1db5df08379b89c2611dd99`（旧 `161ee715…`）；应用镜像 `sha256:791221fbcbca19edcfee62ea329c9b6609246cd05de8fc8ffe6c26b2477def88`（旧 `f9cdc55e…`）。
- 迁移：除幂等回填 `roundBackfill`、`requiredBackfill` 为 applied 外均 skipped。
- 验证：后端 153 项通过（DemandWorkflowTest 113）；前端全量需求回归 97/99，两项失败均为合并后的用例预期（导出改为 `scope=table&pendingOnly=true`、列异步加载后测量省略号），修正后两项复跑通过。240 维护账号 `scope=table&pendingOnly=true` 11 条与 `scope=pending` 11 条一致，`all` 12、`open` 12、`closed` 0；导出 xlsx 返回 200、4827 字节；1024 浏览器页签顺序与默认「待我处理」正确，列表列跟随收集单配置（10 列），切换页签请求参数正确，无页面错误与失败请求；截图 `.tools/merge-pending-1024.png`、`.tools/merge-open-1024.png`、`.tools/merge-all-1024.png`。
- 观察：该收集单配置 10 列，1024 下表格内部横向滚动，页面本身无溢出。
- 回退：标签 `ruima/survey-test:pre-20261129-232337`；备份 `backups/merge-tabs-20261129-232337`，报告 `reports/merge-tabs-20261129-232337.json`。回退时先恢复静态，再切回旧镜像。
- 部署来源为本地未提交工作区；尚未推送 GitHub；237 未更新。

## 二十三、2026-11-29 经办人仅待办、总表限管理员

- 权限口径：`scope=table`（列表、汇总、导出）非全局仅允许**收集单创建人（`f.user_id`）或单据管理员（`canManage`）**；经办人只保留 `scope=pending`。`DemandAccess.table` 保留经办/管理用于详情、元数据与附件，不影响经办人处理分派给自己的需求。
- 前端：待办页卡片对经办人只请求 `pending` 汇总（只显示有待办的单据）；管理员/全局再请求 `table` 汇总并按 formKey 合并；下钻页签仅 `selectedFormManage`（canManage/全局）显示「未完结/已完结/全部」，经办人只保留待办（页签组隐藏）；待办页签 `scope=pending`，其余页签 `scope=table`；撤销上一轮 `pendingOnly` 参数。
- 构建：后端 JAR SHA256 `a3a5c5ec843c065a4f51427562272df7f9d5df99d74578c9e4ef1de78d3ce6ca`；前端 158 个静态文件，`index.html` SHA256 `1eaec3ac2de7cbc0c43670fc80e28e3f126b586f4bc9662344cde23f4df49c10`（旧 `0ebe2977…`）；应用镜像 `sha256:ca8ae36ed81c738062a7a0fd8046be3946cebd384acff4d3dd8b40af846a5c8a`（旧 `791221fb…`）。
- 迁移：除幂等回填 applied 外均 skipped。
- 验证：后端 153 项通过（DemandWorkflowTest 113，含经办人 table 列表/汇总/导出为空、pending 正常、详情可用）；前端全量需求回归 101/101 通过。240 维护管理员（全局）`scope=table` 12、`scope=pending` 11、汇总 2/2，导出 xlsx 200、4901 字节；1024 浏览器四页签/默认待我处理/列配置/切换参数正确，无页面错误；经办人范围由后端用例与前端 `handlerOnly` 角色用例覆盖（240 未用真实经办人令牌复测）。
- 观察：该收集单配置 10 列，1024 下表格内部横向滚动，页面本身无溢出。
- 回退：标签 `ruima/survey-test:pre-20261129-234819`；备份 `backups/handler-only-20261129-234819`，报告 `reports/handler-only-20261129-234819.json`。回退时先恢复静态，再切回旧镜像。
- 部署来源为本地未提交工作区；尚未推送 GitHub；237 未更新。

## 二十四、2026-11-30 经办人经办范围与三页签

- 权限：新增 `scope=handled`（当前经办人=本人且所属收集单可经办，不限状态），列表/汇总/导出复用；`scope=table` 仍仅创建人/单据管理员/全局；`DemandAccess.table` 保留详情、元数据与附件，不影响经办人处理。
- 前端：待办页取消「待我处理」页签，只保留 `未完结 / 已完结 / 全部`，默认未完结；经办人三项请求 `scope=handled`，管理员/全局请求 `scope=table`；卡片总览用 handled + table 合并（经办人只显示其经办单据，含仅已办结的），列配置跟随收集单；批量操作在未完结页签。
- 构建：后端 JAR SHA256 `e8d20a230c8eaa9d2c14002dd5dd8dd996432e0f201ed3cd39b9a720ee3ba6ca`；前端 158 个静态文件，`index.html` 最终 `aebaf67b248ffc9f8eb6568bf0d168c1ce8550f3800236128fe10b42ded5ab36`（首次 handled 构建 `ab2b7c19…`，静态修复 `handled-fix-static-20261130-075856`；旧 `1eaec3ac…`）；应用镜像 `sha256:b24f3cd1cb504b8f9a8caac64a2661feed0556538bb31f70b1b71d995502e6ea`（旧 `ca8ae36e…`）。
- 迁移：除幂等回填 applied 外均 skipped。
- 验证：后端 154 项通过（DemandWorkflowTest 114）；前端全量需求回归 101/101 通过（宽表测量已补列加载等待，发布深链单独复跑通过）。240 维护管理员（全局）`table&status=open` 12、`handled` 0、汇总 table 2 / handled 0，导出 table 4901 字节、handled 3805 字节；1024 浏览器三页签（未完结默认）/`scope=table`/列配置/卡片正常，无页面错误；经办人范围由后端用例与前端 `handlerOnly` 角色覆盖（240 未用真实经办人令牌复测）。
- 观察：该收集单配置 10 列，1024 下表格内部横向滚动，页面本身无溢出。
- 回退：全量部署标签 `ruima/survey-test:pre-20261130-075318`，备份 `backups/handled-tabs-20261130-075318`、报告 `reports/handled-tabs-20261130-075318.json`；静态修复备份/报告 `handled-fix-static-20261130-075856`。回退时先恢复静态，再切回旧镜像。
- 部署来源为本地未提交工作区；尚未推送 GitHub；237 未更新。

## 二十五、2026-12-04 附件提交校验与静态补齐

- 背景：历史附件只有文件名、没有地址，根因是 el-upload 未携带 token 导致上传 403，生成器仍把响应当成成功；237 已部署 token 与展示修复。本次补充提交时校验：后端 `DemandFormFields.brokenAttachments` 递归检查 `upload`/`image_upload` 字段，`DemandSubmission.before` 对坏附件返回 409；前端填报页 `submitForm` 同步拦截。
- 构建：后端 160 项（DemandWorkflowTest 120）通过；JAR SHA256 `55086c04dcc4b1371d4b2fd53f489abc386d0b85acf788526d03daeda92c7ddb`。前端生产构建通过，全量 e2e 114 项通过；静态 157 个文件，`index.html` SHA256 `cee9151f2b6341c661c44f43a27c37967ce45cb925533ba9f12d2c278e0fd36b`，web 包 `a81d2297…`。
- 部署：应用镜像 `cab49832…` → `sha256:ab0134b4135f9f49b5f6f1ff4f1e2126320a0dfeffa5765bc7d264d6e6024739`，旧镜像保留为 `ruima/survey-test:pre-attachment-guard-20261204-183550`；无数据库迁移；静态先资源后 `index.html`，逐文件 SHA256 校验通过；备份/报告 `attachment-guard-20261204-183550`。
- 验证：13 个页面 200；`capabilities`、后台收集单、审批范围、通知接口正常；真实浏览器在 `EpA5AG0f` 上传合成小图，请求携带 `token`、返回 200，合成文件已按精确路径删除；调用 `/user/form/data/create` 提交 `upload_files: [{name: "SYN-ATTACH-GUARD.jpg"}]` 返回 `code=409`，`fm_user_form_data` 8→8、无残留；需求 12、收集配置 2、用户 5、原表单 6 前后一致。
- 回退：从 `backups/attachment-guard-20261204-183550` 恢复静态，切回 `ruima/survey-test:pre-attachment-guard-20261204-183550` 并重启 app；无数据库变更。237 未重新部署；代码已本地提交（后端 `fad063d`、前端 `43806a5`），未推送。

## 二十六、2026-12-04 240 登录入口修复

- 现象：打开 240 后点击登录跳到 `http://wanghao.yun:9999`，页面空白或 502，无法进入登录表单。
- 原因：`secrets/application-test.yml` 的 `ruima.oidc.authorization-endpoint` 指向 `http://wanghao.yun:9999/login/oauth/authorize`；240 上 `wanghao.yun` 无法解析，办公网访问也返回空响应。`jnrmdq.cn:9999` 从 240 和办公网均返回 200，与 237 的登录入口一致。
- 变更：仅将 240 的 `authorization-endpoint` 改为 `http://jnrmdq.cn:9999/login/oauth/authorize`；备份 `secrets/application-test.yml.bak-oidc-20261204`（root 0600），报告 `reports/oidc-entry-20261204.json`；重启 app 后 `healthy`。未改代码、未改 237。
- 验证：`/auth/oidc/start` 返回 origin `http://jnrmdq.cn:9999`，`redirect_uri` 仍为 `http://192.168.1.240:18000/auth/oidc/callback`；真实浏览器点击登录进入 Casdoor 登录表单（标题 `Ruima Electric`，用户名/密码/Sign In），页面错误为 0；13 个页面 200。
- 未在自动化中填写账号密码，完整登录仍由用户使用本人账号验证。
- 回退：恢复上述备份文件并重启 app；本次仅改 240 配置，无代码变更，237 不受影响。

## 二十七、2026-12-04 附件缩略图、点击下载与导出附件列

- 背景：240 需求 `REQ-20261204-1D2923FB` 的两个附件链接点击无反应。核实附件 URL 与磁盘文件均正常；后端日志在 20:20 出现 429，原因是 `DemandRateLimit` 以 `remoteAddr` 为键，经 Nginx 反代后所有用户共享 `127.0.0.1` 的 30 次/分钟额度；同时 axios 对 blob 业务错误静默 resolve，前端只显示笼统结果。
- 代码：限流按登录用户或 `X-Real-IP` 分桶，查询 30 次/分钟、附件 120 次/分钟；详情附件改为缩略图卡片，点击缩略图或文件名授权下载，图片保留「预览」，Blob 按 URL 缓存并在抽屉关闭时释放；axios 解析 blob 业务错误；导出在内容列后新增「附件」列（文件名和下载地址，坏附件标“未上传成功”）。
- 构建：后端 164 项（DemandWorkflowTest 121、DemandRateLimitTest 3）通过；JAR SHA256 `dc63f924c4c197c3af0662dfd64dcc2270b16f24003917e1167ef10e0db373a8`。前端生产构建通过，全量 e2e 115 项通过；静态 157 个文件，`index.html` SHA256 `e894cf6b5513ab0adc32b205e058256fae38bcbcc587b79b16e5f753b2d85f42`。
- 部署：应用镜像 `sha256:ab0134b4…` → `sha256:326d00de88719902e51771b9ab96561b50f40d9380af224e1b88a035bcce7544`，旧镜像保留 `ruima/survey-test:pre-attachment-ui-20261204-212242`；无数据库迁移；备份/报告 `attachment-ui-20261204-212242`；静态首版 `5a17a108…` 的缩略图仅接受 `image/*`，与授权下载返回的 `application/octet-stream` 不符；修正后仅重发静态，最终 `index.html` `e894cf6b…`，备份/报告 `static-attachment-ui-fix-20261204-220444`，应用未重启。补充验证报告 `reports/attachment-ui-verify-20261204.json`。
- 验证：13 个页面 200；维护账户登录后对 `REQ-20261204-1D2923FB` 的两个附件分别下载返回 200（各 2,413,550 字节）；真实浏览器打开该需求详情，两处附件均渲染缩略图，点击文件名触发下载，点「预览」打开大图弹窗，页面错误为 0；导出 xlsx 含「附件」表头、`.png` 文件名与 `/u/` 地址；直接访问 18001 连续 121 次附件请求返回业务码 429，换 `X-Real-IP` 后返回 403（未被同一桶限流）；线上 bundle `chunk-7c47d2ad.91ebf113.js` 含 `attachment-thumb`。需求 14、收集配置 2、用户 5、原表单 6 前后一致。
- 回退：从 `backups/attachment-ui-20261204-212242` 恢复静态，切回 `ruima/survey-test:pre-attachment-ui-20261204-212242` 并重启 app；无数据库变更。237 未重新部署；代码已本地提交（后端 `fad063d`、前端 `43806a5`），未推送。

## 二十八、2026-12-05 单据管理员录入与批量导入

- 功能：单据管理员（全局管理员或本单 `can_manage`）可在「待我处理」或「需求总表」下钻页单条录入、下载模板或粘贴表格批量导入；导入前逐项预览、编辑、删除，确认后前端按行调用单条接口。录入仍写原答卷 `fm_user_form_data` 再生成 `rm_demand`，跳过部门主管审批（`approval_status/approval_mode=NONE`），`submitted_by` 记录录入人并写 `AUDIT` 时间线；填报人非录入人时仅给填报人发一条站内 `NEW_DEMAND`。详情标签改为“管理员录入”并显示录入人。
- 本次无数据库结构变更，未执行迁移；仅重建 `ruima-survey-test-app-1`，数据库、Nginx 配置及其它容器未改动。
- 构建校验：最终 JAR SHA256 `29830a54500503e81f770f080a5e1e48a84d276762d1b5f61b7cfa899f65b5c3`；前端 160 个静态文件，`index.html` SHA256 `af9942b8a1194ad58811d7f3945a53195678066a928d281e5de48976851fad01`（首次录入版 `15621876…`，附件版 `e894cf6b…`）；先资源后入口，逐文件 SHA256 校验通过。
- 部署：应用镜像 `sha256:326d00de…` → `sha256:976c0df9…` → 最终 `sha256:fe8ff4e66fb72d5cfb0d262e24b24d47322a24f6d023204c6d9df9a7fbff9c39`；旧镜像保留 `ruima/survey-test:pre-entry-20261205-103231`；最终备份/报告 `entry-20261205-103231`；13 个页面 200，容器 healthy。
- 补充修复：首次录入版（`entry-20261205-102332`）的填报人搜索复用了后台 `/admin/users`，纯 `can_manage` 管理员会被 403 拦截；最终版新增 `GET /demand-api/forms/{key}/entry/users`，按 `requireManage` 校验后直接查询在职用户，前端单条与批量浮窗改用该接口。二次部署仅重建 app 并替换静态，无迁移。
- 基础冒烟：维护账号登录、`capabilities`（全局/管理 true）、后台收集单、审批范围、通知接口正常；`GET /demand-api/forms/Dzd7Wxjt/entry/schema` 返回 200，4 题、2 题可录入；`GET .../entry/users` 返回 5 名在职用户并包含维护账号。
- 合成验收（`reports/entry-verify-20261205-104229.json`）：本人录入 `168fc648…`，`submitter_id=submitted_by=1`、`approval_status/mode=NONE`，原答卷存在；代录 910005 `dab05625…`，填报人/录入人正确且生成 1 条 `NEW_DEMAND` 站内通知；3 行预览为 2 有效 1 无效（第 3 行填报人不存在且必填缺失）；对本人录入需求完成正式回复、采纳/待实施、自动公示，详情返回 `ACCEPTED/PLANNED` 且公示存在。该收集单无授权经办人，分派未在线上执行，由 `DemandWorkflowTest` 覆盖。
- 清理：按精确需求 ID 删除 2 条合成需求及其 2 份原答卷、5 条消息、7 条站内通知、1 条公示、3 条推送 outbox，`rm_demand` 与 `fm_user_form_data` 剩余 0；需求/收集配置/用户/原表单计数保持 14/2/5/6。推送 outbox 在创建后数秒内随合成需求清理，未观察到失败或重试记录；如已派发只涉及合成填报人/维护管理员。
- 237 本次未改动：不更新代码、不更新静态、不重启，是否迁移由用户另行决定。
- 部署来源为本地未提交工作区（后端、前端均有本次修改）；尚未推送 GitHub。

## 二十九、2026-12-05 录入浮窗附件上传与模板下拉

- 功能：录入浮窗的附件（`UPLOAD`）与图片（`IMAGE_UPLOAD`）题改为真实上传控件，复用 `POST /form/file/upload/{formKey}` 与登录令牌，上传值以 `[{name,url}]` 写回原答卷；服务端用 `OssStorageFactory.isAllowedStorageUrl` 校验地址。批量模式（请求体 `batch=true`）必填附件为空只记提示，单条录入严格报错；`entry/schema` 新增 `batchSupported`，模板与列映射不含附件列，批量逐行编辑仍可上传。
- 模板：改用 `XSSFWorkbook`，单选、下拉列与整分评分列写入数据验证下拉（短选项显式列表，超长或含逗号用隐藏“选项”表），仅作填写辅助，不阻止手输或粘贴。
- 本次无数据库结构变更，未执行迁移；仅重建 `ruima-survey-test-app-1`，数据库、Nginx 配置及其它容器未改动。
- 构建校验：JAR SHA256 `a349456f6451982372bb4cc4a822ddcc222f04b984ffc395cd68c1e4f4edea8f`；前端 160 个静态文件（web SHA256 `a254b700…`），`index.html` SHA256 `236bc20b8c700e272b3e51a67a549fbab921616fe6876bdd387c1f8488123bb3`（上一版 `af9942b8…`）；先资源后入口，逐文件 SHA256 校验通过。
- 部署：应用镜像 `sha256:fe8ff4e6…` → `sha256:0193c231ba0e2892239ba8f47164fb99601bccbb89797fbc88f92b63659e103a`；旧镜像保留 `ruima/survey-test:pre-entry-20261205-114610`；备份/报告 `entry-20261205-114610`；13 个页面 200，容器 healthy，数据计数 demands 14、forms 2、users 5、fm_forms 6 前后一致；`Dzd7Wxjt` entry schema 4 题全部可录入（4 个 supported，两个附件题 `batchSupported=false`）。
- 合成验收（`reports/entry-verify-20261205-115010.json`）：本人录入时两个附件题各上传同一合成文件后创建成功，`fm_user_form_data.original_data` 含上传地址；代录 910005 生成 1 条 `NEW_DEMAND`；3 行预览 2 有效 1 无效；模板解压 `xl/worksheets/sheet1.xml` 含 `dataValidation`；正式回复、采纳/待实施、自动公示通过。该收集单无授权经办人，分派由后端测试覆盖。
- 清理：按精确需求 ID 删除 2 条合成需求及其 2 份原答卷、5 条消息、7 条站内通知、1 条公示、3 条推送 outbox，`rm_demand` 与 `fm_user_form_data` 剩余 0；上传的合成文件按 URL 相对路径删除，上传目录中 `SYN-ENTRY`/`DIAG-` 标记文件剩余 0；需求/收集配置/用户/原表单计数保持 14/2/5/6。
- 测试：后端 179 项（DemandWorkflowTest 136，新增 6 项）；前端全量 e2e 119 项，首次全量 118 通过、1 项既有列宽断言实测 389.25px 超过 380px 上限，单独复跑通过。
- 237 本次未改动：不更新代码、不更新静态、不重启，是否迁移由用户另行决定。
- 部署来源为本地未提交工作区；尚未推送 GitHub。

## 三十、2026-12-05 多选补全与批量行编辑修复

- 功能：录入浮窗的 `CHECKBOX` 改为复选组（与原表单一致），选择多个选项后以选项值数组保存；批量模板的多选列加入数据验证下拉和“多选可填多个”输入提示（下拉只能选一个，其余选项用英文逗号补充），说明页改为“可多选，多个用英文逗号分隔”。批量预览行「编辑」时把“设备,安全”这类字符串答案映射回选项值，修复保存后多选答案被清空、必填多选行无法导入；选项无法解析的选择题与 `entry/schema` 一致按不支持处理（只记提示、跳过必填），模板不再生成该列；多选字符串先整串匹配选项，兼容选项文字自身含逗号、顿号。
- 本次无数据库结构变更，未执行迁移；仅重建 `ruima-survey-test-app-1`，数据库、Nginx 配置及其它容器未改动。
- 构建校验：JAR SHA256 `bfcbf794f84d9c84943e42e6704f41ac4ed3e700a844d31770dd83491fc071b0`；前端 160 个静态文件（web SHA256 `217458d04a20049903bda585f66e339932ff869698e323a72592af8511a7fc78`），`index.html` SHA256 `9747c9ad76be8b8895e8c5d13b7ae70ca2fb7dc9ce51609d44876f94f4efee07`（上一版 `236bc20b…`）；先资源后入口，逐文件 SHA256 校验通过。
- 部署：应用镜像 `sha256:0193c231…` → `sha256:5d83176806a7079ba8f793189c8e5104b0b1fcb132d190d2b71673965ee88e01`；旧镜像保留 `ruima/survey-test:pre-entry-20261205-174642`；备份/报告 `entry-20261205-174642`；13 个页面 200，容器 healthy，数据计数 demands 14、forms 2、users 5、fm_forms 6 前后一致；`Dzd7Wxjt` entry schema 5 题全部可录入。
- 真实浏览器验收（`reports` 同名目录，本地结果 `.tools/verify-multiselect-240.json`）：录入浮窗渲染复选组并勾选男、女后保存成功（2 个选项均选中）；批量粘贴 1 行（含两个单选与多选“男,女”）预览有效，点「编辑」后弹窗保持男、女均已选，保存并确认导入后请求体为 `checkbox1796461206676:["1","2"]` 且 `batch=true`；两个合成需求的 `fm_user_form_data.original_data` 均为 `["1","2"]`，label 为 `["男","女"]`。模板下载解压 `xl/worksheets/sheet1.xml`，多选列 `D2:D202` 含 `showDropDown="false"`、`promptTitle="多选可填多个"` 与逗号提示。
- 清理：删除 3 条合成需求（首轮录入、次轮录入与批量导入）及其原答卷、消息、站内通知、公示与推送 outbox，按 URL 删除 4 个合成上传文件；`rm_demand` 剩余 14，`SYN-MULTI-` 标题剩余 0，上传目录标记文件剩余 0。
- 测试：后端 181 项（DemandWorkflowTest 138，新增 2 项覆盖无选项必填多选不阻断、含分隔符选项整串匹配）；前端全量 e2e 121 项通过（新增录入复选组多选、批量行编辑保留多选 2 项）。
- 237 本次未改动：不更新代码、不更新静态、不重启，是否迁移由用户另行决定。
- 部署来源为本地未提交工作区；尚未推送 GitHub。

## 三十一、2026-12-05 核对预览必填校验与操作列对齐

- 功能：核对预览执行必填校验。缺少必填项（含必填附件）的行显示橙色“待补充”，复选框禁用、不计入“确认导入”，展开可见“请填写/请上传”原因；其他有效行仍可导入。修复批量预览的多选回显（CHECKBOX 与多选 IMAGE_SELECT 的字符串答案映射为选项值）、操作列按钮与文本垂直对齐、列映射重建导致已导入/已删除/重复行状态丢失、判重键字符串与数组不一致、保存失败先改行值、预览请求竞态。
- 后端：`DemandEntryValues.build` 取消批量附件放行，必填附件为空一律报错，并新增 `missing` 列表；`blank()` 递归识别空集合/空数组，`[""]`、`[null]` 不再绕过必填；`DemandEntry.preview` 返回 `missing`，`create` 始终严格；不支持录入的复杂题型仍只提示。测试 184 项（DemandWorkflowTest 141，新增 3 项覆盖空集合必填、必填多选/图片上传、IMAGE_SELECT 多选落库）。
- 本次无数据库结构变更，未执行迁移；仅重建 `ruima-survey-test-app-1`，数据库、Nginx 配置及其它容器未改动。
- 构建校验：JAR SHA256 `f36c000a66b00d7904e70bdb07e4ea05b044d817aafb9fc804868ceefc5ef4cf`；前端 160 个静态文件（web SHA256 `7ebb6b6f38b689c98ca45064aa62ce10027211e8257f964bdff5e82dc9b66532`），`index.html` SHA256 `aad49fd65af4dbb835e98561993de29bf2479f850c42b3787ff8da3a8987aea8`（上一版 `9747c9ad…`）；先资源后入口，逐文件 SHA256 校验通过。
- 部署：应用镜像 `sha256:5d831768…` → `sha256:f564aeff32919139ae2cdaf154aa908844e6e4f724ea927136e9f5395d401a32`；旧镜像保留 `ruima/survey-test:pre-entry-20261205-232253`；备份/报告 `entry-20261205-232253`；13 个页面 200，容器 healthy，数据计数 demands 15、forms 2、users 5、fm_forms 6 前后一致；`Dzd7Wxjt` entry schema 5 题全部可录入。
- 真实浏览器验收（本地结果 `.tools/verify-preview-240.json`，截图 `.tools/verify-preview-240-missing.png`、`.tools/verify-preview-240-ready.png`）：粘贴 2 行，均因缺必填附件显示“2 行待补充”，复选框禁用、确认导入禁用；第 1 行还缺必填单选，展开显示“请填写：总体而言…”与两条“请上传”。第 2 行点“编辑”后多选“男、女”2 项保持选中，上传图片/文件后变“待导入”，确认导入 1 条；请求体 `checkbox…:["1","2"]` 与两个附件 URL 正确，`original_data` 同值且 label 为男女。操作列按钮 `line-height 23px`、`padding 0`，与标题单元格中心差 0.25px。
- 清理：按 ID 删除验收创建的合成需求及其原答卷、消息、通知、公示、推送和 2 个上传文件；重跑的合成数据同样按 ID 清理；清理后 demands 15，`SYN-PREVIEW-` 标记文件 0。
- 测试：后端 184 项；前端全量 e2e 125 项通过（新增待补充补全、图片多选回显、重复行、删除行映射 4 项）。
- 237 本次未改动：不更新代码、不更新静态、不重启，是否迁移由用户另行决定。
- 部署来源为本地未提交工作区；尚未推送 GitHub。

## 三十二、2026-12-10 公示改为公开完整工单（未部署）

- 功能：需求公示改为公开实时工单，提交后随时可发布，不要求采纳结果或审批通过；点击公示直接打开只读工单（含填报内容、附件、采纳结果、正式回复、追问与审批记录，不含内部备注、草稿和操作记录）。发布时可切换「简要公示」，由整单 AI 深度思考生成标题/摘要/正文，可人工修改，不授予工单阅读权限。未办结的已公示需求仍留在待我处理。
- 迁移：部署时先执行 `doc/ruima-demand-migration-20261210-publication-mode.sql`（`rm_demand_publication` 增加 `mode`，默认 `FULL`），再更新后端与前端。
- Nginx：在通用 `/demand-api` 正则之前插入 `location ~ ^/demand-api/requests/[^/]+/publication/brief$`，关闭 `proxy_buffering`/`proxy_cache`/`gzip`，`proxy_http_version 1.1`、`Connection ""`、读写超时 600 秒；模板已同步 `deploy/test240/nginx.conf`。
- 240 本次未部署、未重启，数据库与 Nginx 未改动；部署前需按上述顺序执行迁移并 reload Nginx。

## 三十三、2026-12-11 查看权限、完整工单、合并待办与处理时限

- 部署内容：单据查看权限（`view_scope`/`view_leader_only`、`rm_demand.department_keys` 提交快照）、公示改为公开完整工单（`rm_demand_publication.mode`，`FULL/BRIEF`，简要公示 SSE）、待我处理与待我审批合并（`scope=involved`）、经办人处理时限/催办/延期（`due_at`、`extension_*`、`DemandDeadlineJob`）。
- 迁移：`doc/ruima-demand-migration-20261210-view-scope.sql`、`doc/ruima-demand-migration-20261210-publication-mode.sql`、`doc/ruima-demand-migration-20261211-handler-deadline.sql` 全部 applied（按列是否存在逐项执行，重复部署自动跳过），并创建 `idx_rm_demand_due`。`department_keys` 回填按提交人有效部门执行；240 尚无部门数据，18 条需求保持空值，不影响其余功能，建部门后的新提交会自动写入。
- Nginx：在通用 `/demand-api` 正则前新增 `location ~ ^/demand-api/requests/[^/]+/publication/brief$`（关闭缓冲/缓存/gzip，读写超时 600 秒）；原配置已备份，`nginx -t` 与 reload 通过。
- 构建与部署：JAR SHA256 `eedb5d377dfb64f039b72c0d068cd4ca855d5fbdea197160d107c5f259ab02ad`；应用镜像 `sha256:f564aeff…` → `sha256:5b63fd28…`，旧镜像保留 `ruima/survey-test:pre-deadline-20261211-111821`；静态 160 个文件，`index.html` `aad49fd6…` → `930887ce…`，先资源后入口并逐文件 SHA256 校验通过。
- 备份/报告：`backups/deadline-20261211-111821`（全库转储、旧 JAR、旧镜像 ID、旧静态与 Nginx 配置，root 0600）、`reports/deadline-20261211-111821.json`。
- 验证：13 个页面 200；`scope=involved`、`involved&status=open`、`scope=managed` 均返回 18 条，`summary?scope=involved`、公示、通知与后台收集单接口 200；未登录访问简要公示 SSE 路由返回业务码 401，说明已到达后端；数据计数 demands 18、forms 2、users 5、`fm_user_form` 6、publications 1 前后一致；其他容器未重启。
- 合成 API 验收（维护账号，`SYN-VERIFY-DEADLINE-20261211133348`）：录入需求 → 分派 910004 并设时限 `2026-12-13 13:33:50`，详情 `dueStatus=NORMAL`、`dueWarnAt` 提前 24 小时、`canUrge=true`，列表与 `dueStatus=NORMAL` 筛选命中；催办返回 200 且 `urge_count=1`；非经办人申请延期返回业务码 403「仅经办人本人可申请延期」；删除需求返回 200。按精确 ID 清理需求、原答卷、消息、已读、公示、通知与推送，各表残留 0，计数恢复 demands 18、答卷 22、通知 14、推送 16。
- 未验证：真实账号浏览器登录后的时限标签、批量分派预填、查看权限台账与简要公示生成未在 240 操作（登录由本人完成）；`DemandDeadlineJob` 首个整点提醒与延期审批链路尚无线上数据。
- 回退：恢复静态目录、切回 `pre-deadline-20261211-111821` 并重启 app；Nginx 恢复备份配置后 reload；新增列与索引保留，不做破坏性删除。
- 部署来源为本地未提交工作区（与 12-11 待提交改动同批）；尚未推送 GitHub；237 未更新。

## 三十四、2026-12-11 全局管理员配置

- 按用户要求把 RMADMIN（统一登录 `ruima-admin`，映射本地 `ac_user.id=1`）、王浩（910004）、马少卿（910007）设为系统后台（全局）管理员：`secrets/application-test.yml` 的 `ruima.demand` 增加 `"admin-ids": [1, 910004, 910007]`。该文件实际为 JSON 内容、扩展名 `.yml`（YAML 兼容），修改前备份 `secrets/application-test.yml.bak-admin-20261211`（root 0600）。
- 重启 app 后 40 秒 healthy；维护账号 `capabilities.global=true`、`/demand-api/admin/forms` 200、`/demand/admin` 与 `/demand/home` 200。
- 未验证：王浩、马少卿、RMADMIN 登录后的后台管理入口需本人登录确认；本地账户 1 原本即为超级管理员（`CommonConstants.SUPER_ADMIN_ID`），配置项为显式兜底。
- 回退：恢复上述备份并重启 app。

## 三十五、2026-12-11 需求总表合并到需求台账

- 部署内容：需求台账「全部需求」改用 `scope=ledger`，承接原后台「需求总表与公示审核」的全部能力（卡片下钻、分派/公示/更新结果、录入/批量导入、删除、显示列设置、导出）；待我处理去掉三页签，`scope=involved` 收窄为「与我相关」（待办、待我审批、我经办/审批/操作过）；后台管理与单据管理移除需求总表页签，收集单卡片「更多」新增「查看需求」；显示列配置抽为共用组件 `DemandColumnConfig.vue`。
- 本次无数据库结构变更、无迁移；Nginx 未改动（简要公示 SSE location 沿用第三十三节配置）；仅重建 `ruima-survey-test-app-1` 并替换静态。
- 构建校验：JAR SHA256 `aebd7c9c49f03ae5fcc7921cc2f59fc2804ac014af6aa5f530414b7362960fe0`；前端 160 个静态文件，`index.html` `930887ce…` → `90d042b5842ff5ddb8aa871896724083b5c83ead5b96bc28edf63bd6a4a94326`，先资源后入口并逐文件 SHA256 校验通过。
- 部署：应用镜像 `sha256:5b63fd28…` → `sha256:51abcc104bcedd7a506361b8148f1bbd475fd893ce6351e5947e07f5c20523c0`，旧镜像保留 `ruima/survey-test:pre-ledger-20261211-160600`；备份/报告 `ledger-20261211-160600`；13 个页面 200，其他容器未重启。
- 验证：维护账号 `capabilities.ledger=true`；`scope=ledger` 18 条、`ledger&status=open` 18 条、`summary?scope=ledger` 200、`scope=involved` 18 条、`summary?scope=involved` 200、`scope=managed&status=open` 18 条，台账导出 xlsx 200、5,969 字节；静态 bundle 命中「该收集单全部需求」「需求在需求台账查看与处理」两个新文案。数据计数 demands 18、forms 2、users 5、fm_forms 6、publications 2 前后一致。
- 测试：后端 205 项（DemandWorkflowTest 162）、前端生产构建与全量 e2e 135 项通过。
- 未验证：真实账号浏览器登录后的台账处理、经办人视角与删除操作未在 240 人工点击（登录仍由本人完成）；这些路径由 e2e 与后端用例覆盖。
- 回退：从 `backups/ledger-20261211-160600` 恢复静态，切回 `ruima/survey-test:pre-ledger-20261211-160600` 并重启 app；无数据库变更。
- 部署来源为本地未提交工作区；尚未推送 GitHub；237 未更新。

## 三十六、2026-12-11 待我处理追溯与台账单据内切换

- 功能：待我处理补充“我处理过的”追溯——纳入「更新处理结果」等 `EVENT` 操作记录，并新增经办历史，需求改派后原经办人仍能查到；需求台账去掉顶层「已公示 / 全部需求」页签，顶层只列收集单卡片，进入单据后切换两个页签，返回时清理 `form/tab`。
- 迁移：执行 `doc/ruima-demand-migration-20261211-handler-history.sql`，创建 `rm_demand_handler_history` 并按当前经办人回填；240 迁移前 0 行、回填后 1 行（`4354eeb5…` → `910004`，`assigned_by` 为空）。本次无其他数据库变更，Nginx 未改动。
- 构建校验：JAR SHA256 `ffa2d0f68cc5481d33e8e5e0e79656116886690fa1fe619298e4c62bd369816f`；前端 160 个静态文件，`index.html` `90d042b5…` → `eb30cd792ee7b431cf68ccdb14e40d8aa5c3a4a414809d38802909fd47ed3ab7`，先资源后入口并逐文件 SHA256 校验通过。
- 部署：应用镜像 `sha256:51abcc10…` → `sha256:26a00bdbefbd7093878dae64ede9171d334b934e83a93db2f5ebf340525d9fd5`，旧镜像保留 `ruima/survey-test:pre-ledger2-20261211-170135`；备份/报告 `ledger2-20261211-170135`；13 个页面 200，容器 healthy，其他容器未重启。
- 验证：维护账号 `capabilities.ledger=true`；`scope=ledger` 18 条、`ledger&status=open` 16 条、`summary?scope=ledger` 200、`scope=involved` 16 条、`summary?scope=involved` 200、`scope=managed&status=open` 16 条，台账导出 xlsx 200、5,974 字节；静态 bundle 命中「选择收集单，查看已公示或全部需求」「该收集单全部需求；可在此处理」；数据计数 demands 18、forms 2、users 5、fm_forms 6、publications 2 前后一致；`rm_demand_handler_history` 1 行，`EVENT` 消息作者 910007 共 2 条。
- 测试：后端 207 项（DemandWorkflowTest 164，新增改派历史与结果更新追溯 2 项）、前端生产构建与全量 e2e 136 项通过。
- 首次部署在迁移前因脚本缺少 `mysql_exec` 抛 `NameError` 中止，未执行任何变更；复核旧 JAR `aebd7c9c…`、旧静态 `90d042b5…` 与容器健康后修复重试成功。
- 未验证：真实账号登录后的「与我相关」历史追溯、单据内页签切换与返回未在 240 人工点击；这些路径由后端用例与 e2e 覆盖。
- 回退：从 `backups/ledger2-20261211-170135` 恢复静态，切回 `ruima/survey-test:pre-ledger2-20261211-170135` 并重启 app；新表保留，不做破坏性删除。
- 部署来源为本地未提交工作区；尚未推送 GitHub；237 未更新。

## 三十七、2026-12-11 待我处理恢复待处理/已处理页签

- 功能：「待我处理」进入收集单后恢复「待处理 / 已处理 / 全部」三个页签，默认待处理；后端 `scope=involved&view=pending|handled`，已处理为我处理过且当前不在待办里的需求，与待处理互斥；批量分派、催办、公示、跳过与更新结果只在待处理页，导出随页签命名。
- 迁移：无数据库变更；Nginx 未改动。
- 构建校验：JAR SHA256 `9e14bc0b223470a7e3545bd629ec3bab247cf180855bdeeb62c87ef849cf8f79`；前端 160 个静态文件，`index.html` `eb30cd79…` → `6c89febdc3a98236a7bdce4f56566d8977cedfbc7fb3e558ba31661e2d16f954`，先资源后入口并逐文件 SHA256 校验通过。
- 部署：应用镜像 `sha256:26a00bdb…` → `sha256:4b27fbe063ffb78cd0277c8fd9207aee1c5dcb077e98c2565e77ef5214919e72`，旧镜像保留 `ruima/survey-test:pre-pendingtabs-20261211-220358`；备份/报告 `pendingtabs-20261211-220358`；13 个页面 200，容器 healthy，其他容器未重启（containersChanged 为空）。
- 验证：维护账号 `capabilities.ledger=true`、待办 16；`scope=involved` 16 条，`view=pending` 16 条、`view=handled` 0 条，满足 `pending + handled = involved`（维护账号无本人经办/审批/操作记录，故已处理为空）；`summary?scope=involved`、`scope=ledger`（18 条）、`ledger&status=open`（16 条）、`managed&status=open`（16 条）均 200；`export/requests?scope=involved&view=pending` 200、5,680 字节，台账导出 200、5,974 字节；静态 bundle 命中「暂无待处理需求」「暂无已处理记录」。
- 测试：后端 209 项（DemandWorkflowTest 166）、前端生产构建与全量 e2e 137 项中 136 项通过（1 项为台账改写遗留的既有失败，与本次无关）。
- 未验证：真实账号登录后的页签切换、已处理列表与批量隐藏未在 240 人工点击（登录由本人完成）；这些路径由后端用例与 e2e 覆盖。
- 回退：从 `backups/pendingtabs-20261211-220358` 恢复静态，切回 `ruima/survey-test:pre-pendingtabs-20261211-220358` 并重启 app；无数据库变更。
- 部署来源为本地未提交工作区；尚未推送 GitHub；237 未更新。

## 三十八、2026-12-13 附件点击预览与显式下载

- 功能：需求详情附件的缩略图、文档图标和文件名由“点击下载”改为打开预览弹窗；图片显示大图，PDF 内嵌 iframe（后端附件接口固定返回 `application/octet-stream`，前端重新包装为 `application/pdf`），Word/Excel 等不可内嵌类型提示“该文件类型不支持在线预览，请下载后查看”。每个附件行新增独立「下载」按钮，只有点击它才触发授权下载；坏附件仍显示“未上传成功”且不可点击。
- 本次仅替换前端静态：无数据库迁移，Nginx 未改，应用容器未重建或重启；后端沿用分派提醒版 JAR `22dcbf8f…`、应用镜像 `sha256:f187a852…`。
- 构建校验：前端 160 个静态文件，`index.html` SHA256 `859e0ae13185a3f483d9addb8fe56aae469f7badfd35f58918e85032efab17fe`（部署前 `3b5ac11c…`），web 包 SHA256 `7d530e15970c9c3b36c99a33742b6ccf574eb327f659643b76698c7f54d7fe16`；先资源后入口并逐文件 SHA256 校验通过；线上 `chunk-0ab9fa6d.4d8c65fb.js` 与 `chunk-0ab9fa6d.dc5e954a.css` 命中 `该文件类型不支持在线预览`、`attachment-preview-frame`、`attachment-download-btn`、`previewKindOf`、`预览附件`。
- 验证：13 个页面 200；维护账号 `capabilities` 200，`scope=involved` 16 条、`view=pending` 16 条、`view=handled` 0 条、`summary?scope=involved` 200；数据计数 demands 18、forms 2、users 5、`fm_user_form` 6、publications 2 前后一致；容器列表无变化。
- 测试：前端生产构建通过，附件用例（点击文件名预览、PDF iframe、docx 不支持提示与请求次数、下载按钮才请求）通过；全量 e2e 137/138 通过（唯一失败为既有台账鉴权用例）。
- 未验证：真实账号登录后的浏览器点击与 PDF 渲染未在 240 人工操作（登录由本人完成），由本地 e2e 与线上 bundle 标记覆盖。
- 回退：从 `backups/attachment-preview-20261213-183951` 恢复静态目录即可，无需切换镜像或重启应用；报告 `reports/attachment-preview-20261213-183951.json`。
- 部署来源为本地未提交工作区；代码未提交、未推送；237 未更新。

## 三十九、2026-12-13 分派空选校验与显式取消

- 功能：保存分派时，当前无经办人且未选择经办人，后端返回 409「请选择经办人后再分派」，不写时间线、不写分派消息；已有经办人时清空选择保存才表示取消分派，清除处理时限与延期并记录一条「取消经办分派」。前端在调用接口前先提示“请选择经办人”。
- 后端：JAR `646d302e…`（部署前 `22dcbf8f…`），应用镜像 `sha256:f187a852…` → `sha256:9e2d5bab…`，回退标签 `ruima/survey-test:pre-assign-guard-20261213-192645`；无数据库迁移，Nginx 未改。
- 静态：160 个文件，web 包 SHA256 `6440ed67…`，`index.html` `859e0ae1…` → `5ddd6aa4…`；先资源后入口并逐文件 SHA256 校验通过。
- 数据清理：部署前核对 `rm_demand_handler_history` 无记录（`historyBefore=0`），确认 `REQ-20261205-1EFCFC98` 的 4 条「取消经办分派」为误写后删除；messages 14 → 10，demands 18、forms 2、users 5、`fm_user_form` 6、publications 2 不变。
- 验证：13 个页面 200；`capabilities` 200，`scope=involved` 与 `view=pending` 均 16 条，`view=handled` 0 条；空分派接口返回业务 `code=409`「请选择经办人后再分派」；容器列表无变化。
- 测试：后端 212 项通过（新增空分派拒绝与已有经办人取消场景）；前端生产构建通过，新增分派 e2e 通过（空选提示且不调用接口、清空已有经办人发送 `handlerId:null`）。
- 未验证：真实账号登录后的分派点击未在 240 通过浏览器人工操作，由接口 409 与本地 e2e 覆盖。
- 回退：从 `backups/assign-guard-20261213-192645` 恢复 JAR、静态目录并切回旧镜像标签；报告 `reports/assign-guard-20261213-192645.json`。
- 部署来源为本地未提交工作区；代码未提交、未推送；237 未更新。

## 四十、2026-12-13 删除权限收紧与收集单页签化

- 权限：需求删除、单条公示删除、整批删除本收集单公示、收集单删除与回收站恢复仅全局管理员；单据管理员保留公示归档/恢复与收集单作废/恢复。前端入口按 `demandState.global` 隐藏，后端 `deleteDemand`、`deletePublication`、`deleteCollection`、`restoreCollection` 统一 `requireGlobalAdmin`；删除需求保留原答卷，删除公示保留需求，删除收集单仍进入回收站。
- 界面：单据管理/后台管理的收集单改为列表/详情两态，卡片入口「权限与设置」「设计与发布」，详情按「基本设置 / 轮次与必填 / 成员与权限 / 处理时限 / 显示列 / 需求与公示」6 个页签组织；`?form=<key>&tab=<basic|rounds|members|deadline|columns|data>` 支持刷新和浏览器前进后退；成员与显示列在页签内嵌，列配置抽为 `DemandColumnConfigPanel.vue`，需求台账弹窗继续复用。
- 本次无数据库结构变更、无迁移；Nginx 未改动；仅重建 `ruima-survey-test-app-1` 并替换静态。
- 构建校验：后端 212 项通过；JAR SHA256 `886c0a6b5c66eb113969147d2975c226d5c6157a1dcbf16849b3cd87bb90a7e4`；前端 160 个静态文件，`index.html` SHA256 `63fd7e1962bdf9e3526ee025afd7bc75342cf2e98885b83b6388d97e49e5b3a1`（旧 `5ddd6aa4…`），web 包 `c66782b1…`，主包 `js/app.181d92f7.js`，页签 chunk `js/chunk-a42e9306.808dbab1.js`；先资源后入口并逐文件 SHA256 校验通过。
- 部署：应用镜像 `sha256:9e2d5bab1c4b2bce2b75568a3951f2cdd83f159858979efcd2b867dbd5eb0250` → `sha256:378dcc7d2a4cd87a6c79769baa586c03ce98aa2852c274c3fac765de3196cc6c`；旧镜像保留 `ruima/survey-test:pre-tabs-perm-20261213-215148`；备份/报告 `tabs-perm-20261213-215148`；容器 healthy，其他容器未重启（containersChanged 为空）。
- 验证：13 个页面 200；`capabilities`、`scope=involved`（16 条）、`view=pending`（16 条）、`view=handled`（0 条）、`scope=ledger`（18 条）、`/admin/forms` 均 200；未登录删除接口返回业务码 401；静态新 bundle 命中 6 个页签、「权限与设置」「返回收集单」「删除收集单」等文案，资源文件 HTTP 200；数据计数 demands 18、forms 2、users 5、fm_user_form 6、publications 4、messages 12、notices 28、ACL 3 前后一致；未创建合成数据。
- 测试：后端 212 项（DemandWorkflowTest 168、DemandPushTest 14、DemandRateLimitTest 3、Oidc 4、AI 23）通过；前端生产构建与全量 e2e 146/147 通过（唯一失败为既有台账鉴权用例）。
- 未验证：真实账号登录后的页签切换、基本/时限保存与管理员删除按钮隐藏未在 240 浏览器人工点击（登录由本人完成），由本地 e2e 与后端 403 用例覆盖。
- 回退：从备份恢复 JAR、静态目录，切回 `ruima/survey-test:pre-tabs-perm-20261213-215148` 并重启 app；无数据库变更；报告 `reports/tabs-perm-20261213-215148.json`。
- 部署来源为本地未提交工作区；代码未提交、未推送；237 未更新。

## 四十一、2026-12-14 需求详情居中弹窗工作台

- 界面：需求详情由右侧 `el-drawer` 改为居中 `el-dialog`（桌面最大 1180px、内容区 `min(84vh, 840px)`，≤767px 全屏）；左侧内容独立滚动、右侧 340px 统一时间线，≤1200px 时间线 300px，≤960px 切换「需求内容 / 处理记录」。新增常驻「处理状态」卡，直接显示经办人与处理时限、采纳与实施、公示状态；提交追问、发布回复、经办分派、申请延期、延期审批、采纳与实施、内部公示改为按钮打开独立操作弹窗，附件预览继续为嵌套弹窗。只收集详情不显示处理状态卡与处理入口。
- 本次仅替换前端静态：无数据库结构变更、无迁移；Nginx 未改动；应用容器未重建或重启；后端沿用 JAR `886c0a6b5c66eb113969147d2975c226d5c6157a1dcbf16849b3cd87bb90a7e4`、应用镜像 `sha256:378dcc7d2a4cd87a6c79769baa586c03ee98aa2852c274c3fac765de3196cc6c`。
- 构建校验：前端生产构建通过，160 个静态文件；`index.html` SHA256 `63fd7e1962bdf9e3526ee025afd7bc75342cf2e98885b83b6388d97e49e5b3a1` → `10e5b9edc1abfe030a8f1c3d650adc196b22ea5529fb8fe2dd3669092b933154`；发布包 SHA256 `c3a9b649bb3cf9ba740e722d7d65e3150c2324cccf0217f2705376c4686d7dc4`，清单 SHA256 `b26c4dda9e00e72429e0a192041eff73ad47f75fb9ae493d0a442217210b275a`。
- 部署：备份 `backups/20261214-102628/static`（593 个文件，权限 0700）；staging `staging/20261214-102628` 160 个文件校验通过；先替换 159 个资源文件并逐文件 SHA256 校验，再原子切换 `index.html`，完整清单 160/160 通过，无残留临时入口文件。
- 验证：13 个页面（`/`、`/demand/home`、`/demand/mine`、`/demand/pending`、`/demand/publications`、`/demand/admin`、`/demand/manage`、`/demand/users`、`/demand/messages`、`/demand/dingtalk`、`/demand/lookup`、`/login/entry`、`/project/my`）均 200；线上 `js/chunk-93ca8252.25e6ad8a.js` 与 `css/chunk-97519d16.fb42ff3b.css` 200，命中 `demand-detail-dialog`、「处理状态」「未设置处理时限」「采纳与实施」「公示状态」、`data-detail-action` 与 `demand-action-dialog`；线上入口哈希与 `10e5b9ed…` 一致；app 容器 `ruima/survey-test:20261113` healthy、db 容器 healthy，均未重启；数据计数 demands 18、forms 2、fm_user_form 6、users 5、publications 4、messages 14、notices 29 前后一致。
- 测试：前端生产构建通过；全量 e2e 149/150 通过，唯一失败为既有台账鉴权用例（`assigned admin uses document management and no role grant`），与本次改动无关；1024/960/320 弹窗边界与状态卡、延期申请定向用例通过，截图见 `test-results/detail-*.png`。
- 未验证：真实账号登录后的详情弹窗、操作弹窗与附件预览未在 240 浏览器人工点击（登录由本人完成），由本地 e2e、线上 bundle 标记与接口回归覆盖。
- 回退：从 `backups/20261214-102628/static` 恢复静态目录即可，无需切换镜像或重启应用；报告 `reports/detail-dialog-20261214-102628.json`。
- 部署来源为本地未提交工作区；代码未提交、未推送；237 未更新。

## 四十二、2026-12-14 详情窗口精修与列表内容摘要

- 界面：详情头部压缩为紧凑 Grid，主标题改为收集单名称，请求编号与元信息同组，操作按钮并入头部，右上角新增最大化/还原；详情与操作弹窗支持拖动半透明、最大化与关闭重开复位；列表「需求」列改为按全部字段生成的内容摘要，无摘要回退原标题，详情弹窗不展示摘要。
- 后端：`DemandFormFields.overview` 按全部字段生成摘要；`DemandWorkflow.applyColumnValues` 与 `applyOverviews` 分别给需求列表和公示列表写入 `overview`；不改 `title` 生成、通知、导出字段与关键字搜索。无数据库结构变更、无迁移。
- 构建校验：后端 213 项通过（DemandWorkflowTest 169、DemandPushTest 14、DemandRateLimitTest 3、Oidc 4、AI 23），JAR SHA256 `fc319f72c8ea8e000ce71a6f2eef8f293c852823f7ff03949113d587717fc719`；前端生产构建 160 个文件，`index.html` SHA256 `8adcfb0324b63d46c0001aad49892ccca233a9d3883e3534574f56e7ca95fab1`，web 包 `4a2337af…`；全量 e2e 152/153（唯一失败为既有台账鉴权用例）。
- 部署：备份/报告 `window-overview-20261214-123225`，staging `staging/window-overview-20261214-123225`；应用镜像 `sha256:378dcc7d…` → `sha256:a46ccde7…`，回退标签 `ruima/survey-test:pre-window-overview-20261214-123225`；db 容器未重启，其他容器未变化。
- 验证：15 个页面均 200；Nginx 实际返回 `/` 的 SHA256 与 `8adcfb03…` 一致；新 app 与 chunk 资源 200；`scope=involved` 16 条、`scope=ledger` 18 条、公示 3 条，`overview` 键全部存在且非空（16/16、18/18、3/3）；数据计数 18/2/5/6/4/14/29/3 前后一致；`compose.yaml`、Dockerfile、Nginx vhost、`application-test.yml` 哈希前后一致；未创建合成数据。
- 未验证：真实账号登录后的最大化、拖动与摘要列未在 240 浏览器人工点击（登录由本人完成），由本地 e2e、线上 bundle 标记与接口回归覆盖。
- 回退：`docker tag ruima/survey-test:pre-window-overview-20261214-123225 ruima/survey-test:20261113`；从 `backups/window-overview-20261214-123225/` 恢复 build/release JAR 与 `web.tar.gz`（index 最后写）；`docker compose -f /data/apps/ruima-survey-test/compose.yaml up -d --no-deps --force-recreate app`；等 healthy 后校验 index 回到 `10e5b9ed…`、JAR 回到 `886c0a6b…`、镜像回到 `378dcc7d…`。`db.sql` 仅作灾难恢复，需指定隔离库。
- 部署来源为本地未提交工作区（后端 HEAD `9dadae3`、前端 `bc8e171`）；代码未提交、未推送；237 未更新。

## 四十三、2026-12-14 需求弹窗拖动修复与尺寸调整

- 界面：修复详情弹窗 `destroy-on-close` 关闭后 Element 重建 `.el-dialog`、`v-dialog-window` 仍向旧节点派发事件导致重开无法拖动的问题；指令改为监听稳定的 `.el-dialog__wrapper`，按下时实时解析当前 `.el-dialog`，并补 `componentUpdated` 兜底。窗口头增加 `touch-action:none` 与 `el-icon-rank` 拖动握把，触摸设备可拖。详情与操作弹窗新增右下角缩放手柄：详情最小 720×420、操作弹窗最小 420×300，左上角锚定，视口保留 8px 安全边距，最大化/移动端禁用；尺寸存于 wrapper 的 `data-demand-window-resized` 属性与 CSS 变量，关闭重开保持、最大化让位、还原恢复。
- 本次仅替换前端静态：无后端代码、数据库结构、迁移、JAR、应用镜像、容器或 Nginx 变更；后端沿用 JAR `fc319f72c8ea8e000ce71a6f2eef8f293c852823f7ff03949113d587717fc719`、应用镜像 `sha256:a46ccde7…`。
- 构建校验：前端生产构建 160 个文件，`index.html` SHA256 `8adcfb0324b63d46c0001aad49892ccca233a9d3883e3534574f56e7ca95fab1` → `dc5814a32c285552fe4fdca8d65ecd7e4487bbcce6c77985efa2fb2a949b9e95`；web 包 SHA256 `e0ef1d03ca3685b65aa96c7b6df23c838f9a4b27a571aaad98c63205c1fe3fbb`。新包命中 `data-demand-window-resizable`、`data-demand-window-resized`、`demand-window-grip`、`is-resizing`、`touch-action`，分布为 `css/chunk-1b2703f0.12086555.css` 与 `js/app.cc9fa8d4.js` / `js/chunk-45f381df.fb126f5b.js`。
- 部署：备份/报告 `window-resize-20261214-135537`，staging `staging/window-resize-20261214-135537`；先替换 159 个非入口资源并逐文件 SHA256 校验，再原子替换 `index.html`；完整清单 160/160 通过，无残留 `.part` 文件；部署前后 `docker ps` 容器快照与四份配置哈希一致。
- 验证：15 个页面均 200；Nginx 实际返回 `/` 的 SHA256 与 `dc5814a3…` 一致；新 CSS/JS 资源 200；`/demand-api/capabilities`、`scope=involved`、公示接口均 200；app 与 db 容器 healthy，未重启；未做数据库写入。
- 测试：前端生产构建通过；窗口定向用例 7/7；需求套件 148/149，全量所有 spec 155/156；唯一失败为既有台账鉴权用例 `assigned admin uses document management and no role grant`，与本次改动无关。新增关闭重开再拖、CDP 触摸拖动、详情缩放/尺寸记忆/最大化还原、操作弹窗缩放用例；截图 `test-results/detail-dialog-resized.png`、`test-results/detail-action-resized.png`、`test-results/detail-dialog-touch-drag.png`。
- 未验证：真实账号登录后的拖动、缩放与触摸操作未在 240 浏览器人工点击（登录由本人完成），由本地 e2e、线上 bundle 标记与接口回归覆盖。
- 回退：从 `backups/window-resize-20261214-135537/web.tar.gz` 恢复静态目录（`index.html` 最后写），无需切换镜像、JAR 或重启应用；报告 `reports/window-resize-20261214-135537.json`。
- 部署来源为本地未提交工作区（后端 HEAD `9dadae3`、前端 `bc8e171`）；代码未提交、未推送；237 未更新。

## 四十四、2026-12-14 手机端体验精修与时间线节点修复

- 界面：`Shell.vue` 在 ≤767px 隐藏账号名与退出文字，头像改为账号下拉菜单，品牌名不再被截断；列表工具栏改为“搜索 + 筛选/导出/更多”，采纳结果、实施进度、处理时限、提报日期进入内联筛选面板，录入/批量导入/显示列/归档/删除收进「更多」，导出保留一键入口；收集单封面手机端压为 44px 品牌色标签条并隐藏骨架图案。`DemandDetail.vue` 手机端重排标题、编号、元信息与标签，操作按钮改 40px 胶囊并使用“延期/采纳/公示”短文案，处理状态与需求内容在 ≥360px 双列、≤359px 堆叠，操作弹窗正文 14px、正式回复/内部备注等宽、底部按钮一行三等分；修复 `.detail-feed` 负 margin 覆盖 `.detail-timeline-scroll` 补偿导致时间线节点被裁切，节点改为 10px 品牌蓝并完整落在左侧留白。桌面布局、拖动/缩放、后端接口与权限逻辑未改。
- 本次仅替换前端静态：无后端代码、数据库结构、迁移、JAR、应用镜像、容器或 Nginx 变更；后端沿用 JAR `fc319f72c8ea8e000ce71a6f2eef8f293c852823f7ff03949113d587717fc719`、应用镜像 `sha256:a46ccde7…`。
- 构建校验：前端生产构建 160 个文件，`index.html` SHA256 `dc5814a32c285552fe4fdca8d65ecd7e4487bbcce6c77985efa2fb2a949b9e95` → `112e80bd9f65b66775d088a64c682e05c5c5cc1eba2ec123819afec371aa504e`；web 包 SHA256 `e5a17da48a7e9a73d767f6bd165256708f7bb11cf55199084855d62f51137971`。新包命中 `demand-toolbar-search`、`demand-filter-panel`、`header-account-menu`、`demand-filter-count`、`demand-mobile-only`、`data-demand-window-resizable`、`--side-pad-left` 等标记。
- 部署：备份/报告 `mobile-polish-20261214-151920`，staging `staging/mobile-polish-20261214-151920`；先替换 159 个非入口资源并逐文件 SHA256 校验，再原子替换 `index.html`；完整清单 160/160 通过，无残留 `.part` 文件；部署前后 `docker ps` 容器快照与四份配置哈希一致。
- 验证：15 个页面均 200；Nginx 实际返回 `/` 的 SHA256 与 `112e80bd…` 一致；新 CSS/JS 资源 200；`/demand-api/capabilities`、`scope=involved`、公示接口均 200；app 与 db 容器 healthy，未重启；未做数据库写入。
- 测试：前端生产构建通过；手机端定向 7/7；全量所有 spec 157/158；唯一失败为既有台账鉴权用例 `assigned admin uses document management and no role grant`，与本次改动无关。新增/更新品牌全名与账号菜单、筛选默认收起与展开、390 双列、时间线节点裁剪盒内、底部按钮单行、封面 44px 断言；截图 `test-results/mobile-home-320.png`、`mobile-pending-filters-320.png`、`mobile-detail-content-320.png`、`mobile-detail-content-390.png`、`mobile-action-reply-320.png`、`mobile-publication-card-320.png`。
- 未验证：真实账号登录后的手机端点击未在 240 浏览器人工执行（登录由本人完成），由本地 e2e、线上 bundle 标记与接口回归覆盖。
- 回退：从 `backups/mobile-polish-20261214-151920/web.tar.gz` 恢复静态目录（`index.html` 最后写），无需切换镜像、JAR 或重启应用；报告 `reports/mobile-polish-20261214-151920.json`。
- 部署来源为本地未提交工作区（后端 HEAD `9dadae3`、前端 `bc8e171`）；代码未提交、未推送；237 未更新。

## 四十五、2026-12-14 显示列命名、必填统计、首页排序与主管默认查看合并版

- 功能：显示列支持固定首列与已选列自定义名称（`rm_demand_form.column_config` 保存 `{"columns":[...],"labels":{...}}`，兼容旧 key 数组，无数据库迁移）；收集单设置新增「必填统计」独立页签、单成员提醒与一键提醒未提交；`form.sort` 纳入平台可授予权限；启用主管审批的收集单，部门主管默认只读查看本部门及下级需求；沿用未部署的弹窗居中/拖动缩放、待我处理按钮间距与手机端精修。后端接口新增/调整：`DemandPermissions.FORM_SORT`、`DemandRequired.remind`、`POST /admin/forms/{key}/required-members/remind`、`DemandAccess.addApprovalLeaderViews`、`DemandColumnConfig` 的 `label/defaultLabel` 与 `columns/labels` 解析。
- 构建校验：后端 `mvn -B -pl tduck-api -am package` 通过，218 项测试（DemandWorkflowTest 174、DemandPushTest 14、DemandRateLimitTest 3、OidcIdentityServiceTest 4、AI 23），JAR SHA256 `fc319f72c8ea8e000ce71a6f2eef8f293c852823f7ff03949113d587717fc719` → `0b1652992ea07726b617c707c3ad41fb3702f8d0d36f7866ac02153ec9eff584`；前端生产构建 160 个文件、`index.html` SHA256 `112e80bd9f65b66775d088a64c682e05c5c5cc1eba2ec123819afec371aa504e` → `a121b96ee3b7d77d9960b6b5ab20f4a2b892fc556eb8ca238d835985f54ca9c7`，web 包 `bfa4116c133d46a30400f19456b6f829ec19cf8845da07e91066a34cba01f15a`；新包命中「调整表头显示名称」「必填统计」「一键提醒未提交」「首页排序」「固定首列」「改名」「主管审批」「demand-filter-panel」「data-demand-window-resizable」「demand-detail-dialog」等标记。
- 测试：后端 218 项通过；前端显示列定向 e2e 7/7 通过；全量 e2e 169 项中 167 项通过，其中 1 项首页过渡宽度计时波动用例单独复跑通过，唯一持续失败为既有台账鉴权用例 `assigned admin uses document management and no role grant`，与本次改动无关。日志保留于本地 `.tools/e2e-20261214-column-labels-focused.log`、`.tools/e2e-20261214-column-labels-full.log`、`.tools/e2e-20261214-column-labels-rerun-home.log`。
- 部署：备份/报告/回退标签 `column-labels-20261214-223624`（备份 `/data/apps/ruima-survey-test/backups/column-labels-20261214-223624`，staging `staging/column-labels-20261214-223624`，报告 `reports/column-labels-20261214-223624.json`，回退镜像标签 `ruima/survey-test:pre-column-labels-20261214-223624`）；旧镜像 `sha256:a46ccde7df2649afef4bb2f7d48282b3f8820dd6df9b4df29ab07a31a10b9c66` → 新镜像 `sha256:d3f3b58aa437b058c9399e73bc711d2070922b629abb9e8cfcab06efbb684bb9`，app 容器重建后 healthy。`compose.yaml`、`build/Dockerfile`、Nginx vhost、`secrets/application-test.yml` 四份配置哈希前后一致；39 个容器快照中仅 `ruima-survey-test-app-1` 变化，数据库未重启；静态先 staging 校验，再逐个原子替换 159 个非入口资源并最后原子替换 `index.html`，160/160 文件 SHA256 通过、无残余 `.part`。
- 验证：15 个页面均 200；Nginx 实际返回 `/` 的 SHA256 与 `a121b96e…` 一致；新资源 `js/chunk-0907e64a.ad84408d.js` 200；`/demand-api/capabilities` 返回 `formSort=true` 且全局管理员为 true；`scope=involved` 16、`view=pending` 16、`view=handled` 0、台账 18，`adminForms` 与公示接口均 200；两个已配置收集单 `Dzd7Wxjt`、`EpA5AG0f` 的 `column-config` 均返回 `defaultLabel` 且 `title` 首列；`required-members` 检查 1 名必填成员含 `remindedToday`；未登录删除返回 401；部署前后数据计数一致（demands 18、forms 2、users 5、fm_forms 6、publications 4、messages 14、notices 29、acl 3），未做数据库写入与合成数据。
- 未验证：真实账号登录后的浏览器人工点击未在 240 执行（登录由本人完成），真实钉钉消息发送未执行（240 钉钉配置默认关闭），手动提醒写接口未在线上实际触发；由本地 e2e、线上 bundle 标记与只读接口冒烟覆盖。
- 回退：保留旧镜像标签 `ruima/survey-test:pre-column-labels-20261214-223624`、旧 JAR/旧静态/数据库与配置备份在 `backups/column-labels-20261214-223624`；需要回退时用旧镜像标签重建 app 并恢复静态 `web.tar.gz`（`index.html` 最后写），无需执行 SQL 迁移。脚本内置失败自动回滚未触发。
- 部署来源为本地未提交工作区（后端 HEAD `9dadae3`、前端 `bc8e171`）；代码未提交、未推送；237 未更新。

## 四十六、2026-12-14 显示列改名后显示原名称

- 界面：`DemandColumnConfigPanel.vue` 在固定首列「需求」与已选列的自定义名称不同于默认名称时，于名称下方显示「原名：默认名称」（12px 灰字，长名称可换行不截断）；清空恢复默认、改名回默认或「恢复默认」后隐藏；行内编辑时随输入实时显示原名称。输入框 Enter 兼容中文输入法组合态（`composing`、`isComposing`、keyCode 229），Esc 改用 `keydown.stop.prevent` 仅取消编辑，不再冒泡关闭外层显示列对话框。显示列网格轨道改为 `minmax(0, 1fr)`，左右列容器补 `min-width: 0`，修复长题目名在 320px 窄屏撑破面板。`tests/demand.spec.cjs` 的 mock 支持 `adminFieldOptions`，新增已保存自定义名称显示原名称测试，并扩展固定/已选列改名、旧配置兼容、恢复默认、320px 长原名称无溢出及对话框内 Esc 不关闭断言。
- 构建校验：前端生产构建 160 个文件，`index.html` SHA256 `a121b96ee3b7d77d9960b6b5ab20f4a2b892fc556eb8ca238d835985f54ca9c7` → `85476f4bb9839ced02505152e7e53220e8199fd7edf82fa507a5cff2ceb262e9`，web 包 `9a711a30898134ab505592a821b011778bc0a1195d1edd95f2ed4fbb60467114`；后端 JAR `0b165299…` 与应用镜像 `sha256:d3f3b58a…` 不变。新包命中「改名后会同时显示原名称」「原名：」及既有「调整表头显示名称」「必填统计」「一键提醒未提交」「首页排序」「固定首列」「改名」等标记。
- 测试：显示列定向 e2e 8/8 通过（含原名称展示、旧配置兼容、恢复默认、320px 长名称无溢出与对话框 Esc 断言）；全量 e2e 170 项中 169 项通过，唯一失败为既有台账鉴权用例 `assigned admin uses document management and no role grant`，与本次改动无关。
- 部署：备份/报告 `column-origin-20261214-233733`（备份 `/data/apps/ruima-survey-test/backups/column-origin-20261214-233733`，staging `staging/column-origin-20261214-233733`，报告 `reports/column-origin-20261214-233733.json`）；四份配置哈希前后一致；39 个容器快照完全一致，无容器重启，app 与 db 保持 healthy；JAR 与镜像哈希前后一致；静态先 staging 校验，再逐个原子替换 159 个非入口资源并最后原子替换 `index.html`，160/160 文件 SHA256 通过、无残余 `.part`。
- 验证：15 个页面均 200；Nginx 实际返回 `/` 的 SHA256 与 `85476f4b…` 一致；新标记资源 `js/chunk-1e802033.94856f72.js` 200；`/demand-api/capabilities` 返回 `formSort=true`，`scope=involved` 16、`view=pending` 16、`view=handled` 0、台账 18，`adminForms`、公示、`column-config`（含 `defaultLabel` 且 `title` 首列）、`required-members`（含 `remindedToday`）与未登录删除 401 冒烟均通过；部署前后数据计数一致（demands 18、forms 2、users 5、fm_forms 6、publications 4、messages 14、notices 29、acl 3），未写数据库与合成数据。
- 未验证：真实账号登录后的浏览器点击及中文输入法组合态未在 240 人工执行（登录由本人完成），由本地 e2e、线上 bundle 标记与只读接口冒烟覆盖。
- 回退：从 `backups/column-origin-20261214-233733/web.tar.gz` 恢复静态目录（`index.html` 最后写），无需切换 JAR/镜像或重启应用；报告 `reports/column-origin-20261214-233733.json`。
- 部署来源为本地未提交工作区（后端 HEAD `9dadae3`、前端 `bc8e171`）；代码未提交、未推送；237 未更新。

## 四十七、2026-12-15 显示列原名称审核修复

- 审核修复：`DemandColumnConfigPanel.vue` 输入框 IME 组合态改为 `startComposition`/`endComposition`/`clearCompositionGuard` 方法，记录 `compositionEndedAt`，`handleEnter` 忽略组合结束 80ms 内紧邻的确认 Enter，`keyup` 清除守卫，兼容 Safari/iOS 先 `compositionend` 后派发 Enter `keydown` 的顺序；`beginEdit`/`commitEdit`/`cancelEdit` 重置组合态与时间戳。`frontend/docs/瑞玛需求界面.md` FAQ 明确原名称仅在显示列设置中显示。
- 测试补充：`tests/demand.spec.cjs` 新增 IME 组合态用例（覆盖 `keyCode 229`/`isComposing` 与 `compositionend` 后紧邻 Enter 两种顺序）和输入后直接点击保存的失焦提交用例；显示列定向 e2e 10/10 通过；全量 e2e 172 项中 170 项通过，其中既有移动端详情按钮高度断言因时序波动失败 1 次、单独复跑通过，唯一持续失败为既有台账鉴权用例 `assigned admin uses document management and no role grant`，与本次改动无关。日志保留于本地 `.tools/e2e-20261215-origin-name-review-focused.log`、`.tools/e2e-20261215-origin-name-review-full.log`、`.tools/e2e-20261215-origin-name-review-rerun-mobile.log`。
- 构建校验：前端生产构建 162 个文件，`index.html` SHA256 `85476f4bb9839ced02505152e7e53220e8199fd7edf82fa507a5cff2ceb262e9` → `e9dfd2a29146b24cb3f4650931f1f618231fbc275f98537c85d55bcda52a52b8`，web 包 `62f482db947838e507d4fec88690f4a36083331641f647b431a1968d41924f83`；后端 JAR `0b165299…` 与应用镜像 `sha256:d3f3b58a…` 不变。新包命中「compositionEndedAt」「改名后会同时显示原名称」「原名：」及既有「调整表头显示名称」「必填统计」「一键提醒未提交」「首页排序」「固定首列」「改名」等标记。
- 部署：备份/报告 `column-origin-review-20261215-002738`（备份 `/data/apps/ruima-survey-test/backups/column-origin-review-20261215-002738`，staging `staging/column-origin-review-20261215-002738`，报告 `reports/column-origin-review-20261215-002738.json`）；四份配置哈希前后一致；39 个容器快照完全一致，无容器重启，app 与 db 保持 healthy；JAR 与镜像哈希前后一致；静态先 staging 校验，再逐个原子替换 161 个非入口资源并最后原子替换 `index.html`，162/162 文件 SHA256 通过、无残余 `.part`。
- 验证：15 个页面均 200；Nginx 实际返回 `/` 的 SHA256 与 `e9dfd2a2…` 一致；新标记资源 `js/chunk-441b3d43.57998dd3.js` 200；`/demand-api/capabilities` 返回 `formSort=true`，`scope=involved` 17、`view=pending` 17、`view=handled` 0、台账 19，`adminForms`、公示、`column-config`（含 `defaultLabel` 且 `title` 首列）、`required-members`（含 `remindedToday`）与未登录删除 401 冒烟均通过；部署前后数据计数一致（demands 19、forms 2、users 5、fm_forms 6、publications 5、messages 19、notices 37、acl 3），未写数据库与合成数据。
- 未验证：真实账号登录后的浏览器点击及真实中文输入法（含 Safari/iOS）未在 240 人工执行（登录由本人完成），由本地 e2e 组合态事件用例、线上 bundle 标记与只读接口冒烟覆盖。
- 回退：从 `backups/column-origin-review-20261215-002738/web.tar.gz` 恢复静态目录（`index.html` 最后写），无需切换 JAR/镜像或重启应用；报告 `reports/column-origin-review-20261215-002738.json`。
- 部署来源为本地未提交工作区（后端 HEAD `9dadae3`、前端 `bc8e171`）；代码未提交、未推送；237 未更新。

## 四十八、2026-12-15 显示列配置低风险修复

- 仅标题列配置：`DemandColumnConfigPanel.vue` 加载时按 `rawColumns.length` 区分已返回配置与未返回配置，配置仅含 `title` 时保留空 `selectedColumns` 并显示“请从左侧加入字段”空状态，不再回显默认列；保存移除“请至少选择一列”校验，允许提交 `columns: ["title"]` 与自定义 `labels`，`恢复默认` 仍可恢复默认列。
- 加载失败保护：新增 `loadStatus`（idle/loading/ready/error）。加载中显示加载态；接口失败时显示 `el-alert`「显示列配置加载失败」及说明文字和「重新加载」按钮，隐藏配置面板/保存/恢复默认操作，`save()` 增加非 ready 守卫；重试成功后正常回显配置，不再静默回退默认列或允许覆盖既有配置。
- 测试与文档：`tests/demand.spec.cjs` 的 mock 支持 `adminColumnConfigFailures`，新增仅标题列回显/添加/移除/保存用例与加载失败阻断保存及重试用例；同步更新 `AGENTS.md`、`frontend/AGENTS.md`、`frontend/docs/瑞玛需求界面.md`。
- 构建校验：前端生产构建 162 个文件，`index.html` SHA256 `e9dfd2a29146b24cb3f4650931f1f618231fbc275f98537c85d55bcda52a52b8` → `414944ae1327abc27640b86db69b7503384cba6f9e617d75334840476fae412d`，web 包 `9e67ecfdee6b6a17fb2a9e79cc71364dfcafd84cd7d4efb8765e3f2ebfdff881`；后端 JAR `0b165299…` 与应用镜像 `sha256:d3f3b58a…` 不变。新包命中「显示列配置加载失败」「重新加载」「compositionEndedAt」「改名后会同时显示原名称」「原名：」及既有「调整表头显示名称」「必填统计」「一键提醒未提交」「首页排序」「固定首列」「改名」等标记。
- 测试：显示列定向 e2e 12/12 通过；全量 e2e 174 项中 173 项通过，唯一持续失败为既有台账鉴权用例 `assigned admin uses document management and no role grant`，与本次改动无关。日志保留于本地 `.tools/e2e-20261215-column-config-lowrisk-focused.log`、`.tools/e2e-20261215-column-config-lowrisk-full.log`。
- 部署：备份/报告 `column-config-lowrisk-20261215-004900`（备份 `/data/apps/ruima-survey-test/backups/column-config-lowrisk-20261215-004900`，staging `staging/column-config-lowrisk-20261215-004900`，报告 `reports/column-config-lowrisk-20261215-004900.json`）；四份配置哈希前后一致；39 个容器快照完全一致，无容器重启，app 与 db 保持 healthy；JAR 与镜像哈希前后一致；静态先 staging 校验，再逐个原子替换 161 个非入口资源并最后原子替换 `index.html`，162/162 文件 SHA256 通过、无残余 `.part`。
- 验证：15 个页面均 200；Nginx 实际返回 `/` 的 SHA256 与 `414944ae…` 一致；新标记资源 `js/chunk-442d583f.15ab3c90.js` 200；`/demand-api/capabilities` 返回 `formSort=true`，`scope=involved` 17、`view=pending` 17、`view=handled` 0、台账 19，`adminForms`、公示、`column-config`（含 `defaultLabel` 且 `title` 首列）、`required-members`（含 `remindedToday`）与未登录删除 401 冒烟均通过；部署前后数据计数一致（demands 19、forms 2、users 5、fm_forms 6、publications 5、messages 19、notices 37、acl 3），未写数据库与合成数据。
- 未验证：未在 240 线上实际写入仅标题列配置或人为制造接口失败，以免改动业务配置/网络；由本地 e2e（使用 mock 故障与配置）和线上 bundle 标记覆盖。真实账号登录后的浏览器点击仍由本人完成。
- 回退：从 `backups/column-config-lowrisk-20261215-004900/web.tar.gz` 恢复静态目录（`index.html` 最后写），无需切换 JAR/镜像或重启应用；报告 `reports/column-config-lowrisk-20261215-004900.json`。
- 部署来源为本地未提交工作区（后端 HEAD `9dadae3`、前端 `bc8e171`）；代码未提交、未推送；237 未更新。

## 四十九、2026-12-15 待我处理未读定位与处理状态卡精修

- 待我处理未读定位：`Requests.vue` 新增 `initialViewTab(item)`，卡片 `pending === 0 && unread > 0` 时进入收集单默认落「已处理」页签（有 pending 或仅只收集未读仍默认「待处理」）；新增 `showRowUnread(row)`，桌面表格与手机卡片的「未读」标签在「已处理 / 全部」显示所有 `row.unread` 行，「待处理」页签保持仅只收集行显示。根因是 `scope=involved` 的卡片 `unread` 统计包含已办结需求的新更新（`public_version > seen_version`），而该类记录只存在于「已处理」页签。
- 处理状态卡精修：`DemandDetail.vue` 删除 `@media (min-width: 1200px)` 的三列等宽状态列表覆盖，处理状态卡统一为纵向「状态名 + 通栏内容」行（`grid-template-columns: 96px minmax(0,1fr)`，≤1200px 84px、≤960px 100px、≤767px 72px、≤359px 单列；行分隔 `#eef1f6`，行高 1.7，`.detail-status-note` 通栏且 `overflow-wrap:anywhere`）；类名、条件渲染、文案与 `dl/dt/dd` 语义不变。
- 测试与文档：`tests/demand.spec.cjs` mock 新增 `unreadHandledOnly` 分支，新增桌面与 390px 手机“仅已处理未读卡片默认已处理并保留未读标签”用例，以及 1280/1440 处理状态卡纵向三行与通栏说明断言；截图 `test-results/detail-status-card-stacked-1280.png`、`detail-status-card-stacked-1440.png`、`mobile-pending-unread-handled-390.png`。同步更新 `frontend/AGENTS.md`、`frontend/docs/瑞玛需求界面.md`、`backend/AGENTS.md`、`backend/deploy/237/README.md`。
- 构建校验：前端生产构建 162 个文件，`index.html` SHA256 `414944ae1327abc27640b86db69b7503384cba6f9e617d75334840476fae412d` → `1997de97ef4b536bdd0a4348718b557ec1765d1a2a7c05d930c6ae4d16c578dd`，web 包 `175a0f846cc1e2e1083284dcc1bfbb7b8191274b9ec4e5d24a9a3390f3cc4c9e`；后端 JAR `0b165299…` 与应用镜像 `sha256:d3f3b58a…` 不变。新包命中 `showRowUnread`/`initialViewTab`（`js/chunk-0dc5ec91.2383326c.js`）与 `detail-status-card`（`js/chunk-70b08190.823be938.js`）及既有「显示列配置加载失败」「原名：」「改名后会同时显示原名称」「compositionEndedAt」「调整表头显示名称」「必填统计」「一键提醒未提交」「首页排序」「固定首列」「改名」「主管审批」「demand-filter-panel」等标记。
- 测试：定向 e2e 8/8 通过；全量 e2e 177 项中 176 项通过，唯一持续失败为既有台账鉴权用例 `assigned admin uses document management and no role grant`，与本次改动无关。日志保留于本地 `.tools/e2e-20261215-unread-status.log`。
- 部署：备份/报告 `unread-status-20261215-122127`（备份 `/data/apps/ruima-survey-test/backups/unread-status-20261215-122127`，staging `staging/unread-status-20261215-122127`，报告 `reports/unread-status-20261215-122127.json`）；四份配置哈希前后一致；39 个容器快照完全一致，无容器重启，app 与 db 保持 healthy；JAR 与镜像哈希前后一致；静态先 staging 校验，再逐个原子替换 161 个非入口资源并最后原子替换 `index.html`，162/162 文件 SHA256 通过、无残余 `.part`。
- 验证：15 个页面均 200；Nginx 实际返回 `/` 的 SHA256 与 `1997de97…` 一致；marker 资源 `js/chunk-442d583f.15ab3c90.js` 200；`/demand-api/capabilities` 返回 `formSort=true`，`scope=involved` 17、`view=pending` 17、`view=handled` 0、台账 19，`adminForms`、公示、`column-config`（2 个已配置收集单含 `defaultLabel` 且 `title` 首列）、`required-members`（含 `remindedToday`）与未登录删除 401 冒烟均通过；部署前后数据计数一致（demands 19、forms 2、users 5、fm_forms 6、publications 5、messages 19、notices 37、acl 3），未写数据库与合成数据。
- 未验证：真实账号登录后的浏览器点击与真实中文输入法未在 240 人工执行（登录由本人完成），由本地 e2e、线上 bundle 标记与只读接口冒烟覆盖。
- 回退：从 `backups/unread-status-20261215-122127/web.tar.gz` 恢复静态目录（`index.html` 最后写），无需切换 JAR/镜像或重启应用；报告 `reports/unread-status-20261215-122127.json`。
- 部署来源为本地工作区（后端 HEAD `51e979c`、前端 HEAD `ad2ab53`）；代码已提交并推送（前端 `ad2ab53`，文档另行提交）；237 同版本静态已于 2026-12-15 部署（备份/报告 `unread-status-20261215-042257`，服务器 UTC）。

## 五十、2026-12-15 主管本人提交自动跳过审批部署

- 内容：后端 `DemandApproval` 跳过填报人本人任部门主管的部门层级（DIRECT 顺延下一部门，HIERARCHY 继续上级），整链为空写「部门主管提交，自动跳过部门主管审批」并直接进入处理，通知单据管理员 `NEW_DEMAND`；前端 `Admin.vue` 审批方式说明补充对应提示，`demand.spec.cjs` 增加断言。
- 验证：后端 222 项测试通过（DemandWorkflowTest 178，新增 4 项）；前端生产构建 162 个文件、`index.html` `bbadeb11…`（web 包 `0f6f0cb8…`），定向 e2e 通过，全量 e2e 176/177（唯一失败为既有台账鉴权用例 `assigned admin uses document management and no role grant`）。
- 部署：仅 app 容器重建（`ruima-survey-test-app-1`），无迁移、Nginx/compose/secrets/Dockerfile 哈希不变；JAR `5987fb8fb8c0b0212ba08bf798a9b42ec7875e2264d44d60301eecc337276549`、索引 `bbadeb11b88783ee49f91e9230870067d8d1e0997132bd614cedc39e3a87b818`、web 包 `0f6f0cb8bf3927c00f33aa053c67457cef6b3f0fcdd483e8066a9c611162c97c`；镜像 `sha256:d3f3b58a…` → `sha256:c704a41c…`，回退标签 `ruima/survey-test:pre-leader-skip-20261215-192640`，备份 `backups/leader-skip-20261215-192640`，报告 `reports/leader-skip-20261215-192640.json`。
- 验证结果：15 个页面 200；HTTP 返回 `/` 哈希与 `bbadeb11…` 一致；marker 资源 `js/chunk-1fb589be.84bbf103.js` 200；维护账号 API 只读冒烟（capabilities/involved/ledger/adminForms/publications/column-config/required-members/未登录删除 401）通过；数据计数 19/2/5/6/5/19/37/3 前后一致；其余容器与配置未变。
- 回退：使用 `backups/leader-skip-20261215-192640/web.tar.gz` 恢复静态（`index.html` 最后写），并使用回退标签 `ruima/survey-test:pre-leader-skip-20261215-192640` 或备份 JAR 恢复后端（旧 JAR `0b165299…`、旧 index `1997de97…`）。

- 部署来源为本地工作区（后端 HEAD `205e5d1`、前端 HEAD `903f00d`）；代码已提交并推送（后端 `205e5d1`、前端 `903f00d`），文档随后提交；237 同版本后端与静态已于 2026-12-15 部署（备份/报告 `leader-skip-20261215-112935`，服务器 UTC）。

## 五十一、2026-12-16 恢复单据管理员删除权限与回收站页签

- 权限与界面：`DemandWorkflow.deleteDemand`、`deletePublication` 由 `requireGlobalAdmin` 恢复为 `requireManage`；`DemandForms.deleteCollection` 允许全局管理员、单据管理员或创建人，`restoreCollection` 允许全局管理员、单据管理员或创建人（`DemandAccess.creator` 不过滤 `is_deleted`），`purgeCollection` 仍仅全局管理员；`deletedForms` 取消全局管理员限制，全局管理员见全部已删除收集单，非全局仅保留 `manage` 或创建人（含已删除）的收集单，行返回 `canRestore`/`canPurge`。前端恢复需求/公示/收集单删除入口，移除「全局回收站」工具栏按钮与弹窗，单据管理/后台管理列表页改为「收集单 / 回收站」`el-tabs` 两页签，回收站按行 `canRestore`/`canPurge` 显示恢复与彻底删除（已有需求或答卷时禁用）。
- 测试：后端 223 项通过（DemandWorkflowTest 179）；前端生产构建 162 个文件、`index.html` `7715f04d…`（web 包 `395b80b6…`），定向 e2e 24/24 通过，全量 e2e 176/177（唯一持续失败为既有台账鉴权用例 `assigned admin uses document management and no role grant`）。
- 构建校验：JAR SHA256 `d3ce178bd44a4b6d79133eeff70780d9bfe201043cbc893c19fadbda69b3635e`；静态 162 个文件，`index.html` `bbadeb11…` → `7715f04df20326e8a130d14deeb9e2779216863c82ed9b8b6402799a570fc250`，web 包 `395b80b62848338cf17e934b5f8963cf8bb55203930e613d5c6cc1bc86d37973`；先非入口资源后原子替换 `index.html`，162/162 SHA256 校验通过，无残余 `.part`。marker 资源 `js/chunk-5ea00be1.abe7d091.js` 200，命中「回收站为空」「admin-recycle-panel」「admin-list-tabs」「canRestore」「canPurge」等，线上 bundle 不含「全局回收站」。
- 部署：应用镜像 `sha256:c704a41c…` → `sha256:146ccfb90cc6237d1abe25aeebf2c6b25daf2787c8eae54528fb4fdd2aa20347`；回退标签 `ruima/survey-test:pre-recycle-20261216-135119`，备份 `/data/apps/ruima-survey-test/backups/recycle-20261216-135119`、staging `staging/recycle-20261216-135119`、报告 `reports/recycle-20261216-135119.json`；无迁移、Nginx 未改；仅 `ruima-survey-test-app-1` 重建，容器 healthy，其余容器与四份配置哈希不变。
- 部署冒烟：15 个页面均 200；HTTP 返回 `/` 的 SHA256 与 `7715f04d…` 一致；维护账号只读 API 通过（`capabilities`/`involved` 17/`pending` 17/`handled` 0/`ledger` 19/`adminForms` 4/`publications` 4/`formSort=true`），`/admin/forms/deleted` 返回 2 行历史已删除表单且均含 `canRestore`/`canPurge`，未登录删除 401；部署前后数据计数一致（demands 19、forms 2、users 5、fm_forms 6、publications 5、notices 38、messages 19、acl 3），未写业务数据。
- 合成权限验收：`.tools/verify-recycle240.py` 在 240 执行通过，报告 `/data/apps/ruima-survey-test/reports/verify-recycle-20261216-210435.json`，64/64 项检查通过。脚本创建 4 个合成用户、4 个合成收集单与 2 条合成需求，验证：单据管理员删除本单需求/公示/收集单成功且原答卷保留；经办人与查看授权删除需求/公示 403；单据管理员回收站仅见本单且 `canPurge=false`、无彻底删除，无 ACL 创建人可见并恢复本人收集单；跨单恢复与非全局彻底删除 403，无关用户不可见 D；全局管理员见全部、可恢复 D 并彻底删除空收集单 C/D；公示归档/恢复与收集单作废/恢复保持。`finally` 按表单 key/需求 ID 清理合成数据，残留检查全部为 0，14 张表计数恢复基线（`rm_demand` 19、`rm_demand_form` 2、`ac_user` 5、`fm_user_form` 6、`rm_demand_publication` 5、`rm_demand_notice` 38、`rm_demand_message` 19、`rm_demand_acl` 3、`rm_demand_acl_dept` 0、`rm_demand_read` 40、`rm_demand_handler_history` 3、`rm_demand_push` 22、`fm_user_form_data` 23、`fm_user_form_item` 25）。
- 回退：从 `backups/recycle-20261216-135119/web.tar.gz` 恢复静态（`index.html` 最后写），切回 `ruima/survey-test:pre-recycle-20261216-135119` 并重启 app；无数据库变更。
- 部署来源为本地工作区（部署时后端 HEAD `879c54d`、前端 HEAD `0fa36e1`，均为未提交修改）；代码已提交并推送 `origin/haoX/tduck-demand-loop`（后端 `6202221`、前端 `100370f`），文档随后提交；237 未更新。

## 五十二、2026-12-16 单条需求删除可恢复（需求回收站）部署

- 内容：`rm_demand` 新增 `deleted_by/deleted_at` 与索引 `idx_rm_demand_deleted`（迁移 `ruima-demand-migration-20261216-demand-recycle.sql`，部署脚本按 `information_schema` 幂等执行）。`DemandWorkflow.deleteDemand` 改为软删除并仅取消待发钉钉推送；新增 `GET /demand-api/requests/deleted`、`POST /demand-api/requests/{id}/restore`、`POST /demand-api/requests/{id}/purge`。回收站由全局管理员看全部并可彻底删除已删需求（级联清理审批、已读、公示、消息、经办历史与通知，保留原答卷），单据管理员仅见并可恢复 `can_manage` 收集单下的已删需求；所属收集单已删时需求不显示且恢复返回 409。前端 `Admin.vue` 回收站页签内分「收集单 / 需求」，`Publications.vue` 删除确认/成功文案改为移入回收站并说明可恢复。详见 `doc/瑞玛需求闭环.md` 与 `frontend/docs/瑞玛需求界面.md`。
- 测试：后端 `mvn -B -pl tduck-api -am package` 226 项测试通过（DemandWorkflowTest 182、DemandPushTest 14、DemandRateLimitTest 3、Oidc 4、AI 23）；前端生产构建 162 个文件、`index.html` `7715f04d…` → `c86fef7c…`（web 包 `2c500a7a…`），定向回收站 e2e 通过，全量 e2e 180/181（唯一持续失败为既有台账鉴权用例 `assigned admin uses document management and no role grant`，与本次改动无关）。日志保留于本地 `.tools/e2e-demand-recycle-full.log`。
- 构建校验：JAR SHA256 `f60536d8784f13a58a2918440de4f2e44ebe1aecf2cbb88a00aa2341e13794cd`；静态 162 个文件，`index.html` SHA256 `7715f04d…` → `c86fef7cff37793b38673dcfbf2c9384c2612faaadc8f3914b05c3586f573251`，web 包 `2c500a7ada031fe969ee54b4924dcacb92a8efec7b454462ae440db87730da57`；先非入口资源后原子替换 `index.html`，162/162 SHA256 校验通过，无残余 `.part`。marker 资源 `js/chunk-3a963392.fe231073.js` 返回 200，命中「暂无已删除需求」「recycle-kind-tabs」「recycle-demand-panel」。
- 部署：应用镜像 `sha256:146ccfb9…` → `sha256:23822378a34790616428502f4cb0997b600e633702ebb9e23e41ba692f91f34f`；回退标签 `ruima/survey-test:pre-demand-recycle-20261216-222128`，备份 `/data/apps/ruima-survey-test/backups/demand-recycle-20261216-222128`、staging `staging/demand-recycle-20261216-222128`、报告 `reports/demand-recycle-20261216-222128.json`；仅 `ruima-survey-test-app-1` 重建，容器 healthy，其余容器、Nginx 与四份配置哈希不变。迁移结果：`columnsBefore=[]`，新增 `deleted_by/deleted_at` 与索引 `idx_rm_demand_deleted`，`deletedDemandCount` 前后均为 0。
- 部署冒烟：15 个页面均 200；HTTP 返回 `/` 的 SHA256 与 `c86fef7c…` 一致；维护账号只读 API 通过（`capabilities`、`scope=involved` 16、`view=pending` 16、`view=handled` 0、`scope=ledger` 18、`adminForms` 4、`publications` 3、`/admin/forms/deleted` 2 行且均含 `canRestore`/`canPurge`、`/requests/deleted` 0 行且均含 `canRestore`/`canPurge`），未登录删除需求与访问 `/requests/deleted` 均返回 401；部署前后数据计数一致（`rm_demand` 18、`rm_demand_form` 2、`ac_user` 5、`fm_user_form` 6、`rm_demand_publication` 4、`rm_demand_notice` 30、`rm_demand_message` 14、`rm_demand_acl` 3），未写业务数据。
- 合成需求回收站验收：`.tools/verify-demand-recycle240.py` 在 240 执行通过，报告 `/data/apps/ruima-survey-test/reports/verify-demand-recycle-20261216-223259.json`，51/51 项检查通过。脚本创建 4 个合成用户、2 个合成收集单与 3 条合成需求，验证：单据管理员删除本单需求后，需求从列表/汇总/通知/审批/截止提醒/必填统计等活跃视图消失并进入需求回收站；单据管理员仅见并可恢复可管理收集单下的已删需求，恢复后回到原收集单且原答卷保留；跨单管理员不可见/不可恢复，经办与只读用户无回收站权限；所属收集单软删除后需求从需求回收站消失且恢复失败（409），恢复收集单后重新出现；全局管理员可见全部已删需求并可彻底删除，彻底删除后审批/已读/公示/消息/通知/经办历史与需求行清零、原答卷仍保留。`finally` 按精确 ID 清理合成数据，残留检查全部为 0，14 张表计数恢复基线（`countsRestored=true`）。
- 回退：从 `backups/demand-recycle-20261216-222128/web.tar.gz` 恢复静态（`index.html` 最后写），切回 `ruima/survey-test:pre-demand-recycle-20261216-222128` 并重启 app；本次迁移为向后兼容的新增列与索引，回退保留迁移不回滚数据。
- 部署来源为本地工作区（部署时后端 HEAD `7e89f9b`、前端 HEAD `bb2bae0`，均为未提交修改）；代码已提交并推送 `origin/haoX/tduck-demand-loop`（后端 `d5ad822`、前端 `969726b`），文档随后提交；237 未更新。

## 五十三、2026-12-17 收集单管理员展示与时间线下一环节部署

- 内容：`DemandForms.list/info` 新增 `managerNames`（仅显式 `can_manage` 在职人员与在职创建人，创建人优先，不展开部门授权、不含全局管理员、不返回用户 ID，已删除收集单不返回）；`DemandWorkflow.detail` 新增服务端计算的 `nextStep` 覆盖审批待处理/驳回、只收集、延期待审、追问待回复、待分派、待经办人处理、实施、暂缓、不采纳、公示待办与办结；处理人员可见经办人姓名与内部待办，填报者与匿名查询只返回脱敏文案。前端新增 `DemandManagers.vue` 在首页/需求收集卡片、单据管理/后台管理卡片与填写页顶部紧凑显示管理员（超过两人显示“等N人”，title/点击弹层显示全部，权限保存或移除后刷新）；`DemandDetail.vue` 时间线末尾追加空心虚框「下一环节」节点，`处理记录 N` 不计数，空历史保留原空态，桌面与 320px 手机无溢出。无数据库迁移、无 Nginx/配置变更。
- 测试：后端 `mvn -B -pl tduck-api -am package` 230 项通过（DemandWorkflowTest 186，新增管理员名单与下一环节/匿名脱敏 4 项）；前端生产构建 162 个文件、`index.html` `c86fef7c…` → `9dde91ca…`（web 包 `c6a7ac3b…`），定向新增 e2e 5/5，全量 e2e 185/186（唯一持续失败为既有台账鉴权用例 `assigned admin uses document management and no role grant`，与本次改动无关）。日志保留于本地 `.tools/e2e-full-nextstep.log`。
- 构建校验：JAR SHA256 `26e986aa9ff65edd5c6c5619fed8ed421b182a3becaa5dd4fc9095e5fb784dc3`；静态 162 个文件，`index.html` SHA256 `c86fef7cff37793b38673dcfbf2c9384c2612faaadc8f3914b05c3586f573251` → `9dde91ca80fb87ccf2673e4451ba0834ff0c38cc4f8efefdc48426ed8724c302`，web 包 `c6a7ac3bb3744694f18fdae61976c520297884b5ab9fbf0cdd366d3af6fcd30e`；先非入口资源后原子替换 `index.html`，162/162 SHA256 校验通过，无残余 `.part`。marker 资源 `css/chunk-5b0d7a40.f5e88d15.css` 返回 200，命中「demand-managers-popover」「下一环节」「next-step-box」。
- 部署：应用镜像 `sha256:23822378…` → `sha256:1ecf814879cd1aeb258ca4e5356660bcc1cfbf0cd3ffa7b7306095a30358692d`；回退标签 `ruima/survey-test:pre-managers-nextstep-20261217-151130`，备份 `/data/apps/ruima-survey-test/backups/managers-nextstep-20261217-151130`、staging `staging/managers-nextstep-20261217-151130`、报告 `reports/managers-nextstep-20261217-151130.json`；仅 `ruima-survey-test-app-1` 重建，容器 healthy，其余容器、Nginx 与四份配置哈希不变；无迁移。
- 部署冒烟：15 个页面均 200；HTTP 返回 `/` 的 SHA256 与 `9dde91ca…` 一致；维护账号只读 API 通过（`capabilities`、`scope=involved` 16、`view=pending` 16、`scope=ledger` 18、`adminForms` 4、`publications` 3）；`/demand-api/forms` 2 行、`/demand-api/admin/forms` 4 行均含 `managerNames` 列表且全部非空，`/demand-api/forms/Dzd7Wxjt` 返回 `managerNames` 列表 1 项；现有需求详情返回 `nextStep`（key `ASSIGN`、label「待单据管理员分派经办人」、tone `info`、terminal `false`、detail 为 null）；部署前后数据计数一致（`rm_demand` 18、`rm_demand_form` 2、`ac_user` 5、`fm_user_form` 6、`rm_demand_publication` 4、`rm_demand_notice` 32、`rm_demand_message` 14、`rm_demand_acl` 3），未写入测试数据。
- 回退：从 `backups/managers-nextstep-20261217-151130/web.tar.gz` 恢复静态（`index.html` 最后写），切回 `ruima/survey-test:pre-managers-nextstep-20261217-151130` 并重启 app；无数据库迁移。
- 部署来源为本地工作区（部署时后端 HEAD `10bf49f`、前端 HEAD `55e27a2`，均为未提交修改）；代码已提交并推送 `origin/haoX/tduck-demand-loop`（后端 `7eddcd0`、前端 `80d6512`），文档随后提交；237 未更新。

## 五十四、2026-12-17 回收站独立页面（按需求台账样式）部署

- 内容：后端新增 `GET /demand-api/requests/deleted/summary`（按未删除收集单汇总已删需求 `formKey/formName/deletedCount/lastDeletedAt`，全局管理员全部、非全局仅 `access.manage`）与 `GET /demand-api/requests/deleted/page`（`formKey` 必填、`requireManage`、已删除收集单 409，支持关键字/采纳结果含 `APPROVAL_REJECTED`/实施进度/删除时间筛选与分页，返回台账字段及 `canRestore/canPurge`）；保留旧 `/requests/deleted` 兼容。前端新增独立 `/demand/recycle` 页面（`Recycle.vue`），左侧菜单在“需求台账”后新增「回收站」（`global || documentAccess` 可见），总览按收集单卡片展示已删除收集单与含已删除需求的收集单，点击后以需求台账同款搜索、筛选、分页、桌面表格与移动卡片展示已删除需求并支持行内恢复/彻底删除；`Admin.vue` 移除回收站页签，旧 `?tab=recycle` 在全局路由守卫中重定向到 `/demand/recycle`（含非全局管理员访问 `/demand/admin?tab=recycle`）；`Publications.vue` 删除提示改为左侧「回收站」可恢复。权限与校验规则不变（彻底删除仅全局管理员，已有需求/答卷的收集单不可彻底删除）。无数据库迁移、无 Nginx/配置变更。
- 测试：后端 `mvn -B -pl tduck-api -am package` 232 项通过（DemandWorkflowTest 188，新增汇总/分页 2 项与 MockMvc 授权冒烟）；前端生产构建 164 个文件、`index.html` `9dde91ca…` → `a6729900…`（web 包 `d95c88c9…`），定向回收站/旧链接/台账页签 e2e 12/12，全量 e2e 189/190（唯一持续失败为既有台账鉴权用例 `assigned admin uses document management and no role grant`，与本次改动无关）。日志保留于本地 `.tools/e2e-full-recycle-page.log`。
- 构建校验：JAR SHA256 `8dd4c9a2f620a66d69535d7ba39aa539ac8ada6f97838c9b522d26d092db57b6`；静态 164 个文件，`index.html` SHA256 `9dde91ca80fb87ccf2673e4451ba0834ff0c38cc4f8efefdc48426ed8724c302` → `a6729900271b8b71dcf2889854c4c70e2cdc92c80ab81ec70bbc9662eef9b9d6`，web 包 `d95c88c97a1e76d791cb3422ec05491695e5705e47e7e258aeee2feb578968cd`；先非入口资源后原子替换 `index.html`，164/164 SHA256 校验通过、无残余 `.part`。marker 资源 `js/chunk-5c7f7749.1e69d9c8.js` 返回 200，命中「需求回收站」「已删除收集单」「搜索需求标题或编号」等新页面标记且新静态包内不含旧页签标识。
- 部署：应用镜像 `sha256:1ecf8148…` → `sha256:28ac29bd88f0c6e9c68032fd3a313171deb833efcad4f044905d1787659b6baf`；回退标签 `ruima/survey-test:pre-recycle-page-20261217-171256`，备份 `/data/apps/ruima-survey-test/backups/recycle-page-20261217-171256`、staging `/data/apps/ruima-survey-test/staging/recycle-page-20261217-171256`、报告 `/data/apps/ruima-survey-test/reports/recycle-page-20261217-171256.json`；仅 `ruima-survey-test-app-1` 重建，容器 healthy，其余容器、Nginx 与四份配置哈希不变；无迁移。
- 部署冒烟：16 个页面均 200；HTTP 返回 `/` 的 SHA256 与 `a6729900…` 一致；维护账号只读 API 通过（`capabilities`、`scope=involved` 15、`view=pending` 15、`scope=ledger` 17、`adminForms` 4、`publications` 2、`/admin/forms/deleted` 2 行、`/requests/deleted` 1 行）；`/requests/deleted/summary` 返回 1 个收集单汇总（合计 1 条已删需求），`/requests/deleted/page`（`formKey=Dzd7Wxjt`）返回 total 1、rows 1，与汇总计数一致；部署前后数据计数一致（rm_demand 18、rm_demand_form 2、ac_user 5、fm_user_form 6、rm_demand_publication 4、rm_demand_notice 32、rm_demand_message 14、rm_demand_acl 3），未写入测试数据。
- 回退：从 `/data/apps/ruima-survey-test/backups/recycle-page-20261217-171256/web.tar.gz` 恢复静态（`index.html` 最后写），切回 `ruima/survey-test:pre-recycle-page-20261217-171256` 并重启 app；无数据库迁移。
- 部署来源为本地工作区（部署时后端 HEAD `153978f`、前端 HEAD `cbeb43d`，均为未提交修改）；代码已提交并推送 `origin/haoX/tduck-demand-loop`（后端 `39fb09e`、前端 `72b0c8f`），文档随后提交；237 未更新。

## 五十五、2026-12-25 附件图片缩放、提交人催办与「我的需求」一键催办部署

- 内容：附件图片预览新增工具条缩放（50%–400%，25% 步进）、固定舞台、滚轮 10%、双击 100%/200%、放大后拖拽平移与手机双指缩放，关闭/切换复位，保留 PDF 内嵌与其他附件提示；需求详情新增独立「催办」操作弹窗（提交人未分派/审批中/经办人不可用提醒单据管理员，否则提醒经办人；办结前均可催办，只收集/不采纳/已完成/审批驳回不可催办），提交人与单据管理员共享每条需求每日一次限制，详情/列表返回 `canUrge/urgeTarget/urgedToday` 且不扩大内部字段暴露；「我的需求」收集单内新增「一键催办」（当前收集单全量、不受筛选/分页影响，逐条调用，409 今日已催办计跳过）与「今日已催办」标签；消息中心增加 `SUBMITTER_URGE`（提交人催办）类型及待我处理跳转。新增 `DemandNotices.urgeManagers/urgeManagerRecipients`；`DemandWorkflow` 的每日判断按业务时区并注入 `DemandProperties`。无数据库迁移、无新接口、无 Nginx/配置变更。
- 测试：后端 `mvn -B -pl tduck-api -am package` 234 项通过（DemandWorkflowTest 190，新增提交人催办/经办人不可用/办结状态与列表字段断言）；前端生产构建 164 个文件、`index.html` `fe439ce9…` → `903c6136…`（web 包 `f42125b7…`），定向 e2e 15/15（修正移动端催办确认框宽度后），全量 e2e 191 项中 190 通过（唯一持续失败为既有台账鉴权用例 `assigned admin uses document management and no role grant`，与本次改动无关）。日志保留于本地 `.tools/e2e-full-urge.log`、`.tools/urge-zoom-240-run.log`。
- 构建校验：JAR SHA256 `2a593ce28dba6716d26695496ce74364dc327cefff46c12edc3a40ab3df4816a`；静态 164 个文件，`index.html` SHA256 `903c61367a26bc512979930f794d3c417438a35212881ce3644ab3fac1f42889`，web 包 `f42125b79251bfdbc00424df9664a980b395dd27df5693efa70032a6a0320a5f`；先非入口资源后原子替换 `index.html`，164/164 SHA256 校验通过、无残余 `.part`。marker 资源 `js/chunk-34bb237c.17e37869.js`/`js/chunk-feea6fa4.366116c9.js` 等返回 200，命中「图片缩放」「一键催办」「提交人催办」「SUBMITTER_URGE」等标记。
- 部署：应用镜像 `sha256:28ac29bd…` → `sha256:045ee18c7bfe613156c7317c9d410ddd723a79d4dbadbaa5db29a75098867ea1`；回退标签 `ruima/survey-test:pre-urge-zoom-20261225-181237`，备份 `/data/apps/ruima-survey-test/backups/urge-zoom-20261225-181237`（含 DB 转储、JAR、静态、配置哈希），staging `/data/apps/ruima-survey-test/staging/urge-zoom-20261225-181237`，报告 `/data/apps/ruima-survey-test/reports/urge-zoom-20261225-181237.json`；仅 `ruima-survey-test-app-1` 重建，容器 healthy，其余容器、Nginx 与五份配置哈希不变；无迁移。
- 部署冒烟与合成验收：16 个页面均 200；HTTP 返回 `/` 的 SHA256 与 `903c6136…` 一致；维护账号只读 API 通过（`scope=involved` 15、`view=pending` 15、`scope=ledger` 17、`adminForms` 4、`publications` 2）；使用 2 条合成需求（已建对应 `fm_user_form_data`，提交人为维护账号）调用真实催办接口：未分派需求详情 `urgeTarget=MANAGER`，催办写入单据管理员 1 条 `SUBMITTER_URGE`（含「尚未分派」与附言），当日重复返回业务码 409「今日已催办该需求，请明天再试」，`urge_count=1`；已分派需求 `urgeTarget=HANDLER`，催办写入经办人 1 条 `HANDLER_URGE`，无 `SUBMITTER_URGE`，当日重复 409、`urge_count=1`；按精确需求 ID、答卷数据 ID 与关联表清理后残余均为 0，部署前后 9 张表计数一致（`rm_demand` 18、`rm_demand_form` 2、`ac_user` 5、`fm_user_form` 6、`fm_user_form_data` 23、`rm_demand_publication` 4、`rm_demand_notice` 40、`rm_demand_message` 14、`rm_demand_acl` 3）。
- 回退：从备份恢复静态（`index.html` 最后写）、还原 `build/application.jar`/`release/application.jar` 并切回 `ruima/survey-test:pre-urge-zoom-20261225-181237` 后重建 app；无数据库迁移。
- 部署来源为本地工作区（部署时后端 HEAD `a982eb2`、前端 HEAD `7768edf`，均为未提交修改）；代码未提交、未推送；237 未更新。
