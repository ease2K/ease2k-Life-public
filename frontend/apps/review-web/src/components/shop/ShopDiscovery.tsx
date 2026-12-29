import { shopGroups } from "../../utils/shopCategories";
import { useState, useEffect, useRef } from "react";
import { Link } from "react-router-dom";
import {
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
} from "lucide-react";
import { locate, type Nearby, notify, useSession, useTypes } from "../../api";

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
// 未归入预设分区的新增分类仍可从发现页进入。
const scenes = shopGroups.map(group => ({ ...group, icon: icons[group.ids[0]] }));

export function Categories({ active = 0, home = false }) {
  const types = useTypes();
  const strip = useRef<HTMLElement>(null);
  const [scene, setScene] = useState(scenes[0].name);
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
  if (home) {
    const available = types.data ?? [];
    const groups = scenes.filter(group => available.some(t => group.ids.includes(t.id)));
    const extra = available.filter(t => !scenes.some(group => group.ids.includes(t.id)));
    if (extra.length) groups.push({ name: "更多生活", ids: extra.map(t => t.id), icon: Store });
    const selected = groups.find(item => item.name === scene) ?? groups[0];
    const entries = available.filter(t => selected?.ids.includes(t.id));
    return (
      <div className="homeCategories">
        <nav className="sceneCategories" aria-label="按消费场景浏览">
          {groups.map(({ name, icon: Icon }) => (
            <button
              key={name}
              className="sceneCategory"
              aria-pressed={selected?.name === name}
              onClick={() => setScene(name)}
            >
              <Icon aria-hidden="true" />
              {name}
            </button>
          ))}
          <Link className="sceneAll" to="/shops">
            全部分类
          </Link>
        </nav>
        <nav className="sceneSubcategories" aria-label={`${selected?.name ?? "商户"}分类`}>
          {entries.map((item) => (
            <Link key={item.id} to={`/shops?type=${item.id}`}>
              {item.name}
            </Link>
          ))}
          {types.isPending && <span role="status">正在加载分类…</span>}
          {!entries.length && types.isSuccess && <span>暂无可浏览分类</span>}
          {types.isError && (
            <button disabled={types.isFetching} onClick={() => types.refetch()}>
              重新加载分类
            </button>
          )}
        </nav>
      </div>
    );
  }
  return (
    <nav ref={strip} className="categories" aria-label="商户分类">
      {[{ id: 0, name: "全部商户" }, ...(types.data || [])].map((t) => {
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
export function useNearby(home = false) {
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
        <button
          className="pill"
          aria-pressed={!nearby && personal}
          disabled={locating}
          onClick={() => {
            setPosition(undefined);
            useSession.setState({ personal: true });
          }}
        >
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
