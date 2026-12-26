export type Id = number | string

export interface Session {
  id: Id
  userName: string
  name: string
  token: string
}

export const employeePermissions = [
  { code: 'DASHBOARD', label: '工作台' },
  { code: 'ORDER_VIEW', label: '查看订单和接收通知' },
  { code: 'ORDER_PROCESS', label: '接单、派送和完成订单' },
  { code: 'ORDER_CANCEL', label: '拒单、取消及相应退款' },
  { code: 'CATALOG_VIEW', label: '查看菜单和库存' },
  { code: 'CATALOG_EDIT', label: '编辑商品、价格和分类' },
  { code: 'STOCK_EDIT', label: '调整库存' },
  { code: 'VOUCHER_VERIFY', label: '查看并核销到店券' },
  { code: 'REPORTS', label: '数据统计' },
  { code: 'SHOP_STATUS', label: '切换营业状态' },
] as const

export type EmployeePermission = typeof employeePermissions[number]['code']

// 管理端根据账号类型和业务权限显示对应功能。
// 将旧整组授权展开为独立选项，保存时不再附带隐含整组写权限的旧代码。
export function expanded(codes: string[] = []): EmployeePermission[] {
  const enabled = new Set(codes)
  if (enabled.has('ORDERS')) ['ORDER_VIEW', 'ORDER_PROCESS', 'ORDER_CANCEL'].forEach(code => enabled.add(code))
  if (enabled.has('CATALOG')) ['CATALOG_VIEW', 'CATALOG_EDIT', 'STOCK_EDIT'].forEach(code => enabled.add(code))
  return employeePermissions.map(item => item.code).filter(code => enabled.has(code))
}

export interface EmployeeAccess {
  mustChange?: boolean
  role?: 'PLATFORM' | 'OWNER' | 'STAFF'
  admin: boolean
  permissions: EmployeePermission[]
}

export interface Page<T> {
  total: number
  records: T[]
}

export interface Employee {
  lastLogin?: string
  lastIp?: string
  mustChange?: boolean
  // 列表返回账号角色与当前授权，详情仍兼容旧版接口。
  role?: 'OWNER' | 'STAFF'
  permissions?: EmployeePermission[]
  id: Id
  name: string
  username: string
  phone: string
  sex: string
  idNumber: string
  status: number
  updateTime?: string
}

export interface Category {
  id: Id
  name: string
  sort: number
  type: number
  status: number
  updateTime?: string
}

export interface Flavor {
  name: string
  value: string
}

export interface SetmealDish {
  dishId: Id
  name: string
  price: number
  copies: number
}

export interface Product {
  id: Id
  name: string
  categoryId: Id
  categoryName?: string
  price: number
  status: number
  description?: string
  image: string
  updateTime?: string
  flavors?: Flavor[]
  setmealDishes?: SetmealDish[]
}

export interface Order {
  id: Id
  number: string
  status: number
  orderTime: string
  amount: number
  phone?: string
  address?: string
  consignee?: string
  remark?: string
  orderDishes?: string
  cancelReason?: string
  rejectionReason?: string
  payStatus?: number
  checkoutTime?: string
  estimatedDeliveryTime?: string
  deliveryTime?: string
  // 订单提交时的费用快照，单位分。
  fees?: { delivery: number; packing: number; discount: number }
  packAmount?: number
  tablewareNumber?: number
  tablewareStatus?: number
  orderDetailList?: { id: Id; name: string; dishFlavor?: string; number: number; amount: number }[]
}
