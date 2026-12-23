import axios from "axios";
import { create } from "zustand";
import { QueryClient, useInfiniteQuery, useQuery } from "@tanstack/react-query";

export type Shop = {
  id: number;
  name: string;
  images: string;
  city?: string;
  area?: string;
  address?: string;
  openHours?: string;
  avgPrice?: number;
  score?: number;
  typeId: number;
  // 仅详情返回当前已开通服务，旧版接口缺少字段时不展示入口。
  services?: { type: string; enabled: boolean }[];
  // 仅附近查询返回直线距离，单位米。
  distance?: number;
  sold?: number;
  // 仅首页推荐携带理由，普通检索与详情不展示。
  reason?: string;
};
export type Post = {
  id: number;
  shopId: number;
  userId: number;
  name?: string;
  icon?: string;
  images: string;
  title: string;
  content: string;
  liked: number;
  // 当前登录用户的点赞状态，游客始终为 false。
  isLike: boolean;
};
export type Voucher = {
  id: number;
  type: number;
  title: string;
  subTitle?: string;
  rules?: string;
  payValue: number;
  actualValue: number;
  // 已购标记只对应当前登录账号。
  purchased?: boolean;
  stock?: number;
  beginTime?: string;
  endTime?: string;
};
export const client = new QueryClient({
  defaultOptions: {
    queries: { retry: false, staleTime: 60000, refetchOnWindowFocus: false },
  },
});
// 只持久化用户确认过的城市，不保存定位坐标。
export const useCity = create(() => ({
  city: localStorage.getItem("review.city") || "",
}));
export const useSession = create(() => ({
  signed: !!sessionStorage.getItem("token"),
  personal: true,
  notice: "",
}));
let timer: number;
export function notify(notice: string) {
  clearTimeout(timer);
  useSession.setState({ notice });
  timer = window.setTimeout(() => useSession.setState({ notice: "" }), 3500);
}
// 切换账户时清除上一个用户的查询结果。
export function session(token = "") {
  if (token) sessionStorage.setItem("token", token);
  else sessionStorage.removeItem("token");
  client.clear();
  useSession.setState({ signed: !!token, personal: true });
}
export async function request<T>(
  url: string,
  params?: object,
  method = "GET",
  data?: unknown,
  signal?: AbortSignal,
): Promise<T> {
  const token = sessionStorage.getItem("token");
  try {
    const { data: body } = await axios<{
      success: boolean;
      data: T;
      errorMsg?: string;
    }>({
      baseURL: "/api",
      url,
      params,
      method,
      data,
      signal,
      timeout: 20000,
      headers: token ? { authorization: token } : {},
    });
    if (!body.success) throw Error(body.errorMsg || "操作失败，请稍后再试");
    return body.data;
  } catch (e) {
    if (!axios.isAxiosError(e)) throw e;
    if (
      e.response?.status === 401 &&
      token &&
      sessionStorage.getItem("token") === token
    ) {
      session();
      notify("登录已失效，请重新登录");
    }
    throw Error(
      e.response?.status === 413
        ? "图片过大，请压缩后重试"
        : "暂时无法连接服务，请稍后重试",
    );
  }
}
// 点餐目标只取自登录后核验的接口，不转发 Review 凭据和来源页参数。
export async function openTakeout(id: number | "orders", afterLogin = false, shopId = 25) {
  const account = sessionStorage.getItem("token");
  const page = window.location.href;
  const url = await request<string>(
    id === "orders" ? "/user/takeout/orders?shopId=" + shopId : "/shop/" + id + "/takeout",
    undefined,
    "POST",
  );
  // 用户在等待时已离开原页面，不能再把他带到外卖端。
  if (
    window.location.href !== page ||
    sessionStorage.getItem("token") !== account
  )
    return;
  // HttpOnly 凭据只发往当前主机。本地两端统一使用访问点评时的回环主机名。
  const target = new URL(url);
  if (target.hash.includes("?life=")) {
    const local = ["localhost", "127.0.0.1"];
    if (local.includes(target.hostname) && local.includes(location.hostname))
      target.hostname = location.hostname;
    if (
      target.hostname !== location.hostname ||
      target.protocol !== location.protocol
    )
      throw Error("Life 与顾客端需使用同一主机和协议，请检查点餐地址");
  }
  if (afterLogin) window.location.replace(target.href);
  else window.location.assign(target.href);
}

export function useTypes() {
  return useQuery({
    queryKey: ["types"],
    queryFn: () => request<{ id: number; name: string }[]>("/shop-type/list"),
  });
}
export function useShop(id: number) {
  return useQuery({
    queryKey: ["shop", id],
    queryFn: () => request<Shop | null>("/shop/" + id),
    enabled: id > 0,
  });
}
// 分类每页 5 条，名称查询和笔记每页 10 条。重复页不再继续请求。
export function usePages<T extends { id: number }>(
  url: string,
  params: object,
  size: number,
  enabled = true,
  maxPages = Infinity,
) {
  const q = useInfiniteQuery({
    queryKey: [url, params],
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
export type Nearby = { x: number; y: number; radius: number };

// 城市推荐在本机完成，只有用户选择距离排序时才向商铺接口发送坐标。
export function locate(): Promise<GeolocationCoordinates> {
  return new Promise((resolve, reject) => {
    if (!navigator.geolocation) {
      reject(new Error("当前环境不支持定位"));
      return;
    }
    navigator.geolocation.getCurrentPosition(
      ({ coords }) => resolve(coords),
      (error) =>
        reject(new Error(error.code === 1 ? "定位权限未开启" : "定位失败")),
      { timeout: 10000 },
    );
  });
}

export function useShops(
  typeId = 0,
  name = "",
  enabled = true,
  nearby?: Nearby,
) {
  // 城市参与分页缓存键，切换时不会混用其他城市的结果。
  const city = useCity((state) => state.city) || undefined;
  const byType = !!typeId || !!nearby;
  return usePages<Shop>(
    byType ? "/shop/of/type" : "/shop/of/name",
    byType ? { typeId, city, ...nearby } : { name, city },
    byType ? 5 : 10,
    enabled,
    nearby ? 100 : Infinity,
  );
}
export function usePosts(mine = false, enabled = true) {
  return usePages<Post>(mine ? "/blog/of/me" : "/blog/hot", {}, 10, enabled);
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
// 旧笔记可能保存完整路径，新上传接口返回 /blogs/ 相对路径。
export function photos(value = "") {
  return (value || "")
    .split(",")
    .filter(Boolean)
    .map((s) =>
      s.startsWith("/blogs/") || s.startsWith("/icons/") ? "/imgs" + s : s,
    );
}
