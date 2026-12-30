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

[五端入口](#五端入口) · [本地启动](#本地启动) · [工程结构](#工程结构) · [开发与验证](#开发与验证) · [更新日志](CHANGELOG.md)

</div>

顾客可以在点评网站找店、看探店笔记、收藏店铺和领取到店券。支持外卖的店铺还提供点餐入口，顾客可以沿用点评登录状态，在手机网页上选餐、下单、跟踪配送和申请售后。

**开店与开通外卖分两次审核。** 只想在点评展示店铺的商家，完成开店审核后就可以维护公开资料。需要接单时，再用同一商家账号申请外卖。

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
2. 首次配置时复制 `.env.example` 为 `.env`，填写 `MYSQL_USER`、`MYSQL_PASSWORD` 和 `REDIS_PASSWORD`。如需邮箱验证码登录，另按[本地配置说明](GUIDE.md#本地启动)设置邮件服务。
3. 按[首次建库指南](GUIDE.md#首次准备本地库)依次初始化 `ease2k_life_review` 和 `ease2k_life_takeout`，再创建平台管理员。创建账号需要 `mysql` 和 `htpasswd`，初始登录资料保存在本机 `.life/platform-admin.txt`。
4. 在仓库根目录执行以下命令。第一条检查端口与配置项，第二条启动后端和五个前端。

```sh
./start.command doctor
./start.command
```

服务就绪后，打开[示例店铺](http://127.0.0.1:5173/shops/25)。跨端体验时统一使用 `127.0.0.1`，避免与 `localhost` 混用。按 `Ctrl+C` 停止本次启动的服务。

> **已有数据库请先备份。** 初始化脚本仅用于空库。升级时按指南核对已执行的迁移，尤其是店铺归属、开店申请、商家账号和店名占用表。启动脚本不会自动迁移数据库或将门店设为营业中。

## 工程结构

[LifeApplication](backend/life-server/src/main/java/com/ease2k/life/server/LifeApplication.java) 在一个 Spring Boot 进程内装配各业务模块。`8080` 是主入口，`8081` 保留点评兼容入口。两个端口由同一个进程提供。

![五端共用 Life 后端，连接点评库、外卖库、Redis 和可选消息通道](docs/architecture.zh-CN.svg)

<details>
<summary>请求从哪里进入</summary>

下图以本地开发环境为例，展示各端经过 Vite 代理后的代表性接口。商家后台用商家账号办理入驻，进入外卖经营后使用门店会话。平台、门店和骑手的操作由后端分别校验权限。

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
    P --> PA --> Audit
    D --> DA --> Task
    classDef client fill:#e0f2fe,stroke:#0284c7,color:#0f172a,font-size:16px,font-weight:600
    classDef route fill:#f1f5f9,stroke:#64748b,color:#020617,font-size:16px,font-weight:600
    classDef feature fill:#dcfce7,stroke:#16a34a,color:#052e16,font-size:16px,font-weight:600
    class R,T,M,P,D client
    class RA,TA,MA,SA,PA,DA route
    class Catalog,Cart,Join,Store,Audit,Task feature
    linkStyle default stroke-width:2px
```

</details>

<details>
<summary>模块、数据与订单事件</summary>

`life-server` 负责装配业务模块，`life-common` 提供共享类型和组件。下图按数据访问路径分组。以商家入驻为例，商家账号和公开店铺保存在点评库，外卖申请、员工权限和订单保存在外卖库。

```mermaid
flowchart TB
    Review["life-review<br/>店铺与内容"]
    Shared["life-user · life-merchant<br/>life-marketing<br/>身份、商家与营销"]
    Takeout["life-takeout<br/>订单与库存"]
    Review --> RM["reviewSessions<br/>reviewTransactionManager"]
    Shared --> RM
    Review --> Cache[("共享 Redis<br/>会话与缓存")]
    Shared --> Cache
    Takeout --> Cache
    Shared --> TM["takeoutSessions<br/>JdbcTemplate<br/>transactionManager"]
    Takeout --> TM
    RM --> RDB[("点评库 · MySQL<br/>商家账号与店铺<br/>笔记与到店券")]
    TM --> TDB[("外卖库 · MySQL<br/>门店与员工<br/>订单与配送任务")]
    TDB -.-> Outbox["message_outbox<br/>后台投递与重试"]
    Outbox -.-> Rabbit["RabbitMQ<br/>订单通知与支付超时检查"]
    Outbox -.-> Kafka["Kafka<br/>状态历史与门店统计"]
    classDef persistence fill:#f1f5f9,stroke:#64748b,color:#020617,font-size:16px,font-weight:600
    class RM,TM persistence
    classDef module fill:#e0f2fe,stroke:#0284c7,color:#0f172a,font-size:16px,font-weight:600
    classDef database fill:#dcfce7,stroke:#16a34a,color:#052e16,font-size:16px,font-weight:600
    classDef messaging fill:#fef3c7,stroke:#d97706,color:#451a03,font-size:16px,font-weight:600
    class Review,Shared,Takeout module
    class RDB,TDB,Cache database
    class Outbox,Rabbit,Kafka messaging
    linkStyle default stroke-width:2px
```

- **事务边界**由 [PersistenceConfig](backend/life-server/src/main/java/com/ease2k/life/server/PersistenceConfig.java) 配置。两个 MySQL 数据源各自提交本地事务，跨库写入没有统一的原子提交保证。
- **虚线表示可选的异步投递。** 本地默认用进程内事件发送订单通知。启用消息通道后，订单事务将待投递记录写入外卖库，[OutboxDispatcher](backend/life-takeout/takeout-service/src/main/java/com/ease2k/life/takeout/messaging/OutboxDispatcher.java) 再向已启用的通道投递。RabbitMQ 和 Kafka 可以[独立配置](GUIDE.md#多商户订单消息与补偿)。

</details>

### 源码导航

| 目录 | 职责 |
| --- | --- |
| [backend/life-server](backend/life-server/) | 应用启动、模块装配、数据源配置与跨模块集成测试 |
| [life-review](backend/life-review/) · [life-takeout](backend/life-takeout/) | 店铺目录与社区内容、外卖菜单与订单履约 |
| [life-user](backend/life-user/) · [life-merchant](backend/life-merchant/) · [life-marketing](backend/life-marketing/) | 用户身份、商家与门店关系、优惠券与营销活动 |
| [life-common](backend/life-common/) | 后端共享类型和通用组件 |
| [frontend/apps](frontend/apps/) · [frontend/packages](frontend/packages/) | 五个 npm 工作区应用及共享主题、接口、类型和工具 |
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
- **项目文档** · [开发指南](GUIDE.md) · [更新日志](CHANGELOG.md) · [贡献指南](CONTRIBUTING.zh-CN.md) · [行为准则](CODE_OF_CONDUCT.zh-CN.md) · [安全政策](SECURITY.zh-CN.md)

## 许可证

本仓库中 ease2k 有权授权的原创软件和技术文档采用 [MITNC-1.0](LICENSE.md)，即 MIT 与 NO CLAUDE License。第三方代码、依赖、贡献和素材遵循各自许可。个人文章、日常、图片、证书及其他保留权利的内容不在此许可范围内。
