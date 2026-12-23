import { MyApplications } from "../../components/merchant/Onboarding";
import { ShopLibrary } from "../../components/shop/ShopLibrary";
import { DeliveryCoupons } from "../../components/shop/DeliveryCoupons";
import { useState } from "react";
import { Link, useNavigate } from "react-router-dom";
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
    queryFn: () =>
      request<{ id: number; name: string }[]>("/user/takeout/shops"),
    enabled: signed && !!me.data?.takeoutOrders,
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
      {signed && <ShopLibrary />}
      {signed && <MyApplications />}
      {/* 门店列表和个人资料分别重试，列表为空时不展示无效下拉框。 */}
      {me.isError && <LoadError message="个人资料加载失败。" q={me} />}
      {me.data?.takeoutOrders && (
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
      <DeliveryCoupons />
      <MyOrders />
      <section>
        <h2>我的笔记</h2>
        <Status q={q} empty={!q.items.length ? "还没有发布笔记" : ""}>
          <Posts mine items={q.items} />
        </Status>
        <More q={q} />
      </section>
    </>
  );
}
