import type { PropsWithChildren } from 'react'
// 在路由启动前校验 H5 门店，页面仍由 Taro 正常挂载。
import './api/platform'
import '@life/shared-theme'
import './styles/customer.css'

export default function App({ children }: PropsWithChildren) {
  return children
}
