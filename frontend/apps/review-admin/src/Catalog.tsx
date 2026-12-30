import { DataTable, LoadingRows } from '@life/admin-ui'
import { useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react'
import { Plus, RefreshCw } from 'lucide-react'
import { api, message } from './platform'
import { catalogRoot as root, cities, profileValue, regionPreview, targetCity, type Category, type Profile, type Region } from './catalog-data'

const categories = (signal: AbortSignal) => api<Category[]>({ path: root + '/categories', signal })
const regions = (signal: AbortSignal) => api<Region[]>({ path: root + '/regions', signal })

function useLoad<T>(load: (signal: AbortSignal) => Promise<T>) {
  const [data, setData] = useState<T>()
  const [error, setError] = useState('')
  const [version, setVersion] = useState(0)
  useEffect(() => {
    const request = new AbortController()
    setData(undefined)
    setError('')
    load(request.signal).then(result => {
      if (!request.signal.aborted) setData(result)
    }).catch(failure => {
      if (!request.signal.aborted) setError(message(failure))
    })
    return () => request.abort()
  }, [load, version])
  const reload = () => setVersion(v => v + 1)
  const status = error ? <p className="life-error" role="alert">{error}<button onClick={reload} type="button">重试</button></p>
    : !data && <LoadingRows />
  return { data, reload, status }
}

type Controls = { close: () => void; done: () => void }

// 原生模态框约束键盘焦点，提交期间禁止重复确认和提前关闭。
function Editor({ title, action, save, children, close, done, danger = false }: Controls & {
  title: string; action: string; save?: (data: FormData) => Promise<unknown>; children: ReactNode; danger?: boolean
}) {
  const ref = useRef<HTMLDialogElement>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  useEffect(() => { ref.current?.showModal() }, [])
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (busy || !save) return
    const values = new FormData(event.currentTarget)
    setBusy(true)
    setError('')
    try {
      await save(values)
      done()
    } catch (failure) {
      setError(message(failure))
    } finally {
      setBusy(false)
    }
  }
  return <dialog ref={ref} className="editor" aria-labelledby="editor-title"
    onCancel={e => { e.preventDefault(); if (!busy) close() }}>
    <form onSubmit={submit}>
      <h2 id="editor-title">{title}</h2>
      <fieldset disabled={busy}>{children}</fieldset>
      {error && <p role="alert" className="life-error">{error}</p>}
      <div className="actions"><button type="button" onClick={close} disabled={busy}>取消</button>
        <button disabled={busy || !save} className={danger ? 'stop' : 'primary'}>{busy ? '提交中…' : action}</button>
      </div>
    </form>
  </dialog>
}

function LocationFields({ rows, city, area, wholeCity, source }: {
  rows: Region[]; city?: string; area?: string; wholeCity?: boolean; source?: Region
}) {
  const [value, setValue] = useState(city ?? '')
  const [district, setDistrict] = useState(area ?? '')
  const preview = source && regionPreview(rows, source, !!wholeCity, value, district)
  const groups = cities(rows)
  const match = groups.find(group => group.city === targetCity(value))
  return <>
    <label>{wholeCity ? '目标城市' : '城市'}<input name="city" required maxLength={64} list="city-list"
      placeholder="选择或输入城市" value={value} onChange={e => setValue(e.target.value)} /></label>
    <datalist id="city-list">{groups.map(group => <option key={group.city} value={group.city} />)}</datalist>
    {!wholeCity && <><label>区域 / 商圈<input name="area" required maxLength={128} value={district} onChange={e => setDistrict(e.target.value)}
      placeholder="选择或输入商圈" list="area-list" /></label>
      <datalist id="area-list">{match?.areas.map(item => <option key={item.area} value={item.area} />)}</datalist></>}
    {source && <>
      <p role="status">{preview
        ? `目标：${preview.city}${wholeCity ? '（整市）' : ' / ' + preview.area}，现有 ${preview.existing} 家，调整后预计 ${preview.total} 家商铺。`
        : '请填写与原归属不同的目标。'}</p>
      {/* 修改目标即撤销上一次核对，不能用旧确认提交新的批量调整。 */}
      <label className="check"><input key={JSON.stringify([value, district])} required type="checkbox"
        name="reviewed" disabled={!preview} />已核对目标和受影响的 {source.count} 家商铺</label>
    </>}
  </>
}

export function ProfileEditor({ id, ...controls }: Controls & { id: number }) {
  const path = root + '/shops/' + id
  // 每次打开时重新取快照，列表字段不足以判断资料是否被其他人更改。
  const [load] = useState(() => (signal: AbortSignal) =>
    Promise.all([api<Profile>({ path, signal }), categories(signal), regions(signal)]))
  const { data, status } = useLoad(load)
  const original = data?.[0]
  return <Editor {...controls} title={'编辑商铺资料 · #' + id} action="保存资料"
    save={original ? values => api({ path, method: 'PUT', body: { original, value: profileValue(values) } }) : undefined}>
    {status}
    {data && original && <div className="field-grid">
      <label>商铺名称<input required maxLength={128} name="name" defaultValue={original.name} /></label>
      <label>分类<select name="typeId" required defaultValue={data[1].some(t => t.id === original.typeId) ? original.typeId : ''}>
        <option value="">请选择分类</option>
        {data[1].map(t => <option key={t.id} value={t.id}>{t.name}</option>)}
      </select></label>
      <LocationFields rows={data[2]} city={original.city} area={original.area} />
      <label className="wide">街道地址<input name="address" required maxLength={255} defaultValue={original.address} /></label>
      <label>经度<input name="x" required type="number" step="any" min="0" max="180" defaultValue={original.x} /></label>
      <label>纬度<input name="y" required type="number" step="any" min="0" max="85.05112878" defaultValue={original.y} /></label>
      <label>人均消费（元）<input name="avgPrice" type="number" min="0" max="100000" defaultValue={original.avgPrice ?? ''} /></label>
      <label>营业时间<input name="openHours" maxLength={32} defaultValue={original.openHours ?? ''} /></label>
      <label className="wide">商铺图片（选填）<textarea name="images" rows={3} maxLength={1024}
        defaultValue={(original.images ?? '').split(',').join('\n')} /><small>每行一个站内路径或 HTTPS 地址，合计最多 1024 字符。</small></label>
      <small className="wide">仅更新点评展示资料。地址变动时请一并核对坐标，外卖门店资料和营业开关保持不变。</small>
    </div>}
  </Editor>
}

export function Categories() {
  const { data, status, reload } = useLoad(categories)
  const [edit, setEdit] = useState<{ original?: Category; remove?: boolean }>()
  const [notice, setNotice] = useState('')
  const original = edit?.original
  const path = root + '/categories' + (original ? '/' + original.id : '')
  return <>
    <div className="summary">
      <button className="primary" onClick={() => setEdit({})}><Plus size={16} />新增分类</button>
      <button onClick={reload}><RefreshCw size={16} />刷新</button>
    </div>
    {notice && <p role="status" className="life-success">{notice}</p>}
    {status}
    {data && (data.length === 0 ? <p className="life-empty">暂无分类</p> :
      <DataTable className="categories" headers={['分类名称', '排序值', '商铺数', '操作']}>
        {data.map(item => <tr key={item.id}>
          <td><strong>{item.name}</strong><small>#{item.id}</small></td><td>{item.sort}</td><td>{item.count}</td>
          <td><div className="inline-actions">
            <button className="link" onClick={() => setEdit({ original: item })}>编辑</button>
            <button className="danger" disabled={item.count > 0} title={item.count ? '请先迁移关联商铺' : '删除分类'}
              onClick={() => setEdit({ original: item, remove: true })}>删除</button>
          </div></td>
        </tr>)}
      </DataTable>)}
    {edit && <Editor title={edit.remove ? '删除分类' : original ? '编辑分类' : '新增分类'}
      action={edit.remove ? '确认删除' : '保存分类'} danger={edit.remove}
      close={() => setEdit(undefined)} done={() => {
        setNotice(edit.remove ? '分类已删除' : '分类已保存')
        setEdit(undefined)
        reload()
      }}
      save={values => edit.remove ? api({ path, method: 'DELETE', body: original })
        : api({ path, method: original ? 'PUT' : 'POST', body: {
          original, name: String(values.get('name')).trim(), sort: Number(values.get('sort')),
        } })}>
      {edit.remove ? <p>确认删除「{original?.name}」？删除后该分类将从点评端移除。</p> : <>
        <label>分类名称<input name="name" maxLength={32} required defaultValue={original?.name} /></label>
        <label>排序值<input required name="sort" type="number" min="0" max="2147483647" defaultValue={original?.sort ?? 0} />
          <small>数值越小，分类越靠前。</small></label>
      </>}
    </Editor>}
  </>
}

export function Regions() {
  const { data, status, reload } = useLoad(regions)
  const [selected, select] = useState<{ source: Region; wholeCity: boolean }>()
  const [term, setTerm] = useState('')
  const [notice, setNotice] = useState('')
  const groups = cities(data ?? [])
  const visible = groups.filter(group => group.city.includes(term.trim()) || group.areas.some(row => row.area.includes(term.trim())))
  return <>
    <div className="summary">
      <input type="search" aria-label="搜索城市或商圈" placeholder="搜索城市或商圈" value={term} onChange={e => setTerm(e.target.value)} />
      <button onClick={reload}><RefreshCw size={16} />刷新</button>
    </div>
    <small>按点评商铺的实际归属统计。在商铺资料中输入新的城市或商圈，保存后会自动列出。</small>
    {notice && <p role="status" className="life-success">{notice}</p>}
    {status}
    {data && !visible.length && <p className="life-empty">没有匹配的城市或商圈</p>}
    {visible.map(({ city, areas, count }) => <section className="city-group" key={city}>
      <div className="summary">
        <h2>{city || '未标注城市'}<small>{areas.length} 个分组 · {count} 家商铺</small></h2>
        <button className="link" onClick={() => select({ source: { city, area: '', count }, wholeCity: true })}>
          调整整市
        </button>
      </div>
      <div className="areas">{areas.map(row => <button key={row.area}
        onClick={() => select({ source: row, wholeCity: false })}>
        {row.area || '未标注商圈'}<small>{row.count} 家 · 调整</small>
      </button>)}</div>
    </section>)}
    {selected && <Editor title={selected.wholeCity ? '调整城市归属' : '调整商圈归属'}
      action={'确认更新 ' + selected.source.count + ' 家商铺'} close={() => select(undefined)}
      done={() => {
        setNotice('已更新 ' + selected.source.count + ' 家商铺的归属')
        setTerm('')
        select(undefined)
        reload()
      }}
      save={values => {
        if (!values.has('reviewed')) throw new Error('请填写不同的目标并核对受影响的商铺。')
        return api({ path: root + '/regions', method: 'PUT', body: {
          ...selected, city: values.get('city'), area: values.get('area'),
        } })
      }}>
      <strong>{selected.source.city || '未标注城市'} / {selected.wholeCity ? '全部商圈' : selected.source.area || '未标注商圈'}</strong>
      <LocationFields rows={data ?? []} source={selected.source} city={selected.source.city} area={selected.source.area} wholeCity={selected.wholeCity} />
      <small>目标已存在时会合并归属，保留各店的地址与坐标。{selected.wholeCity && '各商圈名称保持不变。'}</small>
    </Editor>}
  </>
}
