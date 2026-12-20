// 满减门槛和抵扣金额均以分计，券包状态仅在点评侧出现。
export interface DeliveryCoupon {
  id: number
  minimum: number
  discount: number
}

// 状态 3 表示商家已接单，顾客与商家各自决定展示文案。
export const orderStatus = {
  unpaid: 1, pending: 2, accepted: 3, delivering: 4, completed: 5, cancelled: 6,
} as const
