import { useRef, useState } from "react";
import { LocateFixed } from "lucide-react";
import { locate } from "../../utils/locate";
import { cityName, matchCity, regions } from "../../utils/shopRegions";

type Address = { city: string; area: string; address: string; x?: number; y?: number };

export function ShopAddress({ original, busy, setBusy }: {
  original: Address; busy: boolean; setBusy: (busy: boolean) => void;
}) {
  const initial = matchCity(original.city, original.area);
  const [province, setProvince] = useState(initial?.province[0] ?? "");
  const [city, setCity] = useState(initial?.item[0] ?? "");
  const [area, setArea] = useState(original.area);
  const [point, setPoint] = useState(original.x || original.y ? { x: original.x, y: original.y } : null);
  const [error, setError] = useState("");
  const attempt = useRef(0);
  const cities = regions.find(p => p[0] === province)?.[2] ?? [];
  const selected = cities.find(c => c[0] === city);
  const districts = selected?.[2] ?? [];
  const oldCity = !initial && !!original.city && !province;
  const oldArea = (oldCity || (!!initial && city === initial.item[0])) &&
    original.area && !districts.some(d => d[1] === original.area);

  // 地址有变时清掉旧位置，同时忽略仍在等待浏览器授权的旧请求。
  function clearPoint() {
    attempt.current++;
    setBusy(false);
    setPoint(null);
    setError("");
  }
  function chooseCity(code: string) {
    setCity(code);
    const options = regions.flatMap(p => p[2]).find(c => c[0] === code)?.[2];
    setArea(options?.length === 1 ? options[0][1] : "");
    clearPoint();
  }
  async function usePosition() {
    const id = ++attempt.current;
    setBusy(true);
    setError("");
    try {
      const { longitude: x, latitude: y } = await locate();
      if (id !== attempt.current) return;
      if (x < 0 || y < 0 || y > 85.05112878 || (!x && !y)) throw Error("当前位置不在服务范围内");
      setPoint({ x, y });
    } catch (e) {
      if (id === attempt.current) setError((e instanceof Error ? e.message : "定位失败") + "，可跳过定位");
    } finally {
      if (id === attempt.current) setBusy(false);
    }
  }
  return <>
    <div className="shop-fields districts">
      <label>省份 / 直辖市 <small>必填</small>
        <select required value={oldCity ? "legacy" : province} onChange={e => {
          const code = e.target.value;
          const options = regions.find(p => p[0] === code)?.[2] ?? [];
          setProvince(code);
          chooseCity(options.length === 1 ? options[0][0] : "");
        }}>
          <option value="">请选择省份</option>
          {oldCity && <option value="legacy">保留原地区</option>}
          {regions.map(([code, name]) => <option key={code} value={code}>{name}</option>)}
        </select>
      </label>
      <label>城市 <small>必填</small>
        <select required value={oldCity ? "legacy" : city} disabled={!province && !oldCity}
          onChange={e => chooseCity(e.target.value)}>
          <option value="">请选择城市</option>
          {oldCity && <option value="legacy">{original.city}</option>}
          {cities.map(([code, name]) => <option key={code} value={code}>{name}</option>)}
        </select>
        <input type="hidden" name="city" value={selected ? cityName(selected[1]) : oldCity ? original.city : ""} />
      </label>
      <label>区 / 县 <small>必填</small>
        <select required name="area" disabled={!selected && !oldCity} value={area}
          onChange={e => { setArea(e.target.value); clearPoint(); }}>
          <option value="">请选择区县</option>
          {oldArea && <option value={original.area}>{original.area}（原商圈）</option>}
          {districts.map(([code, name]) => <option key={code} value={name}>{name}</option>)}
        </select>
      </label>
    </div>
    <label>详细地址 <small>必填</small>
      <input name="address" required maxLength={255} pattern=".*\S.*" defaultValue={original.address}
        onChange={clearPoint} placeholder="街道、门牌号、楼栋及商铺号" />
    </label>
    <div className="shop-location">
      <div>
        <span>店铺定位 <small>选填</small></span>
        <p className="muted" role="status">{error || (point ? "已标记位置，提交后用于附近搜索" : "仅在店内使用。未定位也可提交，店铺将不参与附近排序。")}</p>
      </div>
      {point ? <button type="button" className="link" onClick={clearPoint}>移除定位</button> :
        <button type="button" className="button" onClick={busy ? clearPoint : usePosition}>
          <LocateFixed size={16} />{busy ? "取消定位" : "使用当前位置"}
        </button>}
      {point && <><input type="hidden" name="x" value={point.x} /><input type="hidden" name="y" value={point.y} /></>}
    </div>
  </>;
}
