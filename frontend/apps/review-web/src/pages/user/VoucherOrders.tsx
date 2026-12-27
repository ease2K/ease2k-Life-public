import { useEffect, useRef, useState } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { useSearchParams } from "react-router-dom";
import { client, request, useShop } from "../../api";
import { Status } from "../../components/common/ui";

// 订单号可能超过 JS 安全整数范围，始终保留字符串。
type Order = {
  id: string;
  title?: string;
  shopId?: number;
  payAmount?: number;
  actualAmount?: number;
  status: number;
  createTime: string;
  payTime?: string;
  useTime?: string;
  expireTime?: string;
  refundTime?: string;
  payDeadline?: string;
  secondsLeft?: number;
  refundReason?: string;
  cancelReason?: string;
};
const labels = [
  "全部",
  "待支付",
  "待核销",
  "已核销",
  "已取消",
  "退款中",
  "已退款",
];
const money = (n?: number) => (n == null ? "—" : "¥" + (n / 100).toFixed(2));
const clock = (s: number) =>
  [Math.floor(s / 60), s % 60].map((n) => String(n).padStart(2, "0")).join(":");

function Detail({ id, close }: { id: string; close: () => void }) {
  const modal = useRef<HTMLDialogElement>(null);
  const [now, tick] = useState(Date.now);
  const [confirm, setConfirm] = useState<"pay" | "refund" | "cancel">();
  const [notice, setNotice] = useState("");
  const [ticket, setTicket] = useState<{ code: string; end: number }>();
  const path = "/voucher-order/" + id;
  const q = useQuery({
    queryKey: ["voucher-orders", "detail", id],
    queryFn: () => request<Order>(path + "/detail"),
    staleTime: 0,
    refetchOnWindowFocus: true,
    refetchInterval: ({ state }) =>
      state.data?.status === 5 || (ticket && state.data?.status === 2)
        ? 4000
        : false,
  });
  useEffect(() => {
    modal.current?.showModal();
    const timer = setInterval(() => tick(Date.now()), 1000);
    return () => clearInterval(timer);
  }, []);
  const action = useMutation({
    mutationFn: (key: string) =>
      request<{ code: string; seconds: number } | undefined>(
        path + "/" + key,
        undefined,
        "POST",
      ),
    onMutate: () => {
      setNotice("");
    },
    onSuccess: (data, key) => {
      setConfirm(undefined);
      if (key === "code" && data)
        setTicket({ code: data.code, end: Date.now() + data.seconds * 1000 });
      else {
        setTicket(undefined);
        setNotice(
          key === "pay"
            ? "模拟支付成功"
            : key === "refund"
              ? "已申请全额退款"
              : "订单已取消",
        );
      }
    },
    onSettled: () => client.invalidateQueries({ queryKey: ["voucher-orders"] }),
  });
  const o = q.data;
  const shop = useShop(o?.shopId ?? 0);
  // 使用服务器返回的剩余秒数，不依赖设备所在时区，最终由后端校验截止时间。
  const left = Math.max(
    0,
    (o?.secondsLeft ?? 0) -
      Math.max(0, Math.floor((now - q.dataUpdatedAt) / 1000)),
  );
  // 超时后只读回查，避免本地直接推断已取消，也不重复发送支付请求。
  const expired = o?.status === 1 && !!o.payDeadline && !left;
  const { refetch } = q;
  useEffect(() => {
    if (!expired) return;
    const timer = setTimeout(() => void refetch(), 1500);
    return () => clearTimeout(timer);
  }, [expired, refetch]);
  const ttl = Math.max(0, Math.ceil(((ticket?.end ?? 0) - now) / 1000));
  const busy = action.isPending || q.isFetching;
  return (
    <dialog
      ref={modal}
      className="report-dialog"
      aria-label="到店券订单详情"
      onClose={close}
    >
      <div className="grid gap-3">
        <div className="between">
          <h2>订单详情</h2>
          <button onClick={close}>关闭</button>
        </div>
        {action.error && (
          <p className="life-error" role="alert">
            {action.error.message}
          </p>
        )}
        {notice && (
          <p className="life-success" role="status">
            {notice}
          </p>
        )}
        <Status q={q} errorMessage="到店券订单详情加载失败。">
          {o && (
            <>
              <strong>
                {o.title} · {labels[o.status]}
              </strong>
              <p className="muted break-all">
                订单号 {id} ·{" "}
                {shop.data?.name ||
                  (o.shopId ? "门店 " + o.shopId : "门店信息暂缺")}
              </p>
              <p className="price">
                {money(o.payAmount)} <small>抵 {money(o.actualAmount)}</small>
              </p>
              <div className="text-sm grid gap-1">
                <p>下单　{o.createTime}</p>
                {o.payTime && <p>支付　{o.payTime}</p>}
                {o.expireTime && <p>到期　{o.expireTime}</p>}
                {o.useTime && <p>核销　{o.useTime}</p>}
                {o.refundTime && <p>退款　{o.refundTime}</p>}
                <p>{o.cancelReason || o.refundReason}</p>
              </div>
              {o.status === 5 && (
                <p role="status">已提交退款，正在等待处理结果…</p>
              )}
              {expired && (
                <button
                  className="link"
                  disabled={busy}
                  onClick={() => void refetch()}
                >
                  支付已超时，刷新订单状态
                </button>
              )}
              {!o.payDeadline ? (
                <p className="muted">
                  历史订单仅供查询，金额按迁移时券面展示。
                </p>
              ) : confirm &&
                ((confirm === "refund" && o.status === 2) ||
                  (confirm !== "refund" && o.status === 1 && !expired)) ? (
                <>
                  <p>
                    {confirm === "pay"
                      ? "确认模拟支付 " +
                        money(o.payAmount) +
                        "？不会实际扣款。"
                      : confirm === "refund"
                        ? "确认全额退款？退款后无法再次购买。"
                        : "确认取消订单？取消后无法再次购买。"}
                  </p>
                  <div className="between">
                    <button
                      disabled={busy}
                      onClick={() => setConfirm(undefined)}
                    >
                      返回
                    </button>
                    <button
                      className="primary"
                      disabled={busy || (confirm === "pay" && !left)}
                      onClick={() => action.mutate(confirm)}
                    >
                      确认
                      {confirm === "pay"
                        ? "支付"
                        : confirm === "refund"
                          ? "退款"
                          : "取消"}
                    </button>
                  </div>
                </>
              ) : o.status === 1 ? (
                <>
                  <p className="tabular-nums">
                    {left
                      ? "剩余支付时间 " + clock(left)
                      : "支付已超时，等待系统关闭"}
                  </p>
                  <div className="between">
                    <button
                      disabled={busy}
                      onClick={() => setConfirm("cancel")}
                    >
                      取消订单
                    </button>
                    <button
                      className="primary"
                      disabled={busy || !left}
                      onClick={() => setConfirm("pay")}
                    >
                      模拟支付
                    </button>
                  </div>
                </>
              ) : o.status === 2 ? (
                <>
                  {ticket && (
                    <div className="text-center">
                      <strong className="voucher-code">
                        {ttl
                          ? ticket.code.replace(/^(\d{5})/, "$1 ")
                          : "核销码已失效"}
                      </strong>
                      {!!ttl && (
                        <p className="muted">仅向本店员工出示 · {clock(ttl)}</p>
                      )}
                    </div>
                  )}
                  <div className="between">
                    <button
                      disabled={busy}
                      onClick={() => setConfirm("refund")}
                    >
                      申请退款
                    </button>
                    <button
                      className="primary"
                      disabled={busy}
                      onClick={() => action.mutate("code")}
                    >
                      {ticket ? "刷新" : "查看"}核销码
                    </button>
                  </div>
                </>
              ) : null}
            </>
          )}
        </Status>
      </div>
    </dialog>
  );
}

export function MyOrders() {
  const [params, update] = useSearchParams();
  // 订单号只接受十进制字符串，避免长整型丢失精度或拼入其他路径。
  const raw = params.get("order") ?? "";
  const id = /^\d{1,20}$/.test(raw) ? raw : "";
  const page = /^[1-9]\d{0,5}$/.test(params.get("page") ?? "")
    ? Number(params.get("page"))
    : 1;
  const state = [1, 2, 3, -1].includes(Number(params.get("state")))
    ? Number(params.get("state"))
    : 0;
  function change(next: number, filter: number, order = "") {
    const query = new URLSearchParams({ tab: "orders" });
    if (next > 1) query.set("page", String(next));
    if (filter) query.set("state", String(filter));
    if (order) query.set("order", order);
    update(query, { replace: !!id, preventScrollReset: true });
  }
  const q = useQuery({
    queryKey: ["voucher-orders", state, page],
    queryFn: () =>
      request<Order[]>("/voucher-order/mine", { current: page, state }),
    staleTime: 0,
    refetchOnWindowFocus: true,
    refetchInterval: ({ state }) =>
      state.data?.some((o) => o.status === 5) ? 5000 : false,
  });
  useEffect(() => {
    if (location.hash === "#orders")
      document.getElementById("orders")?.scrollIntoView();
  }, []);
  return (
    <section id="orders">
      <h2>我的到店券订单</h2>
      <div className="voucher-tabs flex flex-wrap gap-2 my-3">
        {[0, 1, 2, 3, -1].map((n) => (
          <button
            key={n}
            aria-pressed={state === n}
            className={state === n ? "primary" : "pill"}
            onClick={() => {
              change(1, n);
            }}
          >
            {labels[n] ?? "取消与退款"}
          </button>
        ))}
      </div>
      <Status
        q={q}
        errorMessage="到店券订单加载失败。"
        empty={!q.data?.length ? "暂无到店券订单" : ""}
      >
        {q.data?.map((o) => (
          <article className="coupon" key={o.id}>
            <div className="between">
              <h3>{o.title || "优惠券"}</h3>
              <span>{labels[o.status]}</span>
            </div>
            <p className="muted break-all">订单号 {o.id}</p>
            <p className="muted">{o.createTime}</p>
            <div className="between mt-3">
              <strong>{money(o.payAmount)}</strong>
              <button
                className="pill"
                onClick={() => change(page, state, o.id)}
              >
                订单详情
              </button>
            </div>
          </article>
        ))}
      </Status>
      <div className="row mt-3">
        {page > 1 && (
          <button className="pill" onClick={() => change(page - 1, state)}>
            上一页
          </button>
        )}
        {q.data?.length === 10 && (
          <button className="pill" onClick={() => change(page + 1, state)}>
            下一页
          </button>
        )}
      </div>
      {id && <Detail key={id} id={id} close={() => change(page, state)} />}
    </section>
  );
}
