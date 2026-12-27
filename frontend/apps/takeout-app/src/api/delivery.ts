import { endpoint } from './platform'

// 门店地址与菜单使用同一个服务地址。
export async function getDeliverySettings() {
  const response = await fetch(endpoint('/user/shop/delivery'), { signal: AbortSignal.timeout(25_000) })
  const result: { code: number; data: { name?: string; storeAddress: string } } = await response.json()
  if (response.status !== 200 || result?.code !== 1 || !result.data) throw new Error('暂时无法获取门店信息')
  return result.data
}
