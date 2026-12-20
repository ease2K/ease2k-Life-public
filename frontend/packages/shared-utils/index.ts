// 只在展示时换算，结算比较和抵扣仍用整数分。
export function yuanFromFen(fen: number): number {
  return fen / 100
}
