import { useQuery } from "@tanstack/react-query";
import { useRef, useState } from "react";
import { ChevronDown, LocateFixed, MapPin, X } from "lucide-react";
import { request, useCity, locate as getCoordinates } from "../../api";
import { writeStorage } from "../../utils/storage";
import centers from "../../constants/cities.json";

const popular = [
  "北京",
  "上海",
  "广州",
  "深圳",
  "成都",
  "武汉",
  "天津",
  "南京",
  "重庆",
  "西安",
  "长沙",
  "苏州",
];

// 在本机估算附近中心点，边界地区由用户确认，远离覆盖范围时不推荐。
function nearby({ latitude, longitude }: GeolocationCoordinates) {
  const scale = Math.cos((latitude * Math.PI) / 180);
  return Object.entries(centers)
    .map(([name, [x, y]]) => ({
      name,
      km: 111 * Math.hypot((x - longitude) * scale, y - latitude),
    }))
    .filter((item) => item.km <= 100)
    .sort((a, b) => a.km - b.km)
    .slice(0, 3)
    .map((item) => item.name);
}

export function CityPicker() {
  const { city } = useCity();
  const dialog = useRef<HTMLDialogElement>(null);
  const attempt = useRef(0);
  const [input, edit] = useState("");
  const [busy, setBusy] = useState(false);
  const [message, report] = useState("");
  const [suggestions, suggest] = useState<string[]>([]);
  const term = input.trim().replace(/市$/, "");
  // 手动选择可覆盖新城市，定位仍只使用本地已知的中心点。
  const [opened, setOpened] = useState(false);
  const cities = useQuery({
    queryKey: ["shop-cities"],
    queryFn: () => request<string[]>("/shop/of/cities"),
    enabled: opened,
    staleTime: 0,
  });
  const matches = [...new Set([...Object.keys(centers), ...(cities.data ?? [])])]
    .filter((name) => name.includes(term))
    .sort((a, b) => a.localeCompare(b, "zh-CN"));

  function select(name: string) {
    writeStorage("local", "review.city", name);
    useCity.setState({ city: name });
    dialog.current?.close();
  }

  async function locate() {
    const id = ++attempt.current;
    setBusy(true);
    report("");
    suggest([]);
    // 关闭后忽略延迟返回的结果，避免影响下一次选择。
    try {
      const coords = await getCoordinates();
      if (id !== attempt.current) return;
      const choices = nearby(coords);
      suggest(choices);
      report(
        choices.length ? "附近城市，请确认" : "未匹配到附近城市，请手动选择",
      );
    } catch (error) {
      if (id === attempt.current)
        report((error as Error).message + "，请手动选择");
    } finally {
      if (id === attempt.current) setBusy(false);
    }
  }

  function options(list: string[]) {
    return (
      <div className="cityOptions">
        {list.map((name) => (
          <button
            key={name}
            aria-pressed={city === name}
            onClick={() => select(name)}
          >
            {name}
          </button>
        ))}
      </div>
    );
  }

  return (
    <>
      <button
        className="row city"
        aria-haspopup="dialog"
        onClick={() => {
          setOpened(true);
          dialog.current?.showModal();
          dialog.current?.querySelector(".cityList")?.scrollTo(0, 0);
        }}
      >
        <MapPin size={16} />
        <span className="truncate">{city || "选择城市"}</span>
        <ChevronDown size={14} />
      </button>
      <dialog
        ref={dialog}
        aria-label="选择城市"
        className="cityDialog"
        onClose={() => {
          setOpened(false);
          attempt.current++;
          setBusy(false);
          report("");
          suggest([]);
          edit("");
        }}
      >
        <div className="between">
          <h2>选择城市</h2>
          <button aria-label="关闭" onClick={() => dialog.current?.close()}>
            <X size={20} />
          </button>
        </div>
        <input
          type="search"
          placeholder="搜索城市名称"
          aria-label="搜索城市名称"
          value={input}
          onChange={(event) => edit(event.target.value)}
        />
        <div className="between">
          <button className="row link" disabled={busy} onClick={locate}>
            <LocateFixed size={17} />
            {busy ? "定位中…" : "定位当前位置"}
          </button>
          <button className="link" onClick={() => select("")}>
            不限城市
          </button>
        </div>
        {/* 只滚动候选区，长列表中仍可直接搜索和关闭。 */}
        <div
          className="cityList"
          key={term}
          tabIndex={0}
          role="region"
          aria-label="候选城市"
        >
          <div role="status">{message}</div>
          {suggestions.length > 0 && options(suggestions)}
          {!term && (
            <>
              <h3>热门城市</h3>
              {options(popular)}
            </>
          )}
          <h3>{term ? "搜索结果" : "全部城市"}</h3>
          {matches.length ? (
            options(matches)
          ) : (
            <p className="muted">未找到城市，请尝试其他名称</p>
          )}
        </div>
      </dialog>
    </>
  );
}
