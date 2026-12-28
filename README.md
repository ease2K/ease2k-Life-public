<div align="center">
  <img src="frontend/apps/review-web/public/favicon.svg" width="104" alt="ease2k" />
  <h1>ease2k-Life</h1>

**English** | [简体中文](README.zh-CN.md)

  <p>Discover local restaurants, claim vouchers and order delivery across multiple stores.</p>

[![Build and integration tests](https://github.com/ease2K/ease2k-Life-public/actions/workflows/ci.yml/badge.svg)](https://github.com/ease2K/ease2k-Life-public/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-ED8B00)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-4.2-6DB33F)
![React](https://img.shields.io/badge/React-087EA4)
![Vite](https://img.shields.io/badge/Vite-646CFF)
[![License: MITNC-1.0](https://img.shields.io/badge/License-MITNC--1.0-red.svg)](LICENSE.md)

[Quick start](#quick-start) · [Place an order](#place-an-order) · [Architecture](#architecture) · [Developer guide](GUIDE.md) · [Changelog](CHANGELOG.md)

</div>

Open a restaurant from a review and place an order with the same account. Even when two stores sell the same dish, each has its own cart, inventory and daily sales figures.

| Role | What you can do | Entry point |
| --- | --- | --- |
| Customer | Find stores by city, read and discuss reviews, claim vouchers and track orders | [Reviews](frontend/apps/review-web/) · [Mobile ordering](frontend/apps/takeout-app/) |
| Manager | Manage menus, stock and staff permissions, inspect reports and audit logs | [Admin console](frontend/apps/merchant-web/) |
| Staff | Accept orders, dispatch deliveries, update products or issue refunds within your role | [Permissions](GUIDE.md#life-统一管理后台) |
| Platform admin | Analyze platform activity and transactions, enable delivery, manage store managers, compare sales and review activity across stores | [Admin API](backend/life-server/src/main/java/com/ease2k/life/server/controller/admin/) |

## Quick start

Install JDK 21, Maven 3.9, Node.js 22.12+, npm and Python 3.9+ on macOS or Linux.

```sh
git clone https://github.com/ease2K/ease2k-Life-public.git
cd ease2k-Life-public
cp .env.example .env
```

**To check the code**, run `./start.command check`. It installs frontend dependencies, runs the standard tests and builds all four web apps without requiring application databases.

**To run locally**, start MySQL 8+ and Redis and configure `.env`. Follow the [setup guide](GUIDE.md#首次准备本地库) to initialize two empty databases and a platform account using the MySQL client and `htpasswd`. Never rerun initialization on existing data. Launch with `./start.command`.

[Reviews](http://127.0.0.1:5173/) · [Customer app](http://127.0.0.1:5174/) · [Admin console](http://127.0.0.1:5175/) · [Review admin](http://127.0.0.1:5176/)

## Place an order

1. In the admin console, enable the sample manager account and reset its password. Sign in as the manager, change the password and open store 25.
2. [Configure email](GUIDE.md#本地启动) before the first email login. Sign in on the review site, open the [sample restaurant](http://127.0.0.1:5173/shops/25) and select online ordering. Add an address, submit the order and simulate payment.
3. Accept the order in the console and check its progress on the review site. Visit [another store](http://127.0.0.1:5173/shops/2) to compare menus and carts.

> Enter the customer app through the review site to carry over your session. Use `127.0.0.1` consistently across apps. See [single sign-on](GUIDE.md#life-用户中心与单点登录).

## Architecture

[LifeApplication](backend/life-server/src/main/java/com/ease2k/life/server/LifeApplication.java) runs Review and Takeout in one Spring Boot process. Review calls Takeout directly for opening status. Each module manages its own data source and local transactions. Transactions do not span databases.

```mermaid
flowchart LR
    A[Review web] --> L[LifeApplication]
    B[Ordering H5] --> L
    C[Admin console] --> L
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
    R --> D[(Review DB)]
    T --> E[(Takeout DB)]
    R --> F[(Redis)]
    T --> F
```

### Code walkthrough

| Question | Implementation |
| --- | --- |
| What keeps staff from reading another store’s orders? | [Store context per connection](backend/life-server/src/main/java/com/ease2k/life/server/MerchantDataSource.java) · [SQL views with write checks](database/life/merchants.sql) |
| What happens when an order arrives as a store closes? | [Store status](backend/life-merchant/src/main/java/com/ease2k/life/merchant/PlatformShopService.java) · [Concurrency tests](backend/life-server/src/test/java/com/ease2k/life/server/LifeIntegrationTest.java) |
| How does a password reset invalidate sessions? | [Accounts](backend/life-merchant/src/main/java/com/ease2k/life/merchant/MerchantAccountService.java) · [Security and audit triggers](database/life/account-security.sql) |
| Who refreshes an expired listing for a popular store? | [Cache client](backend/life-review/src/main/java/com/ease2k/life/review/cache/CacheClient.java) · [Lua scripts](backend/life-review/src/main/resources/lua/cache/) |
| How do flash sales prevent duplicate claims and overselling? | [Voucher orders](backend/life-marketing/src/main/java/com/ease2k/life/marketing/service/impl/VoucherOrderRecords.java) · [Stock reservations](backend/life-marketing/src/main/resources/lua/seckill/) |

### APIs and tests

[Review](backend/life-review/api/ease2k-review.openapi.yaml) · [Customers](backend/life-takeout/api/user.openapi.yaml) · [Merchants](backend/life-takeout/api/admin.openapi.yaml) · [Platform and accounts](GUIDE.md#life-统一管理后台)

Run `mvn test` or select the root Maven `test` goal in IntelliJ IDEA for tests that need no external services. Surefire selects JUnit groups based on test ports and load settings. Use `python3 scripts/check_cache.py` for Redis cache tests and `python3 scripts/check_monolith.py --load local` for a separate load test. Only use disposable test instances.

Run `python3 scripts/check_monolith.py` from the root with `mysqld`, `mysql`, `redis-server` and `htpasswd` installed. It starts temporary MySQL and Redis instances to test store isolation, concurrent stock deductions, restocking after cancellations and permission changes. [GitHub Actions](.github/workflows/ci.yml) runs the build and integration tests too.

## Changelog

[All changes](CHANGELOG.md) · [Local updates page](http://127.0.0.1:5173/changelog) · [Takeout history](backend/life-takeout/CHANGELOG.md)

Anyone can filter updates by customer, merchant, platform or developer. The site reads `CHANGELOG.md` at build time. See the [editing guide](GUIDE.md#更新日志).

<details>
<summary>Preview the updates page</summary>

![Updates grouped by date and role](docs/life-updates.png)

</details>

## License

Original software and technical documentation that ease2k has the right to license are covered by [MITNC-1.0](LICENSE.md) (MIT + NO CLAUDE License). Third-party code, dependencies, course templates, contributions and assets retain their respective licenses. Personal writing, journal entries, images, certificates and other reserved content are excluded.
