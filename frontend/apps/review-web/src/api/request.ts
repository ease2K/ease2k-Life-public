import { draftKey } from "../utils/postDraft";
import { resolveAxiosError } from "../utils/requestError";
import { readStorage, removeStorage, writeStorage } from "../utils/storage";
import axios from "axios";
import { create } from "zustand";
import { QueryClient } from "@tanstack/react-query";
import { toast } from "sonner";

export const client = new QueryClient({
  defaultOptions: {
    queries: { retry: false, staleTime: 60000, refetchOnWindowFocus: false },
  },
});

export function currentToken() {
  return readStorage("session", "token") || "";
}

// 只持久化用户确认过的城市，不保存定位坐标。
export const useCity = create(() => ({
  city: readStorage("local", "review.city") || "",
}));
export const useSession = create(() => ({
  // 切换登录会话时递增，避免旧账号的写请求回填新账号缓存。
  revision: 0,
  signed: !!currentToken(),
  personal: true,
}));
export function notify(notice: string) {
  toast(notice, { duration: 3500 });
}
// 切换账户时清除上一个用户的查询结果。
export function session(token = "") {
  // 登录切换或失效后，不向下一个账号恢复上一份笔记。
  removeStorage("session", draftKey);
  if (token) writeStorage("session", "token", token);
  else removeStorage("session", "token");
  client.clear();
  useSession.setState((state) => ({
    signed: !!token,
    personal: true,
    revision: state.revision + 1,
  }));
}

export { resolveAxiosError };

export async function request<T>(
  url: string,
  params?: object,
  method = "GET",
  data?: unknown,
  signal?: AbortSignal,
): Promise<T> {
  const token = currentToken();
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
    if (!axios.isAxiosError(e) || axios.isCancel(e) || e.code === "ERR_CANCELED") {
      throw e;
    }
    if (
      e.response?.status === 401 &&
      token &&
      currentToken() === token
    ) {
      session();
      notify("登录已失效，请重新登录");
    }
    throw resolveAxiosError(e) ?? e;
  }
}
