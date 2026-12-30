import { useInfiniteQuery } from "@tanstack/react-query";
import { request } from "./request";
import { usePages } from "../hooks/usePages";
import type { Post } from "../types/models";

export function usePosts(mine = false, enabled = true) {
  // 重新进入我的笔记时刷新审核结果。
  return usePages<Post>(mine ? "/blog/of/me" : "/blog/hot", {}, 10, enabled, Infinity, mine);
}
export type FeedPage = {
  list: Post[];
  minTime: number;
  offset: number;
  hasMore: boolean;
};
export type PublicUser = {
  id: number;
  nickName: string;
  icon?: string;
  takeoutOrders?: boolean;
};

export function useFeed(enabled: boolean) {
  const q = useInfiniteQuery({
    queryKey: ["/blog/of/follow"],
    enabled,
    staleTime: 0,
    // 首屏使用服务器时间，后续页完整传回同分偏移。
    initialPageParam: {} as { last?: number; offset?: number },
    queryFn: ({ pageParam, signal }) =>
      request<FeedPage>("/blog/of/follow", pageParam, "GET", undefined, signal),
    getNextPageParam: (page) =>
      page.hasMore ? { last: page.minTime, offset: page.offset } : undefined,
  });
  const posts = q.data?.pages.flatMap((page) => page.list) ?? [];
  return {
    ...q,
    items: Array.from(new Map(posts.map((post) => [post.id, post])).values()),
  };
}
