import { useEffect, useState } from "react";
import { useIsMutating, useMutation, useQuery } from "@tanstack/react-query";
import { Link, useSearchParams } from "react-router-dom";
import { Bookmark, History, RefreshCw, X } from "lucide-react";
import {
  client,
  notify,
  request,
  usePages,
  useSession,
  type Shop,
} from "../../api";
import { More, ShopCard, Status } from "../common/ui";
import {
  FavoriteGroups,
  favorites,
  groupsPath,
  refreshFavorites,
  type FavoriteGroup,
} from "./FavoriteGroups";

const visits = "/shop-library/history";

const pauseKey = "review.shopVisits.paused";

// 每次进入详情都重读其他标签页的设置。无法读取偏好时先停止上报。
export function visitsPaused() {
  try {
    return localStorage.getItem(pauseKey) === "1";
  } catch {
    return true;
  }
}

export function pauseVisits(paused: boolean) {
  if (paused) localStorage.setItem(pauseKey, "1");
  else localStorage.removeItem(pauseKey);
}

function VisitPreference() {
  const [paused, setPaused] = useState(visitsPaused);
  useEffect(() => {
    const refresh = () => setPaused(visitsPaused());
    window.addEventListener("storage", refresh);
    refresh();
    return () => window.removeEventListener("storage", refresh);
  }, []);

  function toggle() {
    try {
      pauseVisits(!paused);
      setPaused(visitsPaused());
    } catch {
      notify("无法保存设置，请检查浏览器存储权限");
    }
  }

  return (
    <div className="between mt-2">
      <span className="muted">
        {paused
          ? "当前浏览器已暂停记录，已有历史保留。"
          : "此设置仅对当前浏览器生效。"}
      </span>
      <button className="link shrink-0" onClick={toggle}>
        {paused ? "恢复记录" : "暂停记录"}
      </button>
    </div>
  );
}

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
    if (!signed || visitsPaused()) return;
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
  const groups = useQuery({
    queryKey: [groupsPath],
    enabled: !history,
    staleTime: 0,
    queryFn: ({ signal }) =>
      request<FavoriteGroup[]>(groupsPath, undefined, "GET", undefined, signal),
  });
  // 分类保存完成后会同步刷新列表，期间避免手动刷新打断请求。
  const savingGroup = useIsMutating({ mutationKey: [groupsPath] }) > 0;
  const requested = params.get("group") ?? "";
  // 只接受本人分类。另一台设备删除分类后回到全部，不影响浏览历史的查询。
  const selected =
    !history &&
    (requested === "0" ||
      groups.data?.some((group) => String(group.id) === requested))
      ? requested
      : "";
  function selectGroup(id: string) {
    const query = new URLSearchParams(params);
    if (id) query.set("group", id);
    else query.delete("group");
    update(query, { replace: true, preventScrollReset: true });
  }
  const path = history ? visits : favorites;
  const shops = usePages<Shop & { groupId?: number }>(
    path,
    selected ? { groupId: selected } : {},
    10,
    history || !requested || requested === "0" || !groups.isPending,
    history ? 10 : Infinity,
    !history,
  );
  const refreshing = groups.isFetching || shops.isFetching;
  const move = useMutation({
    mutationFn: ({ shop, group }: { shop: number; group: string }) =>
      request(favorites + "/" + shop + "/group/" + group, undefined, "PUT"),
    onSuccess: () => notify("已更新收藏分类"),
    onError: (error) => notify(error.message),
    onSettled: refreshFavorites,
  });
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
      <div className="between library-heading">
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
        {!history && (
          <button
            className="row library-refresh"
            aria-label="刷新收藏"
            title="刷新收藏"
            aria-busy={refreshing}
            disabled={refreshing || savingGroup || move.isPending || remove.isPending}
            onClick={() => void refreshFavorites()}
          >
            <RefreshCw size={16} aria-hidden="true" />
            <span>刷新收藏</span>
          </button>
        )}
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
      {history && <VisitPreference />}
      {!history &&
        (groups.isError ? (
          <button className="link mt-2" onClick={() => void refreshFavorites()}>
            分类加载失败，点击重试
          </button>
        ) : groups.data ? (
          <FavoriteGroups
            groups={groups.data}
            selected={selected}
            select={selectGroup}
            busy={groups.isFetching || move.isPending || remove.isPending}
          />
        ) : (
          <p role="status">正在加载收藏分类…</p>
        ))}
      <Status
        q={shops}
        empty={
          shops.items.length
            ? ""
            : history
              ? "还没有浏览记录"
              : selected
                ? "此分类暂无商铺"
                : "还没有收藏商铺"
        }
        emptyAction={
          selected ? (
            <button className="link" onClick={() => selectGroup("")}>
              查看全部收藏
            </button>
          ) : (
            <Link className="link" to="/shops">
              去逛逛
            </Link>
          )
        }
      >
        <div className="cards">
          {shops.items.map((shop) => (
            <div key={shop.id} className="relative min-w-0">
              <ShopCard shop={shop} />
              {/* 封面操作与商铺链接并列，移除记录或取消收藏时不进入详情。 */}
              <button
                type="button"
                className={history ? "library-corner history-remove" : "library-corner favorite-bookmark"}
                disabled={remove.isPending || move.isPending}
                aria-label={(history ? "移除历史 " : "取消收藏 ") + shop.name}
                title={history ? "移除记录" : "取消收藏"}
                onClick={() => remove.mutate({ target: path, id: shop.id })}
              >
                {history ? (
                  <X size={19} aria-hidden="true" />
                ) : (
                  <Bookmark size={19} fill="currentColor" aria-hidden="true" />
                )}
              </button>
              {!history && !!groups.data?.length && !groups.isError && (
                <select
                  className="pill favorite-select mt-2"
                  aria-label={shop.name + "的收藏分类"}
                  value={String(shop.groupId ?? 0)}
                  disabled={
                    move.isPending ||
                    remove.isPending ||
                    groups.isFetching ||
                    shops.isFetching
                  }
                  onChange={(event) =>
                    move.mutate({ shop: shop.id, group: event.target.value })
                  }
                >
                  <option value="0">未分类</option>
                  {groups.data.map((group) => (
                    <option key={group.id} value={group.id}>
                      {group.name}
                    </option>
                  ))}
                </select>
              )}
            </div>
          ))}
        </div>
      </Status>
      <More q={shops} auto={false} />
    </section>
  );
}
