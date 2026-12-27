import { useActivePage } from '../../navigation'
import { shopId } from '../../api/platform'
import CustomerMenu from '../../components/CustomerMenu'
import { reloadCart } from '../../components/order-state'

// 从地址簿或订单页返回时按当前会话刷新购物袋。
export default function MenuPage() {
  useActivePage(() => {
    if (shopId) void reloadCart(true)
  })
  if (!shopId) return <div className="invalid-shop" role="alert">
    <div className="ui-h1">门店链接无效</div>
    <div>请从 Life 重新选择门店，或返回菜单。</div>
    <button className="primary control" onClick={() => {
      window.history.replaceState(null, '', '#/pages/index/index')
      window.location.reload()
    }}>返回菜单</button>
  </div>
  return <CustomerMenu />
}
