import { useState, useEffect } from "react";
import { useSearchParams } from "react-router-dom";
import { History, Search } from "lucide-react";
import {
  type Shop,
  usePages,
  notify,
  useCity,
  useShops,
  useTypes,
} from "../../api";
import { Status, ShopCard, More } from "../../components/common/ui";
import { Categories, useNearby } from "../../components/shop/ShopDiscovery";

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
    "/shop/of/search",
    { q: name, city, typeId: type, budget, sort },
    10,
    search && !tooLong,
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
    if (term && term.length <= 64 && term.split(/\s+/u).length <= 6)
      remember(term);
    if (term !== name) change("q", term);
  }
  // 实时检索替换当前历史项，只有主动提交才记入搜索历史。
  useEffect(() => {
    if (!search || composing || input.trim() === name) return;
    const timer = setTimeout(() => change("q", input.trim()), 320);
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
            <select
              className="pill"
              aria-label="商户分类"
              value={type}
              onChange={(event) => change("type", event.target.value)}
            >
              <option value={0}>全部分类</option>
              {types.data?.map((item) => (
                <option key={item.id} value={item.id}>
                  {item.name}
                </option>
              ))}
            </select>
            <select
              className="pill"
              aria-label="人均预算"
              value={budget}
              onChange={(event) => change("budget", event.target.value)}
            >
              <option value={0}>人均不限</option>
              {[30, 50, 100, 150, 200].map((price) => (
                <option key={price} value={price}>
                  人均 ≤ ¥{price}
                </option>
              ))}
            </select>
            <select
              className="pill"
              aria-label="搜索排序"
              value={sort}
              onChange={(event) => change("sort", event.target.value)}
            >
              <option value="RELEVANCE">综合排序</option>
              <option value="RATING">评分最高</option>
              <option value="SALES">销量最高</option>
              <option value="PRICE">人均最低</option>
            </select>
            {filtered && (
              <button
                className="link"
                onClick={() => set(name ? { q: name } : {}, { replace: true })}
              >
                重置筛选
              </button>
            )}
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
          <p className="life-empty" role="alert">
            请将搜索内容缩短到 64 字以内，最多输入 6 个关键词。
          </p>
        ) : (
          <Status
            q={shops}
            emptyAction={
              name || nearby || filtered ? (
                <button
                  type="button"
                  className="life-action"
                  onClick={() => {
                    // 只清除本次搜索或筛选，保留城市和最近搜索。
                    if (search) {
                      edit("");
                      set({}, { replace: true });
                    } else {
                      reset();
                      set({});
                    }
                  }}
                >
                  {name && filtered
                    ? "清除搜索与筛选"
                    : name
                      ? "清除搜索"
                      : "清除筛选"}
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
                <ShopCard
                  shop={s}
                  key={s.id}
                  sales={search && sort === "SALES"}
                />
              ))}
            </div>
          </Status>
        )}
        {!tooLong && <More q={shops} />}
      </section>
    </>
  );
}
