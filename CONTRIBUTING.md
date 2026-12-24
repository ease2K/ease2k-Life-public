# Contributing to ease2k-Life

**English** | [简体中文](CONTRIBUTING.zh-CN.md)

We welcome contributions in English and Chinese. Please read the [Code of Conduct](CODE_OF_CONDUCT.md) before participating. Report security concerns privately using the [Security Policy](SECURITY.md).

## Start with a use case

Search [existing issues](https://github.com/ease2K/ease2k-Life-public/issues) first. If cancelling an order failed to restore stock, for example, include the order status, what the customer did and the stock levels the store manager saw before and after cancellation. Open an issue to discuss changes to the database schema, API compatibility or dependencies before implementing them.

Fork the public repository and create a branch from the latest `main`. The four apps under `frontend/apps/` are `review-web`, `review-admin`, `takeout-app` and `merchant-web`. The backend starts in `backend/life-server`, with business logic organized by module. Follow the [setup guide](GUIDE.md) to prepare empty databases and test accounts for local development.

## Check your changes

On macOS or Linux, install JDK 21, Maven 3.9, Node.js 22.12+, npm and Python 3.9+. Run the same checks as [CI](.github/workflows/ci.yml) from the repository root.

```sh
./start.command check
python3 scripts/check_monolith.py
```

The first command installs dependencies, runs the standard tests and builds all four apps. The second starts temporary MySQL and Redis instances. It requires `mysqld`, `mysql`, `redis-server` and `htpasswd` on your `PATH`.

## Open a pull request

Target `main` in the public repository and focus each pull request on one issue. For a bug fix, include a regression test or steps to reproduce the original problem. For store permissions, verify both access to the user's own store and denial of access to another store.

List the checks you ran and explain any omissions. Remove real orders, addresses, credentials and local configuration. Credit third-party assets and include their license information.
