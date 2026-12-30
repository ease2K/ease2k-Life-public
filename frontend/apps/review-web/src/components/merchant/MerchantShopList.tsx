import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router-dom";
import { request } from "../../api";
import { ApplyForTakeout } from "./Onboarding";
import { Status } from "../common/ui";

export const root = "/merchant/shops";
type Shop = {
  id: number;
  name: string;
  city?: string;
  area?: string;
  address: string;
  state: 0 | 2 | 3;
  reason?: string;
};

// 个人中心和管理页共用查询，申请编号不能用于跳转公开详情。
export function MerchantShopList({ onEdit }: { onEdit?: (id: number) => void }) {
  const list = useQuery({
    queryKey: [root],
    staleTime: 0,
    refetchOnWindowFocus: true,
    queryFn: ({ signal }) => request<Shop[]>(root, undefined, "GET", undefined, signal),
  });
  // 顾客端仅展示历史归属，全部新申请由商家账号提交。
  if (!onEdit && !list.isError && !list.data?.length) return null;
  return (
    <Status
      q={list}
      empty={list.data?.length ? "" : "还没有店铺或申请记录"}
    >
      <div className="stack">
        {!onEdit && <div className="row between flex-wrap">
          <h2>顾客账号关联的店铺</h2>
          <Link className="button" to="/merchant/shops">管理已有店铺</Link>
        </div>}
        {list.data?.map((shop) => (
          <article className="panel" key={shop.state + "-" + shop.id}>
            <div className="row between flex-wrap">
              <div>
                <h3>{shop.name}</h3>
                <strong>{shop.state === 2 ? "待审核" : shop.state === 3 ? "已驳回" : "已通过"}</strong>
                {shop.reason && <p>{shop.reason}</p>}
                <p className="muted">
                  {shop.city} {shop.area} · {shop.address}
                </p>
              </div>
              {shop.state === 0 && <div className="row">
                {onEdit && <button onClick={() => onEdit(shop.id)}>
                  维护资料
                </button>}
                <Link className="button" to={`/shops/${shop.id}`}>
                  查看店铺
                </Link>
              </div>}
            </div>
            {onEdit && shop.state === 0 && <ApplyForTakeout shop={shop.id} />}
          </article>
        ))}
      </div>
    </Status>
  );
}
