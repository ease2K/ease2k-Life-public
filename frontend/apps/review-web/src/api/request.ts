import { draftKey } from "../utils/postDraft";
import axios from "axios";
import { create } from "zustand";
import { QueryClient } from "@tanstack/react-query";
import { toast } from "sonner";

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
  // 切换登录会话时递增，避免旧账号的写请求回填新账号缓存。
  revision: 0,
  signed: !!sessionStorage.getItem("token"),
  personal: true,
}));
export function notify(notice: string) {
  toast(notice, { duration: 3500 });
}
// 切换账户时清除上一个用户的查询结果。
export function session(token = "") {
  // 登录切换或失效后，不向下一个账号恢复上一份笔记。
  sessionStorage.removeItem(draftKey);
  if (token) sessionStorage.setItem("token", token);
  else sessionStorage.removeItem("token");
  client.clear();
  useSession.setState((state) => ({
    signed: !!token,
    personal: true,
    revision: state.revision + 1,
  }));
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
