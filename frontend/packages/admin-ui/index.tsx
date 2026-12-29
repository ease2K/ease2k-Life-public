import { getMode, subscribeTheme, themeButton } from '@life/shared-theme/mode'
import { useSyncExternalStore, useEffect, useId, useRef, useState } from 'react'
import { destinations, type Destination } from './navigation'
import './style.css'

export function ThemePicker() {
  const mode = useSyncExternalStore(subscribeTheme, getMode)
  return <button {...themeButton(mode)} />
}

export function QuickNav({ items, current }: { items: Destination[]; current: string }) {
  const modal = useRef<HTMLDialogElement>(null)
  const search = useRef<HTMLInputElement>(null)
  const list = useId()
  const [query, edit] = useState('')
  const [index, highlight] = useState(0)
  const [recent, remember] = useState<string[]>([])
  const matches = destinations(items, recent, query)
  const selected = matches[index]

  useEffect(() => {
    remember(previous => [current, ...previous.filter(path => path !== current)].slice(0, 4))
    modal.current?.close()
  }, [current])

  function open() {
    // 已有业务确认框时不打断核销、审核或编辑。
    if (document.querySelector('dialog[open]')) return
    edit('')
    highlight(0)
    modal.current?.showModal()
    search.current?.focus()
  }

  useEffect(() => {
    function shortcut(event: KeyboardEvent) {
      if (event.isComposing || event.altKey || event.shiftKey || !(event.metaKey || event.ctrlKey) ||
        event.key.toLowerCase() !== 'k') return
      event.preventDefault()
      if (!event.repeat) open()
    }
    window.addEventListener('keydown', shortcut)
    return () => window.removeEventListener('keydown', shortcut)
  }, [])

  useEffect(() => {
    if (modal.current?.open) document.getElementById(list + index)?.scrollIntoView({ block: 'nearest' })
  }, [index, list, query])

  function choose(item: Destination) {
    modal.current?.close()
    window.location.hash = item.path
  }

  return <>
    <button type="button" className="quick-trigger" onClick={open} aria-haspopup="dialog"
      aria-label="搜索页面和操作" aria-keyshortcuts="Meta+k Control+k" title="搜索页面和操作 (⌘ K / Ctrl K)">
      <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" aria-hidden>
        <circle cx="10" cy="10" r="7" /><path d="m15 15 6 6" />
      </svg>
      <kbd>{navigator.platform.includes('Mac') ? '⌘ K' : 'Ctrl K'}</kbd>
    </button>
    <dialog ref={modal} className="quick-menu" aria-label="快捷导航" onClick={event => {
      if (event.target === event.currentTarget) modal.current?.close()
    }}>
      <div>
        <div className="quick-line">
          <input ref={search} role="combobox" aria-label="搜索页面和操作" aria-controls={list}
            aria-expanded="true" aria-activedescendant={selected ? list + index : undefined}
            placeholder="搜索页面和操作" value={query} onChange={event => { edit(event.target.value); highlight(0) }}
            onKeyDown={event => {
              if (event.nativeEvent.isComposing || !matches.length) return
              if (event.key === 'Enter' && selected) choose(selected)
              if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') return
              event.preventDefault()
              highlight((index + (event.key === 'ArrowDown' ? 1 : -1) + matches.length) % matches.length)
            }} />
          <button type="button" onClick={() => modal.current?.close()}>关闭</button>
        </div>
        <div role="listbox" id={list} aria-label="可访问页面">
          {matches.map((item, i) => <div key={item.path} id={list + i} role="option"
            aria-selected={i === index} onClick={() => choose(item)}>
            {item.label}<small>{item.path === current ? '当前' : recent.includes(item.path) ? '最近访问' : item.group}</small>
          </div>)}
        </div>
        {!matches.length && <p role="status">没有匹配的入口，请更换关键词。</p>}
      </div>
    </dialog>
  </>
}

// 小屏沿用同一份权限清单，原生模态框负责焦点约束与 Esc 返回。
export function NavDrawer({ items, current }: { items: Destination[]; current: string }) {
  const dialog = useRef<HTMLDialogElement>(null)
  useEffect(() => { dialog.current?.close() }, [current])
  return <>
    <button className="drawer-trigger" type="button" aria-label="打开导航" aria-haspopup="dialog"
      onClick={() => dialog.current?.showModal()}>
      <svg width="21" height="21" viewBox="0 0 24 24" stroke="currentColor" strokeWidth="2" aria-hidden>
        <path d="M3 5h18M3 12h18M3 19h18"/>
      </svg>
    </button>
    <dialog className="nav-drawer" aria-label="管理导航" ref={dialog} onClick={event => {
      if (event.currentTarget === event.target) dialog.current?.close()
    }}>
      <div>
        <div className="quick-line"><strong>导航</strong>
          <button type="button" onClick={() => dialog.current?.close()}>关闭</button>
        </div>
        <nav>{items.map((item, i) => <div key={item.path}>
          {items[i - 1]?.group !== item.group && <small>{item.group}</small>}
          <a href={'#' + item.path} aria-current={item.path === current ? 'page' : undefined}
            onClick={() => dialog.current?.close()}>{item.label}</a>
        </div>)}</nav>
      </div>
    </dialog>
  </>
}

export { DataTable, LoadingRows, CopyId } from './DataTable'
export { ViewState, useViewState } from './ViewState'

// 窄屏收起次要条件但保留表单值，按钮数量标记已填写的附加条件。
export function ShopFilters({ values, services, apply, reset, refresh, loading }: {
  values: Record<string, string>
  services: Record<string, string>
  apply: (filters: Record<string, string>) => void
  reset: () => void
  refresh?: () => void
  loading?: boolean
}) {
  const [expanded, expand] = useState(false)
  const [keyword, setKeyword] = useState(values.keyword ?? '')
  const [city, setCity] = useState(values.city ?? '')
  const [service, setService] = useState(values.service ?? 'ALL')
  const id = useId()
  const count = Number(Boolean(city.trim())) + Number(service !== 'ALL')
  return <form className="shop-filters" onSubmit={event => {
    event.preventDefault()
    apply({ keyword: keyword.trim(), city: city.trim(), service })
    expand(false)
  }} onReset={event => {
    event.preventDefault()
    setKeyword('')
    setCity('')
    setService('ALL')
    expand(false)
    reset()
  }}>
    <label>商铺<input name="keyword" value={keyword} onChange={event => setKeyword(event.target.value)}
      maxLength={128} placeholder="名称、编号或地址" /></label>
    <button type="button" className="button shop-toggle" aria-expanded={expanded} aria-controls={id}
      onClick={() => expand(!expanded)}>{expanded ? '收起' : '筛选'}{count > 0 && ' ' + count}</button>
    <div id={id} className="shop-options">
      <label>城市<input name="city" value={city} onChange={event => setCity(event.target.value)} maxLength={64} placeholder="全部城市" /></label>
      <label>外卖服务<select name="service" value={service} onChange={event => setService(event.target.value)}>
        <option value="ALL">全部状态</option>
        {Object.entries(services).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
      </select></label>
    </div>
    <button className="button primary">查询</button>
    <button type="reset" className="text-button">重置</button>
    {refresh && <button type="button" className="button" onClick={refresh} disabled={loading}>刷新</button>}
  </form>
}
