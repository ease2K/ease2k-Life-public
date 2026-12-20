import { DeliveryCoupons } from "./DeliveryCoupons";
import { useState, useEffect } from "react";
import { Link, useNavigate, useLocation, useParams } from "react-router-dom";
import { useMutation, useQuery } from "@tanstack/react-query";
import { CalendarCheck, Settings, UserCircle } from "lucide-react";
import {
  type PublicUser,
  usePosts,
  useSession,
  session,
  openTakeout,
  notify,
  request,
  photos,
} from "./api";
import { FollowButton, Back, More, Posts, Photo, Status } from "./ui";

// 与后端按 Unicode 码点和 UTF-8 字节分别检查长度，只记录各项是否满足。
function passwordRules(password: string) {
  return [
    ["至少 8 个字符", Array.from(password).length >= 8],
    ["最多 72 个 UTF-8 字节", new TextEncoder().encode(password).length <= 72],
    ["大写字母 A–Z", /[A-Z]/.test(password)],
    ["小写字母 a–z", /[a-z]/.test(password)],
    ["数字 0–9", /[0-9]/.test(password)],
    ["特殊符号（如 !@#，空格不计）", /[\p{P}\p{S}]/u.test(password)],
  ] as const;
}

export function Login() {
  const state = useLocation().state;
  const [mode, setMode] = useState<"code" | "password" | "reset">(
    state?.resetPassword ? "reset" : "code",
  );
  const [rules, setRules] = useState(() => passwordRules(""));
  const ready = rules.every(([, met]) => met);
  const resetting = mode === "reset";
  const [email, edit] = useState(""),
    [left, count] = useState(0);
  const go = useNavigate(),
    from = state?.from;
  // 邮箱验证码限频与后端保持一致。
  useEffect(() => {
    if (!left) return;
    const t = setTimeout(() => count(left - 1), 1000);
    return () => clearTimeout(t);
  }, [left]);
  const code = useMutation({
    mutationFn: () => request("/user/code", { email: email.trim() }, "POST"),
    onSuccess: () => {
      count(60);
      notify("验证码已发送");
    },
    onError: (e) => notify(e.message),
  });
  // 密码设置不签发令牌，从账户设置进入时保留当前登录。
  const savePassword = useMutation({
    mutationFn: (data: FormData) =>
      request("/user/password", undefined, "POST", Object.fromEntries(data)),
    onSuccess: () => {
      notify("密码已保存");
      if (state?.resetPassword) go("/settings", { replace: true });
      else setMode("password");
    },
    onError: (e) => notify(e.message),
  });
  const login = useMutation({
    mutationFn: (data: FormData) =>
      request<string>(
        "/user/login",
        undefined,
        "POST",
        Object.fromEntries(data),
      ),
    onSuccess: async (token) => {
      session(token);
      // 只有从在线点餐主动进入登录的用户才继续跳转，普通登录保留原去向。
      const shopId = state?.takeoutShopId;
      if (Number.isSafeInteger(shopId) && shopId > 0) {
        try {
          await openTakeout(shopId, true);
        } catch (error) {
          notify(error instanceof Error ? error.message : "暂时无法进入点餐");
          go("/shops/" + shopId, { replace: true });
        }
        return;
      }
      if (state?.back) {
        go(-1);
        return;
      }
      go(
        ["/publish", "/profile", "/settings", "/?tab=following"].includes(from)
          ? from
          : "/profile",
        { replace: true },
      );
    },
    onError: (e) => notify(e.message),
  });
  const busy = login.isPending || savePassword.isPending;
  return (
    <form
      className="form login"
      onSubmit={(e) => {
        e.preventDefault();
        const data = new FormData(e.currentTarget);
        if (resetting) {
          if (ready) savePassword.mutate(data);
        } else login.mutate(data);
      }}
    >
      <img width="74" src="/favicon.svg" alt="ease2k" />
      <h1>{resetting ? "设置或重置密码" : "登录 ease2k Review"}</h1>
      {!resetting && (
        <div className="row">
          {(["code", "password"] as const).map((tab) => (
            <button
              key={tab}
              type="button"
              disabled={busy}
              aria-pressed={mode === tab}
              className={mode === tab ? "pill link" : "pill"}
              onClick={() => setMode(tab)}
            >
              {tab === "code" ? "验证码登录" : "密码登录"}
            </button>
          ))}
        </div>
      )}
      <label>
        邮箱
        <input
          type="email"
          autoComplete="email"
          name="email"
          required
          value={email}
          onChange={(e) => edit(e.target.value)}
        />
      </label>
      {mode !== "password" && (
        <label>
          验证码
          <span className="row">
            <input
              name="code"
              inputMode="numeric"
              autoComplete="one-time-code"
              pattern="[0-9]{6}"
              required
              placeholder="6 位数字"
            />
            <button
              className="link shrink-0"
              type="button"
              disabled={!!left || code.isPending || !email.trim()}
              onClick={() => code.mutate()}
            >
              {left ? left + " 秒后重发" : "发送验证码"}
            </button>
          </span>
        </label>
      )}
      {mode !== "code" && (
        <label>
          {resetting ? "新密码" : "密码"}
          <input
            key={mode}
            name="password"
            type="password"
            required
            minLength={8}
            onChange={
              resetting
                ? (e) => setRules(passwordRules(e.target.value))
                : undefined
            }
            autoComplete={resetting ? "new-password" : "current-password"}
          />
        </label>
      )}
      {mode === "code" && (
        <p className="muted">首次使用邮箱验证码登录将自动创建账号。</p>
      )}
      {resetting && (
        <div className="muted" aria-live="polite">
          <p>请输入已注册的邮箱。新密码需满足以下全部条件。</p>
          {rules.map(([label, met]) => (
            <div key={label}>
              {met ? "✓" : "○"} {label}
            </div>
          ))}
        </div>
      )}
      <button className="primary" disabled={busy || (resetting && !ready)}>
        {resetting ? "保存密码" : "登录"}
      </button>
      {mode === "password" && (
        <button
          type="button"
          className="link"
          disabled={busy}
          onClick={() => {
            setRules(passwordRules(""));
            setMode("reset");
          }}
        >
          设置或重置密码
        </button>
      )}
      {resetting && (
        <button
          type="button"
          className="link"
          disabled={busy}
          onClick={() => (state?.resetPassword ? go(-1) : setMode("password"))}
        >
          {state?.resetPassword ? "返回账户设置" : "返回密码登录"}
        </button>
      )}
    </form>
  );
}

function DailySign() {
  const days = useQuery({
    queryKey: ["sign-count"],
    queryFn: () => request<number>("/user/sign/count"),
    staleTime: 0,
    refetchOnWindowFocus: true,
    // 北京时间零点重新查询，后台休眠的页面在恢复焦点时同步。
    refetchInterval: () => 86400000 - ((Date.now() + 8 * 3600000) % 86400000),
  });
  const sign = useMutation({
    mutationFn: () => request("/user/sign", undefined, "POST"),
    onSuccess: async () => {
      notify("今日已签到");
      // 昨天的连续记录可能跨月，交由服务端重新统计。
      await days.refetch();
    },
    onError: (e) => notify(e.message),
  });
  const done = (days.data ?? 0) > 0;
  return (
    <section className="between">
      <div>
        <h2 className="row">
          <CalendarCheck size={20} />
          每日签到
        </h2>
        <p className="muted" aria-live="polite">
          {days.isError
            ? "签到状态读取失败"
            : days.isPending
              ? "正在查询…"
              : done
                ? `已连续签到 ${days.data} 天`
                : "今日还未签到"}
        </p>
      </div>
      {days.isError ? (
        <button className="pill" onClick={() => days.refetch()}>
          重试
        </button>
      ) : (
        <button
          className={done ? "pill" : "primary"}
          disabled={days.isPending || sign.isPending || done}
          onClick={() => sign.mutate()}
        >
          {done ? "今日已签到" : sign.isPending ? "签到中…" : "立即签到"}
        </button>
      )}
    </section>
  );
}

// 长整型订单号只做文本展示，避免数字转换损失精度。
type VoucherOrder = {
  id: string;
  title?: string;
  status: number;
  createTime: string;
};
function MyOrders() {
  const [page, setPage] = useState(1);
  const q = useQuery({
    queryKey: ["voucher-orders", page],
    queryFn: () =>
      request<VoucherOrder[]>("/voucher-order/mine", { current: page }),
    staleTime: 0,
  });
  // 订单状态从 1 开始，保留下标 0 以便直接按状态码取值。
  const labels = [
    "",
    "未支付",
    "已支付",
    "已核销",
    "已取消",
    "退款中",
    "已退款",
  ];
  return (
    <section id="orders">
      <h2>我的优惠券订单</h2>
      <Status q={q} empty={!q.data?.length ? "暂无优惠券订单" : ""}>
        {q.data?.map((order) => (
          <article className="coupon" key={order.id}>
            <div className="between">
              <h3>{order.title || "优惠券"}</h3>
              <span>{labels[order.status] || "未知状态"}</span>
            </div>
            <p className="muted break-all">订单号 {order.id}</p>
            <p className="muted">{order.createTime}</p>
          </article>
        ))}
      </Status>
      <div className="row mt-3">
        {page > 1 && (
          <button className="pill" onClick={() => setPage(page - 1)}>
            上一页
          </button>
        )}
        {q.data?.length === 10 && (
          <button className="pill" onClick={() => setPage(page + 1)}>
            下一页
          </button>
        )}
      </div>
    </section>
  );
}

export function Profile({ settings = false }: { settings?: boolean }) {
  const signed = useSession((s) => s.signed),
    go = useNavigate();
  const q = usePosts(true, signed && !settings);
  // 退出成功后再清除本地状态，网络失败时允许重试。
  const me = useQuery({
    queryKey: ["me"],
    queryFn: () => request<PublicUser>("/user/me"),
    enabled: signed,
  });
  // 查看已有订单不受当前营业状态限制。
  const [orderShop, setOrderShop] = useState(25);
  const merchants = useQuery({
    queryKey: ["takeout-shops"],
    queryFn: () => request<{ id: number; name: string }[]>("/user/takeout/shops"),
    enabled: signed && !!me.data?.takeoutOrders,
  });
  const selectedShop = merchants.data?.find((s) => s.id === orderShop) ?? merchants.data?.[0];
  const orders = useMutation({
    mutationFn: () => openTakeout("orders", false, selectedShop?.id),
    onError: (e) => notify(e.message),
  });
  const logout = useMutation({
    mutationFn: () => request("/user/logout", undefined, "POST"),
    onSuccess: () => {
      session();
      go("/", { replace: true });
    },
    onError: (e) => notify(e.message),
  });
  const identity = (
    <h1 className="row">
      {me.data?.icon ? (
        <Photo className="portrait" src={photos(me.data.icon)[0]} />
      ) : (
        <UserCircle />
      )}
      {me.data?.nickName || "个人中心"}
    </h1>
  );
  if (settings)
    return (
      <div className="form">
        <Back />
        <h1>账户设置</h1>
        {identity}
        <Link className="pill" to="/login" state={{ resetPassword: true }}>
          设置或重置密码
        </Link>
        <button
          className="pill"
          disabled={logout.isPending}
          onClick={() => logout.mutate()}
        >
          退出登录
        </button>
      </div>
    );
  return (
    <>
      <section className="between">
        {identity}
        <Link className="row" to="/settings">
          <Settings />
          账户设置
        </Link>
      </section>
      {signed && <DailySign />}
      {/* 门店列表和个人资料分别重试，列表为空时不展示无效下拉框。 */}
      {me.isError && (
        <div className="empty" role="alert">
          个人资料加载失败 <button className="link" onClick={() => me.refetch()}>重试</button>
        </div>
      )}
      {me.data?.takeoutOrders && (
        <section aria-labelledby="takeout-title">
          <h2 id="takeout-title">我的外卖订单</h2>
          {merchants.isPending ? (
            <p className="muted mt-3" role="status">正在获取门店…</p>
          ) : merchants.isError || !selectedShop ? (
            <div className="empty" role={merchants.isError ? "alert" : "status"}>
              {merchants.isError ? "门店加载失败" : "暂无可查询订单的门店"}{" "}
              <button className="link" disabled={merchants.isFetching} onClick={() => merchants.refetch()}>
                {merchants.isFetching ? "正在刷新…" : "重新获取门店"}
              </button>
            </div>
          ) : (
            <div className="order-shops">
              <select aria-label="外卖订单门店" value={selectedShop.id}
                disabled={orders.isPending}
                onChange={(event) => setOrderShop(Number(event.target.value))}>
                {merchants.data.map((shop) => <option key={shop.id} value={shop.id}>{shop.name}</option>)}
              </select>
              <button className="primary" disabled={orders.isPending} onClick={() => orders.mutate()}>
                {orders.isPending ? "正在打开…" : "查看订单"}
              </button>
            </div>
          )}
        </section>
      )}
      <DeliveryCoupons />
      <MyOrders />
      <section>
        <h2>我的笔记</h2>
        {q.isError && !q.isFetchNextPageError ? (
          <div className="empty">
            暂时无法读取个人笔记。
            <button className="link" onClick={() => q.refetch()}>
              重试
            </button>
          </div>
        ) : (
          <Status q={q} empty={!q.items.length ? "还没有发布笔记" : ""}>
            <Posts mine items={q.items} />
          </Status>
        )}
        <More q={q} />
      </section>
    </>
  );
}
export function UserPage() {
  const id = Number(useParams().id),
    posts = usePosts();
  const q = useQuery({
    queryKey: ["user", id],
    queryFn: () =>
      request<{ city?: string; introduce?: string }>("/user/info/" + id),
  });
  const signed = useSession((state) => state.signed);
  const me = useQuery({
    queryKey: ["me"],
    queryFn: () => request<PublicUser>("/user/me"),
    enabled: signed,
  });
  const showCommon = signed && !!me.data && me.data.id !== id;
  const common = useQuery({
    queryKey: ["/follow/common", id],
    queryFn: ({ signal }) =>
      request<PublicUser[]>(
        "/follow/common/" + id,
        undefined,
        "GET",
        undefined,
        signal,
      ),
    enabled: showCommon,
  });
  const items = posts.items.filter((p) => p.userId === id),
    author = items[0];
  return (
    <>
      <Back />
      <div className="row">
        {author?.icon && (
          <Photo className="portrait" src={photos(author.icon)[0]} />
        )}
        <h1>{author?.name || "探店作者"}</h1>
        <FollowButton id={id} />
      </div>
      <p className="muted mt-3">
        {q.data?.city} {q.data?.introduce}
      </p>
      {showCommon && (
        <section>
          <h2>共同关注</h2>
          <Status q={common}>
            {common.data?.length ? (
              <div className="row flex-wrap">
                {common.data.map((user) => (
                  <Link
                    key={user.id}
                    className="row pill"
                    to={"/users/" + user.id}
                  >
                    {user.icon ? (
                      <Photo className="avatar" src={photos(user.icon)[0]} />
                    ) : (
                      <UserCircle />
                    )}
                    {user.nickName || "探店用户"}
                  </Link>
                ))}
              </div>
            ) : (
              <p className="muted">你们还没有共同关注的人</p>
            )}
          </Status>
        </section>
      )}
      <section>
        <h2>该作者的热门笔记</h2>
        <Status
          q={posts}
          empty={!items.length ? "已加载的热门笔记中暂无该作者的作品" : ""}
        >
          <Posts items={items} />
        </Status>
        <More auto={false} q={posts} />
      </section>
    </>
  );
}
