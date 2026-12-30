import { useState } from "react";
import { Link } from "react-router-dom";
import { useMutation, useQuery } from "@tanstack/react-query";
import { client, notify, request, useSession } from "../../api";
import { LoadError } from "../common/ui";

const path = "/merchant-applications";
const states = { PENDING: "待审核", REJECTED: "已驳回", APPROVED: "已通过", CLOSED: "该店已由其他渠道开通" };
type Entry = {
  id: number; shopId: number; shopName: string; state: keyof typeof states;
  note?: string; username?: string; createdAt: string;
};

// 管理页按需读取单店进度，历史列表按页加载，不缓存联系方式。
function useApplications(open: boolean, page: number, shop?: number) {
  return useQuery({
    queryKey: [path, shop, page], enabled: open, staleTime: 0, gcTime: 0,
    queryFn: ({ signal }) => request<{ total: number; records: Entry[]; registered: boolean }>(
      path, { shop, page, pageSize: shop ? 1 : 5 }, "GET", undefined, signal,
    ),
  });
}

function Progress({ row }: { row: Entry }) {
  return <div className="my-3 break-words">
    <div className="between flex-wrap gap-2">
      <strong>{states[row.state]}</strong>
      <span className="muted text-sm">{row.createdAt.replace("T", " ").slice(0, 16)} 提交</span>
    </div>
    {row.note && <p className="mt-2 whitespace-pre-wrap">审核意见 · {row.note}</p>}
    {row.username && <p>店长账号 {row.username}，请联系平台领取初始密码。</p>}
  </div>;
}

export function ApplyForTakeout({ shop }: { shop: number }) {
  const signed = useSession((s) => s.signed);
  const [open, setOpen] = useState(false);
  const mine = useApplications(open && signed, 1, shop);
  const last = mine.data?.records[0];
  const action = useMutation({
    mutationFn: (data: FormData) => request(path + "/" + shop, undefined, "POST", {
      contact: String(data.get("contact")).trim(), phone: String(data.get("phone")).trim(),
      statement: String(data.get("statement")).trim(),
    }),
    onSuccess: async () => {
      notify("已提交申请，可在「我的」查看进度");
      await client.invalidateQueries({ queryKey: [path] });
    },
    onError: (error) => notify(error.message),
  });
  return <details onToggle={(event) => setOpen(event.currentTarget.open)}>
    <summary>查看或申请外卖服务</summary>
    {!signed ? <Link className="link inline-block mt-3" to="/login" state={{ from: "/merchant/shops" }}>登录后申请</Link>
      : mine.isError ? <LoadError message="申请进度加载失败" q={mine} />
      : mine.isPending ? <p role="status">正在查询申请进度…</p>
      : <>
        {last && <Progress row={last} />}
        {mine.data.registered ? <p className="muted">该店已有外卖账号，如需恢复服务请联系平台。</p>
          : (!last || last.state === "REJECTED") && (
            <form className="form" style={{ margin: "16px 0" }} onSubmit={(event) => {
              event.preventDefault();
              if (!action.isPending) action.mutate(new FormData(event.currentTarget));
            }}>
              <label>联系人<input name="contact" autoComplete="name" required maxLength={40} /></label>
              <label>联系手机<input name="phone" type="tel" autoComplete="tel" required
                maxLength={11} pattern="1[3-9][0-9]{9}" placeholder="11 位手机号" /></label>
              <label>经营说明<textarea name="statement" required maxLength={300} rows={3}
                placeholder="请说明你与本店的经营关系，勿填写证件号码或密码" /></label>
              <p className="muted text-sm">联系方式仅供平台审核使用。请确认店名、地址无误后提交。</p>
              <button className="primary" disabled={action.isPending}>
                {action.isPending ? "正在提交…" : last ? "重新申请" : "提交外卖申请"}
              </button>
            </form>
          )}
      </>}
  </details>;
}

export function MyApplications() {
  const [open, setOpen] = useState(false);
  const [page, setPage] = useState(1);
  // 兼容旧申请人未绑定门店的情况，空记录不占用新商家的入口。
  const mine = useApplications(true, page);
  if (!mine.isError && !mine.data?.total && !open) return null;
  return <section>
    <button className="between w-full" aria-expanded={open} onClick={() => setOpen(!open)}>
      <strong>历史外卖申请</strong><span className="link">{open ? "收起" : "查看进度"}</span>
    </button>
    {open && (mine.isError ? <LoadError message="申请记录加载失败" q={mine} />
      : mine.isPending ? <p role="status">正在加载…</p>
      : <>
        {!mine.data.total && <p className="muted mt-3">暂无申请。</p>}
        {mine.data.records.map((row) => <article key={row.id} className="related">
          <Link className="link" to={"/shops/" + row.shopId}>{row.shopName}</Link>
          <Progress row={row} />
        </article>)}
        {mine.data.total > 5 && <div className="between">
          <button disabled={page === 1} onClick={() => setPage(page - 1)}>上一页</button>
          <span>第 {page} 页</span>
          <button disabled={page * 5 >= mine.data.total} onClick={() => setPage(page + 1)}>下一页</button>
        </div>}
      </>)}
  </section>;
}
