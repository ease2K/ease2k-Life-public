# ease2k-Review

## 邮箱登录

启动前配置邮件服务的 `MAIL_USERNAME`、`MAIL_PASSWORD` 和 `MAIL_FROM`。登录页可切换以下两种方式。

- 验证码登录通过 `POST /user/code?email=...` 获取验证码，再向 `POST /user/login` 提交 `email` 和 `code`。首次验证成功后自动注册。
- 密码登录向 `POST /user/login` 提交 `email` 和 `password`。仅支持已设置密码的账号。

在密码登录页或账户设置中选择「设置或重置密码」，通过 `POST /user/password` 提交已注册的 `email`、`code` 和新 `password`。新密码必须同时包含大写字母 A–Z、小写字母 a–z、数字 0–9 和特殊符号（Unicode 标点或符号，空格不计）。至少 8 个字符，UTF-8 编码最多 72 字节。已有密码登录不受新规则影响。数据库只保存 BCrypt 摘要。设置密码不会自动登录或注销已有会话。

登录和设置密码共用 6 位一次性验证码，有效期 5 分钟，同一邮箱发送间隔为 60 秒。登录状态有效期为 24 小时，每次携带有效 Token 访问时重新计时。封禁或解封后旧令牌无法继续恢复点评身份。

### 邮箱摘要密钥

后端启动前运行一次 `openssl rand -base64 32`，将完整输出（含末尾的 `=`）保存到密钥管理工具，并在终端或 IDEA 运行配置中设置环境变量 `EMAIL_HMAC_SECRET`。密钥必须是经标准 Base64 编码的 32 字节随机值。不同环境分别生成，同一环境的所有实例和后续重启复用同一份密钥。请勿将密钥提交到 Git。

验证码和限频键分别以 `login:email:code:` 和 `login:email:limit:` 开头，后缀为去除首尾空白并转小写后的邮箱的 HMAC-SHA256 十六进制摘要。首次切换或更换密钥后，用户需要重新获取验证码，发送间隔重新计算。旧键最长 5 分钟后自动过期。

新库直接使用初始化 SQL。缺少邮箱列的旧库使用 [邮箱迁移脚本](../../database/review/email-login-migration.sql)。已有邮箱列且缺少密码列的库使用 [密码迁移脚本](../../database/review/email-password-migration.sql)，历史账号没有默认密码。

## 在线点餐

独立运行时 Review 通过后端配置绑定一个商铺 ID。Life 单体根据外卖商户目录判断各商铺是否开通，个人中心可以选择门店查单。只有开通店铺的详情页在「到店信息」旁显示外卖状态。营业时显示「在线点餐」，打烊时显示不可点击的「休息中」。接口异常时提示重试。点击后，游客先登录 Review，再进入顾客端。普通登录仍留在 Review。独立运行时顾客端沿用访客会话。Life 单体运行时使用同一登录身份直接点餐，可从个人中心查看外卖订单。详见 [Life 单点登录](../../GUIDE.md#life-用户中心与单点登录)。

| 后端配置 | 本地默认值 | prod 默认值 |
| --- | --- | --- |
| `TAKEOUT_SHOP_ID` | `25`（ease2k-Takeout 虚拟餐厅） | `0`（关闭） |
| `TAKEOUT_H5_URL` | `http://127.0.0.1:5174/` | 空（关闭） |
| `TAKEOUT_STATUS_URL` | `http://127.0.0.1:8080/user/shop/status` | 默认取 H5 同源的 `/user/shop/status` |

从 [Life 根目录](../../README.md) 启动时，两模块共用同一后端，营业状态在进程内读取。以下 HTTP 联调配置适用于独立启动 Review。

独立启动时需另行运行 Takeout 后端（8080）和 `takeout-app` 的 `npm run dev:h5`（5174）。Review 使用 Vite（5173）和后端（8081）。本地 Takeout 后端与 Review 的示例 Nginx 都默认使用 8080，联调时使用 Vite。本地可访问 [ease2k-Takeout 虚拟餐厅](http://127.0.0.1:5173/shops/25)。该店沿用原顾客端名称和封面，使用模拟位置及示例套餐价格。菜单、营业状态和订单由外卖系统维护。

线上启动时设置 `SPRING_PROFILES_ACTIVE=prod`，并为所有 Review 实例配置同一个实际商铺 ID 和 HTTPS 顾客端地址（例如 `https://order.example.com/h5/`）。不传登录参数、查询串或片段。关闭服务时将 ID 设为 0。修改后重启 Review 后端，服务状态独立于商铺详情缓存。

`GET /shop/{id}` 返回 `services`，未开通时为空数组。仅已开通的详情页调用 `GET /shop/{id}/takeout/status`，前台每 15 秒刷新，回到页面立即刷新。Review 后端直连 Takeout 公开接口，连接超时 1 秒，请求超时 2 秒。线上若前后端不同域名，需用 `TAKEOUT_STATUS_URL` 指定完整 HTTPS 状态接口。登录后调用 `POST /shop/{id}/takeout` 重新确认开通且营业，成功时 `data` 返回固定的顾客端地址。该接口不创建订单。

## 附近商铺

在首页或商户列表选择「附近商家」并授权定位，可按 1、3、5、10 km 筛选。浏览器仅在内存中保留坐标。武汉有 12 家示例商铺和 1 家外卖测试餐厅，天津有 12 家示例商铺，地址、坐标、价格、评分和图片仅供演示。可用 `GET /shop/of/type?typeId=0&city=武汉&x=114.292510&y=30.582340&radius=5000&current=1` 验证，返回的 `distance` 为直线距离（米）。商铺和定位坐标需使用同一坐标系。

使用支持 GEOSEARCH 的 Redis。首次附近查询按每批 500 条导入坐标，完整构建后切换版本。版本有效期 12 小时。直接导入 SQL 后，可在启动后端时传入 `--review.geo.rebuild=true` 立即重建。

商铺新增、更新或删除时，在同一事务内将位置变更写入 `review_cache_invalidation`。其中 `shop:geo:pending` 由商铺服务专用，`token_key` 保存商铺编号、原分类和原城市。后台每 5 秒尝试重放，每批最多 256 条。附近查询会额外执行一次 `LIMIT 1` 探测已提交任务，有待办时主动尝试同步。写锁忙、仍有积压或 Redis 不可用时，由 MySQL 按球面距离分页。

每个版本另存各索引的预期成员数。查询会核对成员数和本页商铺坐标，异常时撤销当前版本并回源，下一次查询重建。升级时应同时更新各实例，避免旧版通用失效任务误消费地理任务。

## 网站与商铺 UV

按北京时间自然日统计独立浏览器，页面底部显示全站估算值，商铺详情成功展示时另计该店访客。同一浏览器刷新、登录或退出均沿用 localStorage 中的随机 UUID（review.visitor），禁用存储时退化为当前页面内去重。不同设备、清除存储后再访问可能重复计数，共用浏览器可能少计。统计请求失败时隐藏数字，不阻塞页面加载。

- `POST /uv` 和 `POST /uv/shop/{id}` 分别上报全站、单店访问，必须携带 `X-Visitor-Id` 请求头（UUID）。两个范围独立上报，返回更新后的当日 UV。
- `GET /uv` 和 `GET /uv/shop/{id}` 只查询当日 UV。接口允许匿名访问，不存在的商铺返回商铺业务错误。
- Redis 使用 `review:uv:site:yyyy-MM-dd` 和 `review:uv:shop:{id}:yyyy-MM-dd`。Lua 一次执行 PFADD、首次设置 48 小时过期和 PFCOUNT。HyperLogLog 只保存估算所需的数据，不能恢复访客名单。Redis 数据丢失会影响统计，客户端标识可更换，数据只用于访问趋势参考。

## 每日签到

登录后在个人中心点击「立即签到」。`POST /user/sign` 按北京时间签到，重复提交仍成功。`GET /user/sign/count` 返回截至今天的连续天数。今天未签时返回 0，今天签到后会接续昨天的记录。两个接口都从登录令牌读取用户，无需传参。

Redis 按月保存 `sign:{用户ID}:yyyy-MM`，每月 1 日对应第 0 位。以 12 月 5 日为例，若前五天为 `10111`，则从最低位向前数出连续 3 天。若为 `11111`，继续读取 11 月末尾的连续记录。位图不设置过期时间，未写入 MySQL，Redis 数据丢失或被淘汰会导致记录缺失。

以下命令仅供独立测试 Redis 演示，使用一个空白示例键模拟 1、3、4、5 日签到。最后两条命令分别返回 23（二进制 10111）和 4（累计签到天数）。

```redis
SETBIT demo:sign:42:2026-12 0 1
SETBIT demo:sign:42:2026-12 2 1
SETBIT demo:sign:42:2026-12 3 1
SETBIT demo:sign:42:2026-12 4 1
BITFIELD demo:sign:42:2026-12 GET u5 0
BITCOUNT demo:sign:42:2026-12
```

## 到店交易

P37 起普通券购买和秒杀受理需要联合运行以核验商户资格。独立点评没有商家身份时拒绝新下单和支付。升级前先停写、排空预扣消息并备份，按 [交易迁移步骤](../../GUIDE.md#p37-到店券交易) 在隔离副本验证。

## 秒杀与 Redisson 分布式锁

Lua 校验活动时间、库存和购买记录，预扣库存后由 Redis Stream 消费组异步落库。消费者每批最多读取 50 条，独立启动时空闲阻塞最多 1 秒，Life 联合启动时为 200 毫秒。双实例共用同一 Redis 和 MySQL，Redisson 复用现有单机 Redis 配置，无需新增环境变量。

消费者对 `review:lock:seckill:<用户ID>:<优惠券ID>` 调用 `tryLock()`。同一用户抢不同券可以并行。拿到锁后由看门狗自动续期，事务提交并更新抢购结果后释放锁。争锁失败时保留待确认消息，空闲满 10 秒后可被重新接管。数据库联合唯一键和条件扣减仍负责防止重复下单和超卖。

单机业务使用 `RLock`。[RedissonLockTest](src/test/java/com/ease2k/life/review/service/impl/RedissonLockTest.java) 使用三个独立 Redis 实例验证 `MultiLock` 在部分加锁失败时回滚，以及全部加锁成功后统一释放。准备三个本地免密测试实例后，在项目根目录运行以下命令，按实际端口调整参数。

```sh
mvn -f ../../pom.xml -pl backend/life-review -am -Dsurefire.failIfNoSpecifiedTests=false -Dtest=RedissonLockTest -Dcache.test.port=16482 -Dlock.second.port=16483 -Dlock.third.port=16484 test
```

## 本地开发

以下命令均在 `backend/life-review/` 执行。当前目录存放 Spring Boot 后端和 API 契约，`../../database/review/` 存放 SQL，`../../frontend/apps/review-web/` 存放 React 前端及其设计规范。使用 JDK 21 和 Maven 3.9。IDEA 打开 Life 根目录的 `../../pom.xml` 以加载 life-common、life-user、life-merchant 和 life-marketing，将项目 SDK 和 Maven 运行 JDK 都设为 21。

1. 准备 MySQL 空库 `ease2k_review`，使用 utf8mb4 字符集。确认目标库为空后再导入 `../../database/review/ease2k_review.sql`，脚本会删除并重建同名表。再执行 `../../database/review/shop-library.sql` 创建收藏和浏览历史表。随后按顺序执行 `../../database/review/content-moderation.sql` 和 `../../database/review/user-governance.sql`。最后依次执行 `../../database/review/blog-likes.sql`、`../../database/review/blog-feed.sql` 和 `../../database/review/voucher-trade.sql`。已有 P34 库先在隔离副本执行用户治理迁移，再执行点赞迁移。
2. 在终端或 IDEA 运行配置中设置 `MYSQL_USER`（默认 root）、`MYSQL_PASSWORD`、`REDIS_PASSWORD` 和上述 `EMAIL_HMAC_SECRET`。MySQL 默认连接 127.0.0.1 的 3306 端口，Redis 默认连接 127.0.0.1 的 6379 端口。
3. 在 `backend/life-review/` 执行 `mvn -f ../../pom.xml -pl backend/life-review -am package` 并在当前目录运行 `java -jar target/life-review-1.0-SNAPSHOT.jar`（保留默认图片目录），或启动 `com.ease2k.life.review.Ease2kReviewApplication`，后端监听 8081。
4. 使用 Node.js 22.12+ 和 npm 安装 [React 前端](../../frontend/apps/review-web/) 依赖。

前端开发服务器在另一个终端启动。

```sh
npm --prefix ../../frontend ci
npm --prefix ../../frontend/apps/review-web run dev
```

使用 Vite 输出的本地地址，默认端口 5173。开发环境直接代理到 8081，无需启动 Nginx。使用 `npm --prefix ../../frontend/apps/review-web run check` 单独检查类型。

## 使用 Nginx 运行构建产物

请先在系统中安装 Nginx，仓库仅保留项目使用的配置、错误页和 Nginx 许可证。安装前端依赖后，在项目根目录执行以下命令。构建会先检查 TypeScript，成功后写入 `../../frontend/apps/review-web/dist`。Nginx 按下面的前缀查找构建目录，并将 React 子路由回退到入口页。

```sh
npm --prefix ../../frontend/apps/review-web run build
nginx -t -p "$PWD/src/main/resources/nginx-1.18.0/" -c conf/nginx.conf
```

Nginx 将 `/api` 请求等权轮询到 8081 和 8082。保持 8081 运行，在另一个终端从项目根目录启动第二个实例。两个实例使用相同的 MySQL、Redis、`EMAIL_HMAC_SECRET` 和图片目录。

```sh
(java -jar target/life-review-1.0-SNAPSHOT.jar --server.port=8082)
```

Nginx 按 CPU 数启动工作进程，每个进程最多处理 4096 个连接，客户端和上游连接共用额度。各进程共享后端节点状态。生产环境在两个后端实例上设置 `SPRING_PROFILES_ACTIVE=prod`，项目日志级别切换为 INFO，本地默认保留 DEBUG。

如果只启动 8081，连接 8082 被拒绝时，Nginx 会尝试 8081，并暂停向 8082 分发 10 秒。之后有请求时会再次尝试，可能产生连接错误日志。长期单实例运行可注释掉 `upstream backend` 中的 8082 节点。

确认配置通过后，首次启动 Nginx。已有项目 Nginx 进程时，在下面的命令末尾加上 `-s reload` 重载配置。

```sh
nginx -p "$PWD/src/main/resources/nginx-1.18.0/" -c conf/nginx.conf
```

打开 http://localhost:8080/ 。Nginx 将 `/api` 请求转发到后端。图片默认写入 `src/main/resources/nginx-1.18.0/html/imgs`。通过 `IMAGE_UPLOAD_DIR` 自定义路径时，需让 Nginx 的 `/imgs/` 映射到同一目录。

Vite 开发和预览默认读取同一图片目录。自定义上传目录时，同步修改 [vite.config.ts](../../frontend/apps/review-web/vite.config.ts) 的图片路径。

## 笔记评论与二级回复

笔记详情页对游客开放评论和回复。登录后可以发表、回复、点赞或删除自己的评论。一级评论可按最新或热门排序，同一楼层的回复默认按最新排序，每页 10 条。

- `POST /reports/{blogId}` 举报笔记，`POST /reports/{blogId}/comments/{commentId}` 举报评论或回复。登录后提交 `{"reason":"具体问题"}`，限 1 至 300 字。只允许举报他人的可见内容，同一用户对同一目标限一次。提交后由平台审核。
- `GET /blog-comments/of/{blogId}?current=1&sort=latest&parent=0` 返回 `items`、`hasMore` 和整篇可见评论总数 `total`。传 `sort=hot` 按点赞数降序，再按发布时间、ID 降序。传根评论 ID 作为 `parent` 查询二级回复。
- `POST /blog-comments/{blogId}` 提交 `{"content":"这家店周末需要预约吗？"}`。回复时增加 `answerId` 指向直接被回复的评论。服务端从登录态和目标评论推导作者和所属楼层，正文最多 255 个 UTF-16 代码单元。
- `PUT /blog-comments/{blogId}/item/{id}/like?liked=true` 设置点赞，传 false 取消。Redis 有序集合 `review:comment:liked:{id}` 保存用户明细，MySQL 按集合基数更新热门排序用的点赞数。两者不共享事务，提交异常时再次设置目标状态可重新同步。Redis 明细丢失后无法从总数还原。
- `DELETE /blog-comments/{blogId}/item/{id}` 将本人评论标记为 3（作者已删除）。仍有正常回复的根评论保留匿名占位，不计入总数。状态 1、2 的楼层及其回复不公开。

沿用原有表结构。新增和删除在事务中锁定对应笔记并按可见明细更新评论数。初始化 SQL 包含武汉、天津各 12 篇示例笔记，原有 24 家示例店各一篇，外卖测试餐厅不预填笔记。每篇有两条一级评论、一条作者回复和一条追评，合计 96 条评论及回复。

## 关注关系升级

新库初始化已包含两个索引。旧库必须先停写、备份，在隔离副本验证后对点评库执行一次 [follow-indexes.sql](../../database/review/follow-indexes.sql)，再启动新版。脚本列出重复关系，遇到重复时建索引失败并保留原数据。先核对冲突并按业务确认保留记录，再重试迁移。

用 `SHOW INDEX FROM tb_follow` 确认 `uk_user_follow` 为按 `user_id, follow_user_id` 排列的唯一索引，`idx_follow_user` 为反向索引。缺少唯一约束时重复关注会插入多行。回退应用版本时保留两个索引。

## 关注动态投递

升级前在点评库执行 [blog-feed.sql](../../database/review/blog-feed.sql)。首次审核通过时，MySQL 在审核事务内把当时的粉丝编号和排序时间写入 `blog_feed_outbox`。审核回滚、驳回和恢复隐藏内容均不产生新任务。不会按现有粉丝补发历史笔记。

后台默认每轮结束后等待 1 秒，每轮最多处理 20 批，每批最多 256 个收件人。Redis 流水线成功后删除本批任务，失败后等待 1 到 60 秒再尝试。重启或多实例重复投递沿用相同的笔记编号和分数。审核成功后动态可能稍晚出现，读取时仍会核对公开状态和当前关注关系。已确认的任务不再保留，清空 Redis 后不能据此重建历史收件箱。

## 当前业务边界

笔记提交后进入待审状态，首次审核通过后公开。游客可通过 `GET /blog/{id}` 查看图文和作者，通过 `GET /blog/likes/{id}` 查看最早仍保留点赞的五位用户。作者页仍按热门笔记筛选。

升级时停旧版写入，备份并恢复到隔离副本，执行 `database/review/blog-likes.sql`。如有旧点赞集合，从仓库根目录用 Python 3.10+ 执行 `python3 scripts/export_blog_likes.py --port "$REDIS_PORT" --db "$REDIS_DB" > likes.sql`，指向本机旧 Redis 副本。只在导出成功后将文件导入同一快照的点评库副本，核对各笔记明细数与源 ZCARD 相等且不超过历史总数。若不符，先停止切换并核查快照。文件含用户关系，按备份保护。仅有总数的部分保留原值，无法恢复身份。新版开始写入后不得重放旧快照。

登录后调用 `PUT /blog/like/{id}?liked=true` 点赞，传 `false` 取消，省略参数则切换。前端显式指定目标状态，重复请求不会重复计数。MySQL 的 `tb_blog_like` 唯一键保证同一用户只保留一条有效关系。计数在原历史值上原子增减，每次有效变更同事务更新 `blog_like_outbox`。个人点赞状态按页批量读明细。所有点赞写入先锁定对应的可见笔记，再更新点赞明细、计数和同步任务。旧客户端切换时先尝试删除关系，未删到才新增。同篇笔记的点赞事务串行执行，重复指定相同状态不会刷新榜单版本。

榜单缓存键为 `blog:rank:{笔记ID}:{版本}`，只保存最早五位有效用户及人数标记，十分钟到期。先查笔记可见性和版本，再读对应 ZSet。缺失或人数不符时按明细重建，缓存连接异常时回源。后台每秒轮询至多 100 个任务，同篇合并，按最新快照发布，失败后退避 1 至 60 秒。旧任务不能确认新版本。需强制刷新时可在点评库对指定笔记执行以下语句，将绑定参数替换为目标笔记 ID。

```sql
UPDATE blog_like_outbox
SET version=UUID(), pending=1, retry_count=0, next_retry_time=UTC_TIMESTAMP(6)
WHERE blog_id=?;
```

在仓库根目录执行 `python3 scripts/check_monolith.py --blog-likes`，使用临时 MySQL、Redis 和本机 redis-cli 验证旧榜重复迁移、并发、重试、缓存重建，并停掉临时 Redis 复测。测试以 UserHolder 模拟已登录身份，真实令牌恢复仍依赖会话服务。
