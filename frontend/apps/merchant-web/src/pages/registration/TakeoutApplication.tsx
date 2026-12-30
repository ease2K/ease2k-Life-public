import { useCallback, type FormEvent } from 'react'
import { ErrorNotice, Field, useOperation, useResource } from '../../components/common/ui'
import { enterStore, merchantApi, type StoreSession } from './merchantApi'

const labels = { PENDING: '待审核', APPROVED: '已通过', REJECTED: '已驳回', CLOSED: '已通过其他渠道开通' }
type Progress = {
  registered: boolean
  linked: boolean
  records: { state: keyof typeof labels; note?: string; username?: string }[]
}

// 只有已公开店铺可提出外卖申请，开通后可在当前账号内进入本店经营。
export function TakeoutApplication({ token, phone, enter }: {
  token: string; phone: string; enter: (session: StoreSession) => void
}) {
  const progress = useResource(useCallback((signal: AbortSignal) =>
    merchantApi<Progress>(token, 'takeout', { signal }), [token]))
  const last = progress.data?.records[0]
  const save = useOperation()

  function apply(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const body = Object.fromEntries(new FormData(event.currentTarget))
    void save.run(() => merchantApi(token, 'takeout', { method: 'POST', body }), progress.reload)
  }

  return <section className="panel merchant-detail">
    <div className="merchant-actions">
      <h2>外卖服务</h2>
      <button className="text-button" disabled={progress.loading || save.busy} onClick={progress.reload}>刷新状态</button>
    </div>
    <ErrorNotice message={progress.error} retry={progress.reload} />
    {progress.loading && <p role="status">正在查询外卖服务…</p>}
    {last && <p role="status">外卖申请{labels[last.state]}　{last.note}</p>}
    {progress.data && (progress.data.linked ? <>
      <p className="muted">已开通外卖，可直接管理菜单、订单和员工。</p>
      <ErrorNotice message={save.error} />
      <button className="button primary" disabled={save.busy}
        onClick={() => void save.run(async () => enter(await enterStore(token)))}>
        {save.busy ? '正在进入…' : '进入外卖经营'}
      </button>
    </> : progress.data.registered ? <>
      <p>该店已使用原店长账号开通外卖。如需核对归属，请联系平台。</p>
      <p className="muted">退出当前账号后，选择「原店长与员工登录」。</p>
    </> : (!last || last.state === 'REJECTED') && <details>
      <summary>{last ? '重新申请开通外卖' : '申请开通外卖（可选）'}</summary>
      <form className="form" onSubmit={apply}>
        <p className="muted">平台核实经营权后，使用当前商家账号即可管理外卖。</p>
        <fieldset disabled={save.busy}>
          <Field label="联系人"><input name="contact" autoComplete="name" required maxLength={40} /></Field>
          <Field label="联系手机"><input name="phone" type="tel" autoComplete="tel" required defaultValue={phone} pattern="1[3-9][0-9]{9}" /></Field>
          <Field label="经营说明"><textarea name="statement" required maxLength={300} rows={3} placeholder="请说明你与本店的经营关系，勿填写证件号码或密码" /></Field>
        </fieldset>
        <ErrorNotice message={save.error} />
        <button className="button primary" disabled={save.busy}>{save.busy ? '正在提交…' : '提交外卖申请'}</button>
      </form>
    </details>)}
  </section>
}
