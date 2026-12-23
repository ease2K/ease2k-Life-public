// 满减门槛和抵扣金额均以分计，券包状态仅在点评侧出现。
export interface DeliveryCoupon {
  title?: string
  id: number
  minimum: number
  discount: number
}

// 状态 3 表示商家已接单，顾客与商家各自决定展示文案。
export const orderStatus = {
  unpaid: 1, pending: 2, accepted: 3, delivering: 4, completed: 5, cancelled: 6,
} as const

// 顾客关心商家是否接单，店员关心下一步要做什么。
export const customerOrderLabels: Readonly<Record<number, string>> = {
  [orderStatus.unpaid]: '待付款',
  [orderStatus.pending]: '待接单',
  [orderStatus.accepted]: '已接单',
  [orderStatus.delivering]: '派送中',
  [orderStatus.completed]: '已完成',
  [orderStatus.cancelled]: '已取消',
}
export const merchantOrderLabels: Readonly<Record<number, string>> = {
  ...customerOrderLabels, [orderStatus.accepted]: '待派送',
}

// 拒单与主动取消共用订单终态，进度中仍要区分发生过的操作。
export const orderEventLabels: Readonly<Record<string, string>> = {
  ORDER_CREATED: '提交订单', ORDER_PAID: '支付成功', ORDER_CONFIRMED: '商家接单',
  ORDER_DELIVERING: '开始派送', ORDER_COMPLETED: '订单完成', ORDER_REJECTED: '商家拒单', ORDER_CANCELLED: '订单取消',
}

// 点评公开响应仅展示已购内容，订单编号只在商家后台返回。
export interface OrderReview {
  rating: number
  content: string
  createdAt: string
  reply?: string
  repliedAt?: string
}
export interface ReviewPage {
  total: number
  average: number
  records: OrderReview[]
}

// 售后独立于履约，申请中的金额尚未从营业额扣除。
export const refundStates = {
  PENDING: '待商家审核', REJECTED: '商家已拒绝', APPEALED: '待平台裁决',
  REFUNDED: '已模拟退款', CLOSED: '平台已驳回',
} as const
export interface Refund {
  paid: string | number
  state: keyof typeof refundStates
  amount: string | number
  reason: string
  createdAt: string
  merchantNote?: string
  merchantAt?: string
  appeal?: string
  appealedAt?: string
  platformNote?: string
  platformAt?: string
}
