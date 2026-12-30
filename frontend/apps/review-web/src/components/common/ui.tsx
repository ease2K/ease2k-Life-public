import { spotlight } from "@life/shared-theme/spotlight";
import { useEffect, useRef, useState, type ReactNode } from "react";
import { Link, useNavigate } from "react-router-dom";
import { ArrowLeft, ImageOff, Star, Heart, UserRound } from "lucide-react";
import { motion } from "motion/react";
import NumberFlow from "@number-flow/react";
import {
  useMutation,
  useQuery,
  type InfiniteData,
} from "@tanstack/react-query";
import {
  client,
  useSession,
  notify,
  photos,
  request,
  type Post,
  type FeedPage,
  type PublicUser,
  type Shop,
  useTypes,
} from "../../api";

export function Back() {
  const go = useNavigate();
  return (
    <button
      className="back"
      onClick={() => (history.state?.idx ? go(-1) : go("/"))}
    >
      <ArrowLeft />
      返回
    </button>
  );
}
// 外链图片失效时保留原卡片尺寸和内容入口。
export function Photo({
  src,
  alt = "",
  className = "",
}: {
  src?: string;
  alt?: string;
  className?: string;
}) {
  const [bad, fail] = useState("");
  return src && src !== bad ? (
    <img
      className={"photo " + className}
      loading="lazy"
      referrerPolicy="no-referrer"
      src={src}
      alt={alt}
      onError={() => fail(src)}
    />
  ) : (
    <span
      role="img"
      className={"missing " + className}
      aria-label={alt || "暂无图片"}
    >
      <ImageOff />
    </span>
  );
}
// 只重试当前区域的读取请求，不自动重复领券、下单等写操作。
export function LoadError({ message, q }: {
  message: string;
  q: { isFetching?: boolean; refetch: () => unknown };
}) {
  return (
    <div className="life-error" role="alert">
      <span className="life-message">{message}</span>
      <button type="button" className="life-action" disabled={q.isFetching} onClick={() => q.refetch()}>
        {q.isFetching ? "正在加载…" : "重新加载"}
      </button>
    </div>
  );
}

export function Status({
  q,
  empty,
  emptyAction,
  errorMessage = "加载失败，请稍后重试。",
  preview = false,
  children,
}: {
  q: {
    isPending: boolean;
    isFetching?: boolean;
    isError: boolean;
    isFetchNextPageError?: boolean;
    refetch: () => unknown;
  };
  empty?: string;
  emptyAction?: ReactNode;
  errorMessage?: string;
  preview?: boolean;
  children?: ReactNode;
}) {
  // 首页推荐保留封面占位，正文和列表不再出现无关的图片骨架。
  if (q.isPending && !preview)
    return <div className="life-loading" role="status">正在加载…</div>;
  if (q.isPending)
    return (
      <div
        role="status"
        aria-label="加载中"
        className="cards picks animate-pulse"
      >
        {[1, 2, 3, 4, 5].map((i) => (
          <div key={i} className="cover" />
        ))}
      </div>
    );
  // 追加页失败由列表底部单独重试，保留已读内容和滚动位置。
  if (q.isError && !q.isFetchNextPageError)
    return <LoadError message={errorMessage} q={q} />;
  return empty ? (
    <div className="life-empty" role="status">
      {empty}
      {emptyAction}
    </div>
  ) : (
    children
  );
}
export function More({
  q,
  auto = true,
}: {
  q: {
    hasNextPage: boolean;
    isFetching: boolean;
    isError: boolean;
    isFetchNextPageError: boolean;
    fetchNextPage: () => unknown;
  };
  auto?: boolean;
}) {
  const ref = useRef<HTMLButtonElement>(null);
  const { isFetching, isError, hasNextPage, fetchNextPage } = q;
  useEffect(() => {
    if (!auto || !ref.current || isFetching || isError || !hasNextPage) return;
    const io = new IntersectionObserver(
      ([entry]) => {
        if (entry.isIntersecting) fetchNextPage();
      },
      { rootMargin: "180px" },
    );
    io.observe(ref.current);
    return () => io.disconnect();
  }, [auto, isFetching, isError, hasNextPage, fetchNextPage]);
  return hasNextPage && (!isError || q.isFetchNextPageError) ? (
    <button
      type="button"
      className="more"
      ref={ref}
      disabled={isFetching}
      onClick={() => fetchNextPage()}
    >
      {isFetching
        ? "正在加载…"
        : isError
          ? "下一页加载失败，重新加载"
          : "加载更多"}
    </button>
  ) : null;
}
export function Rating({ shop }: { shop: Shop }) {
  return shop.score ? (
    <span className="rating">
      <Star size={14} fill="currentColor" />
      {(shop.score / 10).toFixed(1)}
    </span>
  ) : null;
}
export function ShopCard({ shop: s, sales = false }: { shop: Shop; sales?: boolean }) {
  const types = useTypes();
  return (
    <Link to={"/shops/" + s.id} className="tile" {...spotlight}>
      <div className="cover">
        <Photo src={photos(s.images)[0]} alt={s.name} />
      </div>
      <div className="between">
        <h3 className="truncate">{s.name}</h3>
        <Rating shop={s} />
      </div>
      <p className="muted truncate">
        {/* 不限城市时也能区分同名商圈。 */}
        {[s.city, s.area, types.data?.find((t) => t.id === s.typeId)?.name]
          .filter(Boolean)
          .join(" · ")}
      </p>
      {s.reason && s.reason !== "综合口碑" && <p className="mt-1 text-sm muted">{s.reason}</p>}
      {sales && s.sold != null && <p className="mt-1 text-sm muted">销量 {s.sold}</p>}
      {s.distance != null && (
        <p className="mt-1 link">
          直线距离{" "}
          {s.distance < 1000
            ? Math.round(s.distance) + " m"
            : (s.distance / 1000).toFixed(1) + " km"}
        </p>
      )}
      {!!s.avgPrice && (
        <p className="mt-1 font-medium">
          ¥{s.avgPrice} <span className="muted">/ 人</span>
        </p>
      )}
    </Link>
  );
}
// 详情页与作者主页共用关注状态，登录后隐藏自己的关注按钮。
export function FollowButton({ id }: { id: number }) {
  const signed = useSession((state) => state.signed);
  const me = useQuery({
    queryKey: ["me"],
    queryFn: () => request<PublicUser>("/user/me"),
    enabled: signed,
  });
  const key = ["/follow/or/not", id];
  const status = useQuery({
    queryKey: key,
    queryFn: ({ signal }) =>
      request<boolean>(
        "/follow/or/not/" + id,
        undefined,
        "GET",
        undefined,
        signal,
      ),
    enabled: signed && !!me.data && me.data.id !== id,
  });
  const action = useMutation({
    mutationFn: (target: boolean) =>
      request<boolean>("/follow/" + id + "/" + target, undefined, "PUT"),
    onSuccess: (following, target) => {
      client.setQueryData(key, following);
      client.invalidateQueries({ queryKey: ["/follow/common"] });
      client.invalidateQueries({ queryKey: ["/blog/of/follow"] });
      notify(target ? "已关注，新笔记将出现在关注动态中" : "已取消关注");
    },
    onError: (error) => notify(error.message),
  });
  if (!signed)
    return (
      <Link className="primary shrink-0" to="/login" state={{ back: true }}>
        关注
      </Link>
    );
  if (me.data?.id === id) return null;
  if (me.isError || status.isError)
    return (
      <button
        className="link"
        onClick={() => (me.isError ? me.refetch() : status.refetch())}
      >
        重试
      </button>
    );
  if (status.isPending) return null;
  return (
    <button
      className={(status.data ? "pill" : "primary") + " shrink-0"}
      disabled={action.isPending}
      aria-pressed={status.data}
      onClick={() => action.mutate(!status.data)}
    >
      {status.data ? "取消关注" : "关注"}
    </button>
  );
}

export function Like({ post }: { post: Post }) {
  // 显式提交目标状态，重试时不会意外反向切换。
  const signed = useSession((s) => s.signed);
  const go = useNavigate();
  const action = useMutation({
    mutationFn: () =>
      request<Pick<Post, "isLike" | "liked">>(
        "/blog/like/" + post.id,
        { liked: !post.isLike },
        "PUT",
      ),
    onSuccess: (state) => {
      client.setQueryData<Post>(
        ["/blog", post.id],
        (old) => old && { ...old, ...state },
      );
      client.invalidateQueries({ queryKey: ["/blog/likes", post.id] });
      client.setQueryData<InfiniteData<FeedPage>>(
        ["/blog/of/follow"],
        (old) =>
          old && {
            ...old,
            pages: old.pages.map((page) => ({
              ...page,
              list: page.list.map((item) =>
                item.id === post.id ? { ...item, ...state } : item,
              ),
            })),
          },
      );
      for (const key of ["/blog/hot", "/blog/of/me"])
        client.setQueriesData<InfiniteData<Post[]>>(
          { queryKey: [key] },
          (old) =>
            old && {
              ...old,
              pages: old.pages.map((page) =>
                page.map((p) => (p.id === post.id ? { ...p, ...state } : p)),
              ),
            },
        );
    },
    onError: (e) => notify(e.message),
  });
  return (
    <motion.button
      className={"like " + (post.isLike ? "accent" : "")}
      whileTap={{ scale: 0.88 }}
      aria-label={post.isLike ? "取消点赞" : "点赞"}
      aria-pressed={post.isLike}
      disabled={action.isPending}
      onClick={() =>
        signed ? action.mutate() : go("/login", { state: { back: true } })
      }
    >
      <Heart size={17} fill={post.isLike ? "currentColor" : "none"} />
      <NumberFlow value={post.liked || 0} format={{ useGrouping: false }} />
    </motion.button>
  );
}
export function Author({ post: p }: { post: Post }) {
  return (
    <Link to={"/users/" + p.userId} className="row min-w-0">
      {p.icon ? (
        <Photo src={photos(p.icon)[0]} className="avatar" />
      ) : (
        <UserRound size={17} />
      )}
      <span className="truncate">{p.name || "探店用户"}</span>
    </Link>
  );
}
export function Posts({
  items,
  mine = false,
}: {
  items: Post[];
  mine?: boolean;
}) {
  return (
    <div className="posts">
      {/* 未公开的笔记没有公开详情或点赞入口。 */}
      {items.map((p) => mine && p.hidden ? (
        <article key={p.id}>
          <div className="postImg"><Photo src={photos(p.images)[0]} alt={p.title} /></div>
          <h3 className="line-clamp-2">{p.title}</h3>
          <span className="muted">{p.hidden === 2 ? "待审核" : "已驳回"}</span>
        </article>
      ) : (
        <article key={p.id}>
          <Link className="tile" {...spotlight} to={"/posts/" + p.id}>
            <div className="postImg">
              <Photo src={photos(p.images)[0]} alt={p.title} />
            </div>
            <h3 className="line-clamp-2">{p.title}</h3>
          </Link>
          <div className="between muted">
            {mine ? <span>我的笔记</span> : <Author post={p} />}
            <Like post={p} />
          </div>
        </article>
      ))}
    </div>
  );
}
