<div align="center">
  <img src="frontend/apps/review-web/public/favicon.svg" width="104" alt="ease2k Life" />
  <h1>ease2k-Life</h1>

**English** | [简体中文](README.zh-CN.md)

  <p>Local reviews, merchant onboarding and store delivery</p>

[![Build and integration tests](https://github.com/ease2K/ease2k-Life-public/actions/workflows/ci.yml/badge.svg)](https://github.com/ease2K/ease2k-Life-public/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-ED8B00)
![Spring Boot 4.2](https://img.shields.io/badge/Spring_Boot-4.2-6DB33F)
![React](https://img.shields.io/badge/React-087EA4)
![Vite](https://img.shields.io/badge/Vite-646CFF)
[![License: MITNC-1.0](https://img.shields.io/badge/License-MITNC--1.0-red.svg)](LICENSE.md)

[Apps](#apps) · [Run locally](#run-locally) · [Project structure](#project-structure) · [Development and testing](#development-and-testing) · [Changelog](CHANGELOG.md)

</div>

Customers use the review site to find nearby shops, read local recommendations, save favorites and claim in-store vouchers. When a shop offers delivery, customers can open its menu, place an order, track delivery and request a refund without signing in again.

**Shop listings and delivery have separate approval steps.** Once a listing is approved, the merchant can manage its public details. Merchants who want to accept delivery orders can apply later with the same account.

> **Maintenance mode.** Major feature development has concluded. This repository is now in maintenance mode, with future updates limited to bug fixes, security patches, and documentation maintenance.

## Apps

Each web app has its own development port. All five connect to the same backend.

| App | Local port | What you can do | Source |
| --- | --- | --- | --- |
| Review site | [5173](http://127.0.0.1:5173/) | Find shops, publish posts and comments, manage favorites and browsing history, claim in-store vouchers | [review-web](frontend/apps/review-web/) |
| Mobile ordering | [5174](http://127.0.0.1:5174/) | Browse menus, apply delivery coupons, place and track orders, leave reviews and request refunds | [takeout-app](frontend/apps/takeout-app/) |
| Merchant console | [5175](http://127.0.0.1:5175/) | Register a shop, edit its listing, apply for delivery and manage menus, stock, orders and staff | [merchant-web](frontend/apps/merchant-web/) |
| Platform console | [5176](http://127.0.0.1:5176/) | Review shop and delivery applications, moderate content, manage vouchers, resolve appeals and view analytics | [review-admin](frontend/apps/review-admin/) |
| Rider app | [5177](http://127.0.0.1:5177/) | Go online, accept assignments and confirm pickup and delivery for your store | [rider-app](frontend/apps/rider-app/) |

### From a shop listing to the first delivery

![Listing approval, optional delivery setup and store fulfillment](docs/journey.svg)

1. **Submit a listing.** [Register a merchant account](http://127.0.0.1:5175/#/register) and submit the shop details. Once the platform approves the listing, customers can find it on the review site. If the application is rejected, read the feedback, edit the details and resubmit.
2. **Apply for delivery if needed.** After the listing goes live, open the [merchant center](http://127.0.0.1:5175/#/merchant) and describe your role at the shop. Once approved, use the same account to manage delivery orders. Existing managers and employees can still use [staff sign-in](http://127.0.0.1:5175/#/login).
3. **Set up store delivery.** The manager selects employees in the dispatch settings and sets their delivery areas and order limits. Riders sign in with their employee accounts, change their initial passwords when prompted and go online. They only receive assignments from their own store.

## Run locally

On macOS or Linux, install JDK 21, Maven 3.9, Node.js 22.12 or later, npm and Python 3.9 or later. Clone the public repository below or start in the root of your existing checkout.

```sh
git clone https://github.com/ease2K/ease2k-Life-public.git
cd ease2k-Life-public
```

**To check the code**, run `./start.command check`. This does not require application databases. To run the full platform, follow these steps.

1. Start MySQL 8 on port `3306` and Redis on port `6379`. Reserve Redis database 9 for this project.
2. For a new setup, copy `.env.example` to `.env` and set `MYSQL_USER`, `MYSQL_PASSWORD` and `REDIS_PASSWORD`. Without a mail service you can still browse public shops, while customer registration and email-code sign-in require configuring `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD` and `MAIL_FROM` (see the [local setup guide](GUIDE.md#本地启动), Chinese).
3. Initialize `ease2k_life_review` and `ease2k_life_takeout` in order (following `database/migrations.json` or the [database setup guide](GUIDE.md#首次准备本地库), Chinese), then create the platform administrator with `python3 scripts/init_platform.py`. The account creation script requires `mysql` and `htpasswd` and saves the initial credentials locally in `.life/platform-admin.txt`.

<details>
<summary>Empty database initialization commands</summary>

Run these commands from the repository root against fresh, empty databases only. Stop if any command fails.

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

The default `seed.sql` disables the two sample store manager accounts. To enable shop 25 directly, set `@admin_hash` before sourcing `database/takeout/seed.sql` as described in the [database setup guide](GUIDE.md#首次准备本地库) (Chinese), or register a new merchant account and approve it from the platform console.

</details>
4. Run the following commands from the repository root. The first checks ports and configuration. The second starts the backend and all five web apps.

```sh
./start.command doctor
./start.command
```

Once the apps are ready, open the [sample shop](http://127.0.0.1:5173/shops/25). Use `127.0.0.1` consistently across apps to avoid session issues when switching between it and `localhost`. Press `Ctrl+C` to stop the services started by the launcher.

> **Back up existing databases before upgrading.** Initialization scripts are for empty databases only. Check which migrations have already run, especially those for shop ownership, listing applications, merchant accounts and shop names. The launcher does not migrate databases or open stores for business.

## Project structure

[LifeApplication](backend/life-server/src/main/java/com/ease2k/life/server/LifeApplication.java) runs a single Spring Boot process on port `8080`. The local launcher enables a second, loopback-only connector on `8081` for Review. This connector is disabled by default. In containers, Nginx forwards backend requests to `server:8080`.

![Five web apps share one backend, two MySQL databases, Redis and optional messaging](docs/architecture.svg)

<details>
<summary>Request routing</summary>

The diagram shows representative API routes after the local Vite proxies rewrite requests. The merchant console uses a merchant account for onboarding and a store session for order management. The backend checks platform, store and rider permissions separately.

In development, the merchant, platform and rider apps rewrite `/api/` to `/admin/`. The merchant app also proxies `/imgs/` to the review site on port `5173`.

```mermaid
flowchart LR
    subgraph Apps["Apps · local ports"]
        R["Reviews · 5173"]
        T["Ordering · 5174"]
        M["Merchants · 5175"]
        P["Platform · 5176"]
        D["Riders · 5177"]
    end
    subgraph App["life-server · Spring Boot"]
        RA["8081 · /shop, /blog"]
        TA["8080 · /user"]
        MA["8080 · /merchant-api"]
        WS["8080 · /ws/ · WebSocket"]
        Notify["New orders and reminders"]
        SA["8080 · /admin"]
        PA["8080 · /admin/platform"]
        DA["8080 · /admin/dispatch"]
        Catalog["Listings and posts"]
        Cart["Menus, carts and checkout"]
        Join["Registration and listings"]
        Store["Stock, orders and dispatch"]
        Audit["Listing, delivery and content reviews"]
        Task["Acceptance, pickup and delivery"]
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
<summary>Modules, data and order events</summary>

`life-server` handles dispatch, refunds and platform analytics alongside module wiring. Its own mappers include `CommunityAnalyticsMapper` for Review and `DispatchMapper` for Takeout. The user, merchant and marketing modules use `JdbcTemplate` for Takeout and `reviewSessions` for their Review mappers.

```mermaid
flowchart TB
    Review["life-review"]
    Shared["life-user · life-merchant<br/>life-marketing"]
    Server["life-server<br/>Analytics and dispatch"]
    Takeout["life-takeout"]
    Review & Shared & Server --> RM["reviewSessions"]
    Shared --> JDBC["JdbcTemplate"]
    Server --> JDBC
    Server & Takeout --> TM["takeoutSessions"]
    RM --> RT["dataSource<br/>reviewTransactionManager"]
    JDBC & TM --> TT["takeoutDataSource<br/>transactionManager"]
    RT --> RDB[("MySQL · Review<br/>blog_like_outbox<br/>blog_feed_outbox")]
    TT --> TDB[("MySQL · Takeout<br/>message_outbox")]
    RDB -.-> Likes["BlogLikeRanking<br/>Rebuild like rankings"]
    Likes -..-> Cache[("Shared Redis<br/>Rankings, sessions, cache, GEO<br/>Locks, Streams and Pub/Sub")]
    RDB -.-> Feed["BlogFeedDispatcher<br/>Deliver follower feeds"]
    Feed -..-> Cache
    TDB -.-> Outbox["OutboxDispatcher<br/>Poll and retry"]
    Outbox -.-> Rabbit["RabbitMQ<br/>Order notifications"]
    Outbox -.-> Kafka["Kafka<br/>History and metrics"]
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

- **Transaction boundaries.** [PersistenceConfig](backend/life-server/src/main/java/com/ease2k/life/server/PersistenceConfig.java) binds each session factory to its data source and configures the Takeout transaction manager. [MybatisConfig](backend/life-review/src/main/java/com/ease2k/life/review/config/MybatisConfig.java) configures the Review transaction manager. Each data source appears alongside the transaction manager that uses it. The two databases commit independently, so cross-database writes are not atomic.
- **Dashed arrows show asynchronous work.** Review uses `blog_like_outbox` to rebuild like rankings and `blog_feed_outbox` to deliver posts to users who followed the author at approval time. Both run independently of the Takeout messaging settings. Local development uses in-process order notifications by default. With messaging enabled, the order transaction writes outbox records to Takeout. [OutboxDispatcher](backend/life-takeout/takeout-service/src/main/java/com/ease2k/life/takeout/messaging/OutboxDispatcher.java) then publishes them to the enabled channels. RabbitMQ and Kafka can be [configured independently](GUIDE.md#多商户订单消息与补偿) (Chinese).
- **Shared Redis.** The diagram shows a subset of Redis connections. `life-user` manages sessions, `life-merchant` maintains shop geo indexes, and `life-marketing` uses Redis Streams for voucher flash sales. `life-server` caches platform analytics and relays order notifications via Pub/Sub in cluster mode. Redis also provides distributed locks. Menu lookups check the in-process Caffeine cache before Redis.

</details>

### Source map

| Directory | Responsibilities |
| --- | --- |
| [backend/life-server](backend/life-server/) | Module wiring, data sources, dispatch, refunds, analytics and integration tests |
| [life-review](backend/life-review/) · [life-takeout](backend/life-takeout/) | Shop listings and community content, menus and order fulfillment |
| [life-user](backend/life-user/) · [life-merchant](backend/life-merchant/) · [life-marketing](backend/life-marketing/) | User identity, merchant and shop relationships, vouchers and campaigns |
| [life-common](backend/life-common/) | Shared backend types and utilities |
| [frontend/apps](frontend/apps/) · [frontend/packages](frontend/packages/) | Five apps in npm workspaces and shared admin UI, themes, API clients, types and utilities |
| [database/review](database/review/) · [database/takeout](database/takeout/) · [database/life](database/life/) | Base schemas for Review and Takeout, plus Life extensions applied to the Takeout database |
| [scripts](scripts/) | Local launcher, account setup, integration tests and reconciliation tools |


## Development and testing

| Run from the repository root | Purpose |
| --- | --- |
| `./start.command check` | Run Maven verification, script and frontend tests, and all five web builds |
| `./start.command backend` | Start the backend only |
| `./start.command frontend` | Start the five web apps only. API requests still need a running backend |
| `python3 scripts/check_monolith.py` | Test merchant onboarding, access control, orders and inventory with temporary MySQL and Redis instances |
| `python3 scripts/check_monolith.py --voucher-trade` | Test in-store voucher purchases, redemption and stock recovery |

The isolated tests require `mysqld`, `mysql`, `redis-server` and `htpasswd` on your path. See the [verification guide](GUIDE.md#维护和验证) (Chinese) and the [public CI workflow](.github/workflows/ci.yml) for more scenarios.

- **API specifications** · [Review](backend/life-review/api/ease2k-review.openapi.yaml) · [Customer ordering](backend/life-takeout/api/user.openapi.yaml) · [Merchant operations](backend/life-takeout/api/admin.openapi.yaml)
- **Project resources** · [Developer guide (Chinese)](GUIDE.md) · [Changelog](CHANGELOG.md) · [Contributing](CONTRIBUTING.md) · [Code of conduct](CODE_OF_CONDUCT.md) · [Security policy](SECURITY.md) · [Accessibility](ACCESSIBILITY.md)

## License

Original software and technical documentation in this repository that ease2k has the right to license are covered by [MITNC-1.0](LICENSE.md), combining MIT and NO CLAUDE License. Third-party code, dependencies, contributions and assets retain their respective licenses. Personal writing, journal entries, images, certificates and other reserved content are excluded.
