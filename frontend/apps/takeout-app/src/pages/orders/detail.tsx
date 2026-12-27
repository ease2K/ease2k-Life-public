import { useContext } from 'react'
import { goBack, navigate, PageQuery, useActivePage } from '../../navigation'
import { orderEventLabels as eventLabels } from '@life/shared-types'
import { useSignals } from '@preact/signals-react/runtime'
import { useComputed, useSignal } from '@preact/signals-react'
import {
  cancelOrder,
  errorMessage,
  getOrder,
  getOrderTimeline,
  getDeliveryProgress,
  orderStatuses,
  payOrder,
  remindOrder,
  repeatOrder,
} from '../../api/customer'
import type { CustomerOrder } from '../../api/customer'
import type { OrderEvent } from '../../api/customer'
import RefundPanel from '../../components/RefundPanel'
import OrderFeedback from '../../components/OrderFeedback'
import CartLines from '../../components/CartLines'
import { paymentTimeLeft } from '../../components/checkout-data'
import { formatPrice } from '../../components/menu'
import { reloadCart } from '../../components/order-state'
import { useCustomerChange } from '../../hooks/useCustomerChange'

const deliveryLabels: Record<string, string> = {
  WAITING: '等待派单', OFFERED: '等待骑手接单', ACCEPTED: '骑手已接单，等待取餐', PICKED: '骑手配送中',
  SELF: '商家自送', DONE: '已送达',
}

// 仅页面可见时更新支付倒计时。
export default function OrderDetail() {
  useSignals()

  const id = Number(useContext(PageQuery).get('id'))
  const order = useSignal<CustomerOrder>()
  const delivery = useSignal<Awaited<ReturnType<typeof getDeliveryProgress>>>()
  const timeline = useSignal<OrderEvent[]>([])
  const loading = useSignal(false)
  // 同一时间只允许一项订单操作，仅正在执行的按钮切换文案。
  const pending = useSignal<'pay' | 'cancel' | 'repeat' | 'remind'>()
  const busy = useComputed(() => pending.value !== undefined)
  const error = useSignal('')
  const notice = useSignal('')
  const now = useSignal(Date.now())

  const timeLeft = useComputed(() =>
    order.value?.status === 1 ? paymentTimeLeft(order.value.orderTime, now.value) : null,
  )
  const canPay = useComputed(
    () => order.value?.status === 1 && order.value.payStatus === 0 && timeLeft.value !== 0,
  )
  const status = useComputed(() =>
    order.value?.status === 1 && timeLeft.value === 0
      ? '支付已超时'
      : orderStatuses[order.value?.status ?? 0] || '状态待确认',
  )
  const countdown = useComputed(() => {
    const seconds = timeLeft.value ?? 0
    return Math.floor(seconds / 60) + ':' + String(seconds % 60).padStart(2, '0')
  })
  const lines = useComputed(() =>
    (order.value?.orderDetailList ?? []).map((item) => ({
      key: String(item.id),
      itemKey: '',
      name: item.name,
      displayFlavor: item.dishFlavor,
      quantity: item.number,
      unitPrice: Math.round(Number(item.amount) * 100),
      options: [],
    })),
  )

  // 兼容未返回费用明细的旧接口。
  const deliveryFee = useComputed(() => order.value?.fees?.delivery ?? 600)
  const discount = useComputed(() => order.value
    ? order.value.fees?.discount ?? lines.value.reduce((sum, line) => sum + line.unitPrice * line.quantity, 0)
      + deliveryFee.value + order.value.packAmount * 100 - Math.round(Number(order.value.amount) * 100)
    : 0)

  useActivePage(() => {
    now.value = Date.now()
    const timer = setInterval(() => {
      now.value = Date.now()
    }, 1000)
    void load()
    return () => clearInterval(timer)
  })
  useCustomerChange(() => {
    delivery.value = undefined
    timeline.value = []
    order.value = undefined
  })

  async function load(showError = true) {
    if (!Number.isSafeInteger(id) || id <= 0) {
      error.value = '订单号无效。'
      return false
    }
    loading.value = true
    if (showError) error.value = ''
    try {
      order.value = await getOrder(id)
      // 时间线异步到达，加载失败不阻塞支付或取消。
      const current = order.value
      timeline.value = []
      delivery.value = undefined
      // 旧请求不得覆盖另一笔订单，配送信息暂不可用时仍展示原履约进度。
      if ([3, 4, 5].includes(current.status)) {
        void getDeliveryProgress(current.id).then(data => {
          if (current === order.value) delivery.value = data
        }).catch(() => undefined)
      }
      void getOrderTimeline(current.id).then((events) => {
        if (current === order.value) timeline.value = events
      }).catch(() => undefined)
      return true
    } catch (reason) {
      if (showError) error.value = errorMessage(reason)
      return false
    } finally {
      loading.value = false
    }
  }

  async function pay() {
    const current = order.value
    if (!current || !canPay.value || busy.value) return
    pending.value = 'pay'
    notice.value = ''
    error.value = ''
    try {
      await payOrder(current.number)
      notice.value = '模拟支付成功。'
      await load()
    } catch (reason) {
      if ((await load(false)) && order.value?.payStatus === 1) notice.value = '订单已支付。'
      else error.value = errorMessage(reason)
    } finally {
      pending.value = undefined
    }
  }

  async function action(kind: 'cancel' | 'repeat' | 'remind', operation: () => Promise<void>, message: string) {
    if (busy.value) return
    pending.value = kind
    error.value = ''
    notice.value = ''
    try {
      await operation()
      notice.value = message
      await load()
    } catch (reason) {
      error.value = errorMessage(reason)
    } finally {
      pending.value = undefined
    }
  }

  function confirmCancel() {
    if (!window.confirm('确定取消此订单？')) return
    void action('cancel', () => cancelOrder(id), '订单已取消。')
  }

  function confirmRepeat() {
    if (!window.confirm('上次订单的商品将替换当前账号的购物袋。')) return
    void action('repeat', async () => {
      await repeatOrder(id)
      await reloadCart()
      navigate('/pages/index/index', 'reset')
    }, '已加入购物袋。')
  }

  return (
    <div className="shell order-page ui-main">
      <div className="order-header">
        <button className="quiet control" disabled={busy.value} onClick={() => goBack('/pages/orders/index')}>
          返回
        </button>
        <div className="ui-h1">订单详情</div>
      </div>
      {loading.value ? (
        <div className="life-loading" role="status">
          正在加载订单…
        </div>
      ) : null}
      {notice.value ? (
        <div className="life-success" role="status">
          {notice.value}
        </div>
      ) : null}
      {error.value ? (
        <div className="life-error checkout-alert" role="alert">
          <span className="life-message">{error.value}</span>
          <button className="life-action control" disabled={loading.value || busy.value} onClick={() => load()}>
            重新加载
          </button>
        </div>
      ) : null}
      {order.value ? (
        <div className="checkout-layout">
          <div className="order-panel">
            <div className="ui-h2">{status.value}</div>
            {canPay.value && timeLeft.value !== null ? (
              <div className="order-note ui-p">剩余支付时间 {countdown.value}</div>
            ) : null}
            {delivery.value && <div className="order-note ui-p">
              {deliveryLabels[delivery.value.state]}{delivery.value.name ? ' · ' + delivery.value.name : ''}
            </div>}
            {timeline.value.length ? <div className="order-fees">
              <div className="ui-h2">订单进度</div>
              {timeline.value.map((event) => (
                <div key={event.eventType} className="row-container">
                  <div className="ui-dt">{eventLabels[event.eventType] ?? '状态更新'}</div>
                  <div className="ui-dd">{event.occurredAt.replace('T', ' ')}</div>
                </div>
              ))}
            </div> : null}
            <div className="order-fees">
              {discount.value > 0 && <div className="row-container">
                <div className="ui-dt">外卖券抵扣</div>
                <div className="ui-dd">−¥{formatPrice(discount.value)}</div>
              </div>}
              <div className="row-container">
                <div className="ui-dt">订单号</div>
                <div className="ui-dd">{order.value.number}</div>
              </div>
              <div className="row-container">
                <div className="ui-dt">下单时间</div>
                <div className="ui-dd">{order.value.orderTime}</div>
              </div>
              <div className="row-container">
                <div className="ui-dt">收货地址</div>
                <div className="ui-dd">{order.value.address}</div>
              </div>
              {order.value.consignee || order.value.phone ? (
                <div className="row-container">
                  <div className="ui-dt">收货人</div>
                  <div className="ui-dd">
                    {order.value.consignee} {order.value.phone}
                  </div>
                </div>
              ) : null}
              <div className="row-container">
                <div className="ui-dt">配送时间</div>
                <div className="ui-dd">
                  {order.value.deliveryStatus === 1 ? '立即配送' : order.value.estimatedDeliveryTime}
                </div>
              </div>
              <div className="row-container">
                <div className="ui-dt">餐具</div>
                <div className="ui-dd">
                  {order.value.tablewareStatus === 1
                    ? '按餐量提供'
                    : order.value.tablewareNumber
                      ? order.value.tablewareNumber + ' 份'
                      : '无需餐具'}
                </div>
              </div>
              {order.value.remark ? (
                <div className="row-container">
                  <div className="ui-dt">备注</div>
                  <div className="ui-dd">{order.value.remark}</div>
                </div>
              ) : null}
            </div>
          </div>
          <div className="order-panel">
            <div className="ui-h2">订单明细</div>
            <CartLines lines={lines.value}></CartLines>
            <div className="order-fees">
              <div className="row-container">
                <div className="ui-dt">配送费</div>
                <div className="ui-dd">¥{formatPrice(deliveryFee.value)}</div>
              </div>
              <div className="row-container">
                <div className="ui-dt">打包费</div>
                <div className="ui-dd">¥{formatPrice(order.value.fees?.packing ?? order.value.packAmount * 100)}</div>
              </div>
            </div>
            <div className="bag-total">
              <span>{canPay.value ? '待支付' : '订单金额'}</span>
              <span className="price ui-strong">¥{formatPrice(Math.round(Number(order.value.amount) * 100))}</span>
            </div>
            {canPay.value ? (
              <button className="primary control" disabled={busy.value || loading.value} onClick={pay}>
                {pending.value === 'pay' ? '正在支付…' : '模拟支付'}
              </button>
            ) : null}
            <div className="order-actions">
              {order.value.status === 2 ? (
                <button
                  className="quiet control"
                  disabled={busy.value || loading.value}
                  onClick={() => {
                    action('remind', () => remindOrder(id), '已提醒商家。')
                  }}
                >
                  {pending.value === 'remind' ? '正在催单…' : '催单'}
                </button>
              ) : null}
              {order.value.status === 1 || order.value.status === 2 ? (
                <button className="quiet control" disabled={busy.value || loading.value} onClick={confirmCancel}>
                  {pending.value === 'cancel' ? '正在取消…' : '取消订单'}
                </button>
              ) : null}
              {order.value.status === 5 || order.value.status === 6 ? (
                <button className="quiet control" disabled={busy.value || loading.value} onClick={confirmRepeat}>
                  {pending.value === 'repeat' ? '正在加入购物袋…' : '再来一单'}
                </button>
              ) : null}
            </div>
          </div>
          {order.value.status === 5 && order.value.payStatus === 1 &&
            <>
              {order.value.payMethod === 3 && Number(order.value.amount) > 0 && <RefundPanel key={'refund-' + order.value.id} id={order.value.id} />}
              <OrderFeedback key={order.value.id} id={order.value.id} />
            </>}
        </div>
      ) : null}
    </div>
  )
}
