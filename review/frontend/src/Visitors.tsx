import { useEffect, useState } from "react";
import { useLocation } from "react-router-dom";

let memoryId: string | undefined;

// 登录和退出不切换统计身份。存储受限时，至少在本次页面生命周期内去重。
function visitorId() {
  if (memoryId) return memoryId;
  const key = "review.visitor";
  try {
    const saved = localStorage.getItem(key);
    if (saved && /^[\da-f]{8}(-[\da-f]{4}){3}-[\da-f]{12}$/i.test(saved))
      return (memoryId = saved);
  } catch {
    // 浏览器可能禁止访问本地存储。
  }
  // 局域网 HTTP 开发环境也支持 getRandomValues。
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 15) | 64;
  bytes[8] = (bytes[8] & 63) | 128;
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join(
    "",
  );
  memoryId = [
    hex.slice(0, 8),
    hex.slice(8, 12),
    hex.slice(12, 16),
    hex.slice(16, 20),
    hex.slice(20),
  ].join("-");
  try {
    localStorage.setItem(key, memoryId);
  } catch {
    // 写入受限时沿用内存标识。
  }
  return memoryId;
}

// 仅在路由进入或商铺成功展示时上报，统计失败不触发业务提示和登录跳转。
export function Visitors({ shopId }: { shopId?: number }) {
  const { pathname } = useLocation();
  const [count, setCount] = useState<number>();
  useEffect(() => {
    let active = true;
    setCount(undefined);
    async function visit() {
      const url = shopId === undefined ? "/api/uv" : "/api/uv/shop/" + shopId;
      const response = await fetch(url, {
        method: "POST",
        headers: { "X-Visitor-Id": visitorId() },
      });
      if (!response.ok) return;
      const body = await response.json();
      if (active && body.success && typeof body.data === "number")
        setCount(body.data);
    }
    void visit().catch(() => {});
    return () => {
      active = false;
    };
  }, [pathname, shopId]);
  if (count === undefined) return null;
  return (
    <p className="muted my-4">
      {shopId === undefined ? "全站" : "本店"}今日访客约{" "}
      {count.toLocaleString("zh-CN")} 人
    </p>
  );
}
