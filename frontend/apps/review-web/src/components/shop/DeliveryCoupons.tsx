import { Status } from "../common/ui";
import { couponPaths } from "@life/shared-api";
import type { DeliveryCoupon } from "@life/shared-types";
import { yuanFromFen } from "@life/shared-utils";
import { useMutation, useQuery } from "@tanstack/react-query";
import { Link } from "react-router-dom";
import { client, notify, openTakeout, request, useSession } from "../../api";

const labels = {
  NEW: "免费领取", AVAILABLE: "可使用", RETURNED: "已退回，可使用",
  USED: "已核销", LOCKED: "订单待支付", EXPIRED: "已过期", DISABLED: "门店暂停服务",
};
type Coupon = DeliveryCoupon & {
  shopId: number; name: string; expires: string; state: keyof typeof labels;
};

// 暂停或停止发放后，已领券仍显示原活动名称与有效期。
export function DeliveryCoupons({ shop }: { shop?: number }) {
  const signed = useSession((s) => s.signed);
  const offers = useQuery({
    queryKey: ["delivery-coupons", shop, signed],
    queryFn: () => request<Coupon[]>(couponPaths.offers(shop)),
    staleTime: 0, refetchOnWindowFocus: true,
  });
  const action = useMutation({
    mutationFn: async (coupon: Coupon) => {
      if (coupon.state !== "NEW") return openTakeout(coupon.shopId);
      await request(couponPaths.claim(coupon.id), undefined, "POST");
      notify("领取成功，点餐时可在结算页选券");
    },
    onError: (error) => notify(error.message),
    onSettled: () => client.invalidateQueries({ queryKey: ["delivery-coupons"] }),
  });
  // 商户页只省略已确认无券的区域，个人中心始终保留标题和查询结果。
  if (shop && offers.isSuccess && !offers.data?.length) return null;
  return (
    <section>
      {!shop && <h2>我的外卖券</h2>}
      <Status
        q={offers}
        errorMessage="外卖券加载失败。"
        empty={!offers.data?.length ? "暂无外卖券" : ""}
      >
        {offers.data?.map((c) => (
          <article className="coupon" key={c.id}>
            <div className="between">
              <h3>{shop ? c.title || "本店外卖券" : [c.name, c.title].filter(Boolean).join(" · ")}</h3>
              {c.state !== "NEW" && <span>{labels[c.state]}</span>}
            </div>
            <div className="price">满 ¥{yuanFromFen(c.minimum)} 减 ¥{yuanFromFen(c.discount)}</div>
            <p className="muted">仅抵本店商品，每人限领一张，每单限用一张</p>
            <p className="muted">{c.expires} 前有效（北京时间）</p>
            {!signed ? (
              <Link className="primary inline-block mt-3" to="/login" state={{ from: "/shops/" + shop }}>登录领取</Link>
            ) : ["NEW", "AVAILABLE", "RETURNED"].includes(c.state) && (
              <button className="primary mt-3" disabled={action.isPending} onClick={() => action.mutate(c)}>
                {action.isPending && action.variables.id === c.id
                  ? action.variables.state === "NEW" ? "正在领取…" : "正在打开…"
                  : c.state === "NEW" ? "免费领取" : "去点餐"}
              </button>
            )}
          </article>
        ))}
      </Status>
    </section>
  );
}
