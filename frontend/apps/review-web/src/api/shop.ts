import { categoryList } from "../utils/shopCategories";
import { useQuery } from "@tanstack/react-query";
import { request, useCity } from "./request";
import { usePages } from "../hooks/usePages";
import type { Shop } from "../types/models";

export function useTypes() {
  return useQuery({
    queryKey: ["types"],
    select: categoryList,
    queryFn: () => request<{ id: number; name: string }[]>("/shop-type/list"),
  });
}
export function useShop(id: number) {
  return useQuery({
    queryKey: ["shop", id],
    queryFn: () => request<Shop | null>("/shop/" + id),
    enabled: id > 0,
  });
}

export type Nearby = { x: number; y: number; radius: number };

// 城市推荐在本机完成，只有用户选择距离排序时才向商铺接口发送坐标。
export function locate(): Promise<GeolocationCoordinates> {
  return new Promise((resolve, reject) => {
    if (!navigator.geolocation) {
      reject(new Error("当前环境不支持定位"));
      return;
    }
    navigator.geolocation.getCurrentPosition(
      ({ coords }) => resolve(coords),
      (error) =>
        reject(new Error(error.code === 1 ? "定位权限未开启" : "定位失败")),
      { timeout: 10000 },
    );
  });
}

export function useShops(
  typeId = 0,
  name = "",
  enabled = true,
  nearby?: Nearby,
) {
  // 城市参与分页缓存键，切换时不会混用其他城市的结果。
  const city = useCity((state) => state.city) || undefined;
  const byType = !!typeId || !!nearby;
  return usePages<Shop>(
    byType ? "/shop/of/type" : "/shop/of/name",
    byType ? { typeId, city, ...nearby } : { name, city },
    byType ? 5 : 10,
    enabled,
    nearby ? 100 : Infinity,
  );
}
