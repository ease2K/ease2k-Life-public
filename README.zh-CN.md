<div align="center">
  <img src="frontend/apps/review-web/public/favicon.svg" width="104" alt="ease2k Life" />
  <h1>ease2k-Life</h1>

[English](README.md) | **简体中文**

  <p>本地生活点评、商家入驻与门店自配送</p>

[![构建与集成测试](https://github.com/ease2K/ease2k-Life-public/actions/workflows/ci.yml/badge.svg)](https://github.com/ease2K/ease2k-Life-public/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-ED8B00)
![Spring Boot 4.2](https://img.shields.io/badge/Spring_Boot-4.2-6DB33F)
![React](https://img.shields.io/badge/React-087EA4)
![Vite](https://img.shields.io/badge/Vite-646CFF)
[![许可证：MITNC-1.0](https://img.shields.io/badge/License-MITNC--1.0-red.svg)](LICENSE.md)

[五端入口](#五端入口) · [本地启动](#本地启动) · [工程结构](#工程结构) · [开发与验证](#开发与验证) · [更新日志](CHANGELOG.zh-CN.md)

</div>

顾客可以在点评网站找店、看探店笔记、收藏店铺和领取到店券。支持外卖的店铺还提供点餐入口，顾客可以沿用点评登录状态，在手机网页上选餐、下单、跟踪配送和申请售后。

**开店与开通外卖分两次审核。** 只想在点评展示店铺的商家，完成开店审核后就可以维护公开资料。需要接单时，再用同一商家账号申请外卖。

> **维护模式说明。** 本项目已完成核心功能的大规模开发，当前进入维护模式，后续仅跟进缺陷修复、安全补丁与文档维护。

## 五端入口

启动本地服务后，按角色选择入口。五个应用共用一个后端，各自有独立的页面和开发端口。

| 应用 | 本地入口 | 主要操作 | 源码 |
| --- | --- | --- | --- |
| 点评网站 | [5173](http://127.0.0.1:5173/) | 搜索附近店铺、发布笔记和评论、管理收藏与足迹、领取到店券 | [review-web](frontend/apps/review-web/) |
| 顾客点餐 H5 | [5174](http://127.0.0.1:5174/) | 浏览菜单、使用外卖券、下单、查看配送进度、评价和退款 | [takeout-app](frontend/apps/takeout-app/) |
| 商家后台 | [5175](http://127.0.0.1:5175/) | 注册开店、维护资料、申请外卖、管理菜单、库存、订单和员工 | [merchant-web](frontend/apps/merchant-web/) |
| 平台管理后台 | [5176](http://127.0.0.1:5176/) | 审核店铺和外卖申请、管理内容与到店券、处理申诉、查看经营数据 | [review-admin](frontend/apps/review-admin/) |
| 门店骑手 H5 | [5177](http://127.0.0.1:5177/) | 上线接单、确认取餐和送达，查看本店配送任务 | [rider-app](frontend/apps/rider-app/) |

### 从开店到配送

![开店审核、可选的外卖开通和本店骑手配送流程](docs/journey.zh-CN.svg)

1. **提交店铺资料。** 商家在[商家注册页](http://127.0.0.1:5175/#/register)创建账号并提交开店申请。平台审核通过后，顾客就能在点评中找到店铺。申请被驳回时，商家可以查看原因、修改后重新提交。
2. **按需申请外卖。** 店铺公开后，商家在[商家中心](http://127.0.0.1:5175/#/merchant)提交经营说明。平台通过外卖审核后，商家用原账号选择「进入外卖经营」。已有店长和员工仍可从[门店登录页](http://127.0.0.1:5175/#/login)进入。
3. **安排本店配送。** 店长在「骑手与派单」中为本店员工设置配送范围和接单容量。骑手用员工账号登录骑手端，按提示完成首次改密后上线，只接收本店任务。

## 本地启动

在 macOS 或 Linux 上准备 JDK 21、Maven 3.9、Node.js 22.12 及以上版本、npm 和 Python 3.9 及以上版本。以下命令从公开仓库开始，已有源码时直接进入仓库根目录。

```sh
git clone https://github.com/ease2K/ease2k-Life-public.git
cd ease2k-Life-public
```

**只想检查代码**时，运行 `./start.command check` 即可，无需创建业务库。要体验完整流程，请继续以下步骤。

1. 启动 MySQL 8（`3306`）和 Redis（`6379`），为本地项目预留 Redis 9 号库。
2. 首次配置时复制 `.env.example` 为 `.env`，填写 `MYSQL_USER`、`MYSQL_PASSWORD` 和 `REDIS_PASSWORD`。不配置邮件服务仍可浏览公开店铺；如需顾客注册与邮箱验证码登录，另按[本地配置说明](GUIDE.md#本地启动)设置 `MAIL_HOST`、`MAIL_PORT`、`MAIL_USERNAME`、`MAIL_PASSWORD` 和 `MAIL_FROM`。
3. 按 `database/migrations.json` 或[首次建库指南](GUIDE.md#首次准备本地库)依次初始化 `ease2k_life_review` 和 `ease2k_life_takeout`，再运行 `python3 scripts/init_platform.py` 创建平台管理员。创建账号需要 `mysql` 和 `htpasswd`，初始登录资料保存在本机 `.life/platform-admin.txt`。

<details>
<summary>空库初始化命令</summary>

以下命令在仓库根目录执行，仅适用于全新空库。任一步报错请先停止并检查。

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

默认 `seed.sql` 禁用了两个示例店长账号。如需直接启用 25 号店，请在导入 `seed.sql` 前按[首次建库指南](GUIDE.md#首次准备本地库)设置 `@admin_hash`，或直接注册新商家账号并通过平台管理后台审核。

</details>
4. 在仓库根目录执行以下命令。第一条检查端口与配置项，第二条启动后端和五个前端。

```sh
./start.command doctor
./start.command
```

服务就绪后，打开[示例店铺](http://127.0.0.1:5173/shops/25)。跨端体验时统一使用 `127.0.0.1`，避免与 `localhost` 混用。按 `Ctrl+C` 停止本次启动的服务。

> **已有数据库请先备份。** 初始化脚本仅用于空库。升级时按指南核对已执行的迁移，尤其是店铺归属、开店申请、商家账号和店名占用表。启动脚本不会自动迁移数据库或将门店设为营业中。

## 工程结构

[LifeApplication](backend/life-server/src/main/java/com/ease2k/life/server/LifeApplication.java) 在单个 Spring Boot 进程中提供服务，主端口为 `8080`。本地联合启动脚本为点评端额外开启仅监听回环地址的 `8081` 兼容端口，默认配置下该端口关闭。容器中的 Nginx 将后端请求转给 `server:8080`。

![五端共用 Life 后端，连接点评库、外卖库、Redis 和可选消息通道](docs/architecture.zh-CN.svg)

<details>
<summary>请求从哪里进入</summary>

下图以本地开发环境为例，展示各端经过 Vite 代理后的代表性接口。商家后台用商家账号办理入驻，进入外卖经营后使用门店会话。平台、门店和骑手的操作由后端分别校验权限。

本地开发时，商家、平台和骑手端都把 `/api/` 改写为 `/admin/`。商家端还将 `/imgs/` 转发到 `5173` 的点评站点。

```mermaid
flowchart LR
    subgraph Apps["五端 · 本地端口"]
        R["点评网站 · 5173"]
        T["顾客点餐 · 5174"]
        M["商家后台 · 5175"]
        P["平台后台 · 5176"]
        D["门店骑手 · 5177"]
    end
    subgraph App["life-server · Spring Boot"]
        RA["8081 · /shop, /blog"]
        TA["8080 · /user"]
        MA["8080 · /merchant-api"]
        WS["8080 · /ws/ · WebSocket"]
        Notify["新订单与催单通知"]
        SA["8080 · /admin"]
        PA["8080 · /admin/platform"]
        DA["8080 · /admin/dispatch"]
        Catalog["店铺查询与社区内容"]
        Cart["菜单、购物车与下单"]
        Join["商家注册与开店申请"]
        Store["门店库存、订单与派单"]
        Audit["开店、外卖与内容审核"]
        Task["接单、取餐与送达"]
    end
    R --> RA --> Catalog
    T --> TA --> Cart
    M --> MA --> Join
    M --> SA --> Store
    M <--> WS --- Notify
    P --> PA --> Audit
    D --> DA --> Task
    classDef client fill:#e0f2fe,stroke:#0284c7,color:#0f172a,font-size:16px,font-weight:600
    classDef route fill:#f1f5f9,stroke:#64748b,color:#020617,font-size:16px,font-weight:600
    classDef feature fill:#dcfce7,stroke:#16a34a,color:#052e16,font-size:16px,font-weight:600
    class R,T,M,P,D client
    class RA,TA,MA,SA,PA,DA,WS route
    class Catalog,Cart,Join,Store,Audit,Task,Notify feature
    linkStyle default stroke-width:2px
```

</details>

<details>
<summary>模块、数据与订单事件</summary>

`life-server` 除了装配模块，还负责派单、退款和平台分析。它自己的 `CommunityAnalyticsMapper` 访问点评库，`DispatchMapper` 访问外卖库。用户、商家和营销模块通过 `JdbcTemplate` 访问外卖库，点评侧 Mapper 则绑定到 `reviewSessions`。

```mermaid
flowchart TB
    Review["life-review"]
    Shared["life-user · life-merchant<br/>life-marketing"]
    Server["life-server<br/>分析与派单"]
    Takeout["life-takeout"]
    Review & Shared & Server --> RM["reviewSessions"]
    Shared --> JDBC["JdbcTemplate"]
    Server --> JDBC
    Server & Takeout --> TM["takeoutSessions"]
    RM --> RT["dataSource<br/>reviewTransactionManager"]
    JDBC & TM --> TT["takeoutDataSource<br/>transactionManager"]
    RT --> RDB[("MySQL · 点评库<br/>blog_like_outbox<br/>blog_feed_outbox")]
    TT --> TDB[("MySQL · 外卖库<br/>message_outbox")]
    RDB -.-> Likes["BlogLikeRanking<br/>重建点赞榜"]
    Likes -..-> Cache[("共享 Redis<br/>点赞榜、会话、缓存与 GEO<br/>锁、Stream 与 Pub/Sub")]
    RDB -.-> Feed["BlogFeedDispatcher<br/>投递关注动态"]
    Feed -..-> Cache
    TDB -.-> Outbox["OutboxDispatcher<br/>轮询与重试"]
    Outbox -.-> Rabbit["RabbitMQ<br/>订单通知"]
    Outbox -.-> Kafka["Kafka<br/>历史与统计"]
    Review & Takeout --> Cache
    classDef persistence fill:#f1f5f9,stroke:#64748b,color:#020617,font-size:16px,font-weight:600
    class RM,TM,JDBC,RT,TT persistence
    classDef module fill:#e0f2fe,stroke:#0284c7,color:#0f172a,font-size:16px,font-weight:600
    classDef database fill:#dcfce7,stroke:#16a34a,color:#052e16,font-size:16px,font-weight:600
    classDef messaging fill:#fef3c7,stroke:#d97706,color:#451a03,font-size:16px,font-weight:600
    class Review,Shared,Server,Takeout module
    class RDB,TDB,Cache database
    class Likes,Feed,Outbox,Rabbit,Kafka messaging
    linkStyle default stroke-width:2px
```

- **事务边界。** [PersistenceConfig](backend/life-server/src/main/java/com/ease2k/life/server/PersistenceConfig.java) 将两套会话工厂分别绑定到点评库和外卖库，并配置外卖事务管理器。[MybatisConfig](backend/life-review/src/main/java/com/ease2k/life/review/config/MybatisConfig.java) 配置点评事务管理器。图中每个数据源与使用它的事务管理器列在同一框内。两个库独立提交，跨库写入不保证原子性。
- **虚线表示异步处理。** 点评库通过 `blog_like_outbox` 重建 Redis 点赞榜，通过 `blog_feed_outbox` 向审核时的粉丝投递动态。两者都不依赖外卖消息开关。本地默认用进程内事件发送订单通知。启用消息通道后，订单事务将待投递记录写入外卖库，[OutboxDispatcher](backend/life-takeout/takeout-service/src/main/java/com/ease2k/life/takeout/messaging/OutboxDispatcher.java) 再向已启用的通道投递。RabbitMQ 和 Kafka 可以[独立配置](GUIDE.md#多商户订单消息与补偿)。
- **共享 Redis。** 图中仅画出部分 Redis 连接。`life-user` 管理会话，`life-merchant` 维护店铺 GEO 索引，`life-marketing` 使用 Redis Stream 处理到店券秒杀。`life-server` 缓存平台分析结果，并在集群模式下通过 Pub/Sub 转发订单通知。Redis 还提供分布式锁。外卖菜单先查进程内的 Caffeine，再查 Redis。

</details>

### 源码导航

| 目录 | 职责 |
| --- | --- |
| [backend/life-server](backend/life-server/) | 应用装配、双库配置、派单、退款、平台分析与集成测试 |
| [life-review](backend/life-review/) · [life-takeout](backend/life-takeout/) | 店铺目录与社区内容、外卖菜单与订单履约 |
| [life-user](backend/life-user/) · [life-merchant](backend/life-merchant/) · [life-marketing](backend/life-marketing/) | 用户身份、商家与门店关系、优惠券与营销活动 |
| [life-common](backend/life-common/) | 后端共享类型和通用组件 |
| [frontend/apps](frontend/apps/) · [frontend/packages](frontend/packages/) | 五个 npm 工作区应用及共享后台组件、主题、接口、类型和工具 |
| [database/review](database/review/) · [database/takeout](database/takeout/) · [database/life](database/life/) | 点评库、外卖库的基础脚本，以及在外卖库执行的 Life 业务扩展 |
| [scripts](scripts/) | 本地启动、账号初始化、集成测试与对账工具 |


## 开发与验证

| 在仓库根目录执行 | 用途 |
| --- | --- |
| `./start.command check` | 执行 Maven 验证、脚本测试、前端测试及五端构建 |
| `./start.command backend` | 仅启动后端 |
| `./start.command frontend` | 仅启动五个前端，业务请求仍需可用的后端 |
| `python3 scripts/check_monolith.py` | 在临时 MySQL 和 Redis 中验证商家开通、权限隔离、订单与库存 |
| `python3 scripts/check_monolith.py --voucher-trade` | 验证到店券交易、核销与库存补偿 |

隔离测试需要本机提供 `mysqld`、`mysql`、`redis-server` 和 `htpasswd`。更多测试场景见[维护和验证](GUIDE.md#维护和验证)与[公开版 CI](.github/workflows/ci.yml)。

- **接口文档** · [点评](backend/life-review/api/ease2k-review.openapi.yaml) · [顾客外卖](backend/life-takeout/api/user.openapi.yaml) · [商家外卖](backend/life-takeout/api/admin.openapi.yaml)
- **项目文档** · [开发指南](GUIDE.md) · [更新日志](CHANGELOG.zh-CN.md) · [贡献指南](CONTRIBUTING.zh-CN.md) · [行为准则](CODE_OF_CONDUCT.zh-CN.md) · [安全政策](SECURITY.zh-CN.md) · [无障碍说明](ACCESSIBILITY.zh-CN.md)

## 许可证

本仓库中 ease2k 有权授权的原创软件和技术文档采用 [MITNC-1.0](LICENSE.md)（[中文参考译本](docs/zh-CN/LICENSE.md)，条款以英文原文为准），即 MIT 与 NO CLAUDE License。第三方代码、依赖、贡献和素材遵循各自许可。个人文章、日常、图片、证书及其他保留权利的内容不在此许可范围内。
