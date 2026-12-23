import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import type { ReviewPage } from "@life/shared-types";
import { request } from "../../api";
import { LoadError } from "../common/ui";

// 单列外卖评分，避免与原有探店评分混算。组件以门店编号为 key，换店重置页码。
export function OrderReviews({ shop }: { shop: number }) {
  const [page, setPage] = useState(1);
  const q = useQuery({
    queryKey: ["order-reviews", shop, page],
    queryFn: ({ signal }) =>
      request<ReviewPage>(`/shop/${shop}/order-reviews`, { page }, "GET", undefined, signal),
    staleTime: 0,
    refetchOnWindowFocus: true,
  });
  return (
    <section className="order-reviews" aria-label="外卖已购评价">
      <div className="between">
        <h2>外卖已购评价</h2>
        {!!q.data?.total && <strong>★ {q.data.average.toFixed(1)} · {q.data.total} 条</strong>}
      </div>
      {q.isPending ? <p role="status">正在读取评价…</p>
        : q.isError ? <LoadError message="订单评价加载失败。" q={q} />
        : !q.data.total ? <p className="muted">暂无外卖评价，完成订单后可在订单详情中评价。</p>
        : <>
          {q.data.records.map((review, index) => (
            <article key={index}>
              <div className="between">
                <strong aria-label={review.rating + " 星"}>{"★".repeat(review.rating)} · 已购</strong>
                <time className="muted">{review.createdAt}</time>
              </div>
              <p>{review.content}</p>
              {review.reply && (
                <blockquote>
                  <strong>商家回复</strong> <time className="muted">{review.repliedAt}</time>
                  <p>{review.reply}</p>
                </blockquote>
              )}
            </article>
          ))}
          {q.data.total > 5 && <nav className="between" aria-label="评价翻页">
            <button disabled={page === 1} onClick={() => setPage(page - 1)}>上一页</button>
            <span>{page} / {Math.ceil(q.data.total / 5)}</span>
            <button disabled={page * 5 >= q.data.total} onClick={() => setPage(page + 1)}>下一页</button>
          </nav>}
        </>}
    </section>
  );
}
