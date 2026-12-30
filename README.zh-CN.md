<div align="center">
  <img src="frontend/apps/review-web/public/favicon.svg" width="104" alt="ease2k Life" />
  <h1>ease2k-Life</h1>

[English](README.md) | **简体中文**

  <p>连接本地生活点评、到店优惠与多门店外卖的一体化平台</p>

[![构建与集成测试](https://github.com/ease2K/ease2k-Life-public/actions/workflows/ci.yml/badge.svg)](https://github.com/ease2K/ease2k-Life-public/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-ED8B00)
![Spring Boot 4.2](https://img.shields.io/badge/Spring_Boot-4.2-6DB33F)
![React](https://img.shields.io/badge/React-087EA4)
![Vite](https://img.shields.io/badge/Vite-646CFF)
[![许可证：MITNC-1.0](https://img.shields.io/badge/License-MITNC--1.0-red.svg)](LICENSE.md)

[项目概览](#项目概览) · [本地启动](#本地启动) · [架构](#架构) · [开发与测试](#开发与测试) · [更新日志](CHANGELOG.md)

</div>

ease2k-Life 以 Life 商户和店铺为经营主体，商户可在 Life 中创建并维护店铺资料。Takeout 外卖是店铺可选服务，商户单独提交申请，平台审核通过后再开通外卖经营和管理能力。

## 项目概览

| 使用者 | 功能 | 应用 |
| --- | --- | --- |
| 顾客 | 城市与分类找店、搜索筛选、个性化推荐、探店笔记与评论、关注、收藏分组、浏览历史、签到日历、账户头像与昵称设置 | [点评网站](frontend/apps/review-web/) |
| 顾客 | 浏览菜单、管理地址和购物袋、使用外卖券、下单支付、查看配送、评价订单、申请退款或平台介入 | [点餐 H5](frontend/apps/takeout-app/) |
| Life 商户 | 创建和维护自己的 Life 店铺资料，可单独申请 Takeout 服务 | [点评网站](frontend/apps/review-web/) |
| 店长与员工 | 管理已开通门店的外卖菜单、库存、订单、配送、员工权限、报表与操作日志 | [商家后台](frontend/apps/merchant-web/) |
| 平台管理员 | 管理 Life 点评商铺资料、分类和区域，审核外卖入驻，治理用户与探店内容，运营到店券并查看平台分析 | [平台管理后台](frontend/apps/review-admin/) |

平台按商户隔离购物袋、库存、订单和经营数据。Life 店铺资料与 Takeout 开通状态相互独立。商户从店铺详情页提交外卖申请，平台审核通过后创建店长账号。项目还包含本地启动脚本、数据库初始化材料、OpenAPI 文件、容器验收与部署说明。

商家在 5175 注册开店，外卖审核通过后用同一账号进入本店经营。平台在 5176 统一处理新店、外卖、内容和运营管理。门店骑手在 5177 使用本店员工账号配送。

## 本地启动

### 环境要求

- JDK 21 和 Maven 3.9
- Node.js 22.12+ 与 npm
- Python 3.9+
- 本地体验需要 MySQL 8+ 和 Redis

以下命令适用于 macOS 或 Linux。获取公开代码并准备本地配置：

```sh
git clone https://github.com/ease2K/ease2k-Life-public.git
cd ease2k-Life-public
cp .env.example .env
```

仅检查代码时运行统一检查。此模式无需创建业务数据库：

```sh
./start.command check
```

本地体验需要先按[首次建库指南](GUIDE.md#首次准备本地库)创建两个全新的本地业务库，并启动 MySQL 和 Redis。然后在 `.env` 设置 `MYSQL_USER`、`MYSQL_PASSWORD` 和 `REDIS_PASSWORD`，再运行：

```sh
./start.command
```

初始化 SQL 仅适用于新建空库，请勿对已有业务库重放。邮箱验证码登录还需配置邮件服务。启动脚本不会替你初始化数据库或改变门店营业状态。

| 应用 | 本地地址 |
| --- | --- |
| 点评网站 | [http://127.0.0.1:5173](http://127.0.0.1:5173) |
| 顾客点餐 H5 | [http://127.0.0.1:5174](http://127.0.0.1:5174) |
| 商家后台（5175） | [http://127.0.0.1:5175](http://127.0.0.1:5175) |
| 平台管理后台（5176） | [http://127.0.0.1:5176](http://127.0.0.1:5176) |
| 门店骑手端（5177） | [http://127.0.0.1:5177](http://127.0.0.1:5177) |

建议使用 `127.0.0.1` 访问所有本地应用，避免和 `localhost` 混用影响跨端登录。顾客从点评网站进入点餐 H5 时会携带登录状态。选择「商家入驻」进入[商家注册](http://127.0.0.1:5175/#/register)。历史店长和员工从[原店长与员工登录](http://127.0.0.1:5175/#/login)进入。体验流程、测试账号准备和数据库说明见[开发指南](GUIDE.md)。

## 架构

后端由 [LifeApplication](backend/life-server/src/main/java/com/ease2k/life/server/LifeApplication.java) 在同一个 Spring Boot 进程中装配点评、外卖、用户、商家和营销模块。五个网页都调用该应用。点评模块读取外卖营业状态时在进程内调用外卖服务。

数据访问按 Mapper 和服务绑定到数据源，不能简单按 Maven 模块划分。点评 Mapper 使用点评库；外卖 Mapper 与默认 `JdbcTemplate` 使用外卖库。用户、商家和营销模块包含跨域的数据访问，可能同时读取或写入两套业务库。各库使用自己的本地事务管理器，跨库操作不具备原子提交保证。两个业务域共享 Redis。

```mermaid
flowchart LR
    subgraph CLIENTS[浏览器端]
        RW[点评网站]
        H5[点餐 H5]
        MW[商家后台]
        RA[平台管理后台]
    end

    subgraph APP[LifeApplication · 单体 Spring Boot 进程]
        R[点评模块]
        T[外卖模块]
        U[用户模块]
        M[商家模块]
        K[营销模块]
        R -. 查询营业状态 .-> T
    end

    RW --> APP
    H5 --> APP
    MW --> APP
    RA --> APP

    R --> RDS[点评数据源与本地事务]
    T --> TDS[外卖数据源与本地事务]
    U --> RDS
    U --> TDS
    M --> RDS
    M --> TDS
    K --> RDS
    K --> TDS
    RDS --> RDB[(点评 MySQL)]
    TDS --> TDB[(外卖 MySQL)]
    APP --> CACHE[(共享 Redis)]
```

主要源码位于 `backend/`，五个独立前端位于 `frontend/apps/`，共享前端包位于 `frontend/packages/`。数据库定义及演进脚本在 `database/`，启动与检查工具在 `scripts/`，部署验收文档在 `deploy/`。更细的数据归属见[架构说明](docs/architecture/data-ownership.md)。

## 开发与测试

在仓库根目录执行 `./start.command check`，运行后端 Maven 验证、项目脚本检查、前端测试和五个网页构建。该命令会使用 JDK、Maven、Node.js、npm 与 Python，但不需要启动业务数据库。

[GitHub Actions](.github/workflows/ci.yml) 也会执行构建和集成测试。

也可以单独运行 Maven 测试：

```sh
mvn test
```

Redis 缓存检查和隔离环境集成测试见[维护和验证](GUIDE.md#维护和验证)。后者需要本机提供 MySQL、Redis 和 `htpasswd`，会启动临时服务。不要将测试配置指向业务实例。

接口定义：

- [点评 API](backend/life-review/api/ease2k-review.openapi.yaml)
- [顾客外卖 API](backend/life-takeout/api/user.openapi.yaml)
- [商家外卖 API](backend/life-takeout/api/admin.openapi.yaml)

## 文档

- [开发指南](GUIDE.md)，包含本地配置、首次建库、管理后台、单点登录和验证方式
- [更新日志](CHANGELOG.md)，按日期和使用角色查看项目变化，也可在启动后的点评网站访问 `/changelog`
- [部署与容器验收](deploy/README.md)
- [贡献指南](CONTRIBUTING.zh-CN.md) · [行为准则](CODE_OF_CONDUCT.zh-CN.md) · [安全政策](SECURITY.zh-CN.md)

## 许可证

本仓库中 ease2k 有权授权的原创软件和技术文档采用 [MITNC-1.0](LICENSE.md)，即 MIT 与 NO CLAUDE License。第三方代码、依赖、贡献和素材遵循各自许可。个人文章、日常、图片、证书及其他保留权利的内容不在此许可范围内。
