import { ApplyForTakeout } from "./Onboarding";
import { ShopActions } from "./ShopLibrary";
import { OrderReviews } from "./OrderReviews";
import { DeliveryCoupons } from "./DeliveryCoupons";
import { Comments } from "./Comments";
import { Visitors } from "./Visitors";
import { useEffect, useRef, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { useMutation, useQuery } from "@tanstack/react-query";
import {
  UserRound,
  ChevronLeft,
  ChevronRight,
  Clock,
  MapPin,
  X,
  Ticket,
  Copy,
  ShoppingBag,
} from "lucide-react";
import {
  client,
  openTakeout,
  useShop,
  type Post,
  useSession,
  photos,
  notify,
  request,
  type Voucher,
} from "./api";
import {
  FollowButton,
  Author,
  Like,
  Back,
  Photo,
  Rating,
  LoadError,
  Status,
  ShopCard,
} from "./ui";

function Gallery({
  images,
  title,
  grid = false,
}: {
  images: string;
  title: string;
  grid?: boolean;
}) {
  const list = photos(images),
    [index, set] = useState(0);
  const dialog = useRef<HTMLDialogElement>(null),
    start = useRef(0);
  const move = (n: number) => set((i) => (i + n + list.length) % list.length);
  // 内联轮播与大图预览共用当前位置，原生对话框支持 Esc 和焦点恢复。
  const controls = list.length > 1 && (
    <>
      <button aria-label="上一张" className="prev" onClick={() => move(-1)}>
        <ChevronLeft />
      </button>
      <button aria-label="下一张" className="next" onClick={() => move(1)}>
        <ChevronRight />
      </button>
      <span className="count">
        {index + 1} / {list.length}
      </span>
    </>
  );
  const touch = {
    onTouchStart: (e: React.TouchEvent) =>
      (start.current = e.touches[0].clientX),
    onTouchEnd: (e: React.TouchEvent) => {
      const dx = start.current - e.changedTouches[0].clientX;
      if (Math.abs(dx) > 50 && list.length > 1) move(Math.sign(dx));
    },
  };
  return (
    <>
      <div
        {...touch}
        className={
          "gallery " + (grid ? "mosaic " : "") + "n" + Math.min(5, list.length)
        }
      >
        <button className="hero" onClick={() => dialog.current?.showModal()}>
          <Photo src={list[index]} alt={title} />
        </button>
        {grid &&
          list.slice(1, 5).map((_, i) => {
            const pos = (index + i + 1) % list.length;
            return (
              <button
                key={i}
                className="mini"
                onClick={() => {
                  set(pos);
                  dialog.current?.showModal();
                }}
              >
                <Photo src={list[pos]} alt={"查看第" + (pos + 1) + "张"} />
              </button>
            );
          })}
        {controls}
      </div>
      <dialog
        ref={dialog}
        {...touch}
        aria-label="图片预览"
        onKeyDown={(e) => {
          if (list.length > 1 && ["ArrowLeft", "ArrowRight"].includes(e.key))
            move(e.key === "ArrowLeft" ? -1 : 1);
        }}
      >
        <Photo src={list[index]} alt={title} />
        {controls}
        <button
          className="close"
          aria-label="关闭"
          onClick={() => dialog.current?.close()}
        >
          <X />
        </button>
      </dialog>
    </>
  );
}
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
        ? "抢购成功，可在我的优惠券订单中查看"
        : result.data?.message || "抢购失败",
    );
    void client.invalidateQueries({ queryKey: ["offers", shop] });
    void client.invalidateQueries({ queryKey: ["voucher-orders"] });
  }, [id, state, result.data?.message, shop]);

  if (v.purchased || state === "SUCCESS")
    return (
      <Link className="link inline-block mt-3" to="/profile#orders">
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
      <Status q={q} empty={!q.data?.length ? "暂无其他优惠券" : ""}>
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
            {v.type === 1 ? (
              <Seckill v={v} now={now} shop={id} />
            ) : (
              <p className="muted mt-3">线上购买暂未开放</p>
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
              <Gallery grid images={s.images} title={s.name} />
              <section className="split">
                <div>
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
                  {!s.services?.some((service) => service.type === "TAKEOUT" && service.enabled) &&
                    <ApplyForTakeout key={s.id} shop={s.id} />}
                </div>
                <Offers id={id} />
              </section>
              {s.services?.some((service) => service.type === "TAKEOUT" && service.enabled) &&
                <OrderReviews key={s.id} shop={s.id} />}
            </>
          )}
        </Status>
      ) : (
        <p>商户地址无效</p>
      )}
    </div>
  );
}
// 服务端已按首次有效点赞时间排序，取消后由下一位递补。
function LikeRanking({ id }: { id: number }) {
  const q = useQuery({
    queryKey: ["/blog/likes", id],
    queryFn: ({ signal }) =>
      request<{ id: number; nickName: string; icon?: string }[]>(
        "/blog/likes/" + id,
        undefined,
        "GET",
        undefined,
        signal,
      ),
    staleTime: 0,
  });
  return (
    <section className="likeRanking" aria-label="点赞榜">
      <h2>最早点赞</h2>
      {q.isPending ? (
        <p className="life-loading" role="status">正在加载…</p>
      ) : q.isError ? (
        <LoadError message="点赞榜加载失败。" q={q} />
      ) : !q.data.length ? (
        <p className="muted">暂无点赞记录</p>
      ) : (
        <ol>
          {q.data.map((user, i) => (
            <li key={user.id}>
              <Link to={"/users/" + user.id}>
                <span className="muted">{i + 1}</span>
                {user.icon ? (
                  <Photo className="avatar" src={photos(user.icon)[0]} />
                ) : (
                  <UserRound size={18} />
                )}
                <span className="truncate">{user.nickName || "探店用户"}</span>
              </Link>
            </li>
          ))}
        </ol>
      )}
    </section>
  );
}

export function PostDetail() {
  const id = Number(useParams().id);
  // 单篇链接不依赖列表页码，直接打开或刷新均可查看。
  const valid = Number.isSafeInteger(id) && id > 0;
  const q = useQuery({
    queryKey: ["/blog", id],
    queryFn: ({ signal }) =>
      request<Post>("/blog/" + id, undefined, "GET", undefined, signal),
    enabled: valid,
    staleTime: 0,
  });
  const p = q.data;
  const shop = useShop(p?.shopId || 0);
  return (
    <div className="detail">
      <Back />
      {!valid ? (
        <p>笔记地址无效</p>
      ) : q.isError ? (
        <LoadError message={q.error.message} q={q} />
      ) : (
        <Status q={q}>
          {p && (
            <div className="split reading">
              <Gallery images={p.images} title={p.title} />
              <article>
                <div className="between">
                  <Author post={p} />
                  <FollowButton id={p.userId} />
                  <Like post={p} />
                </div>
                <h1 className="my-5">{p.title}</h1>
                <p className="whitespace-pre-line leading-8">
                  {p.content.replace(/<br\s*\/?>/gi, "\n")}
                </p>
                <LikeRanking id={id} />
                {shop.data && (
                  <div className="related">
                    <ShopCard shop={shop.data} />
                  </div>
                )}
                <Comments key={id} blog={id} />
              </article>
            </div>
          )}
        </Status>
      )}
    </div>
  );
}
