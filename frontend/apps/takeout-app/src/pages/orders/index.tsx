import { goBack, navigate, useActivePage } from '../../navigation'
import { useSignals } from '@preact/signals-react/runtime'
import { useSignal } from '@preact/signals-react'
import { useRef } from 'react'
import { errorMessage, listOrders, orderPageSize, orderStatuses } from '../../api/customer'
import type { CustomerOrder } from '../../api/customer'
import { mergeOrderPage } from './paging'
import CartLines from '../../components/CartLines'
import { formatPrice } from '../../components/menu'
import { drafts } from '../../components/order-state'
import Choice from '../../components/Choice'
import { useCustomerChange } from '../../hooks/useCustomerChange'

// 切换筛选条件时丢弃上一次请求的分页结果。
export default function OrdersPage() {
  useSignals()

  const orders = useSignal<CustomerOrder[]>([])
  const filter = useSignal<number>()
  const page = useSignal(0)
  const paging = useSignal<'done' | 'more' | 'changed'>('done')
  const loading = useSignal(true)
  const error = useSignal('')
  const dateFormat = { format: (time: number) => new Date(time).toLocaleString() }
  const revision = useRef(0)

  useActivePage(() => {
    // 列表可能早于上一页的下单响应到达，成功后按当前筛选重新读取。
    const refresh = () => { void load(true) }
    window.addEventListener('life:order-created', refresh)
    refresh()
    return () => window.removeEventListener('life:order-created', refresh)
  })
  useCustomerChange((current, previous) => {
    if (previous === undefined || current === previous) return
    orders.value = []
    page.value = 0
    paging.value = 'done'
  })

  async function load(reset: boolean) {
    if (!reset && loading.value) return
    const current = ++revision.current
    if (reset) {
      orders.value = []
      page.value = 0
      paging.value = 'done'
    }
    const nextPage = page.value + 1
    loading.value = true
    error.value = ''
    try {
      const result = await listOrders(nextPage, filter.value)
      if (current !== revision.current) return
      const merged = mergeOrderPage(orders.value, result.records, result.total, nextPage, orderPageSize)
      orders.value = merged.orders
      page.value = nextPage
      paging.value = merged.state
    } catch (reason) {
      if (current === revision.current) error.value = errorMessage(reason)
    } finally {
      if (current === revision.current) loading.value = false
    }
  }

  function filterOrders(value: string) {
    filter.value = value ? Number(value) : undefined
    void load(true)
  }

  function showOrder(id: number) {
    navigate('/pages/orders/detail?id=' + id)
  }

  return (
    <div className="shell order-page ui-main">
      <div className="order-header">
        <button className="quiet control" onClick={() => goBack()}>
          返回菜单
        </button>
        <div className="ui-h1">我的订单</div>
      </div>
      <div className="live-orders">
        <div className="order-field order-filter">
          <span>订单状态</span>
          <Choice
            value={String(filter.value ?? '')}
            options={[['', '全部'], ...Object.entries(orderStatuses)]}
            onChange={(value) => {
              filterOrders(value)
            }}
          />
        </div>
        {!loading.value && !error.value && paging.value === 'done' && !orders.value.length ? (
          <div className="life-empty" role="status">
            {filter.value ? (
              <>
                <span>暂无{orderStatuses[filter.value]}订单</span>
                <button className="life-action control" onClick={() => filterOrders('')}>清除筛选</button>
              </>
            ) : (
              <>
                <span>你还没有在本店下过单</span>
                <button className="life-action control" onClick={() => navigate('/pages/index/index', 'reset')}>
                  去点餐
                </button>
              </>
            )}
          </div>
        ) : null}
        {orders.value.length ? (
          <div className="draft-list">
            {orders.value.map((order) => (
              <div className="order-panel order-list-card" key={order.id}>
                <div className="row-container">
                  <div className="ui-h2">
                    {order.orderDishes || order.orderDetailList?.map((item) => item.name).join('、') || '订单'}
                  </div>
                  <div className="order-note ui-p">
                    {order.orderTime} · {orderStatuses[order.status] || '状态待确认'}
                  </div>
                </div>
                <div className="order-actions">
                  <span className="price ui-strong">¥{formatPrice(Math.round(Number(order.amount) * 100))}</span>
                  <button className="quiet control" onClick={() => showOrder(order.id)}>
                    {order.status === 1 ? '查看并支付' : '查看详情'}
                  </button>
                </div>
              </div>
            ))}
          </div>
        ) : null}
        {/* 追加失败时在原位置重试同一页，已加载的订单和本机草稿保持可用。 */}
        {loading.value ? (
          <div className="life-loading" role="status">
            {page.value ? '正在加载更多订单…' : '正在加载订单…'}
          </div>
        ) : error.value ? (
          <div className="life-error" role="alert">
            <span className="life-message">{error.value}</span>
            <button className="life-action control" onClick={() => load(page.value === 0)}>
              重新加载
            </button>
          </div>
        ) : paging.value === 'changed' ? (
          <div className="life-empty" role="status">
            <span>订单列表有变化，刷新后查看最新订单。</span>
            <button className="life-action control" onClick={() => load(true)}>刷新订单</button>
          </div>
        ) : paging.value === 'more' ? (
          <button className="quiet control" onClick={() => load(false)}>加载更多</button>
        ) : null}
      </div>
      {drafts.value.length ? (
        <div className="local-drafts" aria-labelledby="draft-title">
          <div className="ui-h2" id="draft-title">
            本机草稿
          </div>
          <div className="order-note ui-p">这些草稿尚未提交。</div>
          <div className="draft-list">
            {drafts.value.map((draft) => (
              <details className="draft" key={draft.id}>
                <summary>
                  <span>
                    <span className="ui-strong">{draft.lines.map((line) => line.name).join('、')}</span>
                    <span className="ui-small">{dateFormat.format(draft.createdAt)}</span>
                  </span>
                  <span className="draft-amount">
                    <span className="ui-small">未提交</span>
                    <span className="price ui-strong">¥{formatPrice(draft.subtotal)}</span>
                  </span>
                </summary>
                <div className="draft-detail">
                  <CartLines lines={draft.lines}></CartLines>
                  <div className="order-fees">
                    <div className="row-container">
                      <div className="ui-dt">收货地址</div>
                      <div className="ui-dd">{draft.address}</div>
                    </div>
                    {draft.remark ? (
                      <div className="row-container">
                        <div className="ui-dt">备注</div>
                        <div className="ui-dd">{draft.remark}</div>
                      </div>
                    ) : null}
                  </div>
                </div>
              </details>
            ))}
          </div>
        </div>
      ) : null}
    </div>
  )
}
