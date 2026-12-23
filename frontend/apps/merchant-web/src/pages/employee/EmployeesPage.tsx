import { useCallback, useId, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { Plus, Search } from 'lucide-react'
import { api, employeePermissions, expanded } from '../../api'
import type { Employee, EmployeePermission, Id } from '../../api'
import { Confirm, dateText, ErrorNotice, Field, FormActions, Modal, MoreActions, PageState, Pagination, Status, Table, useOperation, usePage, useResource } from '../../components/common/ui'

// 员工资料和修改密码的表单校验提示。
const employeeNameRequired = '请输入员工姓名。'
const employeeUsernameInvalid = '账号须为 3 至 20 位字母、数字、下划线或连字符。'
const employeePhoneInvalid = '请输入正确的 11 位手机号。'
const employeeIdNumberInvalid = '请输入正确的身份证号。'
const employeeInitialPasswordMissing = '员工已创建，但服务端未返回初始密码。'
const employeePasswordsMismatch = '两次输入的新密码不一致。'

export function Employees({ managerId }: { managerId?: Id }) {
  const list = usePage<Employee>('/employee/page')
  const [pendingAction, setPendingAction] = useState<{ employee: Employee; kind: 'status' | 'delete' } | null>(null)
  const [revoke, setRevoke] = useState<Employee>()
  const [reset, setReset] = useState<Employee>()
  const [editingPermissions, setEditingPermissions] = useState<Employee | null>(null)
  const [name, setName] = useState('')
  const employee = pendingAction?.employee
  const deleting = pendingAction?.kind === 'delete'
  const statusAction = employee?.status === 1 ? '禁用' : '启用'

  function search(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    list.filter({ name: name.trim() })
  }

  return (
    <section className="panel directory-list">
      <div className="toolbar">
        <form className="filters" onSubmit={search}>
          <Field label="员工"><input value={name} onChange={(event) => setName(event.target.value)} placeholder="姓名或账号" /></Field>
          <button className="button"><Search size={16} />查询</button>
          <button type="button" className="text-button" onClick={() => { setName(''); list.filter({}) }}>重置</button>
        </form>
        <a className="button primary" href="#/employee/add"><Plus size={18} />新增员工</a>
      </div>
      <Table headers={['员工姓名', '账号', '角色与权限', '手机号', '账号状态', '最近登录 / IP', '最后修改', '操作']}>
        {list.data?.records.map((row) => (
          <tr key={row.id}>
            <td><strong>{row.name}</strong></td><td>{row.username}</td><td>{row.role === 'OWNER' ? '店长 · 全部权限' :
              <span title={employeePermissions.filter(({ code }) => expanded(row.permissions).includes(code)).map(({ label }) => label).join('、')}>
                员工 · {row.permissions?.length ? expanded(row.permissions).length + ' 项权限' : '未授权'}
              </span>}</td><td>{row.phone || '—'}</td>
            <td><Status active={row.status === 1}>{row.status === 1 ? '已启用' : '已禁用'}</Status></td>
            <td>{row.lastLogin ? <>{dateText(row.lastLogin)}<br />{row.lastIp}</> : '尚未登录'}
              {row.mustChange && <div className="muted">待改密</div>}</td>
            <td>{dateText(row.updateTime)}</td>
            <td><div className="row-actions">
              {row.role === 'OWNER' || String(row.id) === String(managerId) || row.username?.toLowerCase() === 'admin' ? <span className="muted">—</span> : <>
                <a href={`#/employee/add?id=${encodeURIComponent(row.id)}`}>编辑</a>
                <MoreActions name={row.name} actions={[
                  { label: '设置权限', run: () => setEditingPermissions(row) },
                  { label: row.status === 1 ? '禁用' : '启用', danger: row.status === 1, run: () => setPendingAction({ employee: row, kind: 'status' }) },
                  { label: '强制下线', run: () => setRevoke(row) },
                  { label: '重置密码', run: () => setReset(row) },
                  { label: '删除', danger: true, run: () => setPendingAction({ employee: row, kind: 'delete' }) },
                ]} />
              </>}
            </div></td>
          </tr>
        ))}
      </Table>
      <PageState {...list} total={list.data?.total} />
      {list.data && <Pagination {...list} total={list.data.total} />}
      {revoke && <Revoke username={revoke.username} path={`/merchant/staff/${revoke.id}/revoke`}
        onClose={() => setRevoke(undefined)} />}
      {reset && <ResetPassword username={reset.username} path={`/merchant/staff/${reset.id}/reset-password`}
        onClose={() => { setReset(undefined); list.reload() }} />}
      {editingPermissions && <PermissionEditor
        key={editingPermissions.id}
        employee={editingPermissions}
        onClose={() => setEditingPermissions(null)}
        onSave={() => { setEditingPermissions(null); list.reload() }}
      />}
      {employee && (
        <Confirm
          title={deleting ? '删除员工' : `${statusAction}员工账号`}
          detail={deleting ? `确认永久删除员工「${employee.name}」？删除后无法恢复。` : `确认${statusAction}「${employee.name}」的账号？`}
          action={() => deleting
            ? api(`/employee/${encodeURIComponent(employee.id)}`, { method: 'DELETE' })
            : api(`/employee/status/${employee.status === 1 ? 0 : 1}`, { method: 'POST', query: { id: employee.id } })}
          onClose={() => setPendingAction(null)}
          onDone={() => { setPendingAction(null); list.reload() }}
        />
      )}
    </section>
  )
}

// 强制下线只撤销会话，不更改密码或账号状态。
export function Revoke({ username, path, onClose }: { username: string; path: string; onClose: () => void }) {
  return <Confirm title="强制下线" detail={`确认让「${username}」在所有设备下线？账号仍可使用原密码重新登录。`}
    action={() => api(path, { method: 'POST' })} onClose={onClose} onDone={onClose} />
}

// 岗位只提供勾选模板，保存时仍提交具体权限，不授予任何管理角色。
const presets: Record<string, EmployeePermission[]> = {
  收银员: ['ORDER_VIEW', 'ORDER_PROCESS', 'ORDER_CANCEL', 'CATALOG_VIEW'],
  后厨: ['ORDER_VIEW', 'ORDER_PROCESS', 'CATALOG_VIEW', 'STOCK_EDIT'],
  只读: ['ORDER_VIEW', 'CATALOG_VIEW'],
  清空: [],
}

function PermissionEditor({ employee, onClose, onSave }: {
  employee: Employee
  onClose: () => void
  onSave: () => void
}) {
  const path = `/employee/${encodeURIComponent(employee.id)}/permissions`
  const load = useCallback((signal: AbortSignal) => api<EmployeePermission[]>(path, { signal }), [path])
  const permissions = useResource(load)
  const [draft, setDraft] = useState<EmployeePermission[]>()
  const selected = draft ?? (permissions.data && expanded(permissions.data))
  const operation = useOperation()

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const values = new FormData(event.currentTarget)
    void operation.run(() => api(path, { method: 'PUT', body: { permissions: values.getAll('permissions') } }), onSave)
  }

  return <Modal title={`设置「${employee.name}」的权限`} onClose={onClose} busy={operation.busy}>
    {permissions.loading && <p className="life-loading" role="status">正在加载权限…</p>}
    <ErrorNotice message={permissions.error} retry={permissions.reload} />
    {selected && <form className="form" onSubmit={submit}>
      <fieldset disabled={operation.busy}>
        <legend className="muted">写权限自带对应的查看权限。全部勾选也不会获得店长权限。</legend>
        <div className="row-actions">
          {Object.entries(presets).map(([name, codes]) => <button className="text-button" type="button" key={name}
            onClick={() => setDraft(codes)}>{name}</button>)}
        </div>
        {employeePermissions.map(({ code, label }) => (
          <label key={code} className="checkbox">
            <input type="checkbox" name="permissions" value={code} checked={selected.includes(code)}
              onChange={event => {
                const next = new Set(selected)
                if (event.target.checked) {
                  next.add(code)
                  if (code.startsWith('ORDER_')) next.add('ORDER_VIEW')
                  if (code.startsWith('CATALOG_') || code === 'STOCK_EDIT') next.add('CATALOG_VIEW')
                } else {
                  next.delete(code)
                  if (code === 'ORDER_VIEW') { next.delete('ORDER_PROCESS'); next.delete('ORDER_CANCEL') }
                  if (code === 'CATALOG_VIEW') { next.delete('CATALOG_EDIT'); next.delete('STOCK_EDIT') }
                }
                setDraft([...next])
              }} />
            {label}
          </label>
        ))}
      </fieldset>
      <ErrorNotice message={operation.error} />
      <FormActions onClose={onClose} busy={operation.busy} />
    </form>}
  </Modal>
}

export function EmployeeEditor({ id }: { id?: Id }) {
  const load = useCallback(
    (signal: AbortSignal) => id ? api<Employee>(`/employee/${encodeURIComponent(id)}`, { signal }) : Promise.resolve(null),
    [id],
  )
  const employee = useResource(load)

  return (
    <section className="panel editor employee-editor">
      <a className="back-link" href="#/employee">返回员工列表</a>
      {employee.loading ? <p className="life-loading" role="status">正在加载…</p> : employee.error ? (
        <ErrorNotice message={employee.error} retry={employee.reload} />
      ) : (
        <EmployeeForm employee={employee.data} />
      )}
    </section>
  )
}

function EmployeeForm({ employee }: { employee?: Employee | null }) {
  const operation = useOperation()
  const [keepAdding, setKeepAdding] = useState(false)
  const [credentials, setCredentials] = useState<{ username: string; initialPassword: string }>()

  function closeCredentials() {
    setCredentials(undefined)
    if (!keepAdding) window.location.hash = '/employee'
  }

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    const values = new FormData(form)
    const name = String(values.get('name')).trim()
    const username = String(values.get('username')).trim()
    const phone = String(values.get('phone')).trim()
    const idNumber = String(values.get('idNumber')).trim().toUpperCase()
    const sex = String(values.get('sex'))
    void operation.run(async () => {
      if (!name) throw new Error(employeeNameRequired)
      if (!/^[\w-]{3,20}$/.test(username)) throw new Error(employeeUsernameInvalid)
      if (!/^1\d{10}$/.test(phone)) throw new Error(employeePhoneInvalid)
      if (!/^(?:\d{15}|\d{17}[\dX])$/.test(idNumber)) throw new Error(employeeIdNumberInvalid)
      const body = { name, username, phone, idNumber, sex }
      if (employee) {
        await api('/employee', { method: 'PUT', body: { ...body, id: employee.id } })
        window.location.hash = '/employee'
        return
      }
      const created = await api<{ initialPassword: string }>('/employee', { method: 'POST', body })
      if (!created?.initialPassword) throw new Error(employeeInitialPasswordMissing)
      if (keepAdding) form.reset()
      setCredentials({ username, initialPassword: created.initialPassword })
    })
  }

  return (
    <>
      <form onSubmit={submit} className="form">
        <fieldset disabled={operation.busy || !!credentials}>
          <div className="field-grid">
            <Field label="员工姓名"><input name="name" required maxLength={20} defaultValue={employee?.name} /></Field>
            <Field label="员工账号"><input name="username" autoComplete="off" required maxLength={20} defaultValue={employee?.username} /></Field>
            <Field label="手机号"><input name="phone" type="tel" required maxLength={11} defaultValue={employee?.phone} /></Field>
            <Field label="性别"><select name="sex" defaultValue={String(employee?.sex) === '0' ? '0' : '1'}><option value="1">男</option><option value="0">女</option></select></Field>
            <Field label="身份证号"><input name="idNumber" autoComplete="off" required maxLength={18} defaultValue={employee?.idNumber} /></Field>
          </div>
          {!employee && <label className="checkbox"><input type="checkbox" checked={keepAdding} onChange={(event) => setKeepAdding(event.target.checked)} />保存后继续添加</label>}
        </fieldset>
        <ErrorNotice message={operation.error} />
        <FormActions onClose={() => { window.location.hash = '/employee' }} busy={operation.busy} disabled={!!credentials} />
      </form>
      {credentials && <InitialPasswordDialog {...credentials} onClose={closeCredentials} />}
    </>
  )
}

// 新密码只保留在当前弹窗内，关闭后不再展示。
export function ResetPassword({ username, path, onClose }: { username: string; path: string; onClose: () => void }) {
  const [password, setPassword] = useState('')
  const operation = useOperation()
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    void operation.run(async () => {
      const result = await api<{ initialPassword: string }>(path, { method: 'POST' })
      if (!result?.initialPassword) throw new Error('未收到新密码，请核对账号后重新重置。')
      setPassword(result.initialPassword)
    })
  }
  if (password) return <InitialPasswordDialog title="密码已重置" username={username} initialPassword={password} onClose={onClose} />
  return <Modal title="重置账号密码" onClose={onClose} busy={operation.busy}>
    <form className="form" onSubmit={submit}>
      <p>确认重置「{username}」的密码？旧密码和登录会话将失效，账号启用状态保持不变。</p>
      <ErrorNotice message={operation.error} />
      <FormActions onClose={onClose} busy={operation.busy} label="确认重置" />
    </form>
  </Modal>
}

export function InitialPasswordDialog({ username, initialPassword, onClose, title = '账号已创建' }: {
  title?: string
  username: string
  initialPassword: string
  onClose: () => void
}) {
  const passwordInput = useRef<HTMLInputElement>(null)
  const [copyMessage, setCopyMessage] = useState('')

  async function copyPassword() {
    try {
      await navigator.clipboard.writeText(initialPassword)
      setCopyMessage('已复制密码。')
    } catch {
      passwordInput.current?.focus()
      passwordInput.current?.select()
      setCopyMessage('请手动复制选中的密码。')
    }
  }

  return <Modal title={title} onClose={onClose}>
    <div className="form">
      <p>登录账号 <strong>{username}</strong></p>
      <Field label="初始密码">
        <input ref={passwordInput} value={initialPassword} readOnly autoComplete="off" spellCheck={false} />
      </Field>
      <p className="muted">初始密码仅显示一次，请在关闭前复制并提醒本人登录后改密。</p>
      {copyMessage && <p role="status">{copyMessage}</p>}
      <div className="form-actions">
        <button type="button" className="button" onClick={copyPassword}>复制密码</button>
        <button type="button" className="button primary" onClick={onClose}>完成</button>
      </div>
    </div>
  </Modal>
}

const passwordRequirements = '新密码必须包含数字、大写英文字母、小写英文字母和英文标点或符号（如 !、@、#、_）'
const passwordSpecialCharacter = /[\x21-\x2F\x3A-\x40\x5B-\x60\x7B-\x7E]/

export function PasswordEditor({ id, onClose, onDone, requiredChange }: { requiredChange?: boolean; id: Id; onClose: () => void; onDone: () => void }) {
  const operation = useOperation()
  const requirementsId = useId()
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const values = new FormData(event.currentTarget)
    const oldPassword = String(values.get('oldPassword'))
    const newPassword = String(values.get('newPassword'))
    void operation.run(async () => {
      if (!/[0-9]/.test(newPassword) || !/[A-Z]/.test(newPassword)
        || !/[a-z]/.test(newPassword) || !passwordSpecialCharacter.test(newPassword)) {
        throw new Error(passwordRequirements)
      }
      if (newPassword !== values.get('verifyPassword')) throw new Error(employeePasswordsMismatch)
      await api('/employee/editPassword', { method: 'PUT', body: { empId: id, oldPassword, newPassword } })
    }, onDone)
  }

  return (
    <Modal title={requiredChange ? '请先修改密码' : '修改密码'} onClose={onClose} busy={operation.busy}>
      {requiredChange && <p className="muted">首次使用新版、新建账号或密码重置后，请设置不同的新密码。保存后请重新登录，关闭将退出。</p>}
      <form className="form" onSubmit={submit}>
        <fieldset disabled={operation.busy}>
          <Field label="当前密码"><input type="password" name="oldPassword" autoComplete="current-password" required /></Field>
          <Field label="新密码"><input type="password" name="newPassword" autoComplete="new-password" minLength={6} aria-describedby={requirementsId} required /></Field>
          <p id={requirementsId} className="muted">至少 6 个字符。{passwordRequirements}。</p>
          <Field label="确认新密码"><input type="password" name="verifyPassword" autoComplete="new-password" minLength={6} required /></Field>
        </fieldset>
        <ErrorNotice message={operation.error} />
        <FormActions onClose={onClose} busy={operation.busy} />
      </form>
    </Modal>
  )
}
