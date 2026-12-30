// 复用外卖地址选择器的离线区划表，商铺目录仍用不带“市”的城市名。
import { provinces } from "../../../takeout-app/src/components/regions";

type District = [string, string];
type City = [string, string, District[]];
type Province = [string, string, City[]];

export const regions: Province[] = provinces.map(([code, name, cities]) => {
  // 重庆的区与县属于同一个直辖市，避免把“市辖区”或“县”写成城市。
  if (["11", "12", "31", "50"].includes(code))
    return [code, name, [[code, name, cities.flatMap(city => city[2])]]];
  return [code, name, cities.flatMap<City>(city =>
    city[1].includes("直辖县级")
      ? city[2].map(district => [district[0], district[1], [district]] as City)
      : [city],
  )];
});

export function cityName(name: string) {
  return name.length > 2 ? name.replace(/市$/, "") : name;
}

// 原有店铺可能使用商圈名，找不到区县时由编辑页保留原值。
export function matchCity(city: string, area: string) {
  if (!city) return;
  const matches = regions.flatMap(province =>
    province[2].filter(item => cityName(item[1]) === cityName(city))
      .map(item => ({ province, item })),
  );
  return matches.find(({ item }) => item[2].some(d => d[1] === area)) ?? matches[0];
}
