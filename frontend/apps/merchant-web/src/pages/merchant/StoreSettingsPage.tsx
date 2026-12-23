import { useState, type FormEvent } from 'react'
import { api, errorMessage } from '../../api'
import { ErrorNotice, Field, useResource } from '../../components/common/ui'

type Rules = {
  version: number
  minimum: number
  delivery: number
  packing: number
  opens: string
  closes: string
  districts: string
}

const path = '/merchant/settings'
const load = (signal: AbortSignal) => api<Rules>(path, { signal })

// 服务端从登录员工确定门店，版本号用于识别其他窗口刚保存的修改。
export default function StoreSettings() {
  const rules = useResource(load)
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState('')
  const [saved, setSaved] = useState(false)

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!rules.data || saving) return
    const form = new FormData(event.currentTarget)
    const cents = (key: string) => Math.round(Number(form.get(key)) * 100)
    setSaving(true)
    setError('')
    setSaved(false)
    try {
      await api(path, { method: 'PUT', body: {
        version: rules.data.version, minimum: cents('minimum'), delivery: cents('delivery'),
        packing: Number(form.get('packing')), opens: form.get('opens'), closes: form.get('closes'),
        districts: String(form.get('districts')).trim().replace(/[，,\s]+/g, ','),
      } })
      setSaved(true)
      rules.reload()
    } catch (reason) {
      setError(errorMessage(reason))
    } finally {
      setSaving(false)
    }
  }

  const data = rules.data
  return <section className="panel editor">
    <ErrorNotice message={rules.error || error} retry={() => { setError(''); rules.reload() }} />
    {rules.loading && <p role="status">正在读取经营配置…</p>}
    {data && <form className="form" onSubmit={save} onChange={() => setSaved(false)}>
      <h3>配送与费用</h3>
      <div className="field-grid">
        <Field label="起送价（元）"><input name="minimum" type="number" required min="0" max="9999.99" step="0.01" defaultValue={data.minimum / 100} /></Field>
        <Field label="每单配送费（元）"><input name="delivery" type="number" required min="0" max="999.99" step="0.01" defaultValue={data.delivery / 100} /></Field>
        <Field label="每份打包费（整元）"><input name="packing" type="number" required min="0" max="99" step="1" defaultValue={data.packing} /></Field>
      </div>
      <p className="muted">起送价按优惠前的商品小计判断，不含配送费和打包费。</p>
      <Field label="配送区县编码"><input name="districts" defaultValue={data.districts} placeholder="例如 420111,420106" /></Field>
      <p className="muted">填入收货地址对应的六位区县编码，多个用逗号分隔，最多 15 个。留空不限区域。</p>
      <h3>每日营业时段</h3>
      <div className="field-grid">
        <Field label="开始时间"><input name="opens" type="time" required defaultValue={data.opens} /></Field>
        <Field label="结束时间"><input name="closes" type="time" required defaultValue={data.closes} /></Field>
      </div>
      <p className="muted">使用北京时间。起止相同表示全天，结束早于开始表示跨夜。顶部开关开启后，仅在时段内接单，预约送达也须在时段内。</p>
      <div className="form-actions">
        {saved && <span role="status">已保存，新订单按此配置结算。</span>}
        <button className="button primary" disabled={saving}>{saving ? '保存中…' : '保存经营配置'}</button>
      </div>
    </form>}
  </section>
}
