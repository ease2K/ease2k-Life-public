# Life 开发指南

[返回项目首页](README.md) · [本地启动](#本地启动) · [首次建库](#首次准备本地库) · [商家后台](#商家后台) · [平台管理后台](#平台管理后台) · [多商户与库存](#多商户与库存) · [单点登录](#life-用户中心与单点登录) · [验证](#维护和验证)

## 工程与构建

根目录使用 Maven 构建后端，单体入口为 `com.ease2k.life.server.LifeApplication`。在 `frontend` 目录运行 `npm ci` 后可以分别启动和构建五个应用。统一检查仍使用根目录的 `./start.command check`。

| 应用 | 开发命令 | 构建命令 |
|---|---|---|
| review-web | npm run dev:review | npm run build:review |
| takeout-app | npm run dev:takeout | npm run build:takeout |
| merchant-web | npm run dev:merchant | npm run build:merchant |
| review-admin | npm run dev:review-admin | npm run build:review-admin |

原 `build:customer` 和 `build:admin` 保留为别名。平台管理员可登录平台管理后台，店长和员工使用商家后台。单独在 `backend/life-takeout` 下构建时用 `mvn -Pstandalone verify` 同时聚合公共模块。

## 本地启动

```sh
git clone https://github.com/ease2K/ease2k-Life-public.git
cd ease2k-Life-public
cp .env.example .env
```

首次运行先完成下方配置和建库。只想验证代码时可以直接运行 `./start.command check`，无需创建业务库。

1. 准备 JDK 21、Maven 3.9、Node.js 22.12+、npm、Python 3.9+。脚本也能发现本机 Maven Wrapper 缓存中的 Maven 3.9。
2. 启动本地 MySQL 3306、Redis 6379。使用独立的 ease2k_life_review、ease2k_life_takeout 和 Redis 9 号库。新环境先按下文初始化。不要对已有库重放初始化 SQL。先停止占用下表端口的原开发服务。
3. 在本机 `.env` 填写 MYSQL_USER、MYSQL_PASSWORD 和 REDIS_PASSWORD。外卖默认复用数据库账号，可单独设置 EASE2K_DATASOURCE_USERNAME 和 EASE2K_DB_PASSWORD。邮箱验证码登录需要自己的邮件服务，填写 MAIL_HOST、MAIL_PORT、MAIL_USERNAME、MAIL_PASSWORD 和 MAIL_FROM。进程环境变量优先于 .env。
4. 在 macOS 双击 **start.command**，或在根目录运行 `./start.command`。终端显示五个网页都已就绪后打开 [测试餐厅](http://127.0.0.1:5173/shops/25)。在该终端按 Ctrl+C 停止本次启动的服务。

| 应用 | 本地地址 | 源码 |
| --- | --- | --- |
| Review 网站 | http://127.0.0.1:5173 | frontend/apps/review-web |
| 更新日志 | http://127.0.0.1:5173/changelog | [CHANGELOG.md](CHANGELOG.md) / [CHANGELOG.zh-CN.md](CHANGELOG.zh-CN.md) |
| 顾客点餐 H5 | http://127.0.0.1:5174 | frontend/apps/takeout-app |
| 商家后台 | http://127.0.0.1:5175 | frontend/apps/merchant-web |
| 平台管理后台 | http://127.0.0.1:5176 | frontend/apps/review-admin |
| 门店骑手 H5 | http://127.0.0.1:5177 | frontend/apps/rider-app |
| 点评兼容入口 | http://127.0.0.1:8081/shop/25/takeout/status | backend/life-review |
| Life 主入口 | http://127.0.0.1:8080/user/shop/status | backend/life-server |

启动时按 `frontend/package-lock.json` 一次安装五端依赖，打包并启动一个 life-server，等待外卖分类与点评分类两个接口均返回成功后启动网页。商家后台使用 5175，平台管理后台使用 5176，骑手端使用 5177。后端日志在 `.life/life.log`，启动失败时会关闭本轮创建的服务。脚本不操作原项目进程，不初始化数据库，不切换门店营业状态。Life 的业务库与缓存同原项目分开，操作订单仅影响 Life 副本。外卖签名密钥如未配置会首次生成并保存在 .life/，原外卖登录可能需要重新登录。请勿共享 .life/、.env 或本机启动配置。

## 首次准备本地库

以下命令在项目根目录执行，仅适用于全新本地空库。任一步报错请先停止并检查。示例默认禁用两个店长账号。要启用 25 号店，请在导入 seed.sql 前用 `htpasswd -nBC 10 admin` 交互生成哈希，在同一个 MySQL 会话设置 `@admin_hash` 并执行 `source database/takeout/seed.sql`，替代下方对应的导入命令。

```sh
mysql -u root -p -e 'CREATE DATABASE ease2k_life_review CHARACTER SET utf8mb4; CREATE DATABASE ease2k_life_takeout CHARACTER SET utf8mb4'
mysql -u root -p ease2k_life_review < database/review/ease2k_review.sql
mysql -u root -p ease2k_life_review < database/review/shop-owners.sql
mysql -u root -p ease2k_life_review < database/review/shop-submissions.sql
mysql -u root -p ease2k_life_review < database/review/merchant-registration.sql
mysql -u root -p ease2k_life_review < database/review/shop-names.sql
mysql -u root -p ease2k_life_review < database/review/shop-library.sql
mysql -u root -p ease2k_life_review < database/review/content-moderation.sql
mysql -u root -p ease2k_life_review < database/review/user-governance.sql
mysql -u root -p ease2k_life_review < database/review/blog-likes.sql
mysql -u root -p ease2k_life_review < database/review/blog-feed.sql
mysql -u root -p ease2k_life_review < database/review/voucher-trade.sql
mysql -u root -p ease2k_life_review < database/review/analytics-indexes.sql
mysql -u root -p ease2k_life_review < database/review/query-indexes.sql
mysql -u root -p ease2k_life_review < database/review/cache-invalidation.sql
mysql -u root -p ease2k_life_review < database/review/blog-list-indexes.sql
mysql -u root -p ease2k_life_takeout < database/takeout/schema.sql
mysql -u root -p ease2k_life_takeout < database/takeout/seed.sql
mysql -u root -p ease2k_life_takeout < database/life/merchants.sql
mysql -u root -p ease2k_life_takeout < database/life/demo.sql
mysql -u root -p ease2k_life_takeout < database/life/coupons.sql
mysql -u root -p ease2k_life_takeout < database/life/account-security.sql
mysql -u root -p ease2k_life_takeout < database/life/order-reviews.sql
mysql -u root -p ease2k_life_takeout < database/life/campaigns.sql
mysql -u root -p ease2k_life_takeout < database/life/order-refunds.sql
mysql -u root -p ease2k_life_takeout < database/life/merchant-applications.sql
mysql -u root -p ease2k_life_takeout < database/life/rider-dispatch.sql
mysql -u root -p ease2k_life_takeout < database/life/analytics-indexes.sql
mysql -u root -p ease2k_life_takeout < database/life/refund-appeal-index.sql
python3 scripts/init_platform.py
```

已有库升级前先备份，在隔离副本核对同名或等价索引、空间和建索引耗时。低峰期分别执行一次 [点评查询索引](database/review/query-indexes.sql) 与 [退款申诉索引](database/life/refund-appeal-index.sql)。两个脚本只增加索引，勿在已初始化的新库重复执行。

下列说明对应上述步骤，已经导入的脚本请勿重复运行。模块目录的 README 介绍独立运行方式，联合运行以本文的库名和顺序为准。

1. 准备独立的 MySQL 8+ 空库 ease2k_life_review 和 ease2k_life_takeout，字符集 utf8mb4，另准备空的 Redis 9 号库。点评依次导入 `database/review/ease2k_review.sql`、`database/review/shop-owners.sql`、`database/review/shop-submissions.sql`、`database/review/merchant-registration.sql`、`database/review/shop-names.sql`、`database/review/shop-library.sql`、`database/review/content-moderation.sql`、`database/review/user-governance.sql`、`database/review/blog-likes.sql`、`database/review/blog-feed.sql`、`database/review/voucher-trade.sql`、`database/review/analytics-indexes.sql`、`database/review/query-indexes.sql`、`database/review/cache-invalidation.sql`、`database/review/blog-list-indexes.sql`，外卖按 `database/takeout/README.md` 导入 schema.sql 和 seed.sql，设置管理员 BCrypt 哈希。已有数据先备份，再将备份恢复到这两个独立空库，核实表结构与当前版本兼容、user.openid 唯一，勿在原库迁移。
2. 只在 Life 外卖副本执行一次 [merchants.sql](database/life/merchants.sql)，需要建视图、函数、存储过程和触发器权限。原业务记录归入 25 号店，库存初始不限量。DDL 会隐式提交，中途失败须从备份恢复新副本后重试。后续备份需包含存储例程、视图和触发器。
3. 开发环境可在同一个 MySQL 会话中设定 `@shop2_hash` 为店长 BCrypt 哈希，再执行 [demo.sql](database/life/demo.sql) 初始化 2 号店。未设置哈希时账号禁用。营业状态在各自后台设置。已经初始化的本机无需重复执行。
4. 首次安装或从 6.3 升级时，先备份 Life 外卖库，再仅执行一次 [account-security.sql](database/life/account-security.sql)。已完成多商户初始化的库无需重跑前面步骤。脚本为已有账号生成安全状态，新增触发器和审计表，不修改原密码。完成后重启 Life 后端，旧令牌需要重新登录。

5. 启用订单评价前，在已完成多商户迁移的 Life 外卖库执行一次 [order-reviews.sql](database/life/order-reviews.sql)。已有 P21 库只需备份后执行这份增量脚本。它新增 life_order_review 表，不修改历史订单或探店笔记。

6. 已完成 P22 的外卖库先停写并备份，执行一次 [campaigns.sql](database/life/campaigns.sql)，待新版后端启动后再恢复写入。该脚本扩展 life_coupon 并按已有领券记录回填数量，旧活动保持已发布、不限张数和预算。旧版领券逻辑不会更新计数，不能与新版并行写入。

7. 升级收藏分类前先备份点评库，在 `ease2k_life_review` 执行 [shop-library.sql](database/review/shop-library.sql)。已有收藏和浏览历史表会保留，仅补建缺失的表。原收藏默认未分类。不要重导基础脚本，外卖库无变化。

8. 从 P24 升级时备份 Life 外卖库，在 `ease2k_life_takeout` 执行一次 [order-refunds.sql](database/life/order-refunds.sql)，再启动新版服务。门店报表和平台业绩查询依赖新表，点评库无变化。

9. 从 P26 升级时，备份 Life 外卖库，在 `ease2k_life_takeout` 执行一次 [merchant-applications.sql](database/life/merchant-applications.sql)。新增入驻申请表，沿用平台账号和操作日志，点评库无变化。

10. 从 P28 升级时先备份 Life 外卖库，暂停写入，在 `ease2k_life_takeout` 执行一次 [rider-dispatch.sql](database/life/rider-dispatch.sql)，确认三张表及触发器创建成功后启动新版。历史订单继续由商家自送，脚本不回填旧地址。

11. 升级 Life 商户店铺管理时，先备份点评库并暂停写入，在 `ease2k_life_review` 执行一次 [shop-owners.sql](database/review/shop-owners.sql)。已有归属表时跳过此步。升级新店审核再执行一次 [shop-submissions.sql](database/review/shop-submissions.sql)，保留原有店铺和归属。升级独立商家注册时，在暂停写入期间依次执行 [merchant-registration.sql](database/review/merchant-registration.sql) 和 [shop-names.sql](database/review/shop-names.sql)，核实名称占用总数等于正式店铺数加待审数，并核实三个 life_shop_name 触发器。不要重复执行已完成的迁移。没有归属记录的历史店铺不自动分配。外卖申请表和平台 Takeout 审核流程不变。

## 缓存与列表查询升级

存量库先在隔离副本核对表和索引。点评库在启动新版前执行一次 `database/review/cache-invalidation.sql` 和 `database/review/blog-list-indexes.sql`。已有外卖失效表但缺少 `idx_cache_lookup` 的库执行一次 `database/takeout/cache-lookup.sql`。新库按上文初始化即可。DDL 可能等待元数据锁，建索引前检查磁盘余量。

商铺详情和分类写入时记录失效任务，提交后立即清理共享缓存。每 5 秒最多重放 256 项，重复删除会引起冷读。Redis 故障恢复后到补偿完成前仍可能读到旧值。集群菜单只合并尚未开始检查的同键请求，单独到达的请求仍需核验失效表。分类共享 Redis 缓存 5 分钟并附加最多 30 秒抖动。

笔记正文只在进程内保留 512 篇、最长 60 秒。每次读取都查询可见性、计数和更新时间。现有接口发布后不编辑正文，若将来开放编辑，需要引入更精确的版本或主动失效，秒级时间戳无法区分同一秒内的多次修改。

在项目根目录运行 `python3 scripts/check_monolith.py --query-load`。脚本启动临时 MySQL，追加 10 万篇笔记、10 万家商铺和 1 万条待处理任务。使用 Performance Schema，预热 2 轮后取 10 轮中位数。列表和失效检查对照组忽略新增索引，推荐查询比较原排序与两条新 SQL 的合计。脚本核对结果一致且扫描行数下降，耗时不设硬阈值。

在 MySQL 8.4.13 隔离容器中以原外卖表升级复测，数据库耗时如下。网络往返、事务创建和接口序列化未计入。

| 场景 | 优化前（ms） | 优化后（ms） | 扫描行数变化 |
| --- | ---: | ---: | ---: |
| 热门笔记 | 21.8824 | 0.0530 | 100034 → 10 |
| 我的笔记 | 6.0676 | 0.0529 | 27947 → 10 |
| 集群失效检查，积压中查无匹配 | 0.6658 | 0.0393 | 10001 → 1 |
| 推荐首页，置顶商铺在所选城市 | 27.3390 | 0.0810 | 50010 → 43 |
| 批量更新 100 行点赞计数 | 1.6086 | 1.8436 | 100 → 100 |

热门索引需随点赞更新。表中写入测试只衡量批量修改计数的代价，单用户点赞还涉及流水和事务。小数据集上推荐查询额外一次往返可能抵消排序收益。

## P29 骑手配送与智能派单

- 店长在「骑手与派单」选择本店员工，设置一个六位配送区县编码（留空不限）及 1 至 10 单容量。推荐为专职骑手创建无其他业务权限的员工账号。保存后账号离线，有任务时不能下线、移除或改配置。
- 骑手使用本店员工账号登录[骑手端](http://127.0.0.1:5177/)，完成首次改密后上线。仅支持本店自配送，不能跨店接单。页面可见时每 10 秒刷新，接单后才展示收件人、电话和地址。按「接单 → 确认取餐 → 确认送达」操作，取餐和送达分别推进原订单至派送中和已完成。顾客刷新订单详情可见当前配送进度与已接单骑手姓名。
- 下单冻结区县，商家接单后进入待派。每 5 秒扫描最多 100 个到期任务。优先匹配同区骑手，其次是不限区县的骑手；同组优先负载率低、上次派单早、员工编号小的骑手。无编码只匹配不限区县者。派单即占用运力，接单等待上限 2 分钟。拒单或超时释放运力，自动重派跳过本单已拒单或超时的骑手，缺少候选时 30 秒后重试。
- 店长在取餐前可手动指派或转派其他符合条件的在线骑手，沟通后也可重新指定曾拒单的骑手。已接单的骑手无法继续时，由店长转派或商家接管。订单管理中的「商家自送」会解除当前指派。商家取消、完成和原超时完成均同步释放运力。最近 30 条派单记录供店长核对。
- `life_rider` 保存资格和负载，`life_delivery_task` 以订单为主键，`life_dispatch_log` 按订单和任务版本记录动作。派单依据门店、区县、运力和派单时间，未使用地图定位、路线规划或实时轨迹。

## 平台管理后台

在 Life 后端运行时，进入 `frontend` 运行 `npm run dev:review-admin`，访问[平台管理后台](http://127.0.0.1:5176/)。也可通过根目录联合启动。开发和本地预览将同源 `/api/` 转到 8080 的 `/admin/`。构建产物位于 `frontend/apps/review-admin/dist`，独立托管需配置相同的代理规则。

- 使用已有平台账号。登录、刷新和重新聚焦时通过 `/employee/me` 核验角色。首次登录若要求改密，保存后重新登录。店长、员工仍使用 5175。
- 商铺管理支持按名称、编号、地址、城市和服务状态筛选，开通、停用或恢复外卖。「新店审核」处理店铺资料，「外卖开通审核」核验经营权。审核意见对申请人可见。
- 5176 与 5175 的浏览器会话独立。平台可在「商铺管理」维护店长账号，在「经营看板」对比门店业绩，进入「售后申诉」处理退款争议，在「操作日志」查询审计记录。

### P38 平台运营数据看板

P38 功能可直接运行在 P37 结构上。P38.2 增加查询索引，已按上文初始化的新库无需重放。旧库先备份，在隔离副本检查同名或等价索引、磁盘余量和建索引耗时。低峰期分别在点评库执行一次 [点评索引](database/review/analytics-indexes.sql)，在 Life 外卖库执行一次 [入驻索引](database/life/analytics-indexes.sql)。DDL 隐式提交，可能等待元数据锁。中断后用 SHOW INDEX 核实进度，只执行缺失语句。回退时仅移除本次新增的索引。

平台账号完成首次改密后登录 5176，默认进入运营概览。点指标可查看用户、商户、交易或内容分析。趋势 CSV 使用整数分，榜单导出当前页。新店审核、外卖开通、举报、券补偿和退款申诉均在 5176 处理。

- 按北京时间统计，两库会话时区和应用运行时区应一致。今日、昨日按小时展示，多日按自然日展示。自定义最多 90 天，含今天时环比截至上期相同时刻，零基数显示「—」。待办、商铺分布、账号状态和目录评分为当前快照。
- 交易用户合并外卖完成订单和到店券支付的已绑定账号，未绑定外卖顾客单列。内容活跃按笔记或评论作者去重，不能按日相加。点赞、关注只计仍保留的明细，取消后会改变历史结果。入驻通过量按申请审核日统计，不含直接开通。通过率分母为通过及驳回总数。
- 外卖按原下单日统计，已完成订单扣除成功退款，完成单量不变。到店券按支付、核销、退款完成流水分别统计，不使用旧单回填售价。支付率跟踪本期下单、核销率跟踪本期支付的订单至今，可能随履约变化。券种按关联券目录划分。各类交易金额不可直接相加作为平台收入。
- 平台只读接口为 `GET /admin/platform/analytics/{section}`。主题有 `overview`、`users`、`merchants`、`takeout`、`vouchers`、`content`、`rankings` 和独立的 `todos`。周期 `range` 支持 `TODAY`、`YESTERDAY`、`LAST_7_DAYS`（默认）、`LAST_30_DAYS`、`CUSTOM`（附 `startDate` 和 `endDate`，格式 YYYY-MM-DD）。排行 `kind` 可选 `netFen`、`completed`、`verified`、`score`、`reviews`、`liked`、`discussed`、`shopPosts`、`shopComments`，`page` 从 1 起，`size` 为 10 或 20。
- 刷新重新请求服务端，仍可能命中缓存。待办最多 15 秒，今日最多 30 秒，含今天的多日窗口最多 60 秒，历史窗口最多 5 分钟。实例内合并同键回源。缓存故障可回源，业务库异常提示失败，两库无跨库一致性快照。
- `python3 -B scripts/check_monolith.py` 在一次性双库和 Redis 中核对权限、跨日履约、金额及执行计划，输出 7 天和 30 天概览各 20 次冷、热请求的 MockMvc P95。样本规模小，未覆盖生产网络和并发负载。重点关注点评用户、笔记、评论和券流水随数据增长的扫描成本。

#### P38.2 索引压测记录

2026-12-26 本机 MySQL 26.7.0，按原结构、加索引、加索引、原结构顺序各建一次临时双库。每个数值区间是两轮 P95 的最小值与最大值，单位毫秒。模拟用户、笔记、评论、点赞、关注、券订单、入驻申请各 10 万条，券流水 15 万条，事件覆盖过去一年。热门笔记有 1 万条一级评论和 1 万条回复。外卖订单、举报等其余表保留测试种子数据。

| 30 天 Mapper 查询，4 线程 | 原结构 | 加索引 |
|---|---:|---:|
| 点评概览 | 349.09–457.46 | 99.82–100.00 |
| 活跃用户 | 205.12–222.84 | 53.09–53.49 |
| 内容互动 | 314.17–361.36 | 73.98–79.91 |
| 券流水 | 49.20–52.30 | 30.77–31.43 |
| 券下单 | 100.70–113.64 | 29.42–30.41 |
| 券转化 | 110.69–133.22 | 22.71–32.93 |
| 入驻通过 | 92.42–94.81 | 3.19–4.48 |
| 入驻提交及驳回 | 44.01–47.05 | 4.23–5.89 |
| 热门笔记最新评论首页（无日期限制） | 48.19–55.63 | 7.42–7.85 |
| 热门笔记可见评论数（无日期限制） | 38.17–39.59 | 16.11–20.13 |

概览接口单线程 MockMvc 冷缓存 P95，7 天从 254.58–269.19 降至 18.80–20.30，30 天从 281.61–299.69 降至 52.46–56.91。两组热缓存均在 2.56–3.56 毫秒附近。每轮每种周期采 20 对请求。并发 Mapper 计时包含会话创建、取连接和结果映射，与单线程接口不可直接比较。

点评概览的用户、笔记、评论及券流水从 ALL 转为 range。10 个新增索引均出现在实际执行计划中，按 InnoDB 统计页估算合计约 34 MiB。券交易仍会扫描小型券目录。结果只覆盖本机读负载，未测持续写入开销、生产数据分布或网络延迟。复测命令见下方常用检查。

#### P38.3 报表查询压测

运行 `python3 -B scripts/check_monolith.py --analytics-load reports`。两组均安装 P38.2 索引，在上述 85 万条记录上追加 10 万个外卖账号和 12 万笔完成订单。半数账号与券买家重合，四分之一仅在外卖交易，四分之一为访客。每五位顾客有一位重复下单。仅在临时库造数。

2026-12-26 在本机 MySQL 26.7.0 上分别运行两轮。基线使用加入同一压测入口的 P38.2 代码。服务层直连双库，绕过 Redis，按昨日结束的完整自然日统计。每轮每类报表先生成一份结果并预热 3 次，再串行测 20 次。下表为两轮的 P95 范围（毫秒），查询次数按服务代码中的 Mapper 调用计，不含连接初始化。内容报表有已处理举报时两组均需另查一次处理时长。

| 报表 | 查询次数 | 优化前 P95 | 优化后 P95 |
|---|---:|---:|---:|
| 30 天概览 | 8 → 5 | 119.12–132.66 | 97.75–100.49 |
| 90 天用户 | 9 → 7 | 443.56–560.93 | 295.20–327.30 |
| 30 天商户 | 8 → 6 | 13.53–19.37 | 9.93–10.46 |
| 30 天外卖 | 3 → 2 | 35.66–97.99 | 26.70–27.90 |
| 30 天到店券 | 5 → 3 | 57.02–116.53 | 49.54–50.01 |
| 30 天内容 | 2 → 1 | 46.78–46.85 | 24.76–25.13 |

上期只计算总计，用 UNION ALL 保留独立的两个时间范围。两期外卖查询均使用 idx_orders_time。交易身份按期逐库读取，数据库各自去重，应用只保存当期券买家集合。内存占用仍随券买家数增长。按 ThreadMXBean 统计，90 天用户报表每次调用的线程平均分配量从 101.55–106.88 MiB 降至 30.33–34.90 MiB，未测堆峰值。排除生成时间后，六类报表的完整结果与基线一致。

另用同一版压测代码追加一轮 4 线程对照，每种报表并发预热 4 次后采 40 次，所有结果均与串行结果一致。90 天用户报表 P50 从 740.75 降至 648.26 毫秒，P95 从 851.32 降至 739.73 毫秒。30 天概览 P50 从 208.82 降至 185.06 毫秒，P95 从 295.05 变为 294.52 毫秒，尾延迟基本不变。该轮串行预热与并发采样交替运行，未合并到上表。

同批数据下，MockMvc 概览冷缓存 P95 在 30 天窗口从 109.31–135.39 降至 97.72–103.78 毫秒，7 天窗口从 26.55–34.32 变为 26.19–26.84 毫秒。7 天和热缓存未显示稳定收益。该测试未模拟生产并发及网络延迟。与 P38.2 的历史数据对比时须考虑外卖样本和查询范围变化。

### 笔记与评论审核

从 P33 升级时先备份点评库，在隔离副本验证 [content-moderation.sql](database/review/content-moderation.sql)。已有库只需在点评库执行该脚本一次，勿重放基础建库脚本。用户新提交的笔记默认为待审核，通过后才公开并推送。已有笔记保留原状态。审核记录与内容变更在同一点评事务内提交。

平台账号登录 5176，进入「笔记审核」或「评论审核」，可按编号、标题、正文和状态筛选。打开内容后选择审核决定并填写原因。笔记图片需主动点击加载，开发时站内图片来自 5173，分站部署时可用 `VITE_REVIEW_ORIGIN` 指定点评站点源。隐藏笔记会同时屏蔽其评论入口，恢复时保留原评论状态。隐藏一级评论会连同回复一起从可见计数中移除。作者已删除的评论不提供恢复操作。

平台接口前缀为 `/admin/platform/moderation/{kind}`，其中 `blogs` 为笔记，`comments` 为评论，`shops` 为新店申请。列表 GET 支持 `state`、`keyword`、`page`，每页 10 条。状态 -1 为全部，0 为正常，笔记 1 为隐藏，评论 1 为被举报、2 为隐藏。笔记和新店申请 2 为待审核、3 为驳回。PUT `/{id}` 提交 `blogId`（新店申请省略）、原状态 `state`、目标 `hide` 和 1 至 300 字的 `reason`。GET `/{id}/history` 返回最近 50 条审核记录。审核人从平台会话取得。待审核时 `hide=false` 表示通过，`hide=true` 表示驳回。

### P37 到店券交易

从 P36 升级前停写，等待秒杀消息及待确认消息清空，备份点评库，在隔离副本执行一次 [voucher-trade.sql](database/review/voucher-trade.sql)。第一条查询列出缺少原券的订单，需人工核对。旧单不设置支付截止时间，仅供查询，不自动退款或回补。回填金额取迁移时券面，不能作为支付凭证。DDL 会隐式提交，回退时停写、从升级前备份恢复并切回旧版本。勿对已有库重放建库脚本。

1. 在 5176 发布普通券或秒杀券。使用期可设 1 至 3650 天，默认付款后 30 天，独立于抢购时段。只有已开通且启用商家服务的门店可交易。独立点评缺少门店身份，只能浏览活动和查询已有订单。
2. 在商铺页下单，在「我的优惠券订单」查看详情，15 分钟内模拟支付。不会实际扣款。未支付可取消，已支付未核销可申请全额退款，已核销不退款。每人每券只能下单一次，取消和退款后仍不可再买。门店停用后仍可申请退款。
3. 店长在 5175 授予员工「查看并核销到店券」权限。顾客出示 10 位核销码，5 分钟有效，刷新即替换旧码。员工在「到店券管理」预览并核对后确认。每名员工每分钟最多预览和确认共 60 次。
4. 平台在「到店券管理」查看交易流水、退款、核销与异常补偿。支付超时及退款恢复每 30 秒扫描，过期退款每 5 分钟扫描，每批最多 100 单。即使任务延迟也会拒绝超期支付和核销。

秒杀关闭或退款完成时，在点评事务内归还数据库库存并写入补偿事件。每 5 秒最多处理 50 个事件，等待在途预扣消费完毕后通过 Lua 失效活动缓存，下一次抢购按数据库快照重建。失效代次阻止并发冷启动写入旧快照，不修改已购集合。活动结束后不能复售。Redis 错误累计 12 次后标记 FAILED，需核查 Redis、消费组及订单流水，在隔离副本核对事件后再决定重排，禁止直接增加 Redis 库存。

### 到店券管理

平台账号登录 5176，进入「到店券管理」，可按券名、商铺名称或编号检索普通券与秒杀活动。新建时先搜索并选定商铺，再填写售价、面值和规则。页面以元输入，接口用整数分。普通券支持上下架，已下架的券不再出现在用户端商铺详情。

秒杀活动另需填写正整数库存和北京时间，开始时刻可抢，结束时刻不可抢。发布后沿用现有 Redis 预扣流程，管理端不直接修改秒杀库存和时段。列表展示刷新时的活动状态与数据库剩余库存，尚在排队的预扣请求可能造成短暂差异。「查看记录」只展示已经入库的订单与核销时间，不执行支付或核销。

平台接口为 `/admin/platform/review-vouchers`。GET 按 `type`（0 普通券、1 秒杀券）、`keyword`、`page` 查询。POST 发布新券，秒杀的 `beginTime`、`endTime` 使用 `yyyy-MM-dd HH:mm`。PUT `/{id}?listed=true` 上架普通券，传 false 下架。GET `/{id}/records?page=1` 读取记录，订单号按字符串传输。两种列表每页 10 条。

### 点评用户管理和举报

从 P34 升级时，先备份点评库，在独立副本中执行一次 [user-governance.sql](database/review/user-governance.sql)，再启动新版后端。脚本变更 `tb_user` 并创建两张记录表，不重放初始数据。DDL 会隐式提交，失败时从备份恢复新副本后再试。

- 登录点评后，可在他人的笔记、评论或回复旁提交举报。同一用户对同一目标限一次，提交不改变内容展示。举报单保留提交时的正文、笔记图片地址和理由。
- 在 5176 的「举报处理」按作者编号和状态查看记录。驳回只处理当前举报，隐藏内容会关闭同一目标的全部待处理举报并写入审核记录。恢复内容不会重开举报。作者已删除的评论保留举报快照，不能再次隐藏。
- 在「用户管理」按昵称、用户编号、账号状态或待处理举报筛选。评论数不含作者已删除的评论。旧评论状态 1 由「评论审核」处理，新举报进入「举报处理」。举报本身不能作为违规结论。
- 在「账号管理」查看最近 50 条记录，填写原因后封禁或解封。封禁后不再恢复点评身份，也不能重新登录。解封后需重新登录。既有内容可见性、已签发点餐会话的到期规则、商户和平台账号不变。

平台接口前缀为 `/admin/platform`。GET `/review-users` 支持 `keyword`、`banned`、`reportedOnly` 和 `page`，PUT `/review-users/{id}` 提交原版本 `revision`、目标 `banned` 和 `reason`，GET `/review-users/{id}/history` 查看记录。GET `/review-reports` 支持 `state`（PENDING、DISMISSED、HIDDEN）、`author` 和 `page`，PUT `/review-reports/{id}` 提交 `hide` 和 `reason`。两种队列每页 10 条，理由均为 1 至 300 字。

### 点评商铺目录

平台在 5176 的「商铺管理」中选择「编辑资料」。商铺名称、分类、城市、商圈、地址、经纬度、人均消费、营业时间及图片只写入点评库。图片每行一条，使用站内绝对路径或 HTTPS 地址。保存时对比编辑前的资料，若其他人已更新，请重新打开表单。评分、销量和评价数量由原业务维护。

| 平台接口 | 用途 |
| --- | --- |
| `GET /admin/platform/catalog/shops/{id}`、`PUT /admin/platform/catalog/shops/{id}` | 读取资料，提交 `original` 和 `value` 两份快照 |
| `GET /admin/platform/catalog/categories`、`POST /admin/platform/catalog/categories` | 列出分类与商铺数，提交 `name` 和非负整数 `sort` 新建分类 |
| `PUT /admin/platform/catalog/categories/{id}`、`DELETE /admin/platform/catalog/categories/{id}` | 编辑时一并提交 `original`，删除时直接提交原分类对象，仅允许移除未使用分类 |
| `GET /admin/platform/catalog/regions`、`PUT /admin/platform/catalog/regions` | 按城市和商圈统计，调整时提交原分组 `source`、整市标志 `wholeCity`、目标 `city` 和 `area` |

城市和区域沿用 `tb_shop.city` 和 `area`，区域指商圈。为第一家商铺填写新地名即可新增分组，最后一家迁走后空分组自动消失。整市调整时 `source.area` 为空字符串，`source.count` 为全市商铺数，保留各店商圈。单个商圈可更名或迁移到其他城市。提交时重新核对影响数量，地址与坐标需要单独核实。点评用户端打开选城面板时通过 `GET /shop/of/cities` 补充有商铺的城市，本地定位候选保持原规则。

## 商家后台

在顾客端选择「商家入驻」或从商家后台注册，进入[商家注册](http://127.0.0.1:5175/#/register)。独立商家账号不绑定顾客或员工身份。先设置账号、密码和联系手机，再填写店铺资料。离开后从[商家登录](http://127.0.0.1:5175/#/merchant)继续申请。手机号仅作联系资料。自定义部署可在构建 review-web 时用 `VITE_MERCHANT_ORIGIN` 指定商家站点源地址。

- 一个独立商家账号对应一家店铺。店名全平台唯一，忽略大小写和首尾空白。待审时保留名称，驳回后释放。平台与商家改名遵守同一规则，历史同名记录保留。
- 必填店铺名称、经营分类、省市区县和详细地址。照片、人均消费、营业时间与定位可选。未定位店铺不参与附近排序。平台在「新店审核」核验资料，商家可登录查看进度、修改驳回申请并重提。通过后可维护公开资料。
- 商家按需申请外卖。平台审核通过后，在商家中心点击「进入外卖经营」即可管理本店，无需另领密码。退出商家账号会使该账号签发的经营会话失效。申请人编号在外卖申请表中以负数表示独立商家，正数表示原顾客身份。
- 旧顾客账号保留已关联店铺的维护权。原有店铺不会自动转移给同名商家。新旧入口的待审编号与正式店铺编号分开，只有审核通过的店铺可以编辑。运行 `python3 scripts/check_monolith.py` 可验证双库下的注册、审核、并发重名与门店隔离。

Life 登录态接口 `GET /merchant/shops` 列出当前用户持有的店铺，`GET /merchant/shops/categories` 提供可选分类，`POST /merchant/shops` 创建 Life 店铺。`GET /merchant/shops/{id}` 与 `PUT /merchant/shops/{id}` 只允许持有者读取或修改资料，更新时提交 `original` 和 `value` 快照。资料字段不包含 Takeout 服务状态。

[平台管理员](http://127.0.0.1:5176/)、[历史店长与员工](http://127.0.0.1:5175/#/login)和[本店骑手](http://127.0.0.1:5177/)分别使用对应入口。服务端逐次核验角色和门店权限。

| 角色 | 范围 | 默认首页 |
| --- | --- | --- |
| PLATFORM 平台管理员 | 跨店查询点评商铺、审核入驻申请、对比门店业绩、开通、停用及恢复外卖 | 运营概览 |
| OWNER 店长 | 本店经营和员工管理 | 工作台 |
| STAFF 员工 | 本店授予的业务权限 | 第一个获授权的页面 |

- 已完成多商户初始化的本机只需首次执行 `python3 scripts/init_platform.py`，需要 mysql 和 htpasswd。账号与随机初始密码写入仅本人可读的 `.life/platform-admin.txt`，首次登录按提示修改密码。已有平台账号不会被覆盖。原 admin 仍是 25 号店店长，不持有平台权限。
- **开店** · 商家提交资料后，平台先在「新店审核」确认店铺。通过后商家可维护资料，也可单独申请外卖。
- **外卖开通** · 平台在「外卖开通审核」核对门店、联系人和经营关系，确认后批准或填写驳回原因。已关联独立商家账号的门店直接沿用该账号。审核意见对申请人可见，请勿填写密码。
- **历史门店** · 已有店长仍用原账号登录。未关联独立商家的旧店首次开通时，由平台填写全局唯一的店长账号，将成功弹窗中仅显示一次的初始密码安全交付给店长。首次登录需改密。
- 点评接口 `POST /merchant-applications/{shop}` 接收 contact、phone、statement，`GET /merchant-applications` 仅查本人，支持 shop 筛选。平台接口 `GET /admin/platform/applications` 默认 PENDING，可选 APPROVED、REJECTED、CLOSED、ALL。两端列表支持 page、pageSize，默认 1、10，最多 50 条。`POST /admin/platform/applications/{id}/decision` 接收 decision（APPROVE 或 REJECT）、note，仅开通未关联独立商家的历史店铺时需 username。
- 「商铺管理」也支持直接开通外卖。新店菜单为空、默认打烊，店长配置好菜单后自行营业。
- 「停用服务」隐藏点评点餐入口并暂停该店的管理、点餐和查单。未完成订单会阻止停用。下单持有商户共享锁，停用持有排他锁，避免关停期间漏掉刚提交的订单。「恢复服务」保留原账号、菜单、库存和历史订单，并沿用原营业开关。日常打烊请使用店长后台的营业开关，打烊期间仍可查单。
- 平台在「商铺管理 → 店长账号」查看、禁用或启用店长。仅历史店长账号可在此重置密码。服务暂停时仍可管理店长。禁用店长只暂停该账号，店内员工仍可工作，顾客仍可下单。需要暂停全店时使用「停用服务」。
- 店长在「员工管理」按姓名或账号搜索，查看角色与授权数量，在「更多」中分配权限、启停或重置本店员工密码。新员工默认无业务权限，全部勾选也不能管理员工。授权变更在下一次请求或订单推送时生效。
- 使用初始密码的员工、历史店长和平台管理员首次登录或重置后，必须先设置不同的新密码再重新登录。改密前仅可查看本人权限、核验骑手资格、改密和退出，不能接收订单通知。重置密码不会自动启用账号，新密码仅在成功弹窗中显示一次。
- 同一账号 15 分钟内累计输错 5 次会锁定 15 分钟。成功登录或重置密码清除计数，记录最近一次成功登录时间与连接 IP。经本机开发代理访问时 IP 可能显示回环地址。
- 平台可强制店长下线，店长可强制本店员工下线。强制下线、禁用和改密都更新会话版本，原令牌无法继续访问接口或接收订单通知。重新启用不会恢复旧令牌。可见页面每 30 秒检查权限，切回标签页时也会刷新。
- 授权仍存于 `life_employee.permission_mask`。旧订单、菜单整组权限继续有效，旧掩码 31 不会成为店长，店长 95、平台管理员 32 保持不变。平台账号复用员工认证，25 号店仅作为数据库外键归属。
- 在「员工管理 → 设置权限」可先套用收银员、后厨或只读模板，再调整 9 项业务权限。订单分为查看与通知、接单派送完成、拒单取消及关联退款。菜单分为查看、编辑商品价格与分类、调整库存。两类写权限自带对应查看权限。另有工作台、数据统计和营业开关。营业额与客单价需要数据统计权限。
- 「操作日志」按操作人账号或编号、商铺编号、操作类型和起止日期筛选。平台可跨店查询，店长只看本店，员工无权查看。记录开通与启停服务、账号增删与启停、权限变更、改密与重置、强制下线、调价、手动调整库存、取消及退款状态变化。日志与对应写入共同回滚。操作人按编号关联当前账号，平台个人事件归入 0，非后台操作没有员工编号。日志不保存请求正文、密码或令牌。
- 平台接口为 `GET /admin/platform/shops`（keyword、city、service、page、pageSize），`POST /admin/platform/shops/{id}/takeout`（username），`PUT /admin/platform/shops/{id}/takeout`（enabled）。service 可选 ALL、NEW、ENABLED、DISABLED。列表以点评库为准，开通和停用操作只写入 Life 外卖库。
- 平台「经营看板」使用 `GET /admin/platform/shops/performance?days=7`，支持北京时间今天、近 7 天（默认）或近 30 天，包含当天。统计所有已开通过外卖的门店，保留停用店与零订单门店，按营业额、完成单数降序和门店编号升序排列。
- 商家在「数据统计」按所选日期查看本店经营概览。两端均按下单日归属，完成率为已完成单数除以下单总数，营业额按已完成订单金额合计，客单价为营业额除以已完成单数。平台先汇总再计算比率。分母为零时显示「—」。
- 账号接口以 `/admin/platform/shops/{shop}/owners` 为店长目录，GET 查询，PUT `/{id}/status` 接收 enabled，POST `/{id}/reset-password` 重置店长密码。店长使用 `POST /admin/merchant/staff/{id}/reset-password` 重置本店员工密码。两种重置响应均禁止缓存。将重置路径末段换为 `revoke` 可强制下线。日志接口为 `GET /admin/audit`，参数为 shopId、actor、action、from、to、page 和 pageSize。

## 多商户与库存

- 在 [早安三镇](http://127.0.0.1:5173/shops/2) 和 [原餐厅](http://127.0.0.1:5173/shops/25) 分别进入点餐，个人中心按店查单。未开通的店隐藏入口，打烊后可查历史订单。H5 在当前标签页保留门店，顾客接口通过 shopId 选择已开通商铺，未指定门店的请求默认 25。账号和地址簿共用，购物袋、订单、菜单、价格及统计按店隔离。
- 店长在[商家后台](http://127.0.0.1:5175/)登录后，顶部显示员工所属店铺。菜品及套餐列表可调整库存。-1 不限量，0 售罄，每份套餐按整套扣减，不拆扣组成菜品。有限库存可选「按份补货」，输入新增份数并核对合计。库存冲突时弹窗会保留输入，按最新余量重新计算。请求失败时先核对上次补货是否生效，避免重复提交。店长可为本店员工分配工作台、订单、商品、报表和营业开关权限。
- 外卖表使用 merchant_id。每次借出连接都重设门店，旧 Mapper 通过带检查条件的视图读写，管理接口只采用已认证员工的门店。下单在同一事务内锁定库存、扣减并记录预留。取消、拒单和超时只回补实际预留，完成后释放记录。新增顾客按本店首次下单统计。定时任务按商户逐个执行，WebSocket 按员工与订单归属过滤。
- 也可在根目录运行 `python3 scripts/add_merchant.py 商铺编号 店长账号` 为已有点评店铺开通外卖。需本机 mysql 和 htpasswd。账号全局唯一，门店信息取自点评，初始菜单为空、默认打烊。初始登录资料仅保存至 `.life/merchant-编号.txt`，首次登录后请改密。数据库操作失败会保留文件，核实事务结果后再处理，避免重复开通。

## 多商户订单消息与补偿

默认关闭消息服务，订单通知走本地事件。无论是否启用消息，系统每 30 秒逐店检查超时未支付订单，每天上海时间 03:00 补偿超时配送。单店失败会记录门店编号，后续门店继续执行。

启用前核对外卖库已有 [建库脚本](database/takeout/schema.sql) 中的 `message_outbox`、`message_consume_record`、`order_event_history` 表。启动器不自动改表。先核对旧库待投消息，通道不匹配或缺少门店编号的记录会标为失败（`INVALID_MESSAGE`），不会补发到独立外卖版。

在根目录本机 `.env` 或启动环境中按需配置，重启后端生效。启动脚本在任一开关为 `true` 时加载 `dev,mq`。直接启动 Java 时手动指定这两个 profile，口令只在后端环境配置。

- `MQ_RABBIT_ENABLED=true` 启用订单与催单通知、15 分钟支付检查。设置 `MQ_RABBIT_USER`、`MQ_RABBIT_PASSWORD`，可用 `MQ_RABBIT_HOST` 和 `MQ_RABBIT_PORT` 覆盖默认的 `127.0.0.1:5672`。交换机为 `life.ease.order`，失败队列为 `life.ease.order.failed`。过期补投直接检查订单，只有仍未支付且到期的订单才会取消。
- `MQ_KAFKA_ENABLED=true` 启用状态历史与按店、按上海日期统计的经营数据。用 `MQ_KAFKA_SERVERS` 覆盖默认的 `127.0.0.1:9092`。主题为 `life.order-events`，两个消费组独立去重，死信进入 `life.order-events.DLT`。仅开启 Kafka 时仍使用本地通知。

订单与发件箱同事务提交。消费时先核对 `payload.merchantId` 与订单归属，再绑定门店。排查失败消息时先核对来源、订单状态与门店，保留原消息和事件编号以便去重。停用门店的历史仍可入库，通知只发给当前有权限的启用门店员工。

### 本机订单与消息对账

在项目根目录运行 `python3 scripts/reconcile.py`。使用本机 Life 配置和专用外卖库，需已安装消息、活动及退款表。默认在一个只读快照中扫描全库，建议低峰执行。退出码 0 表示未发现差异，2 表示有差异。输出仅含异常类别、门店编号、记录编号和消息编号。

| 异常 | 记录编号 | 核查方式 |
| --- | --- | --- |
| INVALID_ROUTE | 发件箱行号 | 核对订单归属、正文编号、目标和路由，禁止直接重投 |
| SEND_FAILED、LEASE_EXPIRED、SEND_OVERDUE | 发件箱行号 | 检查发布器、连接和租约。待发送或待重试超过应发时间 5 分钟才告警 |
| MISSING_RECEIPT、RECEIPT_MISMATCH、HISTORY_MISMATCH | 发件箱行号 | 核对消费组、失败队列及 Kafka 事件历史。发送后等待 5 分钟，支付检查等待 20 分钟 |
| ORDER_PAYMENT、REFUND | 订单编号 | 核对支付与履约状态、售后门店及退款金额上限 |
| RESERVATION | 订单明细编号 | 核对库存预占的商品、数量、门店及终态释放 |
| COUPON_COUNT、COUPON_STATE | 活动编号 | 核对发放计数、领券人与订单归属及锁券、核销、返券状态 |

仅在核实 **SEND_FAILED** 原因并排除故障后，运行 `python3 scripts/reconcile.py --retry 门店编号 发件箱行号 消息UUID`。命令只将匹配的单条失败记录恢复为待发送，清零重试次数、清除原错误并沿用消息编号。请先留存排查信息。已发送、租约未清理、路由不符或标记为 INVALID_MESSAGE 的记录无法重排。启用对应发布器后再次对账确认结果。

该检查以现存记录为依据，无法推断未启用消息期间缺失的事件、未记录的库存变动或真实资金流水。Redis 统计组没有 MySQL 回执，不在对账范围内。消费回执也不能证明浏览器已收到通知。

## Life 用户中心与单点登录

[life-user](backend/life-user/) 管理平台登录、用户资料、顾客映射和点餐会话。点评保留原用户接口与异常响应，life-server 负责浏览器跳转和 Cookie。原有数据库、登录键和外卖顾客主键继续使用，无需执行迁移 SQL。可在根目录用 `mvn -pl backend/life-user -am test` 验证模块，登录接口回归和双库联调分别由点评和单体测试覆盖。

- 登录后从 [测试餐厅](http://127.0.0.1:5173/shops/25) 点击「在线点餐」，或在 [个人中心](http://127.0.0.1:5173/profile) 点击「我的外卖订单」。打烊时仍能查单。直接打开独立 H5 不会自动读取点评登录令牌。
- 外卖沿用 user.openid 唯一索引，用 `life:<点评用户 ID>` 建立顾客映射。首次进入自动创建，再次进入同步昵称并复用顾客 ID。两个库应成对保留，勿单独重置点评用户 ID。已有访客记录不自动合并，Life 模式隐藏本机访客购物袋和草稿。
- 单点登录要求两个网页使用同一主机和协议，允许不同端口。线上在同一个 HTTPS 主机提供点评、`/api/`、`/h5/` 和 `/user/`，代理需保留 Set-Cookie 和认证请求头。顾客入口地址片段只携带标签页标识，H5 读取后清除。顾客接口同时校验标识、限定在 /user 的 HttpOnly Cookie 与 Redis 中的原登录状态。
- 顾客会话最长 24 小时，重新进入会更新浏览器凭据，旧标签页需重新进入。退出 Life 会使该次登录关联的顾客请求失效。点击「返回 Life」会在当前标签页打开 Life 首页，保留登录状态。失效时不会把操作自动转给访客。

## H5 构建

手动构建时在 Life 根目录运行 `npm --prefix frontend ci`，再运行 `npm --prefix frontend test` 和 `npm --prefix frontend run build`。单端构建可分别使用 `build:review`、`build:review-admin`、`build:customer`、`build:admin`、`build:rider`。容器管理站根目录为商家端，平台和骑手分别位于 `/platform/` 和 `/rider/`。锁文件采用嵌套安装，保留五端独立的 React 和 Vite 版本。

点餐端由 React DOM 渲染，在仓库根目录运行 `npm --prefix frontend run dev:takeout` 启动 Vite（127.0.0.1:5174）。运行 `npm --prefix frontend run build:customer` 检查类型并构建到 `frontend/apps/takeout-app/dist/build/h5/`。生产环境保留 `/h5/` 和原有哈希路由，`/user/` 请求仍走同源代理。

## 后端统一构建

后端源码位于 [backend](backend/)，目录名 life-review 和 life-takeout 分别对应原点评模块和外卖聚合工程。Maven 坐标、包名和应用端口保持不变。切换旧分支后重新加载根 POM。自定义启动配置需更新 JAR 路径，默认图片目录随点评源码迁移，外部目录仍可使用 IMAGE_UPLOAD_DIR。仅调整目录无需重放 SQL。

[life-marketing](backend/life-marketing/) 管理到店券、秒杀和外卖满减券。点评独立运行时只装配到店券和秒杀。联合运行时，外卖券锁定与下单共用外卖事务，支付核销和取消返券继续由原有数据库触发器处理。外卖满减券不受 P37 点评库迁移影响。

商铺详情、分类和地理查询由 life-merchant 提供，点评负责接入缓存。外卖持久化实体及引用它们的参数和响应对象随 takeout-service 打包。只依赖 takeout-model 的 Java 调用方若使用这些类，需引入 takeout-service 的 module 包。HTTP 路径和数据格式保持不变。执行 `python3 -m unittest scripts.test_module_boundaries` 可检查 Mapper 引用、XML 归属和重复类。

根 `pom.xml` 继承 Spring Boot 父工程，统一管理 Java、编译器和依赖版本。life-common、life-user、life-merchant、life-marketing、点评、外卖聚合工程和 life-server 直接继承根工程，外卖的三个子模块继续继承外卖聚合工程。新增依赖先检查父工程的版本管理，业务模块按需声明。

在 Life 根目录执行 `mvn -pl backend/life-review -am verify` 或 `mvn -f backend/life-takeout/pom.xml verify` 可分别验证两个业务后端。点评使用 `-am` 同时构建 life-common、life-user、life-merchant 和 life-marketing，外卖聚合工程只收集 life-common，两者都无需预装本地快照。单独复制业务子目录会缺少父工程与公共源码。

单体使用 Java 21 和 Spring Boot 4.2.0。在 IDEA 中加载根目录的 [pom.xml](pom.xml) 即可导入 Review 和 Takeout 的 Maven 模块。根目录执行 `mvn verify` 运行常规后端检查，使用 `mvn -pl backend/life-review -am test` 或 `mvn -pl backend/life-takeout/takeout-service -am test` 单独测试。

在根目录执行 `mvn -pl backend/life-server -am package` 生成 `backend/life-server/target/life-server-1.0-SNAPSHOT.jar`。打包时两个业务模块各自产出带 module 标记的普通 JAR，独立启动包仍可用于模块回归。运行单体时不要同时启动这两个独立后端，以免重复消费消息、调度订单任务。

- 默认主端口 8080 提供全部 API 和 WebSocket。脚本还通过 `--life.legacy-port=8081` 开启本机兼容端口，两个端口共用一个 Java 进程。端口不用于隔离权限。点评使用原有登录拦截器，Life 顾客会话与独立访客及商家 JWT 分开校验。
- 点评连接池使用 `REVIEW_DATASOURCE_URL`、`MYSQL_USER`、`MYSQL_PASSWORD`，外卖沿用 `ease2k.datasource`。两个库分别注册 Mapper 和本地事务管理器，不提供跨库事务。联合启动检查专用库名，拒绝连接原项目库和 Redis 0 号库。
- 点评列表使用服务端限定的 MySQL 分页，外卖 PageHelper 只安装在外卖会话工厂中。启动器核对两个模块和最终 JAR 的核心依赖版本，并检查 SQL 解析器只有一份。
- 营业状态由 `ShopStatusService` 提供，单体无需 `TAKEOUT_STATUS_URL`。开通状态由 life_merchant 目录管理，25 号是本地默认推荐店，生产应显式指定 prod、两套数据源和必要密钥，并配置 `TAKEOUT_SHOP_ID` 及 HTTPS 的 `TAKEOUT_H5_URL`。本地启动器只用于开发。
- `GET /shop/of/name` 带非空白关键词时只按名称和城市筛选，按 ID 升序返回，跳过推荐店开通查询。空白关键词仍在分页前置顶已开通的推荐店。运行 `python3 -B scripts/check_monolith.py --shop-search`，在临时 MySQL 和 Redis 上验证排序、跨页、城市筛选和点餐入口。

## 维护和验证

发布时以本次上传的镜像摘要为准。新标签短暂不可见时只重试读取，摘要不一致则停止。连续发布时逐个预拉取，核验结果时按提交号匹配清单。

### 售后退款与订单状态机

- 已完成且实付大于零的模拟支付订单，可在顾客端订单详情申请一次全额或部分退款。金额按元提交，最多两位小数，上限为扣券后实付。提交后不可改额，不接外部支付渠道。
- 店长在「退款审核」处理本店申请。拒绝后顾客可提交一次申诉，由平台管理员在「售后申诉」裁决。每次审核都需说明原因，后台「操作日志」记录审核人和金额。待审核、待裁决时不能停用门店。
- 履约流程为待支付 → 待接单 → 已接单 → 派送中 → 已完成。取消、拒单、超时仍走原有履约逻辑，已完成和已取消均为终态。售后不改写履约、支付、评价、库存和用券记录。
- 售后状态从 PENDING 开始。店长同意进入 REFUNDED，拒绝进入 REJECTED。顾客申诉后进入 APPEALED，平台同意进入 REFUNDED，驳回进入 CLOSED。重复审核不会重复扣款。查询售后结果以售后接口为准。
- 门店工作台、日报和平台经营看板将 REFUNDED 金额从原订单日营业额中扣除，完成单量保持不变。可选 MQ 实时统计按履约事件显示完成订单原额，不包含售后调整。

### 搜索与个性化推荐

- 在点评搜索页输入「江汉路 KTV」或「前进五路 美食」。空格分隔的词可以分别匹配店名、商圈、地址、城市或分类，全部命中才展示。支持最多 6 个词、64 字。% 和 _ 按普通字符查找。分类、排序、预算和搜索词保留在页面地址中，切换城市会重新查询。
- `GET /shop/of/search` 支持 q、city、typeId、budget、sort、current，每页 10 条。分类和预算默认 0 表示不限，指定预算时只显示有正数人均价且未超预算的商铺。综合排序 RELEVANCE 优先完整店名、店名前缀和店名命中词数。另可选 RATING、SALES、PRICE，即评分降序、销量降序、人均升序（未知价格靠后）。最终以商铺编号打破并列。原名称查询保持兼容。
- 首页 `GET /shop/of/recommendations` 按 city 最多返回 5 家。登录后默认「为你推荐」，可在本次页面会话切换「综合口碑」（personal=false）。游客、没有记录的用户和关闭个性化时按评分、评论数、销量和编号排序。切换账号清除前一账号的结果，推荐不使用定位坐标或本机搜索历史。
- 个性化取本人最近 50 家收藏和 20 家浏览，同一家店只取较强信号（收藏 3 分、浏览 1 分）。优先推荐这一范围外的商铺，按同分类积分的两倍加同城同商圈积分排序，平分时按综合口碑排序。取消收藏或清空历史后，回到首页重新计算。P28 复用 P24 的关系表，无需新增迁移。

### 收藏、浏览历史与附近商家

- 登录后打开商铺详情会写入浏览历史，点「收藏商铺」可保存到「我的」。两份列表每页 10 家，清空历史保留收藏。历史按商铺去重，只保留最近 100 家。
- 在首页或商户列表主动点「附近商家」后请求定位。按当前城市和分类筛选，可选 1、3、5、10 公里，显示直线距离。点击「综合口碑」或列表的「综合排序」退出，拒绝定位仍可浏览。
- `python3 scripts/check_monolith.py` 在临时库验证跨账号隔离、历史淘汰和附近查询。
- `python3 -B scripts/check_monolith.py --shop-search` 另用临时 Redis 验证附近商铺索引修复。查询检查已返回的距离前缀（最多 500 条），遇到非数字、溢出或带前导零的编号，当次按 MySQL 距离分页，本实例下次附近查询触发重建。正常路径仍只批量读取当前页商铺，不额外请求 Redis。

### 订单评价与商家回复

- 顾客在点餐 H5 的已完成订单详情填写 1 至 5 星和 1 至 300 字的评语。本人已支付且已完成的订单可评价一次，访客账户同样按订单归属校验。发布后可回到订单详情查看回复。
- 商家在「营业 → 订单评价」分页查看本店评价，点击订单号核对明细。查看沿用 ORDER_VIEW，公开回复沿用 ORDER_PROCESS。每条评价限回复一次，正文 1 至 300 字。
- 点评商铺页单独展示已开通外卖门店的已购均分、数量、评价及回复，每页 5 条。均分保留一位小数，不改探店分数。公开接口不返回订单编号和用户标识，正文按原文公开，请勿填写个人信息。暂停外卖后隐藏公开评价。
- 评价、回复和时间由服务端记录，时间按北京时间展示。评价使用订单主键去重，回复只在本店尚未回复时写入。隔离环境可运行 `python3 scripts/check_monolith.py` 验证履约、并发发布、越权拦截及匿名展示。

### 门店经营配置与结算试算

店长在「管理 → 经营配置」调整本店规则。默认零起送、配送 6 元、每份打包 1 元、全天、不限区县。起送价和配送费精确到分，每份打包费沿用订单整数元。起送与用券均按优惠前商品小计判断。配送范围使用地址簿的六位区县编码，最多 15 个，留空不限。手动营业开关开启后，当前时间和预约送达时间都须在营业时段内。按北京时间含开始、不含结束，支持跨夜，起止相同为全天。

- 店长通过 `GET /admin/merchant/settings` 读取本店规则，`PUT` 同路径保存时携带原 version。minimum、delivery 用分，packing 用整元，opens、closes 为 HH:mm，districts 用英文逗号分隔。
- 顾客通过 `POST /user/order/quote` 提交 addressBookId、可选 couponId、deliveryStatus 和预约时的 estimatedDeliveryTime。返回 fees（各项金额均为分）和 quoteKey。试算不锁券、不留库存，提交时带回 quoteKey。独立外卖部署沿用 6 元配送费和每份 1 元打包费，也提供此接口。旧客户端可省略标识，仍按当前规则核价，但无法检测两次请求之间的规则变化。
- 无需迁移。每次调价在门店排他锁内向 life_audit 追加 STORE_RULES_V1，target_id 是本店变更前最大订单编号。订单事务持同店共享锁，历史订单使用严格小于其编号的最后一版规则。首版前沿用原费用。**这些经营记录须与订单一起备份、恢复和长期保留**，不能单独清理、重排订单编号或回退到忽略经营配置的旧版写入。若需要独立归档审计，须先迁移为独立版本表。

### 商家营销活动

店长在「营业 → 营销活动」新建外卖满减券。填写活动名、商品门槛、优惠金额、发放上限、优惠预算和北京时间起止时间，保存为草稿。发布前可修改，发布后规则固定。开始时间已到的活动立即发放，未来活动到点自动生效，截止时刻不可再领。暂停可恢复，停止不可恢复。两种操作都保留已领券的原有效期。普通员工与平台账号不能代店长发券。

- 可发总量取张数上限和预算能覆盖的整张券数中的较小值。例如限发 10 张、每张减 3 元、预算 20 元，最多可领 6 张。已领取的券占用名额，订单取消后退回原账户，不重新投放。
- 「效果」按当前券状态统计。领取进度为已领张数除以可发总量，核销率为已核销张数除以已领张数。优惠成本只累计当前已核销券的实际优惠。待支付锁券、拒单退券均不计入成本。已发券面额合计用于计算剩余发放预算。
- 管理接口以分接收金额，时间为 `YYYY-MM-DDTHH:mm`。创建草稿使用 `POST /admin/campaigns`，编辑和状态切换需带上查询时的 expected。后台「操作日志」可按活动编号核对操作人及操作类型。活动状态与领券计数同属外卖库，独立运行 `python3 scripts/check_monolith.py` 可在临时库验证。
- 本阶段仅管理外卖满减券，到店券与秒杀沿用原有流程。

### 点评领券与外卖抵扣

尚未安装外卖券的多商户开发库先执行一次 [coupons.sql](database/life/coupons.sql)，再按首次准备步骤完成后续迁移。脚本新增活动表、领券表和订单状态触发器。2 号店满 6 减 1，25 号店满 20 减 3，活动自初始化起一年内有效。其他门店由店长在营销活动页创建新活动。

登录点评进入店铺，免费领取后点「去点餐」。在 H5 结算页选择本店券，门槛仅计算商品，每人每活动限领一次，每单限用一张。提交订单锁券，模拟支付后核销。取消、拒单、超时自动返券，过期不延长。个人中心可查状态。原堂食券、秒杀订单及独立访客账户不参与。

点评接口为 GET `/voucher/delivery/shop/{id}`、POST `/voucher/delivery/claim/{id}`（活动编号）和 GET `/voucher/delivery/mine`。外卖 GET `/user/order/coupons` 返回当前门店可选券，POST `/user/order/submit` 可附带 `couponId`，不可用时拒绝提交。以订单提交时的有效期为准，锁券后仍按原支付窗口付款。
下单时 `deliveryStatus=1` 表示立即配送，省略时沿用立即配送。`deliveryStatus=0` 表示预约配送，`estimatedDeliveryTime` 必须晚于下单时的北京时间，格式为 `yyyy-MM-dd HH:mm:ss`。

### 更新日志

同步维护根目录英文默认日志 [CHANGELOG.md](CHANGELOG.md) 与中文日志 [CHANGELOG.zh-CN.md](CHANGELOG.zh-CN.md)，按代码变更日期倒序排列。同日条目放在同一个日期下，每条写在一行，并保持中英文日期、条数与分类一致。用纯文本说明操作变化，避免填写内部地址、账号和密钥。

```md
## YYYY-MM-DD

- **Added** · Customer · View delivery orders by store in the profile page.
```

```md
## YYYY-MM-DD

- **新增** · 顾客 · 在个人中心按门店查看外卖订单。
```

英文类型可选 `Added`、`Improved`、`Fixed`、`Refactored`，角色可选 `Customer`、`Merchant`、`Platform`、`Developer`；中文对应「新增、优化、修复、重构」与「顾客、商家、平台、开发者」。主站构建时读取 `CHANGELOG.zh-CN.md`，单测同时校验中英文格式与日期条数一致性，日期错误、重复条目、未知分类或中英文失配会中止检查。运行 `cd frontend/apps/review-web && npm run build` 与 `node --test frontend/apps/review-web/changelog.test.ts` 即可验证。外卖顾客端和管理端的专属日志仍按 [Takeout 规范](backend/life-takeout/AGENTS.md) 维护。

### 常用检查

- `python3 scripts/check_cache.py` 启动临时 Redis，验证点评缓存互斥、失效、空值和异步刷新。商铺详情压测使用 64 个并发线程，先对 10 个不同商铺逐店发起冷启动，再对相同商铺逐店读取热缓存。每组 640 次请求，输出回源次数、取锁尝试次数及 P95、P99。回源用约 50 毫秒等待模拟，每组另用一个键预热，耗时排除预热批次，不含 HTTP 和真实数据库查询。需 JDK 21、Maven 和 redis-server。
- `python3 scripts/check_monolith.py` 创建临时 MySQL 双库和 Redis，验证平台和店长权限、商户开通回滚、并发下单与停用、恢复、分页、事务回滚、冷热菜单、跨店订单与报表、并发扣库存、取消与超时回补、身份及异常响应。需本机可执行 mysqld、mysql、htpasswd 和 redis-server。测试退出时自动清理临时实例。
- 同一脚本会在本机随机端口运行 [新店履约测试](backend/life-server/src/test/java/com/ease2k/life/server/FulfilmentFlow.java)。平台开店后，店长上架限量菜品，顾客领券并发提交同一购物袋。首单模拟支付后拒单退款，第二单复用退券并完成配送，最后核对库存、券状态和退款审计。验证码预置在临时 Redis，员工认证使用 MockMvc，不发送邮件或实际扣款。
- `python3 scripts/check_monolith.py --blog-likes` 另需 redis-cli。验证旧点赞迁移、并发点赞和切换，停止临时 Redis 后再单独验证数据库降级。
- `python3 scripts/check_monolith.py --seckill` 验证秒杀并发、库存、重复消息、锁竞争、补偿和消费恢复。
- `python3 -B scripts/check_monolith.py --analytics-load baseline` 与 `python3 -B scripts/check_monolith.py --analytics-load indexed` 分别测量 P38 原结构和 P38.2 索引。每轮在一次性双库生成 85 万条模拟记录。输出 30 天实际映射的 EXPLAIN ANALYZE、4 线程各查询共 40 次的 P50/P95，以及 7 天和 30 天概览各 20 组 MockMvc 冷热缓存 P95。冷缓存仅清除该概览的 Redis 键，保留 MySQL 缓冲池。
- `python3 scripts/check_monolith.py --voucher-trade` 验证新旧订单、并发支付和核销、退款竞争、Redis 异常及重复补偿。
- 这四条集成命令分别创建独立实例。请串行运行，点赞和秒杀共用点评模块构建目录。脚本检查本轮 Surefire 报告，缺失、过期、用例不足、跳过或失败都会返回非零退出码。
- `python3 scripts/check_monolith.py --load` 单独运行 [P13 单体 HTTP 压测](docs/architecture/p13.md)。32 个客户端并发访问双店菜单、秒杀、限量下单和同一购物袋重复提交。使用 `--load redis` 关闭本地菜单缓存进行对照。每次重建临时双库和 Redis，启用真实秒杀消费者，无需 MQ。普通集成测试仍用不带参数的命令单独运行。
- `python3 scripts/check_monolith.py --load local --diagnose` 关联慢请求各阶段、Hikari 借连接时间和 MySQL 行锁，额外重复两批热菜单和一批限量下单。加 `--cart-size 20` 或 `--cart-size 100` 可验证两批大购物袋并发下单，默认每人 1 种菜品。可加 `--pool-size 32` 对照连接池容量。用 `--prime-driver`、`--prime-translator` 或 `--prime-shortage` 分别预热 JDBC 抛错、MyBatis 异常翻译或完整缺货回滚。仅在临时实例启用，需 MySQL Performance Schema 和 InnoDB 死锁计数可用。
- `python3 scripts/check_monolith.py --mq` 额外启动一次性 RabbitMQ 和 Kafka，验证跨店通知隔离、失败队列、延迟补投、配送补偿、历史与统计重放。需本机 Docker 已启动并已有 `rabbitmq:4.2.4-management`、`apache/kafka:4.1.1` 镜像。仅绑定随机回环端口，不拉取镜像、不复用业务队列。
- `./start.command doctor` 检查命令、端口及配置是否存在，不登录数据库。
- `python3 -m unittest discover -s scripts -v` 单独验证启动逻辑，无需数据库。
- `./start.command check` 执行 Maven verify、运行依赖比对、启动器测试、外卖更新日志检查，以及五个前端构建。依赖外部服务的集成测试需要另行准备隔离的 MySQL 和 Redis。

#### P38.4 跨实例缓存对照

运行 `python3 -B scripts/check_monolith.py --analytics-load cache`。脚本沿用 P38.3 的隔离双库样本与索引，另启临时 Redis。单 JVM 内构造四个独立统计缓存服务，共用连接池，模拟四个实例各自的本地请求合并器。每组同时读取同一日期范围，十轮冷读用不同缓存键，十轮热读重用最后一键。每次都与直连双库报表比较，排除生成时间。queries 表示完整报表回源数，不是 SQL 条数。此测试不包含跨主机网络、HTTP 和鉴权。

2026-12-27 在 macOS arm64、MySQL 26.7.0 和 Redis 8.12.2 上对照。基线为 9d6cf99，优化版使用同一命令，额外断言冷读每轮仅回源一次。每组 40 次。以下是完成通知版的单轮样本，时间单位为毫秒。

| 范围 | 冷读回源数 | 冷读 P50 | 冷读 P95 | 热读 P95 |
|---|---:|---:|---:|---:|
| 30 天概览 | 40 → 10 | 215.71 → 96.71 | 425.26 → 281.54 | 2.23 → 0.87 |
| 90 天用户 | 40 → 10 | 682.89 → 283.65 | 785.95 → 298.14 | 0.93 → 1.00 |

热读两组均零回源。同实例先合并相同请求，跨实例使用现有聚合键的 3 秒短租约，完成时校验持有者再替换结果。其他实例阻塞读取按租约隔离的完成通知，通知只保留 4 秒，等待超时后重新核对缓存，约 6 秒仍未命中则提示重试。超过租期的慢查询可能重复执行，旧结果不能覆盖新缓存。Redis 不可用时仅保留本实例保护。按实例限制用户报表同时回源 2 个、其他报表及待办合计 4 个，超限返回暂不可用。结果仍按原有效期刷新。

#### P38.4 关注动态容量

笔记首次审核通过时使用 MySQL 流式结果和每批最多 256 位粉丝的 Redis 流水线，所有批次使用相同时间分数。默认 `review.feed.max-entries=0`，不裁剪历史。设置正数后，每次投递按收件人保留最新 N 条，未收到新笔记的旧键不变。相同分数按 Redis 字典序保留靠后的成员。裁剪会缩短可翻页历史，恢复配置不会补回已淘汰的 ID。投递与数据库事务没有共同提交点，部分投递失败时可能留下无效 ID，读取仍校验关注关系和内容可见性。

`python3 -B scripts/check_monolith.py --blog-likes` 在隔离库校验 4097 位模拟粉丝的每个分数、同分跨页和容量边界。测试专用上限 32，首个收件箱预填 32 条，另验证尾批仅一人的投递。基线 21ecaf3 一次排队 4097 条写命令，优化版分 17 批，开启裁剪时每批最多 512 条命令，默认最多 256 条。基线单次发布 131.47 毫秒，开启裁剪后单次 237.25 毫秒。后者包含额外的排名裁剪操作，目标是限制在途命令和收件箱大小，未证明发布速度提升。

热门笔记使用独立的页码分页。`GET /blog/hot` 先排除隐藏笔记，按点赞数降序，同赞时按笔记 ID 降序。上述 `--blog-likes` 检查也会连续请求两页，核对同赞笔记的顺序和完整性。分页期间若点赞数或可见性发生变化，排名仍会实时变化。

#### P38.5 报表缓存故障回归

同实例等待者最多等待 8 秒，超时或中断后退出，不取消原查询。遇到损坏的 JSON、空对象或 null，先比对旧值再抢占修复租约，防止覆盖其他请求刚生成的有效结果。异类 Redis 键触发 WRONGTYPE 时保留原键，直接查询业务库。

运行 `python3 -B scripts/check_monolith.py`，在临时 Redis 中核对错误键类型、损坏值恢复、过期时间、租约丢失及新结果保护。单元测试 AnalyticsTest 另模拟断连、数据库失败、用户报表并发限额和等待线程中断。统计缓存降级不代表登录、验证码等 Redis 依赖可用。
