import { useState, useEffect, useRef } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link, useSearchParams } from "react-router-dom";
import {
  History,
  LocateFixed,
  Utensils,
  MicVocal,
  Scissors,
  Dumbbell,
  Footprints,
  Flower2,
  Baby,
  Martini,
  PartyPopper,
  Sparkles,
  Grid2x2,
  Store,
  Search,
  ChevronRight,
} from "lucide-react";
import {
  request,
  type Shop,
  usePages,
  useFeed,
  locate,
  type Nearby,
  notify,
  useSession,
  useCity,
  useShops,
  usePosts,
  useTypes,
} from "./api";
import { Status, ShopCard, Posts, More } from "./ui";

// 分类图标按数据库 ID 匹配，避免排序调整后错位。
const icons = [
  Grid2x2,
  Utensils,
  MicVocal,
  Scissors,
  Dumbbell,
  Footprints,
  Flower2,
  Baby,
  Martini,
  PartyPopper,
  Sparkles,
];
function Categories({ active = 0 }) {
  const types = useTypes();
  const strip = useRef<HTMLElement>(null);
  // 从首页或深链接进入时，只移动分类栏，避免干扰页面滚动恢复。
  useEffect(() => {
    const nav = strip.current;
    const current = nav?.querySelector<HTMLElement>("[aria-current]");
    if (!nav || !current) return;
    const item = current.getBoundingClientRect();
    const bounds = nav.getBoundingClientRect();
    if (item.left < bounds.left || item.right > bounds.right)
      nav.scrollLeft +=
        item.left - bounds.left - (bounds.width - item.width) / 2;
  }, [active, types.data]);
  return (
    <nav ref={strip} className="categories" aria-label="商户分类">
      {[{ id: 0, name: "全部" }, ...(types.data || [])].map((t) => {
        const Icon = icons[t.id] || Store;
        return (
          <Link
            key={t.id}
            aria-current={active === t.id ? "true" : undefined}
            to={t.id ? "/shops?type=" + t.id : "/shops"}
          >
            <Icon />
            {t.name}
          </Link>
        );
      })}
      {types.isError && (
        <button disabled={types.isFetching} onClick={() => types.refetch()}>
          重新加载分类
        </button>
      )}
    </nav>
  );
}
// 首页与分类列表各自持有本次定位，离开页面后不自动重启定位。
function useNearby(home = false) {
  const signed = useSession((state) => state.signed);
  const personal = useSession((state) => state.personal) && signed && home;
  const [position, setPosition] = useState<Omit<Nearby, "radius">>();
  const [radius, setRadius] = useState(5000);
  const [locating, setLocating] = useState(false);
  const nearby = position ? { ...position, radius } : undefined;

  // 仅保留本次列表使用的坐标，重新定位失败时回到普通分页。
  async function sortByDistance() {
    setLocating(true);
    try {
      const { longitude, latitude } = await locate();
      setPosition({ x: longitude, y: latitude });
    } catch (error) {
      setPosition(undefined);
      notify((error as Error).message + "，已恢复原排序");
    } finally {
      setLocating(false);
    }
  }
  const controls = (
    <div className="row flex-wrap sortOptions">
      {home && signed && (
        <button className="pill" aria-pressed={!nearby && personal} disabled={locating}
          onClick={() => { setPosition(undefined); useSession.setState({ personal: true }); }}>
          为你推荐
        </button>
      )}
      <button
        className="pill"
        aria-pressed={!nearby && !personal}
        disabled={locating}
        onClick={() => {
          setPosition(undefined);
          if (home) useSession.setState({ personal: false });
        }}
      >
        {home ? "综合口碑" : "综合排序"}
      </button>
      <button
        className="row pill"
        aria-pressed={!!nearby}
        disabled={locating}
        onClick={sortByDistance}
      >
        <LocateFixed size={17} />
        {locating ? "定位中…" : nearby ? "重新定位" : "附近商家"}
      </button>
      {nearby && (
        <select
          className="pill"
          aria-label="附近搜索半径"
          value={radius}
          onChange={(event) => setRadius(Number(event.target.value))}
        >
          {[1, 3, 5, 10].map((km) => (
            <option key={km} value={km * 1000}>
              {km} km 以内
            </option>
          ))}
        </select>
      )}
    </div>
  );
  return { nearby, controls, personal, reset: () => setPosition(undefined) };
}
export function Home() {
  // 未选城市时展示全站推荐。
  const { city } = useCity();
  const signed = useSession((state) => state.signed);
  const [params, setParams] = useSearchParams();
  const following = signed && params.get("tab") === "following";
  const { nearby, controls, personal } = useNearby(true);
  const local = useShops(0, "", !!nearby, nearby);
  // 回到首页重新计算偏好，离开后立即释放个性化结果。附近列表独立分页。
  const picks = useQuery({
    queryKey: ["/shop/of/recommendations", city, signed, personal],
    queryFn: ({ signal }) => request<Shop[]>("/shop/of/recommendations", { city, personal }, "GET", undefined, signal),
    enabled: !nearby, gcTime: 0, staleTime: 0,
  });
  const items = nearby ? local.items : picks.data ?? [];
  const hot = usePosts(false, !following);
  const feed = useFeed(following);
  const posts = following ? feed : hot;
  return (
    <>
      <Categories />
      <section>
        <div className="between shopHeading">
          <h2>
            {nearby
              ? (city || "") + "附近商家"
              : city
                ? city + "好店"
                : "推荐好店"}
          </h2>
          {controls}
          <Link className="row link" to="/shops">
            全部商户
            <ChevronRight size={16} />
          </Link>
        </div>
        <Status
          preview={!nearby}
          q={nearby ? local : picks}
          empty={
            !items.length
              ? nearby
                ? "范围内暂无商户，试试扩大距离或切换城市"
                : "暂无商户"
              : ""
          }
        >
          <div className={nearby ? "cards" : "cards picks"}>
            {items.map((s) => (
              <ShopCard shop={s} key={s.id} />
            ))}
          </div>
        </Status>
        {nearby && <More q={local} auto={false} />}
      </section>
      <section>
        <div className="between flex-wrap">
          <h2 className="row feedTabs">
            <button
              aria-pressed={!following}
              className={following ? "muted" : "active"}
              onClick={() => setParams({})}
            >
              热门探店
            </button>
            {signed ? (
              <button
                aria-pressed={following}
                className={following ? "active" : "muted"}
                onClick={() => setParams({ tab: "following" })}
              >
                关注动态
              </button>
            ) : (
              <Link
                className="muted"
                to="/login"
                state={{ from: "/?tab=following" }}
              >
                关注动态
              </Link>
            )}
          </h2>
          {following && (
            <button
              className="link"
              disabled={feed.isFetching}
              onClick={() => feed.refetch()}
            >
              刷新动态
            </button>
          )}
        </div>
        <Status
          q={posts}
          empty={
            !posts.items.length && !posts.hasNextPage
              ? following
                ? "暂无动态，关注作者后可在这里看到新笔记"
                : "还没有探店笔记"
              : ""
          }
        >
          <Posts items={posts.items} />
        </Status>
        <More q={posts} />
      </section>
    </>
  );
}
// 历史记录损坏时仍允许访问搜索和普通商户列表。
function readRecent(): string[] {
  try {
    const list: unknown = JSON.parse(
      localStorage.getItem("review.search") || "[]",
    );
    return Array.isArray(list)
      ? list.filter((v) => typeof v === "string" && v.trim()).slice(0, 8)
      : [];
  } catch {
    return [];
  }
}
export function Shops({ search = false }: { search?: boolean }) {
  const [params, set] = useSearchParams();
  const type = Number(params.get("type")) || 0;
  const city = useCity((state) => state.city);
  const budget = Number(params.get("budget")) || 0;
  const sort = params.get("sort") || "RELEVANCE";
  const name = search ? params.get("q")?.trim() || "" : "";
  const [input, edit] = useState(name);
  const [recent, save] = useState<string[]>(() => (search ? readRecent() : []));
  const [composing, setComposing] = useState(false);
  const { nearby, controls, reset } = useNearby();
  const directory = useShops(type, "", !search, nearby);
  const tooLong = name.length > 64 || name.split(/\s+/u).length > 6;
  const matches = usePages<Shop>(
    "/shop/of/search", { q: name, city, typeId: type, budget, sort }, 10, search && !tooLong,
  );
  const shops = search ? matches : directory;
  const filtered = !!type || !!budget || sort !== "RELEVANCE";
  // 按条件更新地址，输入关键词时保留预算、分类和排序。
  function change(key: string, value: string) {
    const next = new URLSearchParams(params);
    if (value) next.set(key, value);
    else next.delete(key);
    set(next, { replace: true });
  }
  const types = useTypes();
  function remember(value: string) {
    const list = value
      ? [value, ...recent.filter((x) => x !== value)].slice(0, 8)
      : [];
    save(list);
    try {
      localStorage.setItem("review.search", JSON.stringify(list));
    } catch {
      notify("无法保存搜索历史，本页仍可搜索");
    }
  }
  function submit(value: string) {
    const term = value.trim();
    edit(term);
    if (term && term.length <= 64 && term.split(/\s+/u).length <= 6) remember(term);
    if (term !== name) change("q", term);
  }
  // 实时检索替换当前历史项，只有主动提交才记入搜索历史。
  useEffect(() => {
    if (!search || composing || input.trim() === name) return;
    const timer = setTimeout(
      () => change("q", input.trim()),
      320,
    );
    return () => clearTimeout(timer);
  }, [input, search, composing, name, set, params]);
  return (
    <>
      {search ? (
        <>
          <form
            className="searchForm"
            onSubmit={(e) => {
              e.preventDefault();
              if (!composing) submit(input);
            }}
          >
            <Search />
            <input
              autoFocus
              type="search"
              aria-label="搜索店名、商圈、地址或分类"
              maxLength={64}
              placeholder="店名、商圈或分类，如 江汉路 KTV"
              value={input}
              onCompositionStart={() => setComposing(true)}
              onCompositionEnd={() => setComposing(false)}
              onChange={(e) => edit(e.target.value)}
            />
            <button className="primary">搜索</button>
          </form>
          <div className="history row flex-wrap sortOptions mb-5">
            <select className="pill" aria-label="商户分类" value={type}
              onChange={(event) => change("type", event.target.value)}>
              <option value={0}>全部分类</option>
              {types.data?.map((item) => <option key={item.id} value={item.id}>{item.name}</option>)}
            </select>
            <select className="pill" aria-label="人均预算" value={budget}
              onChange={(event) => change("budget", event.target.value)}>
              <option value={0}>人均不限</option>
              {[30, 50, 100, 150, 200].map((price) => <option key={price} value={price}>人均 ≤ ¥{price}</option>)}
            </select>
            <select className="pill" aria-label="搜索排序" value={sort}
              onChange={(event) => change("sort", event.target.value)}>
              <option value="RELEVANCE">综合排序</option>
              <option value="RATING">评分最高</option>
              <option value="SALES">销量最高</option>
              <option value="PRICE">人均最低</option>
            </select>
            {filtered && <button className="link" onClick={() => set(name ? { q: name } : {}, { replace: true })}>重置筛选</button>}
          </div>
          {!name && !!recent.length && (
            <div className="history">
              <div className="between mb-3">
                <h3 className="row">
                  <History size={17} />
                  最近搜索
                </h3>
                <button className="muted" onClick={() => remember("")}>
                  清空历史
                </button>
              </div>
              <div className="row flex-wrap">
                {recent.map((v) => (
                  <button
                    className="pill truncate max-w-full"
                    key={v}
                    onClick={() => submit(v)}
                  >
                    {v}
                  </button>
                ))}
              </div>
            </div>
          )}
        </>
      ) : (
        <Categories active={type} />
      )}
      <section>
        <div className="between shopHeading">
          <h2>
            {name
              ? "“" + name + "” 的搜索结果"
              : types.data?.find((t) => t.id === type)?.name || "全部商户"}
          </h2>
          {!search && controls}
        </div>
        {tooLong ? (
          <p className="life-empty" role="alert">请将搜索内容缩短到 64 字以内，最多输入 6 个关键词。</p>
        ) : <Status
          q={shops}
          emptyAction={
            name || nearby || filtered ? (
              <button
                type="button"
                className="life-action"
                onClick={() => {
                  // 只清除本次搜索或筛选，保留城市和最近搜索。
                  if (search) { edit(""); set({}, { replace: true }); }
                  else {
                    reset();
                    set({});
                  }
                }}
              >
                {name && filtered ? "清除搜索与筛选" : name ? "清除搜索" : "清除筛选"}
              </button>
            ) : null
          }
          empty={
            !shops.items.length
              ? nearby
                ? "范围内暂无商户，试试扩大距离或切换城市"
                : "没有找到商户，试试其他分类或名称"
              : ""
          }
        >
          <div className="cards">
            {shops.items.map((s) => (
              <ShopCard shop={s} key={s.id} sales={search && sort === "SALES"} />
            ))}
          </div>
        </Status>}
        {!tooLong && <More q={shops} />}
      </section>
    </>
  );
}
