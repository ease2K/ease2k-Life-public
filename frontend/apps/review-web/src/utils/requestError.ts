import axios from "axios";

// 统一解析请求异常：取消请求原样透传，非 2xx 响应优先展示后端业务提示。
export function resolveAxiosError(e: unknown): Error | null {
  if (!axios.isAxiosError(e)) return null;
  if (axios.isCancel(e) || e.code === "ERR_CANCELED") return null;
  if (e.response?.status === 413) return Error("图片过大，请压缩后重试");
  const body = e.response?.data as { errorMsg?: unknown } | undefined;
  if (typeof body?.errorMsg === "string" && body.errorMsg.trim()) {
    return Error(body.errorMsg.trim());
  }
  return Error("暂时无法连接服务，请稍后重试");
}
