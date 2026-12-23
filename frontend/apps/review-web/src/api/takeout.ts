import { request } from "./request";

// 点餐目标只取自登录后核验的接口，不转发 Review 凭据和来源页参数。
export async function openTakeout(
  id: number | "orders",
  afterLogin = false,
  shopId = 25,
) {
  const account = sessionStorage.getItem("token");
  const page = window.location.href;
  const url = await request<string>(
    id === "orders"
      ? "/user/takeout/orders?shopId=" + shopId
      : "/shop/" + id + "/takeout",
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
