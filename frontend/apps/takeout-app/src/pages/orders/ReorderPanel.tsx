import { useSignal } from '@preact/signals-react'
import { useSignals } from '@preact/signals-react/runtime'
import { errorMessage, previewReorder } from '../../api/customer'
import type { ReorderLine } from '../../api/customer'
import { formatPrice } from '../../components/menu'
import { addReorder, cartBusy, cartError } from '../../components/order-state'
import { captureNavigation, navigate, useActivePage } from '../../navigation'
import { reorderSummary } from './reorder'

// 预览与加购分开，用户离开后迟到的响应不再改变页面或触发跳转。
export default function ReorderPanel({ id, disabled }: { id: number; disabled: boolean }) {
  useSignals()
  const lines = useSignal<ReorderLine[]>()
  const pending = useSignal(false)
  const error = useSignal('')
  useActivePage(() => () => {
    lines.value = undefined
    error.value = ''
  })

  async function run(confirm: boolean) {
    if (disabled || pending.value || cartBusy.value) return
    const stillHere = captureNavigation()
    pending.value = true
    error.value = ''
    try {
      if (confirm && lines.value) {
        const added = await addReorder(id, lines.value)
        if (!stillHere()) return
        if (added) navigate('/pages/index/index', 'reset')
        else {
          // 网络异常时无法判断是否已写入，先核对最新购物袋再决定是否重试。
          lines.value = undefined
          error.value = (cartError.value || '未能确认加购结果。') + ' 请先核对购物袋。'
        }
      } else {
        const result = await previewReorder(id)
        if (stillHere()) lines.value = result
      }
    } catch (reason) {
      if (stillHere()) error.value = errorMessage(reason)
    } finally {
      pending.value = false
    }
  }

  const locked = disabled || pending.value || cartBusy.value
  if (!lines.value) return (
    <div className="order-actions">
      {error.value && <div className="life-error" role="alert">{error.value}</div>}
      <button className="quiet control" disabled={locked} onClick={() => run(false)}>
        {pending.value ? '正在核对商品…' : error.value ? '重新预览' : '再来一单'}
      </button>
    </div>
  )

  const { quantity, subtotal, skipped } = reorderSummary(lines.value)
  return (
    <section className="order-fees" aria-label="复购预览">
      <div className="ui-h2">再来一单</div>
      <div className="ui-p">保留原购物袋，同规格商品按现价合并数量。库存以下单时为准。</div>
      <div className="cart-lines">
        {lines.value.map(line => (
          <div className="cart-line" key={line.id}>
            <div>
              <div className="ui-strong">{line.name} × {line.quantity}</div>
              {line.flavor && <div className="cart-options ui-p">{line.flavor}</div>}
              {line.existing > 0 && <div className="ui-p">购物袋已有 {line.existing} 份</div>}
              {line.reason || line.price == null ? (
                <div className="ui-p">不加入 · {line.reason || '暂时无法确认价格'}</div>
              ) : (
                <div className="ui-p">
                  {line.previous !== line.price && <span>原价 <s>¥{formatPrice(line.previous)}</s> → </span>}
                  现价 ¥{formatPrice(line.price)} / 份
                </div>
              )}
            </div>
          </div>
        ))}
      </div>
      <div role="status" className="bag-total">
        <span>{quantity ? '追加 ' + quantity + ' 份' : '暂无可加入的商品'}{skipped > 0 && '，跳过 ' + skipped + ' 项'}</span>
        {quantity > 0 && <span className="price ui-strong">¥{formatPrice(subtotal)}</span>}
      </div>
      <div className="order-actions">
        <button className="quiet control" disabled={pending.value} onClick={() => { lines.value = undefined }}>取消</button>
        {quantity > 0 && (
          <button className="primary control" disabled={locked} onClick={() => run(true)}>
            {pending.value ? '正在加入…' : '确认加入购物袋'}
          </button>
        )}
      </div>
    </section>
  )
}
