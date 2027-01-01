import { captureNavigation, goBack, navigate, useActivePage } from '../../navigation'
import { useSignals } from '@preact/signals-react/runtime'
import { useComputed, useSignal } from '@preact/signals-react'
import { useEffect } from 'react'
import { resolveAddress } from './address'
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
import { businessDateTime, checkoutAddressId, deliverySlots } from '../../components/checkout-data'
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
  const selectedAddress = useComputed(() => resolveAddress(addresses.value, checkoutAddressId.value))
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

  useActivePage(() => {
    now.value = Date.now()
    const timer = setInterval(() => {
      now.value = Date.now()
    }, 15_000)
    void load()
    return () => {
      clearInterval(timer)
      // 地址簿覆盖结算页时停止旧地址试算，返回后等地址与购物袋重新加载。
      addressLoaded.value = false
      preview.value = undefined
    }
  })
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
    const stillHere = captureNavigation()
    couponLoading.value = true
    couponError.value = false
    try {
      const next = await listCoupons()
      if (!stillHere()) return
      coupons.value = next
    } catch {
      if (!stillHere()) return
      coupons.value = []
      couponError.value = true
    } finally {
      couponLoading.value = false
    }
  }

  async function load() {
    if (loading.value) return
    preview.value = undefined
    const stillHere = captureNavigation()
    loading.value = true
    shopOpen.value = false
    addressLoaded.value = false
    error.value = ''
    try {
      const open = await fetchShopStatus().catch(() => null)
      if (!stillHere()) return
      if (open === null) {
        error.value = shopStatusError
        return
      }
      if (!open) {
        error.value = '本店已打烊，暂时无法下单。'
        showShopClosed()
        navigate('/pages/index/index', 'reset')
        return
      }
      shopOpen.value = true
      const [addressResult] = await Promise.allSettled([listAddresses(), reloadCart(), refreshCoupons()])
      // 离开结算页后丢弃迟到响应，避免写入 addressLoaded 触发无效试算。
      if (!stillHere()) return
      if (addressResult.status === 'rejected') throw addressResult.reason
      addresses.value = addressResult.value
      addressLoaded.value = true
    } catch (reason) {
      if (!stillHere()) return
      error.value = errorMessage(reason)
    } finally {
      loading.value = false
    }
  }

  function pickAddress() {
    // 将当前展示的默认地址也纳入核对，避免删除后自动改送唯一剩余地址。
    if (selectedAddress.value) checkoutAddressId.value = selectedAddress.value.id
    navigate('/pages/address/index?select=1')
  }

  function showOrders() {
    navigate('/pages/orders/index')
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
    const stillHere = captureNavigation()
    submitting.value = true
    let requested = false
    try {
      const selected = cartSnapshot()
      // 浏览器返回不受页面按钮禁用限制，离开后不再从旧结算页发单。
      if (!(await reloadCart()) || !stillHere()) return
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
      // 已发送的订单仍然生效，刷新购物袋，但不覆盖新页面或清除新地址。
      void reloadCart()
      if (!stillHere()) {
        window.dispatchEvent(new Event('life:order-created'))
        return
      }
      checkoutAddressId.value = null
      navigate('/pages/orders/detail?id=' + order.id, 'replace')
    } catch (reason) {
      // 请求已发出但未收到明确结果时，停止试算和重提，先让用户核对订单。
      if (requested && !(reason instanceof CustomerApiError)) {
        if (stillHere()) uncertain.value = true
        else window.alert('暂时无法确认刚才的下单结果，请先核对我的订单，避免重复下单。')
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
    <div className="shell order-page ui-main">
      <div className="order-panel">
        <div className="ui-h1">订单提交结果待确认</div>
        <div role="alert">暂时无法确认是否下单成功。请先核对最新订单，避免重复下单。</div>
        <button className="primary control" onClick={() => navigate('/pages/orders/index', 'replace')}>查看我的订单</button>
      </div>
    </div>
  )

  const emptyCart = shopOpen.value && !loading.value && !error.value && !cartError.value && cartReady.value && !cartCount.value
  return (
    <div className="shell order-page ui-main">
      <div className="order-header">
        {!emptyCart && (
          <button className="quiet control" disabled={submitting.value} onClick={() => goBack()}>
            返回菜单
          </button>
        )}
        <div className="ui-h1">确认订单</div>
      </div>
      {shopOpen.value && guestCart.value.length ? (
        <div className="order-panel import-panel">
          <div className="ui-p">
            此浏览器还有 {guestCart.value.reduce((sum, item) => sum + item.quantity, 0)}{' '}
            件选品。导入时，同规格商品保留两边较大的数量。
          </div>
          <button
            className="quiet control"
            disabled={
              !customerSession.value || loading.value || importing.value || cartBusy.value || submitting.value
            }
            onClick={importSelections}
          >
            {importing.value ? '正在导入…' : '导入本机选品'}
          </button>
        </div>
      ) : null}
      {loading.value ? (
        <div className="life-loading" role="status">
          {shopOpen.value ? '正在读取地址簿和购物袋…' : '正在查询营业状态…'}
        </div>
      ) : null}
      {error.value || cartError.value ? (
        <div className="life-error checkout-alert" role="alert">
          <span className="life-message">{error.value || cartError.value}</span>
          {!cartReady.value || !addressLoaded.value ? (
            <button className="life-action control" disabled={loading.value || cartBusy.value} onClick={() => load()}>
              重新加载
            </button>
          ) : null}
          <button className="life-action control" onClick={showOrders}>
            我的订单
          </button>
        </div>
      ) : null}
      {/* 空购物袋保留正文入口，正常结算仍通过页头返回。 */}
      {emptyCart ? (
        <div className="life-empty" role="status">
          购物袋还是空的
          <button className="life-action control" onClick={() => navigate('/pages/index/index', 'reset')}>
            返回菜单
          </button>
        </div>
      ) : null}
      {shopOpen.value && cartCount.value ? (
        <div className="checkout-layout">
          <div className="order-panel" aria-labelledby="delivery-title">
            <div className="ui-h2" id="delivery-title">
              收货信息
            </div>
            <div className="checkout-address">
              {selectedAddress.value ? (
                <div className="row-container">
                  <div className="ui-p">
                    <span className="ui-strong">{selectedAddress.value.consignee}</span>{' '}
                    {selectedAddress.value.phone}
                  </div>
                  <div className="ui-p">{addressText(selectedAddress.value)}</div>
                </div>
              ) : addressLoaded.value && checkoutAddressId.value !== null ? (
                <div className="order-note" role="status">原收货地址已不可用，请重新选择。</div>
              ) : null}
              <button className="quiet control" disabled={submitting.value} onClick={pickAddress}>
                {selectedAddress.value ? '更换地址' : '选择收货地址'}
              </button>
            </div>
            <div className="order-field">
              <span>配送时间</span>
              <Choice
                disabled={submitting.value}
                value={String(delivery.value)}
                options={[['', '立即配送'], ...slots.value.map((slot) => [slot.value, slot.label])]}
                onChange={(value) => {
                  delivery.value = value
                }}
              />
            </div>
            <div className="order-field">
              <span>餐具份数</span>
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
            </div>
            <div className="order-field">
              <span>备注（选填）</span>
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
            </div>
          </div>
          <div className="order-panel" aria-labelledby="summary-title">
            <div className="ui-h2" id="summary-title">
              订单明细
            </div>
            <CartLines lines={cart.value}></CartLines>
            {customerSession.value?.kind === 'life' && (
              <div>
                <div className="ui-h2">本店外卖券</div>
                {couponLoading.value && !loading.value && <div className="life-loading" role="status">正在加载外卖券…</div>}
                {couponError.value && (
                  <div className="life-error" role="alert">
                    <span className="life-message">外卖券加载失败。</span>
                    <button className="life-action control" disabled={submitting.value} onClick={refreshCoupons}>重新加载</button>
                  </div>
                )}
                <Choice value={couponId.value} disabled={loading.value || couponLoading.value || submitting.value}
                  options={[['', '不使用外卖券'], ...eligible.value.map((c) =>
                    [String(c.id), (c.title ? c.title + ' · ' : '') + '满 ¥' + formatPrice(c.minimum) + ' 减 ¥' + formatPrice(c.discount)])]}
                  fallback="所选券不可用，请重新选择" onChange={(value) => { couponId.value = value }} />
                {couponId.value && !chosen.value && <button disabled={submitting.value}
                  onClick={() => { couponId.value = '' }}>取消用券</button>}
                {!couponLoading.value && !couponError.value && !coupons.value.length && <div className="order-note">暂无可用券，可到点评店铺页领券。</div>}
                {coupons.value.filter((c) => c.minimum > cartSubtotal.value).map((c) => (
                  <div className="order-note" key={c.id}>商品再买 ¥{formatPrice(c.minimum - cartSubtotal.value)} 可减 ¥{formatPrice(c.discount)}</div>
                ))}
              </div>
            )}
            {quote.value ? <>
              <div className="order-fees">
                {chosen.value && <div className="row-container">
                  <div className="ui-dt">外卖券抵扣</div>
                  <div className="ui-dd">−¥{formatPrice(quote.value.fees.discount)}</div>
                </div>}
                <div className="row-container">
                  <div className="ui-dt">菜品小计</div>
                  <div className="ui-dd">¥{formatPrice(quote.value.fees.subtotal)}</div>
                </div>
                <div className="row-container">
                  <div className="ui-dt">配送费</div>
                  <div className="ui-dd">¥{formatPrice(quote.value.fees.delivery)}</div>
                </div>
                <div className="row-container">
                  <div className="ui-dt">打包费</div>
                  <div className="ui-dd">¥{formatPrice(quote.value.fees.packing)}</div>
                </div>
              </div>
              <div className="bag-total">
                <span>应付{chosen.value ? " · 已优惠 ¥" + formatPrice(quote.value.fees.discount) : ""}</span>
                <span className="price ui-strong">¥{formatPrice(quote.value.fees.total)}</span>
              </div>
            </> : current.value?.error ? (
              <div className="life-error checkout-alert" role="alert">
                <span className="life-message">{current.value.error}</span>
                <button className="life-action control" onClick={() => load()}>重新试算</button>
              </div>
            ) : <div className="order-note" role="status">
              {!selectedAddress.value ? '选择地址后计算配送费用' : couponId.value && !chosen.value ? '请重新选择外卖券' : '正在核算费用…'}
            </div>}
            <button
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
            </button>
          </div>
        </div>
      ) : null}
    </div>
  )
}
