<div align="center">
  <img src="frontend/apps/review-web/public/favicon.svg" width="104" alt="ease2k" />
  <h1>ease2k-Life</h1>

[English](README.md) | **简体中文**

  <p>把探店笔记、到店优惠和多门店外卖连接起来的本地生活平台</p>

[![构建与集成测试](https://github.com/ease2K/ease2k-Life-public/actions/workflows/ci.yml/badge.svg)](https://github.com/ease2K/ease2k-Life-public/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-ED8B00)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-4.2-6DB33F)
![React](https://img.shields.io/badge/React-087EA4)
![Vite](https://img.shields.io/badge/Vite-646CFF)
[![License: MITNC-1.0](https://img.shields.io/badge/License-MITNC--1.0-red.svg)](LICENSE.md)

[快速开始](#快速开始) · [体验一笔订单](#体验一笔订单) · [系统架构](#系统架构) · [开发指南](GUIDE.md) · [更新日志](CHANGELOG.md)

</div>

从一篇探店笔记进入商铺，选好菜品，用同一个账号下单。即使两家店卖同一道菜，顾客在各店的购物袋、商家看到的库存和当天的营业额也各自独立。

## 功能一览

| 使用者 | 主要操作 | 入口 |
| --- | --- | --- |
| 顾客 | 按城市找店、浏览笔记、评论点赞、抢优惠券、点餐和查单 | [点评网站](frontend/apps/review-web/) · [点餐 H5](frontend/apps/takeout-app/) |
| 店长 | 管理菜单和库存、分配员工权限、查看经营报表和操作日志 | [商家后台](frontend/apps/merchant-web/) |
| 员工 | 按岗位接单、处理配送、维护商品或办理退款 | [岗位与权限](GUIDE.md#life-统一管理后台) |
| 平台管理员 | 查看运营趋势与交易分析、为商铺开通或暂停外卖、管理店长账号、对比门店业绩、跨店查询操作记录 | [点评管理端](frontend/apps/review-admin/) · [平台管理](backend/life-server/src/main/java/com/ease2k/life/server/controller/admin/) |

## 快速开始

准备 JDK 21、Maven 3.9、Node.js 22.12+、npm 和 Python 3.9+。以下命令适用于 macOS 或 Linux。

```sh
git clone https://github.com/ease2K/ease2k-Life-public.git
cd ease2k-Life-public
cp .env.example .env
```

**只想检查代码**，运行 `./start.command check`。它会安装前端依赖、运行常规测试并构建四个网页，无需先创建业务库。

**想在本地体验**，先启动 MySQL 8+ 和 Redis，填写 `.env`，按[首次建库指南](GUIDE.md#首次准备本地库)初始化两个空库和平台账号，再运行 `./start.command`。首次建库需要 MySQL 客户端和 `htpasswd`。请勿在已有业务库重放初始化脚本。

| 点评网站 | 顾客点餐 | 统一管理后台 | 点评管理端 |
| --- | --- | --- | --- |
| [127.0.0.1:5173](http://127.0.0.1:5173/) | [127.0.0.1:5174](http://127.0.0.1:5174/) | [127.0.0.1:5175](http://127.0.0.1:5175/) | [127.0.0.1:5176](http://127.0.0.1:5176/) |

## 体验一笔订单

1. **开店**　登录管理后台，启用示例店长账号并重置密码。用店长账号首次改密后，把 25 号店切换为营业中。
2. **点餐**　在点评网站登录，打开[示例餐厅](http://127.0.0.1:5173/shops/25)，点击「在线点餐」。填写地址并提交订单，使用模拟支付。首次邮箱登录需要[配置邮件服务](GUIDE.md#本地启动)。
3. **接单**　回到商家后台处理订单，再从点评「我的外卖订单」查看进度。切换到[另一家店](http://127.0.0.1:5173/shops/2)，对比菜单和购物袋。

> 从点评进入 H5 才会带上本次登录身份。联调时请统一使用 `127.0.0.1`，避免与 `localhost` 混用。详见[单点登录](GUIDE.md#life-用户中心与单点登录)。

## 系统架构

[LifeApplication](backend/life-server/src/main/java/com/ease2k/life/server/LifeApplication.java) 在一个 Spring Boot 进程中装配点评和外卖模块。点评直接调用外卖服务查询营业状态。两个模块分别管理数据源和本地事务，不提供跨库事务。

```mermaid
flowchart LR
    A[点评网站] --> L[LifeApplication]
    B[点餐 H5] --> L
    C[统一管理后台] --> L
    L --> K[life-marketing]
    R --> K
    K --> U
    K --> D
    K --> E
    K --> F
    L --> M[life-merchant]
    R --> M
    M --> D
    M --> E
    L --> U[life-user]
    R --> U
    U --> D
    U --> E
    U --> F
    L --> R[Review]
    L --> T[Takeout]
    R --> D[(点评库)]
    T --> E[(外卖库)]
    R --> F[(Redis)]
    T --> F
```

### 从业务问题读源码

| 问题 | 实现 |
| --- | --- |
| 如何防止员工查到其他店的订单？ | [连接上的门店上下文](backend/life-server/src/main/java/com/ease2k/life/server/MerchantDataSource.java) · [带写入检查的数据库视图](database/life/merchants.sql) |
| 如何避免停用门店时漏掉刚提交的订单？ | [商户状态管理](backend/life-merchant/src/main/java/com/ease2k/life/merchant/PlatformShopService.java) · [并发下单与停用测试](backend/life-server/src/test/java/com/ease2k/life/server/LifeIntegrationTest.java) |
| 重置密码后如何让旧会话失效？ | [账号管理](backend/life-merchant/src/main/java/com/ease2k/life/merchant/MerchantAccountService.java) · [安全状态与审计触发器](database/life/account-security.sql) |
| 热门商铺的缓存过期后，谁负责重建？ | [缓存客户端](backend/life-review/src/main/java/com/ease2k/life/review/cache/CacheClient.java) · [缓存脚本](backend/life-review/src/main/resources/lua/cache/) |
| 抢券时如何处理重复购买和库存不足？ | [优惠券订单服务](backend/life-marketing/src/main/java/com/ease2k/life/marketing/service/impl/VoucherOrderRecords.java) · [库存预留脚本](backend/life-marketing/src/main/resources/lua/seckill/) |

### 接口文档与测试

[点评 API](backend/life-review/api/ease2k-review.openapi.yaml) · [顾客 API](backend/life-takeout/api/user.openapi.yaml) · [商家 API](backend/life-takeout/api/admin.openapi.yaml) · [平台与账号接口](GUIDE.md#life-统一管理后台)

在 IDEA 的 Maven 面板运行根项目的 `test` 或执行 `mvn test`，默认运行不依赖外部服务的测试。Surefire 根据测试端口和压测参数选择 JUnit 分组。用 `python3 scripts/check_cache.py` 验证 Redis 缓存，用 `python3 scripts/check_monolith.py --load local` 单独压测。请勿将测试端口指向业务实例。

在根目录运行 `python3 scripts/check_monolith.py`，脚本会创建临时 MySQL 和 Redis 实例，验证跨店隔离、并发扣库存、取消回补和权限变更。需要本机提供 `mysqld`、`mysql`、`redis-server` 和 `htpasswd`。[GitHub Actions](.github/workflows/ci.yml) 也会执行构建和这组集成测试。

## 更新日志

[查看全部更新](CHANGELOG.md) · [在本地主站浏览](http://127.0.0.1:5173/changelog) · [外卖模块历史](backend/life-takeout/CHANGELOG.md)

点击主站导航中的「更新」，按顾客、商家、平台或开发者筛选记录，无需登录。网站构建时直接读取仓库根目录的 `CHANGELOG.md`，修改方法见[维护指南](GUIDE.md#更新日志)。

<details>
<summary>预览网站更新日志</summary>

![按日期和使用角色整理的更新日志](docs/life-updates.png)

</details>

## 许可证

本仓库中 ease2k 有权授权的原创软件及相关技术文档采用 [MITNC-1.0](LICENSE.md)（MIT + NO CLAUDE License，[中文参考译文](docs/zh-CN/LICENSE.md)）。第三方代码、依赖、课程模板、他人贡献及素材适用各自原有许可；个人文章、日常、图片、证书及其他保留权利的内容不在本许可范围内。
