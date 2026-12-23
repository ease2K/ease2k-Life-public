# ease2k-Takeout React 管理端

管理端使用 React、TypeScript 和 Vite。页面包括员工登录、员工管理、工作台、订单、分类、菜品、套餐、数据统计和通知中心。

## 本地开发

使用 `dev` 配置启动 Spring Boot 的 `takeout-service`，默认端口为 8080。本地 MySQL 库名为 `ease2k_take_out`，数据库密码通过 `EASE2K_DB_PASSWORD` 传入。

使用 Node.js 20.19+ 或 22.12+，然后从仓库根目录执行以下命令。

```bash
cd frontend
npm ci
cd apps/merchant-web
npm run dev
```

打开 [http://127.0.0.1:5173/](http://127.0.0.1:5173/)。Vite 将 `/api/*` 转发至后端的 `/admin/*`，并将 `/ws/*` 转发给同一服务。管理接口使用后端配置的 `token` 请求头。

## 构建并用 Nginx 提供页面

```bash
cd frontend
npm ci
cd apps/merchant-web
npm run build
```

在管理端的 Nginx 站点里，将根目录指向构建后的 `frontend/apps/merchant-web/dist`。以下片段使用本机仓库路径和后端端口。

```nginx
root /path/to/ease2k-Takeout/frontend/apps/merchant-web/dist;
index index.html;

location / {
    try_files $uri $uri/ /index.html;
}

location /api/ {
    proxy_pass http://127.0.0.1:8080/admin/;
}

location /ws/ {
    proxy_pass http://127.0.0.1:8080/ws/;
    proxy_http_version 1.1;
    proxy_set_header Host $http_host;
    proxy_set_header Upgrade $http_upgrade;
    proxy_set_header Connection "upgrade";
}
```

订单通知使用 `/ws/orders`，管理端在连接后发送员工令牌。如果 HTTPS 在 Nginx 终止，后端可通过 `EASE2K_WEBSOCKET_ALLOWED_ORIGINS` 允许管理端的 HTTPS 来源，填写浏览器访问的完整协议和域名，例如 `https://admin.example.com`。多个来源用逗号分隔。

开发时可使用 5173 查看即时修改。使用 8081 的 Nginx 入口时，修改源码后需要重新构建。

管理端通过 Vite 开发服务器访问 Spring Boot 接口，工作台、订单、菜品、套餐、报表和通知页面使用仓库中的真实接口。生产环境构建后，将 `dist` 目录交给 Nginx 提供静态页面，并按上面的配置转发 `/api/` 和 `/ws/` 请求。
