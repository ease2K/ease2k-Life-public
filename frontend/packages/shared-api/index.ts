// 仅约定相对路径。点评和 H5 分别处理代理、门店参数、身份与错误响应。
export const couponPaths = {
  offers: (shop?: number) => '/voucher/delivery/' + (shop ? 'shop/' + shop : 'mine'),
  claim: (id: number) => '/voucher/delivery/claim/' + id,
  available: '/user/order/coupons',
} as const
