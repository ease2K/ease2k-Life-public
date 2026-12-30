import { MerchantRegistration } from "../../components/merchant/MerchantRegistration";
import { ProfileEditor } from "./ProfileEditor";
import { SignCalendar } from "./SignCalendar";
import { MyOrders } from "./VoucherOrders";
import { MerchantShopList } from "../../components/merchant/MerchantShopList";
import { MyApplications } from "../../components/merchant/Onboarding";
import { ShopLibrary } from "../../components/shop/ShopLibrary";
import { DeliveryCoupons } from "../../components/shop/DeliveryCoupons";
import { useState } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import { useMutation, useQuery } from "@tanstack/react-query";
import {
  CalendarCheck,
  ChevronRight,
  KeyRound,
  LogOut,
  Settings,
  UserCircle,
  Ticket,
  Bike,
  Tag,
  Bookmark,
  Notebook,
  Store,
} from "lucide-react";
import {
  type PublicUser,
  usePosts,
  useSession,
  session,
  openTakeout,
  notify,
  request,
  photos,
} from "../../api";
import {
  LoadError,
  Back,
  More,
  Posts,
  Photo,
  Status,
} from "../../components/common/ui";

function DailySign() {
  const [open, setOpen] = useState(false);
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
    <>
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
          <button
            className="calendar-link"
            aria-haspopup="dialog"
            onClick={() => setOpen(true)}
          >
            签到日历 <ChevronRight size={14} />
          </button>
        </div>
        {days.isError ? (
          <button
            className="pill"
            disabled={days.isFetching}
            onClick={() => days.refetch()}
          >
            重新加载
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
      {open && <SignCalendar close={() => setOpen(false)} />}
    </>
  );
}

export function Profile({ settings = false }: { settings?: boolean }) {
  const signed = useSession((s) => s.signed),
    go = useNavigate();
  const [params] = useSearchParams();
  // 分区链接可直接收藏，旧版 /profile#orders 仍默认进入到店券。
  const sections = [
    { key: "orders", label: "到店券", icon: Ticket },
    { key: "delivery", label: "外卖订单", icon: Bike },
    { key: "coupons", label: "外卖券", icon: Tag },
    { key: "library", label: "收藏与足迹", icon: Bookmark },
    { key: "posts", label: "我的笔记", icon: Notebook },
    { key: "merchant", label: "商家服务", icon: Store },
  ];
  const active =
    sections.find((item) => item.key === params.get("tab"))?.key ?? "orders";
  const q = usePosts(true, signed && !settings && active === "posts");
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
    queryFn: () =>
      request<{ id: number; name: string }[]>("/user/takeout/shops"),
    enabled:
      signed && !settings && active === "delivery" && !!me.data?.takeoutOrders,
  });
  const selectedShop =
    merchants.data?.find((s) => s.id === orderShop) ?? merchants.data?.[0];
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
    <h1 className="row identity">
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
      <div className="account-settings">
        <Back />
        <h1>账户设置</h1>
        <div className="account-columns">
          {me.data ? (
            <ProfileEditor key={me.data.id} user={me.data} />
          ) : me.isError ? (
            <LoadError message="个人资料加载失败。" q={me} />
          ) : (
            <p role="status">正在加载个人资料…</p>
          )}
          <div className="account-security">
            <h2>账号安全</h2>
            <Link
              className="row password-link"
              to="/login"
              state={{ resetPassword: true }}
            >
              <KeyRound size={18} />
              设置或重置密码
              <ChevronRight size={18} />
            </Link>
            <button
              className="row sign-out"
              disabled={logout.isPending}
              onClick={() => logout.mutate()}
            >
              <LogOut size={18} />
              退出登录
            </button>
          </div>
        </div>
      </div>
    );
  return (
    <>
      <div className="profile-head">
        <div className="between">
          {identity}
          <Link className="row" to="/settings">
            <Settings size={18} />
            账户设置
          </Link>
        </div>
        {signed && <DailySign />}
      </div>
      <nav className="profile-links" aria-label="个人中心">
        {sections.map(({ key, label, icon: Icon }) => (
          <Link
            key={key}
            to={"?tab=" + key}
            preventScrollReset
            aria-current={active === key ? "page" : undefined}
          >
            <Icon size={20} aria-hidden />
            {label}
          </Link>
        ))}
      </nav>
      {active === "library" && <ShopLibrary />}
      {active === "merchant" && (
        <>
          <section className="flex flex-col items-start gap-3">
            <h2>开店与经营</h2>
            <p className="muted">在商家中心注册或登录，查看开店进度、维护店铺和申请外卖服务。</p>
            <MerchantRegistration />
          </section>
          {/* 仅有历史记录的顾客显示旧店管理和外卖申请。 */}
          <MerchantShopList />
          <MyApplications />
        </>
      )}
      {/* 门店列表和个人资料分别重试，列表为空时不展示无效下拉框。 */}
      {me.isError && <LoadError message="个人资料加载失败。" q={me} />}
      {active === "delivery" && me.isPending && (
        <p role="status">正在读取外卖权限…</p>
      )}
      {active === "delivery" && me.data && !me.data.takeoutOrders && (
        <p className="life-empty">当前账号暂无可查询的外卖订单</p>
      )}
      {active === "delivery" && me.data?.takeoutOrders && (
        <section aria-labelledby="takeout-title">
          <h2 id="takeout-title">我的外卖订单</h2>
          {merchants.isPending ? (
            <p className="life-loading" role="status">
              正在加载门店…
            </p>
          ) : merchants.isError || !selectedShop ? (
            <div
              className={merchants.isError ? "life-error" : "life-empty"}
              role={merchants.isError ? "alert" : "status"}
            >
              {merchants.isError ? "门店加载失败" : "暂无可查询订单的门店"}{" "}
              <button
                className="life-action"
                disabled={merchants.isFetching}
                onClick={() => merchants.refetch()}
              >
                {merchants.isFetching ? "正在加载…" : "重新加载"}
              </button>
            </div>
          ) : (
            <div className="order-shops">
              <select
                aria-label="外卖订单门店"
                value={selectedShop.id}
                disabled={orders.isPending}
                onChange={(event) => setOrderShop(Number(event.target.value))}
              >
                {merchants.data.map((shop) => (
                  <option key={shop.id} value={shop.id}>
                    {shop.name}
                  </option>
                ))}
              </select>
              <button
                className="primary"
                disabled={orders.isPending}
                onClick={() => orders.mutate()}
              >
                {orders.isPending ? "正在打开…" : "查看订单"}
              </button>
            </div>
          )}
        </section>
      )}
      {active === "coupons" && <DeliveryCoupons />}
      {active === "orders" && <MyOrders />}
      {active === "posts" && (
        <section>
          <h2>我的笔记</h2>
          <Status q={q} empty={!q.items.length ? "还没有发布笔记" : ""}>
            <Posts mine items={q.items} />
          </Status>
          <More q={q} />
        </section>
      )}
    </>
  );
}
