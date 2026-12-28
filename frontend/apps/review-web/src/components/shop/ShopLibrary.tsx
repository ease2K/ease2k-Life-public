import { useEffect } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { Link, useSearchParams } from "react-router-dom";
import { Bookmark, History } from "lucide-react";
import {
  client,
  notify,
  request,
  usePages,
  useSession,
  type Shop,
} from "../../api";
import { More, ShopCard, Status } from "../common/ui";

const favorites = "/shop-library/favorites";
const visits = "/shop-library/history";

// 只有成功打开商铺详情才挂载，笔记引用、列表预览和后台刷新不记浏览。
export function ShopActions({ id }: { id: number }) {
  const signed = useSession((state) => state.signed);
  const path = favorites + "/" + id;
  const status = useQuery({
    queryKey: [favorites, id],
    enabled: signed,
    queryFn: ({ signal }) =>
      request<boolean>(path, undefined, "GET", undefined, signal),
  });
  useEffect(() => {
    if (!signed) return;
    request(visits + "/" + id, undefined, "POST")
      .then(() => client.invalidateQueries({ queryKey: [visits] }))
      .catch(() => notify("本次浏览未能保存"));
  }, [signed, id]);
  const change = useMutation({
    mutationFn: (save: boolean) =>
      request(path, undefined, save ? "PUT" : "DELETE"),
    onSuccess: async (_, save) => {
      notify(save ? "已收藏，可在「我的」查看" : "已取消收藏");
      await client.invalidateQueries({ queryKey: [favorites] });
    },
    onError: (error) => notify(error.message),
  });
  if (!signed)
    return (
      <Link className="row pill" to="/login" state={{ back: true }}>
        <Bookmark size={16} />
        登录收藏
      </Link>
    );
  if (status.isError)
    return (
      <button className="link" onClick={() => status.refetch()}>
        重试加载收藏状态
      </button>
    );
  return (
    <button
      className="row pill"
      aria-pressed={!!status.data}
      disabled={status.isPending || status.isFetching || change.isPending}
      onClick={() => change.mutate(!status.data)}
    >
      <Bookmark size={16} fill={status.data ? "currentColor" : "none"} />
      {status.isPending ? "加载中…" : status.data ? "已收藏" : "收藏商铺"}
    </button>
  );
}

export function ShopLibrary() {
  // 页面返回或刷新时恢复原列表。旧链接和未知参数仍默认进入收藏。
  const [params, update] = useSearchParams();
  const history = params.get("view") === "history";
  function setHistory(next: boolean) {
    if (history === next) return;
    const query = new URLSearchParams(params);
    if (next) query.set("view", "history");
    else query.delete("view");
    update(query, { replace: true, preventScrollReset: true });
  }
  const path = history ? visits : favorites;
  const shops = usePages<Shop>(path, {}, 10, true, history ? 10 : Infinity);
  // 把目标列表一起传给请求，切换标签不会让旧请求刷新错误的列表。
  const remove = useMutation({
    mutationFn: ({ target, id }: { target: string; id?: number }) =>
      request(id == null ? target : target + "/" + id, undefined, "DELETE"),
    onSuccess: (_, { target }) =>
      client.invalidateQueries({ queryKey: [target] }),
    onError: (error) => notify(error.message),
  });
  return (
    <section aria-label="我的商铺">
      <div className="between shopHeading">
        <h2 className="row feedTabs">
          <button
            className={history ? "row muted" : "row active"}
            aria-pressed={!history}
            onClick={() => setHistory(false)}
          >
            <Bookmark size={17} />
            我的收藏
          </button>
          <button
            className={history ? "row active" : "row muted"}
            aria-pressed={history}
            onClick={() => setHistory(true)}
          >
            <History size={17} />
            浏览历史
          </button>
        </h2>
        {history && shops.items.length > 0 && (
          <button
            className="link"
            disabled={remove.isPending}
            onClick={() => {
              if (window.confirm("清空此账号的全部浏览历史？收藏会保留。"))
                remove.mutate({ target: visits });
            }}
          >
            清空历史
          </button>
        )}
      </div>
      {history && (
        <p className="muted mt-2">
          只保留最近浏览的 100 家商铺，重复浏览会移到最前。
        </p>
      )}
      <Status
        q={shops}
        empty={
          shops.items.length
            ? ""
            : history
              ? "还没有浏览记录"
              : "还没有收藏商铺"
        }
        emptyAction={
          <Link className="link" to="/shops">
            去逛逛
          </Link>
        }
      >
        <div className="cards">
          {shops.items.map((shop) => (
            <div key={shop.id} className="min-w-0">
              <ShopCard shop={shop} />
              <button
                className="link mt-2"
                disabled={remove.isPending}
                aria-label={(history ? "移除历史 " : "取消收藏 ") + shop.name}
                onClick={() => remove.mutate({ target: path, id: shop.id })}
              >
                {history ? "移除记录" : "取消收藏"}
              </button>
            </div>
          ))}
        </div>
      </Status>
      <More q={shops} auto={false} />
    </section>
  );
}
