import { ApplyForTakeout } from "../../components/merchant/Onboarding";
import { ShopActions } from "../../components/shop/ShopLibrary";
import { OrderReviews } from "../../components/shop/OrderReviews";
import { DeliveryCoupons } from "../../components/shop/DeliveryCoupons";
import { Visitors } from "../../components/shop/Visitors";
import { useEffect, useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { useMutation, useQuery } from "@tanstack/react-query";
import { Clock, MapPin, Ticket, Copy, ShoppingBag, PenLine } from "lucide-react";
import {
  client,
  openTakeout,
  useShop,
  useSession,
  notify,
  request,
  type Voucher,
} from "../../api";
import { Back, Rating, Status } from "../../components/common/ui";
import { Gallery } from "../../components/common/Gallery";

// 后端 LocalDateTime 不带时区，按杭州当地时间计算，缺少活动数据时不推测库存。
const time = (s?: string) => Date.parse((s || "").replace(" ", "T") + "+08:00");
function deal(v: Voucher, now: number) {
  const begin = time(v.beginTime),
    end = time(v.endTime);
  if (!Number.isFinite(begin + end) || end <= begin) return "活动时间待定";
  if (now >= end) return "已结束";
  if (v.stock === 0) return "已售罄";
  const diff = Math.ceil(((now < begin ? begin : end) - now) / 1000);
  return (
    (now < begin ? "距开始 " : "距结束 ") +
    [Math.floor(diff / 3600), Math.floor(diff / 60) % 60, diff % 60]
      .map((n) => String(n).padStart(2, "0"))
      .join(":")
  );
}
type OrderResult = {
  state: "PENDING" | "SUCCESS" | "FAILED";
  message?: string;
};

// 受理后只查询同一订单，不因网络异常自动重发下单请求。
function Seckill({ v, now, shop }: { v: Voucher; now: number; shop: number }) {
  const signed = useSession((s) => s.signed);
  const refresh = () =>
    client.invalidateQueries({ queryKey: ["offers", shop] });
  const buy = useMutation({
    mutationFn: () =>
      request<string>("/voucher-order/seckill/" + v.id, undefined, "POST"),
    onError: (e) => {
      notify(e.message);
      void refresh();
    },
  });
  const id = buy.data;
  const result = useQuery({
    queryKey: ["order-result", id],
    enabled: signed && !!id,
    queryFn: () => request<OrderResult>("/voucher-order/" + id),
    // 处理中每秒查询一次，累计更新 20 次或请求失败后改为手动查询。
    refetchInterval: ({ state }) =>
      state.status === "success" &&
      state.data?.state === "PENDING" &&
      state.dataUpdateCount < 20
        ? 1000
        : false,
  });
  const state = result.data?.state;
  useEffect(() => {
    if (!id || !state || state === "PENDING") return;
    notify(
      state === "SUCCESS"
        ? "抢购成功，请在 15 分钟内前往我的优惠券订单模拟支付"
        : result.data?.message || "抢购失败",
    );
    void client.invalidateQueries({ queryKey: ["offers", shop] });
    void client.invalidateQueries({ queryKey: ["voucher-orders"] });
  }, [id, state, result.data?.message, shop]);

  if (v.purchased || state === "SUCCESS")
    return (
      <Link className="link inline-block mt-3" to={state === "SUCCESS" && id ? "/profile?order=" + encodeURIComponent(id) : "/profile#orders"}>
        已抢购 · 查看订单
      </Link>
    );
  if (
    id &&
    (result.isError ||
      (state === "PENDING" &&
        (client.getQueryState(["order-result", id])?.dataUpdateCount ?? 0) >=
          20))
  )
    return (
      <button
        className="pill mt-3"
        disabled={result.isFetching}
        onClick={() => result.refetch()}
      >
        结果待确认 · 重新查询
      </button>
    );
  const busy = buy.isPending || (!!id && state !== "FAILED");
  const active =
    now >= time(v.beginTime) && now < time(v.endTime) && (v.stock ?? 0) > 0;
  if (!active && !busy) return null;
  if (!signed)
    return (
      <Link
        className="primary inline-block mt-3"
        to="/login"
        state={{ from: "/shops/" + shop }}
      >
        登录后抢购
      </Link>
    );
  return (
    <button
      className="primary mt-3"
      disabled={busy}
      onClick={() => buy.mutate()}
    >
      {busy ? "抢购中…" : "立即抢购"}
    </button>
  );
}

function BuyVoucher({ v, shop }: { v: Voucher; shop: number }) {
  const signed = useSession((s) => s.signed);
  const go = useNavigate();
  const buy = useMutation({
    mutationFn: () =>
      request<string>("/voucher-order/buy/" + v.id, undefined, "POST"),
    onSuccess: (orderId) => {
      void client.invalidateQueries({ queryKey: ["offers", shop] });
      void client.invalidateQueries({ queryKey: ["voucher-orders"] });
      notify("下单成功，请在 15 分钟内完成模拟支付");
      go("/profile?order=" + encodeURIComponent(orderId));
    },
    onError: (e) => notify(e.message),
  });
  if (v.purchased)
    return (
      <Link className="link" to="/profile#orders">
        已购买 · 查看订单
      </Link>
    );
  if (!signed)
    return (
      <Link
        className="primary inline-block mt-3"
        to="/login"
        state={{ from: "/shops/" + shop }}
      >
        登录后购买
      </Link>
    );
  return (
    <button
      className="primary mt-3"
      disabled={buy.isPending}
      onClick={() => buy.mutate()}
    >
      {buy.isPending ? "下单中…" : "立即购买"}
    </button>
  );
}

function Offers({ id }: { id: number }) {
  const q = useQuery({
    queryKey: ["offers", id],
    staleTime: 0,
    refetchOnWindowFocus: true,
    queryFn: () => request<Voucher[]>("/voucher/list/" + id),
  });
  const [now, tick] = useState(Date.now);
  useEffect(() => {
    if (!q.data?.some((v) => v.type === 1)) return;
    const t = setInterval(() => tick(Date.now()), 1000);
    return () => clearInterval(t);
  }, [q.data]);
  return (
    <aside id="offers">
      <h2 className="row">
        <Ticket />
        店铺优惠
      </h2>
      <DeliveryCoupons shop={id} />
      <Status
        q={q}
        errorMessage="到店券加载失败。"
        empty={!q.data?.length ? "暂无到店券" : ""}
      >
        {q.data?.map((v) => (
          <div className="coupon" key={v.id}>
            <h3>{v.title}</h3>
            <p className="muted">{v.subTitle}</p>
            <div className="price">
              ¥{v.payValue / 100} <small>抵 ¥{v.actualValue / 100}</small>
            </div>
            {v.type === 1 && (
              <p className="tabular-nums">
                {deal(v, now)} {v.stock != null && " · 余 " + v.stock + " 张"}
              </p>
            )}
            {v.rules && (
              <details>
                <summary>使用规则</summary>
                <p className="whitespace-pre-line">
                  {v.rules.replaceAll("\\n", "\n")}
                </p>
              </details>
            )}
            <p className="muted mt-2">
              支付后 {v.validDays} 天有效 · 每人限购一张，取消或退款后不可再购
            </p>
            {!v.tradable && !v.purchased ? (
              <p className="muted mt-3">该店暂未开通到店核销</p>
            ) : v.type === 1 ? (
              <Seckill v={v} now={now} shop={id} />
            ) : (
              <BuyVoucher v={v} shop={id} />
            )}
          </div>
        ))}
      </Status>
    </aside>
  );
}

type TakeoutStatus = "OPEN" | "CLOSED" | "UNKNOWN" | "DISABLED";

// 只为已开通店铺查询营业状态，独立刷新，不受详情缓存时长影响。
function TakeoutButton({ id }: { id: number }) {
  const signed = useSession((s) => s.signed);
  const status = useQuery({
    queryKey: ["takeout-status", id],
    // 公开轮询不携带凭据，避免自动续期登录或因接口暂不可用而注销用户。
    queryFn: async ({ signal }): Promise<TakeoutStatus> => {
      const response = await fetch("/api/shop/" + id + "/takeout/status", {
        credentials: "omit",
        cache: "no-store",
        signal,
      });
      if (!response.ok) return "UNKNOWN";
      const body = await response.json();
      return body.success && ["OPEN", "CLOSED", "DISABLED"].includes(body.data)
        ? body.data
        : "UNKNOWN";
    },
    staleTime: 0,
    gcTime: 0,
    refetchInterval: 15_000,
    refetchOnWindowFocus: "always",
  });
  const enter = useMutation({
    mutationFn: () => openTakeout(id),
    onError: (error) => {
      notify(error.message);
      void status.refetch();
      void client.invalidateQueries({ queryKey: ["shop", id] });
    },
  });
  if (status.data === "DISABLED") return null;
  if (status.isPending)
    return <span className="muted text-sm">正在查询营业状态…</span>;
  // 刷新失败时不继续使用上一次的营业结果，避免显示可点击的旧入口。
  if (status.isError || status.data === "UNKNOWN") {
    return (
      <button
        type="button"
        className="link text-sm"
        disabled={status.isFetching}
        onClick={() => status.refetch()}
      >
        营业状态暂不可用，{status.isFetching ? "正在查询…" : "重试"}
      </button>
    );
  }
  if (status.data === "CLOSED") {
    return (
      <span
        className="row muted rounded-full bg-[var(--soft)] px-4 py-2"
        role="status"
      >
        <Clock size={16} />
        休息中
      </span>
    );
  }
  if (status.data !== "OPEN") return null;
  const label = (
    <>
      <ShoppingBag size={17} />
      在线点餐
    </>
  );
  return signed ? (
    <button
      className="primary row"
      disabled={enter.isPending}
      onClick={() => enter.mutate()}
    >
      {enter.isPending ? "正在进入…" : label}
    </button>
  ) : (
    <Link className="primary row" to="/login" state={{ takeoutShopId: id }}>
      {label}
    </Link>
  );
}

export function ShopDetail() {
  const signed = useSession((state) => state.signed);
  const id = Number(useParams().id),
    q = useShop(id),
    s = q.data;
  return (
    <div className="detail">
      <Back />
      {id > 0 ? (
        <Status q={q} empty={!s ? "未找到这家店" : ""}>
          {s && (
            <>
              <div className="between mb-5 flex-wrap gap-2">
                <h1 className="grow">{s.name}</h1>
                <ShopActions key={s.id} id={s.id} />
                <Link
                  className="row pill"
                  to={signed ? "/publish" : "/login"}
                  state={{ from: "/publish", postShop: { id: s.id, name: s.name } }}
                >
                  <PenLine size={16} aria-hidden="true" />
                  写笔记
                </Link>
                <button
                  className="row shrink-0"
                  onClick={async () => {
                    try {
                      await navigator.clipboard.writeText(location.href);
                      notify("已复制店铺链接");
                    } catch {
                      notify("请从地址栏复制链接");
                    }
                  }}
                >
                  <Copy size={16} />
                  复制链接
                </button>
              </div>
              {/* 桌面并排展示照片与到店操作，手机按相同顺序阅读。 */}
              <section className="shop-summary">
                <Gallery grid images={s.images} title={s.name} />
                <div className="shop-info">
                  <div className="between mb-3 flex-wrap">
                    <h2>到店信息</h2>
                    {s.services?.some(
                      (service) =>
                        service.type === "TAKEOUT" && service.enabled,
                    ) && <TakeoutButton id={s.id} />}
                  </div>
                  <div className="row">
                    <Rating shop={s} />
                    {s.avgPrice && "人均 ¥" + s.avgPrice} {s.area}
                  </div>
                  <Visitors shopId={s.id} />
                  <p className="row my-4">
                    <MapPin />
                    {s.address || "暂无地址"}
                  </p>
                  <p className="row">
                    <Clock />
                    {s.openHours || "营业时间待补充"}
                  </p>
                  {!s.services?.some(
                    (service) => service.type === "TAKEOUT" && service.enabled,
                  ) && <ApplyForTakeout key={s.id} shop={s.id} />}
                </div>
                <Offers id={id} />
              </section>
              {s.services?.some(
                (service) => service.type === "TAKEOUT" && service.enabled,
              ) && <OrderReviews key={s.id} shop={s.id} />}
            </>
          )}
        </Status>
      ) : (
        <p>商户地址无效</p>
      )}
    </div>
  );
}
