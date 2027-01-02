import { ReportButton } from "../../components/blog/ReportButton";
import { Comments } from "../../components/blog/Comments";
import { Link, useParams } from "react-router-dom";
import { useQuery } from "@tanstack/react-query";
import { UserRound } from "lucide-react";
import { useShop, type Post, photos, request } from "../../api";
import {
  FollowButton,
  Author,
  Like,
  Back,
  Photo,
  LoadError,
  Status,
  ShopCard,
} from "../../components/common/ui";
import { Gallery } from "../../components/common/Gallery";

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
        <p className="life-loading" role="status">
          正在加载…
        </p>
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
                <ReportButton key={`report-${id}`} blog={id} author={p.userId} />
                <LikeRanking id={id} />
                {shop.data && (
                  <div className="related">
                    <ShopCard shop={shop.data} />
                  </div>
                )}
                <Comments key={`comments-${id}`} blog={id} />
              </article>
            </div>
          )}
        </Status>
      )}
    </div>
  );
}
