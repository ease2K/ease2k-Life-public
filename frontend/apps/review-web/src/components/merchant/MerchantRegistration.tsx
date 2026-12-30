// 只跳到商家端固定路由，顾客会话和页面参数都不跨站传递。
export function merchantOrigin(site: URL, configured = import.meta.env.VITE_MERCHANT_ORIGIN) {
  if (configured && URL.canParse(configured)) {
    const target = new URL(configured);
    if (target.protocol === "https:" || (site.protocol === "http:" && target.protocol === "http:"))
      return target.origin;
  }
  // 与本地启动器、容器映射和双域名反向代理的默认值一致。
  const host = new URL(site.origin);
  if (host.port === "18080") host.port = "18082";
  else if (host.port === "8080") host.port = "8082";
  else if (host.hostname.startsWith("life.")) host.hostname = host.hostname.replace(/^life\./, "admin.");
  else if (import.meta.env.DEV || ["localhost", "127.0.0.1", "[::1]"].includes(host.hostname)) host.port = "5175";
  else host.hostname = "admin." + host.hostname;
  return host.origin;
}

export function MerchantRegistration() {
  const origin = merchantOrigin(new URL(typeof location === "undefined" ? "http://127.0.0.1:5173" : location.origin));
  return <a className="button primary" referrerPolicy="no-referrer" href={origin + "/#/register"}>商家入驻</a>;
}
