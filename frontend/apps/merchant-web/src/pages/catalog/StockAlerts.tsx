import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { useViewState } from '@life/admin-ui'
import { api } from '../../api'
import { ErrorNotice, Field, FormActions, Modal, Status, useOperation, useResource } from '../../components/common/ui'
import { findStock, maxStock, restockTarget, stockAlerts, stockText, stockUpdate, type Stock } from './stock'

export type StockEdit = Stock & { name: string; quick?: boolean }
const kinds = { dish: '菜品', setmeal: '套餐' }
export const loadStock = (signal: AbortSignal) => api<Stock[]>('/merchant/stock', { signal })

// 每次打开独立管理保存状态，避免上一次失败的提示带到其他商品。
export function StockEditor({ editing, latest, loading, error, reload, onClose }: {
  editing: StockEdit; latest?: Stock; loading: boolean; error: string
  reload: () => void; onClose: () => void
}) {
  const save = useOperation()
  const [adding, setAdding] = useState(!!editing.quick)
  const [quantity, setQuantity] = useState('')
  const target = restockTarget(latest, Number(quantity))
  // 网络异常时上次写入可能已经成功，即使余量没变也要人工核对，避免重复补货。
  const retryAdding = adding && !!save.error

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const values = new FormData(event.currentTarget)
    const available = adding ? target : Number(values.get('available'))
    if (available === undefined || (retryAdding && !values.has('confirmed'))) return
    const body = stockUpdate(editing, latest, available, values.has('confirmed'))
    if (!body) return
    void save.run(async () => {
      try {
        await api('/merchant/stock', { method: 'PUT', body })
      } finally {
        // 失败也重新核对库存，刷新期间保留输入并撤销上次确认。
        reload()
      }
    }, onClose)
  }

  return (
    <Modal title={'调整库存 · ' + editing.name} onClose={onClose} busy={save.busy}>
      <form onSubmit={submit}>
        <Field label="调整方式">
          <select value={adding ? 'add' : 'set'} disabled={save.busy} onChange={(event) => setAdding(event.target.value === 'add')}>
            <option value="set">设置可售份数</option>
            <option value="add" disabled={!latest || latest.available < 0}>按份补货</option>
          </select>
        </Field>
        {adding ? <>
          <Field label="补货份数"><input type="number" min="1" max={maxStock} step="1" required
            disabled={save.busy} value={quantity} onChange={(event) => setQuantity(event.target.value)} /></Field>
          <div className="row-actions" aria-label="快捷选择补货份数">
            {[5, 10, 20].map(amount => <button type="button" className="button" key={amount}
              disabled={save.busy || restockTarget(latest, amount) === undefined}
              aria-pressed={quantity === String(amount)} onClick={() => setQuantity(String(amount))}>补 {amount} 份</button>)}
          </div>
          {latest && <p role="status">{latest.available < 0 ? '当前不限量，请改用设置可售份数。'
            : target !== undefined ? `现有 ${latest.available} 份，补货后共 ${target} 份。`
              : `现有 ${latest.available} 份，最多可补 ${maxStock - latest.available} 份。`}</p>}
        </> : <Field label="可售份数（-1 不限量，0 售罄）"><input name="available" type="number" min="-1"
          max={maxStock} step="1" required defaultValue={editing.available} /></Field>}
        <ErrorNotice message={save.error} />
        {loading && <p role="status">正在核对库存…</p>}
        {!loading && !latest && <ErrorNotice message={error || '未找到该商品的库存，请重新加载。'} retry={reload} />}
        {latest && (latest.available !== editing.available || retryAdding) && (
          <label className="checkbox" key={adding ? 'add-' + target : latest.available}>
            <input type="checkbox" name="confirmed" required />
            {retryAdding ? <span>请先核对上次补货是否已生效。我已核对最新库存，确认仍需补货。</span>
              : <span>库存已从「{stockText(editing.available)}」变为「{stockText(latest.available)}」，我已核对并确认调整为输入的数量。</span>}
          </label>
        )}
        <FormActions onClose={onClose} busy={save.busy} disabled={!latest || (adding && target === undefined)} label={adding ? '确认补货' : '保存'} />
      </form>
    </Modal>
  )
}

// 同一登录界面共享阈值，退出后恢复默认值。菜单列表与预警使用同一份库存快照。
export function StockAlerts({ stock, kind, edit }: {
  stock: ReturnType<typeof useResource<Stock[]>>
  kind?: Stock['kind']
  edit?: (item: StockEdit) => void
}) {
  const [threshold, setThreshold] = useViewState('merchant:stock:threshold', 5)
  const [expanded, setExpanded] = useState(false)
  // 旧接口没有售卖状态，不能据此宣称库存正常。
  const incomplete = stock.data?.some(item => (!kind || item.kind === kind) && item.status == null)
  const alerts = stockAlerts(stock.data ?? [], threshold, kind)
  const sold = alerts.filter(item => item.available === 0).length
  const limit = 3

  return (
    <section className="stock-alerts" aria-label="库存预警">
      <div className="toolbar">
        <div className="row-actions">
          <strong>{kind ? '全部在售' + kinds[kind] : '全店在售商品'} · 库存预警</strong>
          {stock.loading && <span role="status">正在核对库存…</span>}
          {stock.data && <span role="status">{alerts.length
            ? <Status pending>售罄 {sold} 项 · 低库存 {alerts.length - sold} 项</Status>
            : !incomplete && <span className="muted">暂无预警</span>}</span>}
          {incomplete && <span className="muted">部分商品缺少售卖状态，未计入预警。</span>}
        </div>
        <div className="row-actions">
          <label>余量不超过 <select value={threshold} onChange={event => {
            setThreshold(Number(event.target.value))
            setExpanded(false)
          }}>{[3, 5, 10, 20].map(value => <option key={value} value={value}>{value} 份</option>)}</select></label>
          <button className="text-button" type="button" disabled={stock.loading} onClick={stock.reload}>刷新库存</button>
        </div>
      </div>
      <ErrorNotice message={stock.error} retry={stock.reload} />
      {alerts.length > 0 && <ul className="stock-alert-list">
        {(expanded ? alerts : alerts.slice(0, limit)).map(item => {
          const name = item.name || kinds[item.kind] + ' #' + item.productId
          return <li key={item.kind + ':' + item.productId}>
            <span className="muted">{kinds[item.kind]}</span>
            <strong>{name}</strong>
            <Status pending>{stockText(item.available)}</Status>
            {edit && <button type="button" className="text-button" aria-label={kinds[item.kind] + ' ' + name + ' 快捷补货'}
              onClick={() => edit({ ...item, name, quick: true })}>快捷补货</button>}
          </li>
        })}
      </ul>}
      {alerts.length > limit && <button type="button" className="text-button" aria-expanded={expanded}
        onClick={() => setExpanded(!expanded)}>{expanded ? '收起预警' : '查看全部 ' + alerts.length + ' 项预警'}</button>}
    </section>
  )
}

// 工作台只有具备菜单查看权限时才挂载，调整库存另按写权限控制。
export function DashboardStock({ canStock }: { canStock: boolean }) {
  const stock = useResource(loadStock, true)
  const [editing, setEditing] = useState<StockEdit>()
  // 工作台长期打开时每分钟核对一次，后台标签和补货期间暂停，避免打断操作。
  useEffect(() => {
    if (editing || stock.loading || stock.unavailable) return
    const timer = window.setInterval(() => {
      if (!document.hidden) stock.reload()
    }, 60_000)
    return () => window.clearInterval(timer)
  }, [editing, stock.loading, stock.unavailable])
  if (stock.unavailable && !editing) return null
  return <div className="panel">
    <StockAlerts stock={stock} edit={canStock && !stock.loading ? setEditing : undefined} />
    {canStock && editing && <StockEditor editing={editing} latest={stock.loading ? undefined : findStock(stock.data, editing)}
      loading={stock.loading} error={stock.error} reload={stock.reload} onClose={() => setEditing(undefined)} />}
  </div>
}
