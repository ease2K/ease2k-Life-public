import { Visitors } from "./Visitors";
import { lazy, Suspense } from "react";
import { createRoot } from "react-dom/client";
import { QueryClientProvider } from "@tanstack/react-query";
import {
  createBrowserRouter,
  RouterProvider,
  Outlet,
  ScrollRestoration,
  Link,
  NavLink,
  Navigate,
  useLocation,
} from "react-router-dom";
import { Compass, Store, Plus, UserRound, Search, History } from "lucide-react";
import { MotionConfig, motion } from "motion/react";
import { CityPicker } from "./CityPicker";
import { Home, Shops } from "./Discover";
import { client, useSession } from "./api";
import "@fontsource-variable/inter/index.css";
import "@life/shared-theme";
import "./style.css";

// 详情、账户和编辑器按需加载，首页只下载发现页所需的业务组件。
const Changelog = lazy(() => import("./Changelog"));
const ShopDetail = lazy(async () => ({
  default: (await import("./Details")).ShopDetail,
}));
const PostDetail = lazy(async () => ({
  default: (await import("./Details")).PostDetail,
}));
const Login = lazy(async () => ({
  default: (await import("./Account")).Login,
}));
const Profile = lazy(async () => ({
  default: (await import("./Account")).Profile,
}));
const UserPage = lazy(async () => ({
  default: (await import("./Account")).UserPage,
}));
const Publish = lazy(async () => ({
  default: (await import("./Publish")).Publish,
}));
function Shell() {
  const { signed, notice } = useSession();
  const { pathname } = useLocation();
  return (
    <>
      <header>
        <div className="wrap top">
          <Link className="brand" to="/">
            <img src="/favicon.svg" alt="" />
            ease2k <span>Review</span>
          </Link>
          <CityPicker />
          <Link className="search" to="/search" aria-label="搜索商户">
            {/* 小屏保留搜索图标，为城市选择框留出空间。 */}
            <Search size={19} />
            <span>搜索商户</span>
          </Link>
          <nav className="tabs" aria-label="主导航">
            <NavLink to="/">
              <Compass />
              发现
            </NavLink>
            <NavLink to="/shops">
              <Store />
              商户
            </NavLink>
            <NavLink to="/publish" className="create">
              <Plus />
              发布
            </NavLink>
            <NavLink to="/changelog" aria-label="更新日志">
              <History />
              更新
            </NavLink>
            <NavLink to="/profile">
              <UserRound />
              {signed ? "我的" : "登录"}
            </NavLink>
          </nav>
        </div>
      </header>
      <motion.main
        key={pathname}
        initial={{ opacity: 0.65 }}
        animate={{ opacity: 1 }}
        transition={{ duration: 0.16 }}
        className="wrap"
      >
        <Suspense
          fallback={
            <div role="status" className="life-loading">
              正在加载…
            </div>
          }
        >
          <Outlet />
        </Suspense>
      </motion.main>
      {notice && (
        <div role="status" className="toast">
          {notice}
        </div>
      )}
      <footer className="wrap"><Visitors /></footer>
      <ScrollRestoration />
    </>
  );
}
// 需要身份的页面在进入前记录目标路径，登录成功后返回。
function Member({ children }: { children: React.ReactNode }) {
  const { pathname } = useLocation();
  return useSession((s) => s.signed) ? (
    children
  ) : (
    <Navigate replace to="/login" state={{ from: pathname }} />
  );
}
function Missing() {
  return (
    <div className="empty">
      页面暂时无法打开，
      <Link className="link" to="/">
        回到首页
      </Link>
    </div>
  );
}
const router = createBrowserRouter([
  {
    path: "/",
    element: <Shell />,
    children: [
      { index: true, element: <Home /> },
      { path: "changelog", element: <Changelog /> },
      { path: "shops", element: <Shops /> },
      // 搜索表单与分类列表独立挂载，避免离开附近页后继续保留坐标或旧输入。
      { path: "search", element: <Shops key="search" search /> },
      { path: "shops/:id", element: <ShopDetail /> },
      { path: "posts/:id", element: <PostDetail /> },
      { path: "login", element: <Login /> },
      { path: "users/:id", element: <UserPage /> },
      {
        path: "publish",
        element: (
          <Member>
            <Publish />
          </Member>
        ),
      },
      {
        path: "profile",
        element: (
          <Member>
            <Profile />
          </Member>
        ),
      },
      {
        path: "settings",
        element: (
          <Member>
            <Profile settings />
          </Member>
        ),
      },
      { path: "*", element: <Missing /> },
    ],
    errorElement: <Missing />,
  },
]);
createRoot(document.getElementById("root")!).render(
  <MotionConfig reducedMotion="user">
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>
  </MotionConfig>,
);
