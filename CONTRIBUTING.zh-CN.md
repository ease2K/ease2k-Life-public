# 参与 ease2k-Life

[English](CONTRIBUTING.md) | **简体中文**

欢迎用中文或英文交流。参与前请阅读[行为准则](CODE_OF_CONDUCT.zh-CN.md)。安全问题请按[安全策略](SECURITY.zh-CN.md)私下报告。

## 从一个使用场景开始

先搜索[已有问题](https://github.com/ease2K/ease2k-Life-public/issues)。例如，反馈“取消订单后库存没有恢复”时，请说明订单状态、顾客操作和店长看到的库存变化。涉及数据库结构、接口兼容性或新增依赖时，请先开 Issue 讨论方案。

从公开仓库 fork，在最新的 main 上新建分支。前端四个入口位于 `frontend/apps/` 下的 `review-web`、`review-admin`、`takeout-app` 和 `merchant-web`。后端从 `backend/life-server` 启动，业务逻辑按模块组织。需要本地体验时，按[运行指南](GUIDE.md)准备空库和测试账号。

## 提交前验证

在 macOS 或 Linux 上准备 JDK 21、Maven 3.9、Node.js 22.12+、npm 和 Python 3.9+。在仓库根目录运行与 [CI](.github/workflows/ci.yml) 相同的检查。

```sh
./start.command check
python3 scripts/check_monolith.py
```

第一条命令安装依赖、运行常规测试并构建四端。第二条会创建临时 MySQL 和 Redis 实例，需要 PATH 中可用的 `mysqld`、`mysql`、`redis-server` 和 `htpasswd`。

## 提交拉取请求

向公开仓库的 main 提交 PR，每次聚焦一个问题。修复缺陷时附上能复现原问题的测试或步骤。涉及跨店权限时，分别验证本店允许和跨店拒绝的结果。说明已执行的检查及未执行的原因。请移除真实订单、地址、凭证和本机配置，并注明第三方素材的来源与许可。
