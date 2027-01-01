import { useState, useEffect, useRef } from "react";
import { useSearchParams } from "react-router-dom";
import { History, Search, X } from "lucide-react";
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

import {
  isPaused,
  readRecent,
  updateHistory,
  validTerm,
  type HistoryAction,
} from "../../utils/searchHistory";

function browserLocalStorage(): Storage | null {
  try {
    return window.localStorage;
  } catch {
    return null;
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
  // 仅用户输入才触发防抖写回 URL，浏览器前进/后退时以 URL 参数为准。
  const userEdited = useRef(false);
  const [recent, save] = useState<string[]>(() => {
    const store = search ? browserLocalStorage() : null;
    return store ? readRecent(store) : [];
  });
  const [paused, setPaused] = useState(() => {
    if (!search) return false;
    const store = browserLocalStorage();
    return store ? isPaused(store) : true;
  });
  function refreshHistory() {
    const store = browserLocalStorage();
    save(store ? readRecent(store) : []);
    setPaused(store ? isPaused(store) : true);
  }
  useEffect(() => {
    if (!search) return;
    window.addEventListener("storage", refreshHistory);
    return () => window.removeEventListener("storage", refreshHistory);
  }, [search]);
  const [composing, setComposing] = useState(false);
  const { nearby, controls, reset } = useNearby();
  const directory = useShops(type, "", !search, nearby);
  const tooLong = !validTerm(name);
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
  function changeHistory(action: HistoryAction) {
    try {
      const store = browserLocalStorage();
      if (!store) throw Error("storage unavailable");
      updateHistory(store, action);
    } catch {
      notify("未能更新本机搜索历史，仍可继续搜索");
    }
    refreshHistory();
  }
  function submit(value: string) {
    const term = value.trim();
    userEdited.current = false;
    edit(term);
    if (term && !paused) changeHistory({ type: "add", term });
    if (term !== name) change("q", term);
  }
  // 浏览器前进/后退或外部链接更新 q 时同步输入框，取消挂起的防抖写回。
  useEffect(() => {
    userEdited.current = false;
    edit(name);
  }, [name]);
  // 实时检索替换当前历史项，只有主动提交才记入搜索历史。
  useEffect(() => {
    if (!search || !userEdited.current || composing || input.trim() === name) return;
    const timer = setTimeout(() => {
      userEdited.current = false;
      change("q", input.trim());
    }, 320);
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
              onChange={(e) => {
                userEdited.current = true;
                edit(e.target.value);
              }}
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
          {!name && (
            <div className="history">
              <div className="between flex-wrap mb-3">
                <h3 className="row">
                  <History size={17} />
                  最近搜索
                </h3>
                <div className="row flex-wrap">
                  <button
                    className="link"
                    onClick={() =>
                      changeHistory({ type: "pause", paused: !paused })
                    }
                  >
                    {paused ? "恢复本机记录" : "暂停本机记录"}
                  </button>
                  {!!recent.length && (
                    <button
                      className="muted"
                      onClick={() => changeHistory({ type: "clear" })}
                    >
                      清空历史
                    </button>
                  )}
                </div>
              </div>
              {paused && (
                <p className="muted mb-3">
                  已暂停添加最近搜索，已有记录仍可使用。
                </p>
              )}
              <div className="row flex-wrap">
                {recent.map((v) => (
                  <div className="recentTerm" key={v}>
                    <button className="truncate" onClick={() => submit(v)}>
                      {v}
                    </button>
                    <button
                      aria-label={`删除搜索记录“${v}”`}
                      onClick={() => changeHistory({ type: "remove", term: v })}
                    >
                      <X size={16} aria-hidden="true" />
                    </button>
                  </div>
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
                      userEdited.current = false;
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
