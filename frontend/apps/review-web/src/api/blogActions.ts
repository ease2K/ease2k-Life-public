import type { InfiniteData, Query } from "@tanstack/react-query";
import type { Post } from "../types/models";
import type { FeedPage } from "./blog";
import { client, notify, request, useSession } from "./request";

// 点击时绑定账号，离线期间排队的操作不能用切换后的账号发出。
export function blogAction(id: number, target: boolean) {
  return { id, target, revision: useSession.getState().revision };
}

type Action = ReturnType<typeof blogAction>;
type LikeState = Pick<Post, "isLike" | "liked">;

export async function changeFollow({ id, target, revision }: Action) {
  if (revision !== useSession.getState().revision) return;
  const following = await request<boolean>(
    "/follow/" + id + "/" + target,
    undefined,
    "PUT",
  );
  if (revision !== useSession.getState().revision) return;

  // 写入期间也可能启动查询，等服务端确认后再取消旧状态和派生列表的请求。
  await client.cancelQueries({
    predicate: ({ queryKey: [path, user] }) =>
      (path === "/follow/or/not" && user === id) ||
      path === "/follow/common" ||
      path === "/blog/of/follow",
  });
  if (revision !== useSession.getState().revision) return;
  client.setQueryData(["/follow/or/not", id], following);
  void client.invalidateQueries({ queryKey: ["/follow/common"] });
  void client.invalidateQueries({ queryKey: ["/blog/of/follow"] });
  notify(following ? "已关注，新笔记将出现在关注动态中" : "已取消关注");
}

// 保留页码、动态游标和其他笔记。未包含目标笔记的列表不刷新缓存时间。
function patchPages<T extends Post[] | FeedPage>(
  data: InfiniteData<T> | undefined,
  id: number,
  state: LikeState,
): InfiniteData<T> | undefined {
  if (!data) return;
  let changed = false;
  const pages = data.pages.map((page) => {
    const items = Array.isArray(page) ? page : page.list;
    if (!items.some((post) => post.id === id)) return page;
    changed = true;
    const list = items.map((post) =>
      post.id === id ? { ...post, ...state } : post,
    );
    return (Array.isArray(page) ? list : { ...page, list }) as T;
  });
  return changed ? { ...data, pages } : undefined;
}

export async function changeLike({ id, target, revision }: Action) {
  if (revision !== useSession.getState().revision) return;
  const state = await request<LikeState>(
    "/blog/like/" + id,
    { liked: target },
    "PUT",
  );
  if (revision !== useSession.getState().revision) return;

  // 无限列表加载下一页时会合并请求发出前的旧页面，也要取消并保留翻页方向。
  const interrupted = new Map<Query, Query["state"]["fetchMeta"]>();
  await client.cancelQueries({
    predicate: (query) => {
      const [path, post] = query.queryKey;
      if (path === "/blog/likes") return post === id;
      const related =
        path === "/blog/hot" ||
        path === "/blog/of/me" ||
        path === "/blog/of/follow" ||
        (path === "/blog" && post === id);
      if (!related) return false;
      if (query.state.fetchStatus !== "idle")
        interrupted.set(query, query.state.fetchMeta);
      return true;
    },
  });
  if (revision !== useSession.getState().revision) return;

  client.setQueryData<Post>(
    ["/blog", id],
    (old) => old && { ...old, ...state },
  );
  client.setQueryData<InfiniteData<FeedPage>>(["/blog/of/follow"], (old) =>
    patchPages(old, id, state),
  );
  for (const path of ["/blog/hot", "/blog/of/me"]) {
    client.setQueriesData<InfiniteData<Post[]>>({ queryKey: [path] }, (old) =>
      patchPages(old, id, state),
    );
  }
  void client.invalidateQueries({ queryKey: ["/blog/likes", id] });

  // 只恢复仍在页面上使用的查询，首屏、评论触发的刷新和下一页均沿用原请求方式。
  for (const [query, meta] of interrupted) {
    if (!query.isActive()) continue;
    // 刷新错误由原页面的查询状态展示，不把已成功的点赞报告为失败。
    void query.fetch(undefined, { meta: meta ?? undefined }).catch(() => {});
  }
}
