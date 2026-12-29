<div align="center">
  <img src="frontend/apps/review-web/public/favicon.svg" width="104" alt="ease2k Life" />
  <h1>ease2k-Life</h1>

**English** | [简体中文](README.zh-CN.md)

  <p>A local lifestyle platform for reviews, in-store offers and multi-store food delivery.</p>

[![Build and integration tests](https://github.com/ease2K/ease2k-Life-public/actions/workflows/ci.yml/badge.svg)](https://github.com/ease2K/ease2k-Life-public/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-ED8B00)
![Spring Boot 4.2](https://img.shields.io/badge/Spring_Boot-4.2-6DB33F)
![React](https://img.shields.io/badge/React-087EA4)
![Vite](https://img.shields.io/badge/Vite-646CFF)
[![License: MITNC-1.0](https://img.shields.io/badge/License-MITNC--1.0-red.svg)](LICENSE.md)

[Overview](#overview) · [Run locally](#run-locally) · [Architecture](#architecture) · [Development and tests](#development-and-tests) · [Changelog](CHANGELOG.md)

</div>

Life merchants and shops are the business entities in ease2k-Life. Merchants create and maintain their Life shop profiles with a Life account. Takeout is an optional service that requires a separate application and platform approval before delivery operations become available.

## Overview

| User | Features | App |
| --- | --- | --- |
| Customer | Browse by city and category, search and filter, personalized recommendations, reviews and comments, follows, saved-store groups, browsing history, check-in calendar, avatar and profile settings | [Review website](frontend/apps/review-web/) |
| Customer | Browse menus, manage addresses and carts, use delivery vouchers, place and pay for orders, track delivery, review purchases and request refunds or platform review | [Ordering H5](frontend/apps/takeout-app/) |
| Life merchants | Create and maintain Life shop profiles, then apply separately for Takeout service | [Review website](frontend/apps/review-web/) |
| Store managers and staff | Menus, inventory, orders, delivery, staff permissions, reports and audit logs for takeout-enabled stores | [Merchant Console](frontend/apps/merchant-web/) |
| Platform administrators | Life review shop details, categories and regions, takeout applications, user and content moderation, in-store vouchers and platform analytics | [Platform Management Console](frontend/apps/review-admin/) |

Merchants manage Life shop profiles from the merchant area in the review website. They can apply for Takeout separately from a shop page. Platform approval creates the Takeout store-manager account. Carts, inventory, orders and operating metrics are isolated by merchant. The repository also includes local development tools, database setup materials, OpenAPI specifications, and container verification and deployment guides.

Life profile management uses the signed-in Life account and is separate from Takeout staff access. The merchant console on 5175 manages operations for approved Takeout stores. The platform console on 5176 handles platform content and operational administration. Editing a Life shop profile does not enable Takeout. Browser sessions remain separate between the management consoles.

## Run locally

### Requirements

- JDK 21 and Maven 3.9
- Node.js 22.12+ and npm
- Python 3.9+
- MySQL 8+ and Redis for the local application

The following commands are for macOS or Linux. Clone the public repository and prepare local configuration:

```sh
git clone https://github.com/ease2K/ease2k-Life-public.git
cd ease2k-Life-public
cp .env.example .env
```

To check the code without creating application databases, run:

```sh
./start.command check
```

For a local app, follow the [first-time database setup](GUIDE.md#首次准备本地库) to create two new local databases, then start MySQL and Redis. Set `MYSQL_USER`, `MYSQL_PASSWORD` and `REDIS_PASSWORD` in `.env`, and launch the project:

```sh
./start.command
```

Initialization SQL is for new empty databases. Do not replay it against existing application data. Email-code login also requires an email service. The startup script does not initialize databases or change store opening status.

| App | Local URL |
| --- | --- |
| Review website | [http://127.0.0.1:5173](http://127.0.0.1:5173) |
| Customer ordering H5 | [http://127.0.0.1:5174](http://127.0.0.1:5174) |
| Merchant Console (5175) | [http://127.0.0.1:5175](http://127.0.0.1:5175) |
| Platform Management Console (5176) | [http://127.0.0.1:5176](http://127.0.0.1:5176) |

Use `127.0.0.1` consistently across local apps to avoid cross-app login issues from mixing it with `localhost`. Opening the ordering H5 from the review website carries the customer's session. Life users create and maintain shop profiles from the merchant area in their account, then apply for Takeout separately from the shop page. Store managers and staff use 5175 after platform approval. The [developer guide](GUIDE.md) covers the full flow, local account setup and database details.

## Architecture

[`LifeApplication`](backend/life-server/src/main/java/com/ease2k/life/server/LifeApplication.java) assembles Review, Takeout, User, Merchant and Marketing in one Spring Boot process. All four web apps call this application. Review reads takeout opening status through an in-process service call.

Data access follows Mapper and service bindings rather than Maven module boundaries. Review mappers use the review database. Takeout mappers and the default `JdbcTemplate` use the takeout database. User, Merchant and Marketing contain cross-domain data access and may use both databases. Each database has its own local transaction manager, so cross-database operations do not have atomic commit guarantees. The business domains share Redis.

```mermaid
flowchart LR
    subgraph CLIENTS[Browser apps]
        RW[Review website]
        H5[Ordering H5]
        MW[Merchant Console]
        RA[Platform Management Console]
    end

    subgraph APP[LifeApplication · Spring Boot monolith]
        R[Review module]
        T[Takeout module]
        U[User module]
        M[Merchant module]
        K[Marketing module]
        R -. reads opening status .-> T
    end

    RW --> APP
    H5 --> APP
    MW --> APP
    RA --> APP

    R --> RDS[Review data source and local transactions]
    T --> TDS[Takeout data source and local transactions]
    U --> RDS
    U --> TDS
    M --> RDS
    M --> TDS
    K --> RDS
    K --> TDS
    RDS --> RDB[(Review MySQL)]
    TDS --> TDB[(Takeout MySQL)]
    APP --> CACHE[(Shared Redis)]
```

Backend code lives in `backend/`. The four web apps are in `frontend/apps/`, with shared packages in `frontend/packages/`. Database definitions and migrations are in `database/`, development and test scripts in `scripts/`, and deployment verification docs in `deploy/`. See the [data ownership notes](docs/architecture/data-ownership.md) for details.

## Development and tests

From the repository root, `./start.command check` runs Maven verification, project script checks, frontend tests and builds all four web apps. It requires JDK, Maven, Node.js, npm and Python, but does not require application databases to be running.

[GitHub Actions](.github/workflows/ci.yml) also runs the build and integration checks.

Maven tests can also be run separately:

```sh
mvn test
```

Redis cache checks and isolated integration tests are documented under [maintenance and verification](GUIDE.md#维护和验证). The integration checks require local MySQL, Redis and `htpasswd`, and start temporary services. Do not point test configuration at business instances.

API specifications:

- [Review API](backend/life-review/api/ease2k-review.openapi.yaml)
- [Customer takeout API](backend/life-takeout/api/user.openapi.yaml)
- [Merchant takeout API](backend/life-takeout/api/admin.openapi.yaml)

## Documentation

- [Developer guide](GUIDE.md) for local configuration, first-time database setup, admin consoles, single sign-on and verification
- [Changelog](CHANGELOG.md) for updates by date and audience. Once running, it is also available at `/changelog` on the review website.
- [Deployment and container verification](deploy/README.md)
- [Contributing](CONTRIBUTING.md) · [Code of conduct](CODE_OF_CONDUCT.md) · [Security policy](SECURITY.md)

## License

Original software and technical documentation in this repository that ease2k has the right to license are covered by [MITNC-1.0](LICENSE.md), combining MIT and NO CLAUDE License. Third-party code, dependencies, contributions and assets retain their respective licenses. Personal writing, journal entries, images, certificates and other reserved content are excluded.
