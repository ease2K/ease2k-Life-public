import { useDidShow } from '@tarojs/taro'
import { Button, View } from '@tarojs/components'
import { shopId } from '../../api/platform'
import CustomerMenu from '../../components/CustomerMenu'
import { reloadCart } from '../../components/order-state'

// 从地址簿、订单或配对页返回时按当前会话刷新购物袋。
export default function MenuPage() {
  useDidShow(() => {
    if (shopId) void reloadCart(true)
  })
  if (!shopId) return <View className="invalid-shop" role="alert">
    <View className="ui-h1">门店链接无效</View>
    <View>请从 Life 重新选择门店，或返回菜单。</View>
    <Button className="primary control" onClick={() => {
      window.history.replaceState(null, '', '#/pages/index/index')
      window.location.reload()
    }}>返回菜单</Button>
  </View>
  return <CustomerMenu />
}
