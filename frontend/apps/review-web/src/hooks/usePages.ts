import { useInfiniteQuery } from "@tanstack/react-query";
import { request } from "../api/request";

// 分类每页 5 条，名称查询和笔记每页 10 条。重复页不再继续请求。
export function usePages<T extends { id: number }>(
  url: string,
  params: object,
  size: number,
  enabled = true,
  maxPages = Infinity,
  revalidate = false,
) {
  const q = useInfiniteQuery({
    queryKey: [url, params],
    // 收藏可在其他设备移动，重新进入列表时核对归属；其他页面沿用默认缓存时间。
    ...(revalidate ? { staleTime: 0 } : {}),
    // 含定位坐标的查询在页面不再使用时立即回收。
    gcTime: "x" in params ? 0 : undefined,
    initialPageParam: 1,
    enabled,
    queryFn: ({ pageParam, signal }) =>
      request<T[]>(
        url,
        { ...params, current: pageParam },
        "GET",
        undefined,
        signal,
      ),
    getNextPageParam: (page, pages) =>
      pages.length < maxPages &&
      page.length === size &&
      page[0].id !== pages.at(-2)?.[0]?.id
        ? pages.length + 1
        : undefined,
  });
  return {
    ...q,
    items: Array.from(
      new Map(q.data?.pages.flat().map((item) => [item.id, item])).values(),
    ),
  };
}
