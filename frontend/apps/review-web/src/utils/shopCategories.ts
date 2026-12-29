// 展示分区共用排序，不改变后端类型 ID 或商户归属。
export const shopGroups = [
  { name: "美食餐饮", ids: [1] },
  { name: "休闲娱乐", ids: [2, 8, 9] },
  { name: "运动健身", ids: [4] },
  { name: "亲子游玩", ids: [7] },
  { name: "美发美甲", ids: [3, 10] },
  { name: "放松护理", ids: [5, 6] },
];

const order = shopGroups.flatMap(group => group.ids);
const labels = new Map([
  ["丽人·美发", "美发造型"], ["美睫·美甲", "美甲美睫"],
  ["按摩·足疗", "按摩足疗"], ["美容SPA", "美容 SPA"],
  ["健身运动", "运动健身"], ["轰趴馆", "轰趴聚会"],
]);

export function categoryList(types: { id: number; name: string }[]) {
  // 新增类型沿用后台名称及相对顺序，避免旧客户端将其隐藏。
  const rank = (id: number) => order.includes(id) ? order.indexOf(id) : order.length;
  return types.map(t => ({ ...t, name: labels.get(t.name) ?? t.name }))
    .sort((a, b) => rank(a.id) - rank(b.id));
}
