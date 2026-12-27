import { useCallback, useState } from 'react'
import type { FormEvent } from 'react'
import { ImageOff, Plus, Search, Trash2, Upload } from 'lucide-react'
import { maxStock, restockTarget, stockText, stockUpdate, type Stock } from './stock'
import { api } from '../../api'
import type { Category, Flavor, Id, Product, SetmealDish } from '../../api'
import { Confirm, dateText, ErrorNotice, Field, FormActions, Modal, money, PageState, Pagination, Status, Table, useOperation, usePage, useResource } from '../../components/common/ui'

// 菜品和套餐共用编辑表单，名称提示按商品类型生成。
const productNameRequired = (title: string) => `请输入${title}名称。`
const setmealDishesRequired = '请至少添加一道菜品。'
const flavorOptionsRequired = '请填写完整的口味名称和可选项。'
const imageFormatUnsupported = '请选择 JPEG 或 PNG 图片。'

type Kind = Stock['kind']
const names = { dish: '菜品', setmeal: '套餐' }

function useCategories(type: number) {
  const load = useCallback((signal: AbortSignal) => api<Category[]>('/category/list', { query: { type }, signal }), [type])
  return useResource(load)
}

const loadStock = (signal: AbortSignal) => api<Stock[]>('/merchant/stock', { signal })

// 每次打开独立管理保存状态，避免上一次失败的提示带到其他商品。
function StockEditor({ editing, latest, loading, error, reload, onClose }: {
  editing: Stock & { name: string }; latest?: Stock; loading: boolean; error: string
  reload: () => void; onClose: () => void
}) {
  const save = useOperation()
  const [adding, setAdding] = useState(false)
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

export function Catalog({ kind, canEdit, canStock }: { kind: Kind; canEdit: boolean; canStock: boolean }) {
  const title = names[kind]
  const stock = useResource(loadStock)
  const [editing, setEditing] = useState<Stock & { name: string }>()
  const inventory = new Map(stock.data?.filter((item) => item.kind === kind).map((item) => [String(item.productId), item]))
  const list = usePage<Product>(`/${kind}/page`, {}, 'page', true)
  const categories = useCategories(kind === 'dish' ? 1 : 2)
  const [selected, setSelected] = useState<Set<Id>>(() => new Set())
  const [confirmation, setConfirmation] = useState<{ title: string; detail: string; action: () => Promise<unknown> }>()

  function search(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const values = new FormData(event.currentTarget)
    list.filter({ name: String(values.get('name')).trim(), status: String(values.get('status')), categoryId: String(values.get('categoryId')) })
    setSelected(new Set())
  }

  function select(ids: Id[], checked: boolean) {
    setSelected((previous) => {
      const next = new Set(previous)
      for (const id of ids) {
        if (checked) next.add(id)
        else next.delete(id)
      }
      return next
    })
  }

  function remove(ids: Id[]) {
    setConfirmation({
      title: `删除${title}`,
      detail: `确认删除所选的 ${ids.length} 项${title}？`,
      action: () => api(`/${kind}`, { method: 'DELETE', query: { ids: ids.join(',') } }),
    })
  }

  const visible = list.data?.records.map((row) => row.id) ?? []
  return (
    <section className="panel">
      <div className="toolbar">
        <form className="filters" key={JSON.stringify(list.filters)} onSubmit={search} onReset={() => { list.filter({}); setSelected(new Set()) }}>
          <Field label={`${title}名称`}><input name="name" defaultValue={list.filters.name ?? ''} placeholder={`输入${title}名称`} /></Field>
          <Field label="分类"><select name="categoryId" defaultValue={list.filters.categoryId ?? ''} key={categories.data ? 'ready' : 'pending'}><option value="">全部分类</option>{categories.data?.map((row) => <option key={row.id} value={row.id}>{row.name}</option>)}</select></Field>
          <Field label="售卖状态"><select name="status" defaultValue={list.filters.status ?? ''}><option value="">全部状态</option><option value="1">起售</option><option value="0">停售</option></select></Field>
          <button className="button"><Search size={16} />查询</button>
          <button type="reset" className="text-button">重置</button>
        </form>
        {canEdit && <div className="row-actions">
          {selected.size > 0 && <button className="button danger" onClick={() => remove([...selected])}><Trash2 size={16} />删除所选（{selected.size}）</button>}
          <a className="button primary" href={`#/${kind}/add`}><Plus size={18} />新增{title}</a>
        </div>}
      </div>
      {categories.error && !list.error && <ErrorNotice message={`分类加载失败。${categories.error}`} retry={categories.reload} />}
      <Table headers={[
        <input type="checkbox" aria-label="选择本页" disabled={!canEdit || !visible.length} checked={visible.length > 0 && visible.every((id) => selected.has(id))} onChange={(event) => select(visible, event.target.checked)} />,
        `${title}名称`, '所属分类', '售价', '库存', '售卖状态', '最后修改', '操作',
      ]}>
        {list.data?.records.map((row) => {
          const item = inventory.get(String(row.id))
          return (
          <tr key={row.id}>
            <td><input type="checkbox" disabled={!canEdit} aria-label={`选择 ${row.name}`} checked={selected.has(row.id)} onChange={(event) => select([row.id], event.target.checked)} /></td>
            <td><div className="product-name">{row.image ? <img src={row.image} alt="" loading="lazy" /> : <ImageOff size={22} aria-hidden="true" />}<strong>{row.name}</strong></div></td>
            <td>{row.categoryName || categories.data?.find((category) => String(category.id) === String(row.categoryId))?.name || '—'}</td>
            <td>{money(row.price)}</td>
            <td>{item ? <button disabled={!canStock} type="button" className="text-button" onClick={() => setEditing({ ...item, name: row.name })}>
              {stockText(item.available)}{canStock && ' · 调整'}
            </button> : '—'}</td><td><Status active={row.status === 1}>{row.status === 1 ? '起售' : '停售'}</Status></td>
            <td>{dateText(row.updateTime)}</td>
            <td>{canEdit ? <div className="row-actions">
              <a href={`#/${kind}/add?id=${encodeURIComponent(row.id)}`}>编辑</a>
              <button className="text-button" type="button" onClick={() => setConfirmation({
                title: `${row.status === 1 ? '停售' : '起售'}${title}`,
                detail: `确认${row.status === 1 ? '停售' : '起售'}「${row.name}」？`,
                action: () => api(`/${kind}/status/${row.status === 1 ? 0 : 1}`, { method: 'POST', query: { id: row.id } }),
              })}>{row.status === 1 ? '停售' : '起售'}</button>
              <button className="text-button danger" type="button" onClick={() => remove([row.id])}>删除</button>
            </div> : '—'}</td>
          </tr>
        )})}
      </Table>
      <ErrorNotice message={stock.error} retry={stock.reload} />
      {canStock && editing && <StockEditor editing={editing} latest={inventory.get(String(editing.productId))}
        loading={stock.loading} error={stock.error} reload={stock.reload} onClose={() => setEditing(undefined)} />}
      <PageState {...list} total={list.data?.total} />
      {list.data && <Pagination {...list} total={list.data.total} />}
      {canEdit && confirmation && <Confirm {...confirmation} onClose={() => setConfirmation(undefined)} onDone={() => { setConfirmation(undefined); setSelected(new Set()); list.reload() }} />}
    </section>
  )
}

export function ProductEditor({ kind, id }: { kind: Kind; id?: Id }) {
  const load = useCallback(
    (signal: AbortSignal) => id ? api<Product>(`/${kind}/${encodeURIComponent(id)}`, { signal }) : Promise.resolve(null),
    [kind, id],
  )
  const product = useResource(load)
  const categories = useCategories(kind === 'dish' ? 1 : 2)

  return (
    <section className="panel editor catalog-editor">
      <a className="back-link" href={`#/${kind}`}>返回{names[kind]}列表</a>
      {(product.loading || categories.loading) && <p className="life-loading" role="status">正在加载…</p>}
      <ErrorNotice message={product.error} retry={product.reload} />
      <ErrorNotice message={categories.error} retry={categories.reload} />
      {product.data !== undefined && categories.data && <ProductForm kind={kind} product={product.data} categories={categories.data} />}
    </section>
  )
}

function flavorText(value: string) {
  try {
    const options: unknown = JSON.parse(value)
    return Array.isArray(options) ? options.join('，') : value
  } catch {
    return value
  }
}

function ProductForm({ kind, product, categories }: { kind: Kind; product: Product | null; categories: Category[] }) {
  const title = names[kind]
  const operation = useOperation()
  const upload = useOperation()
  const [dragging, setDragging] = useState(false)
  const [image, setImage] = useState(product?.image ?? '')
  const [addingDish, setAddingDish] = useState(false)
  const [dishes, setDishes] = useState(product?.setmealDishes ?? [])
  const [flavors, setFlavors] = useState(() => (product?.flavors ?? []).map((flavor, key) => ({ ...flavor, value: flavorText(flavor.value), key })))
  const [nextFlavor, setNextFlavor] = useState(flavors.length)

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (upload.busy) return
    const values = new FormData(event.currentTarget)
    void operation.run(async () => {
      const name = String(values.get('name')).trim()
      if (!name) throw new Error(productNameRequired(title))
      if (kind === 'setmeal' && !dishes.length) throw new Error(setmealDishesRequired)
      const payload = {
        id: product?.id,
        name,
        categoryId: values.get('categoryId'),
        price: Number(values.get('price')),
        description: String(values.get('description')).trim(),
        status: Number(values.get('status')),
        image,
        ...(kind === 'dish' ? { flavors: flavors.map((flavor) => {
          const name = flavor.name.trim()
          const values = flavor.value.split(/[,，]/).map((value) => value.trim()).filter(Boolean)
          if (!name || !values.length) throw new Error(flavorOptionsRequired)
          return { name, value: JSON.stringify(values) }
        }) } : { setmealDishes: dishes }),
      }
      await api(`/${kind}`, { method: product ? 'PUT' : 'POST', body: payload })
    }, () => { window.location.hash = `/${kind}` })
  }

  function uploadImage(file?: File, count = 1) {
    // 拖入与点选共用校验和上传锁，防止旧请求覆盖新图片。
    if (!file || upload.busy || operation.busy) return
    void upload.run(async () => {
      if (count !== 1) throw new Error('请一次拖入一张商品图片')
      if (!['image/jpeg', 'image/png'].includes(file.type)) throw new Error(imageFormatUnsupported)
      const body = new FormData()
      body.append('file', file)
      setImage(await api<string>('/common/upload', { method: 'POST', body }))
    })
  }

  function updateFlavor(key: number, property: keyof Flavor, value: string) {
    setFlavors((previous) => previous.map((flavor) => flavor.key === key ? { ...flavor, [property]: value } : flavor))
  }

  const categoryExists = categories.some((row) => String(row.id) === String(product?.categoryId))
  return (
    <>
      <form className="form" onSubmit={submit}>
        <fieldset disabled={operation.busy}>
          <div className="field-grid">
            <Field label={`${title}名称`}><input name="name" defaultValue={product?.name} required maxLength={32} /></Field>
            <Field label="分类"><select name="categoryId" required defaultValue={product?.categoryId ?? ''}>
              <option value="" disabled>请选择分类</option>
              {product && !categoryExists && <option value={product.categoryId}>{product.categoryName || `原分类（${product.categoryId}）`}</option>}
              {categories.map((row) => <option key={row.id} value={row.id}>{row.name}</option>)}
            </select></Field>
            <Field label="售价（元）"><input name="price" type="number" min="0.01" max="99999999.99" step="0.01" defaultValue={product?.price} required /></Field>
            <Field label="售卖状态"><select name="status" defaultValue={product?.status ?? 1}><option value="1">起售</option><option value="0">停售</option></select></Field>
          </div>
          <Field label={`${title}描述`}><textarea name="description" rows={3} maxLength={255} defaultValue={product?.description} /></Field>
          <div className="image-field" data-dragging={dragging}
            onDragOver={event => {
              event.preventDefault()
              setDragging(event.dataTransfer.types.includes('Files') && !upload.busy && !operation.busy)
            }}
            onDragLeave={() => setDragging(false)}
            onDrop={event => {
              event.preventDefault()
              setDragging(false)
              uploadImage(event.dataTransfer.files[0], event.dataTransfer.files.length)
            }}>
            <span className="muted">拖入一张 JPG 或 PNG</span>
            {image && <img src={image} alt={`${title}图片预览`} />}
            <label className="button upload-button">
              <Upload size={16} />{upload.busy ? '上传中…' : image ? '更换图片' : '上传图片'}
              <input type="file" accept="image/jpeg,image/png" disabled={upload.busy} onChange={(event) => { uploadImage(event.target.files?.[0]); event.target.value = '' }} />
            </label>
          </div>
          <ErrorNotice message={upload.error} />
          {kind === 'dish' ? (
            <div className="editor-group">
              <div className="section-heading"><h2>口味选项</h2><button type="button" className="button" onClick={() => { setFlavors([...flavors, { name: '', value: '', key: nextFlavor }]); setNextFlavor(nextFlavor + 1) }}><Plus size={16} />添加口味</button></div>
              {flavors.map((flavor) => <div key={flavor.key} className="flavor-row">
                <Field label="口味名称"><input value={flavor.name} placeholder="例如 辣度" required onChange={(event) => updateFlavor(flavor.key, 'name', event.target.value)} /></Field>
                <Field label="可选项（用逗号分隔）"><input value={flavor.value} placeholder="例如 微辣， 中辣， 重辣" required onChange={(event) => updateFlavor(flavor.key, 'value', event.target.value)} /></Field>
                <button type="button" className="text-button danger" aria-label="移除口味" onClick={() => setFlavors(flavors.filter((row) => row.key !== flavor.key))}><Trash2 size={17} /></button>
              </div>)}
            </div>
          ) : (
            <div className="editor-group">
              <div className="section-heading"><h2>套餐菜品</h2><button type="button" className="button" onClick={() => setAddingDish(true)}><Plus size={16} />选择菜品</button></div>
              {dishes.length > 0 && <Table headers={['名称', '单价', '份数', '操作']}>
                {dishes.map((dish) => <tr key={dish.dishId}>
                  <td>{dish.name}</td><td>{money(dish.price)}</td>
                  <td><input className="quantity" aria-label={`${dish.name}份数`} type="number" min="1" max="99" required value={dish.copies || ''} onChange={(event) => {
                    const copies = Number(event.target.value)
                    setDishes(dishes.map((row) => row.dishId === dish.dishId ? { ...row, copies } : row))
                  }} /></td>
                  <td><button className="text-button danger" type="button" onClick={() => setDishes(dishes.filter((row) => row.dishId !== dish.dishId))}>移除</button></td>
                </tr>)}
              </Table>}
            </div>
          )}
        </fieldset>
        <ErrorNotice message={operation.error} />
        <FormActions onClose={() => { window.location.hash = `/${kind}` }} busy={operation.busy} disabled={upload.busy} />
      </form>
      {addingDish && <DishPicker dishes={dishes} onClose={() => setAddingDish(false)} onDone={(next) => { setDishes(next); setAddingDish(false) }} />}
    </>
  )
}

function DishPicker({ dishes, onClose, onDone }: { dishes: SetmealDish[]; onClose: () => void; onDone: (dishes: SetmealDish[]) => void }) {
  const categories = useCategories(1)
  const [categoryId, setCategoryId] = useState('')
  const [selected, setSelected] = useState(dishes)
  const activeCategory = categoryId || categories.data?.[0]?.id
  const load = useCallback(
    (signal: AbortSignal) => activeCategory ? api<Product[]>('/dish/list', { query: { categoryId: activeCategory }, signal }) : Promise.resolve([]),
    [activeCategory],
  )
  const options = useResource(load)

  return (
    <Modal title="选择套餐菜品" onClose={onClose}>
      <form className="form" onSubmit={(event) => { event.preventDefault(); onDone(selected) }}>
        <Field label="菜品分类"><select value={activeCategory ?? ''} onChange={(event) => setCategoryId(event.target.value)}>
          {categories.data?.map((row) => <option key={row.id} value={row.id}>{row.name}</option>)}
        </select></Field>
        <ErrorNotice message={categories.error} retry={categories.reload} />
        <div className="picker-list">
          {options.data?.map((dish) => {
            const checked = selected.some((row) => String(row.dishId) === String(dish.id))
            return <label key={dish.id} className="checkbox">
              <input type="checkbox" checked={checked} onChange={(event) => setSelected(event.target.checked
                ? [...selected, { dishId: dish.id, name: dish.name, price: dish.price, copies: 1 }]
                : selected.filter((row) => String(row.dishId) !== String(dish.id)))} />
              {dish.name} <span className="muted">{money(dish.price)}</span>
            </label>
          })}
        </div>
        {!categories.loading && !categories.error && <PageState {...options} total={options.data?.length} />}
        <FormActions onClose={onClose} busy={false} label={`确认选择（${selected.length}）`} />
      </form>
    </Modal>
  )
}
