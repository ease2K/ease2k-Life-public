import Taro, { useDidShow, useDidHide, useUnload } from '@tarojs/taro'
import { View, Button, Text } from '@tarojs/components'
import { useSignals } from '@preact/signals-react/runtime'
import { useComputed, useSignal } from '@preact/signals-react'
import { useEffect, useRef } from 'react'
import CartLines from '../../components/CartLines'
import {
  addressText,
  customerSession,
  CustomerApiError,
  errorMessage,
  listAddresses,
  listCoupons,
  type DeliveryCoupon,
  quoteOrder,
  type Quote,
  submitOrder,
} from '../../api/customer'
import type { Address } from '../../api/customer'
import { businessDateTime, checkoutAddressId, deliverySlots, goBack } from '../../components/checkout-data'
import { fetchMenu, fetchShopStatus, formatPrice, shopStatusError, showShopClosed } from '../../components/menu'
import {
  cart,
  cartBusy,
  cartCount,
  cartError,
  cartReady,
  cartSubtotal,
  guestCart,
  importGuestCart,
  reloadCart,
} from '../../components/order-state'
import Choice from '../../components/Choice'
import { useCustomerChange } from '../../hooks/useCustomerChange'

// 每次返回结算页都重新核对地址和购物袋。
export default function CheckoutPage() {
  useSignals()

  const retry = useSignal(0)
  const preview = useSignal<{ key: string; quote?: Quote; error?: string }>()
  const addresses = useSignal<Address[]>([])
  const addressLoaded = useSignal(false)
  const remark = useSignal('')
  const delivery = useSignal('')
  const tableware = useSignal('none')
  const now = useSignal(Date.now())
  const slots = useComputed(() => deliverySlots(now.value))
  const loading = useSignal(false)
  const shopOpen = useSignal(false)
  const importing = useSignal(false)
  const uncertain = useSignal(false)
  const submitting = useSignal(false)
  const error = useSignal('')
  const selectedAddress = useComputed(
    () =>
      addresses.value.find((address) => address.id === checkoutAddressId.value) ??
      addresses.value.find((address) => address.isDefault === 1) ??
      (addresses.value.length === 1 ? addresses.value[0] : undefined),
  )
  const coupons = useSignal<DeliveryCoupon[]>([])
  const couponId = useSignal('')
  const couponError = useSignal(false)
  const couponLoading = useSignal(false)
  // 门槛只比较商品金额。同面额券按活动名称区分，失效时需重新确认。
  const eligible = useComputed(() => coupons.value.filter((c) => c.minimum <= cartSubtotal.value))
  const chosen = useComputed(() => eligible.value.find((c) => String(c.id) === couponId.value))
  // 仅显示与本次地址、购物袋和选券匹配的结果，切换时立即禁用旧报价。
  const key = useComputed(() => {
    if (!shopOpen.value || !addressLoaded.value || !selectedAddress.value || !cartReady.value ||
        !cartCount.value || loading.value || importing.value || couponLoading.value ||
        (couponId.value && !chosen.value)) return ''
    return JSON.stringify([selectedAddress.value.id, cartSnapshot(), couponId.value, delivery.value, retry.value])
  })
  const current = useComputed(() => preview.value?.key === key.value ? preview.value : undefined)
  const quote = useComputed(() => current.value?.quote)
  const inputKey = key.value
  useEffect(() => {
    if (!inputKey || !selectedAddress.value) return
    preview.value = undefined
    let active = true
    const subtotal = cartSubtotal.value
    void quoteOrder({
      addressBookId: selectedAddress.value.id,
      couponId: chosen.value?.id,
      deliveryStatus: delivery.value ? 0 : 1,
      estimatedDeliveryTime: delivery.value || businessDateTime(),
    }).then((result) => {
      if (!active) return
      preview.value = result.fees.subtotal === subtotal
        ? { key: inputKey, quote: result }
        : { key: inputKey, error: '购物袋已变化，请重新加载。' }
    }).catch((reason) => {
      if (active) preview.value = { key: inputKey, error: errorMessage(reason) }
    })
    return () => { active = false }
  }, [inputKey])
  const timer = useRef<ReturnType<typeof setInterval>>()

  useDidShow(() => {
    now.value = Date.now()
    clearInterval(timer.current)
    timer.current = setInterval(() => {
      now.value = Date.now()
    }, 15_000)
    void load()
  })
  useDidHide(() => clearInterval(timer.current))
  useUnload(() => clearInterval(timer.current))
  useCustomerChange(() => {
    uncertain.value = false
    coupons.value = []
    couponId.value = ''
    couponError.value = false
    preview.value = undefined
    addresses.value = []
    addressLoaded.value = false
  })

  async function refreshCoupons() {
    if (customerSession.value?.kind !== 'life' || couponLoading.value || submitting.value) return
    couponLoading.value = true
    couponError.value = false
    try {
      coupons.value = await listCoupons()
    } catch {
      coupons.value = []
      couponError.value = true
    } finally {
      couponLoading.value = false
    }
  }

  async function load() {
    if (loading.value) return
    preview.value = undefined
    loading.value = true
    shopOpen.value = false
    addressLoaded.value = false
    error.value = ''
    try {
      const open = await fetchShopStatus().catch(() => null)
      if (open === null) {
        error.value = shopStatusError
        return
      }
      if (!open) {
        error.value = '本店已打烊，暂时无法下单。'
        Taro.reLaunch({ url: '/pages/index/index', fail: showShopClosed })
        return
      }
      shopOpen.value = true
      const [addressResult] = await Promise.allSettled([listAddresses(), reloadCart(), refreshCoupons()])
      if (addressResult.status === 'rejected') throw addressResult.reason
      addresses.value = addressResult.value
      addressLoaded.value = true
    } catch (reason) {
      error.value = errorMessage(reason)
    } finally {
      loading.value = false
    }
  }

  function pickAddress() {
    Taro.navigateTo({ url: '/pages/address/index?select=1' })
  }

  function showOrders() {
    Taro.navigateTo({ url: '/pages/orders/index' })
  }

  async function importSelections() {
    if (!shopOpen.value || importing.value || submitting.value) return
    importing.value = true
    error.value = ''
    try {
      await importGuestCart((await fetchMenu()).items)
    } catch (reason) {
      error.value = errorMessage(reason)
    } finally {
      importing.value = false
    }
  }

  function cartSnapshot() {
    return JSON.stringify(
      cart.value
        .map((line) => [line.key, line.quantity, line.unitPrice])
        .sort((a, b) => String(a[0]).localeCompare(String(b[0]))),
    )
  }

  // 重新读取购物袋并核对价格、数量和预约时间后提交。
  async function submit() {
    if (
      uncertain.value ||
      !shopOpen.value ||
      couponLoading.value ||
      submitting.value ||
      importing.value ||
      loading.value ||
      !cartReady.value ||
      !addressLoaded.value ||
      !cartCount.value
    )
      return
    const confirmed = quote.value
    if (!confirmed) return
    const address = selectedAddress.value
    if (!address) {
      error.value = '请选择收货地址。'
      return
    }
    if (delivery.value && delivery.value <= businessDateTime()) {
      error.value = '预约时间已过，请重新选择配送时间。'
      return
    }

    error.value = ''
    submitting.value = true
    let requested = false
    try {
      const selected = cartSnapshot()
      if (!(await reloadCart())) return
      if (selected !== cartSnapshot()) {
        error.value = '购物袋已更新，请核对商品后重新提交。'
        return
      }
      const currentTime = businessDateTime()
      if (delivery.value && delivery.value <= currentTime) {
        error.value = '预约时间已过，请重新选择配送时间。'
        return
      }
      const estimatedDeliveryTime = delivery.value || currentTime
      const tablewareNumber =
        tableware.value === 'by-meal' ? cartCount.value : tableware.value === 'none' ? 0 : Number(tableware.value)
      if (couponId.value && !chosen.value) {
        error.value = '所选外卖券已不可用，请重新选择。'
        return
      }
      requested = true
      const order = await submitOrder({
        addressBookId: address.id,
        couponId: chosen.value?.id,
        remark: remark.value.trim(),
        estimatedDeliveryTime,
        deliveryStatus: delivery.value ? 0 : 1,
        tablewareStatus: tableware.value === 'by-meal' ? 1 : 0,
        tablewareNumber,
        quoteKey: confirmed.quoteKey,
      })
      checkoutAddressId.value = null
      void reloadCart()
      Taro.redirectTo({
        url: '/pages/orders/detail?id=' + order.id,
        fail: () => {
          Taro.reLaunch({ url: '/pages/orders/index' })
        },
      })
    } catch (reason) {
      // 请求已发出但未收到明确结果时，停止试算和重提，先让用户核对订单。
      if (requested && !(reason instanceof CustomerApiError)) {
        uncertain.value = true
        return
      }
      error.value = errorMessage(reason)
      if (requested) {
        retry.value++
        await Promise.all([reloadCart(), refreshCoupons()])
      }
    } finally {
      submitting.value = false
    }
  }

  // 用订单列表替换当前页，返回时不会重新进入这笔未确认的结算。
  if (uncertain.value) return (
    <View className="shell order-page ui-main">
      <View className="order-panel">
        <View className="ui-h1">订单提交结果待确认</View>
        <View role="alert">暂时无法确认是否下单成功。请先核对最新订单，避免重复下单。</View>
        <Button className="primary control" onClick={() => Taro.redirectTo({
          url: '/pages/orders/index', fail: showOrders,
        })}>查看我的订单</Button>
      </View>
    </View>
  )

  const emptyCart = shopOpen.value && !loading.value && !error.value && !cartError.value && cartReady.value && !cartCount.value
  return (
    <View className="shell order-page ui-main">
      <View className="order-header">
        {!emptyCart && (
          <Button className="quiet control" disabled={submitting.value} onClick={() => goBack()}>
            返回菜单
          </Button>
        )}
        <View className="ui-h1">确认订单</View>
      </View>
      {shopOpen.value && guestCart.value.length ? (
        <View className="order-panel import-panel">
          <View className="ui-p">
            此浏览器还有 {guestCart.value.reduce((sum, item) => sum + item.quantity, 0)}{' '}
            件选品。导入时，同规格商品保留两边较大的数量。
          </View>
          <Button
            className="quiet control"
            disabled={
              !customerSession.value || loading.value || importing.value || cartBusy.value || submitting.value
            }
            onClick={importSelections}
          >
            {importing.value ? '正在导入…' : '导入本机选品'}
          </Button>
        </View>
      ) : null}
      {loading.value ? (
        <View className="life-loading" role="status">
          {shopOpen.value ? '正在读取地址簿和购物袋…' : '正在查询营业状态…'}
        </View>
      ) : null}
      {error.value || cartError.value ? (
        <View className="life-error checkout-alert" role="alert">
          <Text className="life-message">{error.value || cartError.value}</Text>
          {!cartReady.value || !addressLoaded.value ? (
            <Button className="life-action control" disabled={loading.value || cartBusy.value} onClick={() => load()}>
              重新加载
            </Button>
          ) : null}
          <Button className="life-action control" onClick={showOrders}>
            我的订单
          </Button>
        </View>
      ) : null}
      {/* 空购物袋保留正文入口，正常结算仍通过页头返回。 */}
      {emptyCart ? (
        <View className="life-empty" role="status">
          购物袋还是空的
          <Button className="life-action control" onClick={() => Taro.reLaunch({ url: '/pages/index/index' })}>
            返回菜单
          </Button>
        </View>
      ) : null}
      {shopOpen.value && cartCount.value ? (
        <View className="checkout-layout">
          <View className="order-panel" aria-labelledby="delivery-title">
            <View className="ui-h2" id="delivery-title">
              收货信息
            </View>
            <View className="checkout-address">
              {selectedAddress.value ? (
                <View className="row-container">
                  <View className="ui-p">
                    <Text className="ui-strong">{selectedAddress.value.consignee}</Text>{' '}
                    {selectedAddress.value.phone}
                  </View>
                  <View className="ui-p">{addressText(selectedAddress.value)}</View>
                </View>
              ) : null}
              <Button className="quiet control" disabled={submitting.value} onClick={pickAddress}>
                {selectedAddress.value ? '更换地址' : '选择收货地址'}
              </Button>
            </View>
            <View className="order-field">
              <Text>配送时间</Text>
              <Choice
                disabled={submitting.value}
                value={String(delivery.value)}
                options={[['', '立即配送'], ...slots.value.map((slot) => [slot.value, slot.label])]}
                onChange={(value) => {
                  delivery.value = value
                }}
              />
            </View>
            <View className="order-field">
              <Text>餐具份数</Text>
              <Choice
                disabled={submitting.value}
                value={String(tableware.value)}
                options={[
                  ['none', '无需餐具'],
                  ['by-meal', '按餐量提供'],
                  ...Array.from({ length: 10 }, (_, i) => [String(i + 1), i + 1 + ' 份']),
                ]}
                onChange={(value) => {
                  tableware.value = value
                }}
              />
            </View>
            <View className="order-field">
              <Text>备注（选填）</Text>
              {/* H5 使用原生文本框，避免高度受限时 Taro 反复测量行数阻塞页面。 */}
              <textarea
                aria-label="备注（选填）"
                className="order-input order-remark"
                placeholder="如少盐、不要葱"
                maxLength={120}
                value={remark.value}
                disabled={submitting.value}
                onChange={(event) => {
                  remark.value = event.currentTarget.value
                }}
              />
            </View>
          </View>
          <View className="order-panel" aria-labelledby="summary-title">
            <View className="ui-h2" id="summary-title">
              订单明细
            </View>
            <CartLines lines={cart.value}></CartLines>
            {customerSession.value?.kind === 'life' && (
              <View>
                <View className="ui-h2">本店外卖券</View>
                {couponLoading.value && !loading.value && <View className="life-loading" role="status">正在加载外卖券…</View>}
                {couponError.value && (
                  <View className="life-error" role="alert">
                    <Text className="life-message">外卖券加载失败。</Text>
                    <Button className="life-action control" disabled={submitting.value} onClick={refreshCoupons}>重新加载</Button>
                  </View>
                )}
                <Choice value={couponId.value} disabled={loading.value || couponLoading.value || submitting.value}
                  options={[['', '不使用外卖券'], ...eligible.value.map((c) =>
                    [String(c.id), (c.title ? c.title + ' · ' : '') + '满 ¥' + formatPrice(c.minimum) + ' 减 ¥' + formatPrice(c.discount)])]}
                  fallback="所选券不可用，请重新选择" onChange={(value) => { couponId.value = value }} />
                {couponId.value && !chosen.value && <Button disabled={submitting.value}
                  onClick={() => { couponId.value = '' }}>取消用券</Button>}
                {!couponLoading.value && !couponError.value && !coupons.value.length && <View className="order-note">暂无可用券，可到点评店铺页领券。</View>}
                {coupons.value.filter((c) => c.minimum > cartSubtotal.value).map((c) => (
                  <View className="order-note" key={c.id}>商品再买 ¥{formatPrice(c.minimum - cartSubtotal.value)} 可减 ¥{formatPrice(c.discount)}</View>
                ))}
              </View>
            )}
            {quote.value ? <>
              <View className="order-fees">
                {chosen.value && <View className="row-container">
                  <View className="ui-dt">外卖券抵扣</View>
                  <View className="ui-dd">−¥{formatPrice(quote.value.fees.discount)}</View>
                </View>}
                <View className="row-container">
                  <View className="ui-dt">菜品小计</View>
                  <View className="ui-dd">¥{formatPrice(quote.value.fees.subtotal)}</View>
                </View>
                <View className="row-container">
                  <View className="ui-dt">配送费</View>
                  <View className="ui-dd">¥{formatPrice(quote.value.fees.delivery)}</View>
                </View>
                <View className="row-container">
                  <View className="ui-dt">打包费</View>
                  <View className="ui-dd">¥{formatPrice(quote.value.fees.packing)}</View>
                </View>
              </View>
              <View className="bag-total">
                <Text>应付{chosen.value ? " · 已优惠 ¥" + formatPrice(quote.value.fees.discount) : ""}</Text>
                <Text className="price ui-strong">¥{formatPrice(quote.value.fees.total)}</Text>
              </View>
            </> : current.value?.error ? (
              <View className="life-error checkout-alert" role="alert">
                <Text className="life-message">{current.value.error}</Text>
                <Button className="life-action control" onClick={() => load()}>重新试算</Button>
              </View>
            ) : <View className="order-note" role="status">
              {!selectedAddress.value ? '选择地址后计算配送费用' : couponId.value && !chosen.value ? '请重新选择外卖券' : '正在核算费用…'}
            </View>}
            <Button
              className="primary control"
              onClick={submit}
              disabled={
                loading.value ||
                couponLoading.value ||
                importing.value ||
                submitting.value ||
                cartBusy.value ||
                !quote.value ||
                !cartReady.value ||
                !addressLoaded.value
              }
            >
              {submitting.value ? '正在提交…' : '提交订单'}
            </Button>
          </View>
        </View>
      ) : null}
    </View>
  )
}
