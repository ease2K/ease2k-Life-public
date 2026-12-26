import { Children, cloneElement, Fragment, isValidElement, useRef, useState, type ReactNode } from 'react'

import { useViewState } from './ViewState'

type Props = { headers: ReactNode[]; children: ReactNode; className?: string }

// 券订单按业务类型切换一组单元格，先展开 Fragment 再匹配表头。
function cells(children: ReactNode): ReactNode[] {
  return Children.toArray(children).flatMap(node =>
    isValidElement<{ children: ReactNode }>(node) && node.type === Fragment ? cells(node.props.children) : [node])
}

export function DataTable(props: Props) {
  const labels = props.headers.map(title => typeof title === 'string' ? title : '选择')
  return <TableView key={labels.join('|')} {...props} labels={labels} />
}

function TableView({ headers, children, labels, className }: Props & { labels: string[] }) {
  const settings = useRef<HTMLDialogElement>(null)
  const view = 'grid:' + labels.join('|')
  const [compact, setCompact] = useViewState(view + ':dense', false)
  const [hidden, setHidden] = useViewState<string[]>(view + ':hidden', [])
  const actions = labels.at(-1) === '操作'
  const selection = typeof headers[0] !== 'string'
  // 身份列、操作和勾选框常驻，避免隐藏后无法确认处理对象。
  const optional = labels.filter((label, i) => i > Number(selection) && label !== '操作' && label !== '处理记录')
  const configurable = labels.length >= 5
  const rows = Children.toArray(children)
  return <div className={'data-grid' + (compact ? ' dense' : '') + (actions ? ' has-actions' : '')}>
    {configurable && rows.length > 0 && <div className="grid-tools">
      <button type="button" aria-pressed={compact} onClick={() => setCompact(!compact)}>紧凑显示</button>
      <button type="button" aria-haspopup="dialog" onClick={() => settings.current?.showModal()}>
        显示列{hidden.length ? ' · 已隐藏 ' + hidden.length : ''}
      </button>
      <dialog ref={settings} className="column-picker" aria-label="选择显示列">
        <h2>选择显示列</h2>
        {optional.map(label => <label key={label}>
          <input type="checkbox" checked={!hidden.includes(label)} onChange={event =>
            setHidden(event.target.checked ? hidden.filter(item => item !== label) : [...hidden, label])} />
          {label}
        </label>)}
        <div className="grid-tools">
          <button type="button" onClick={() => setHidden([])}>全部显示</button>
          <button type="button" onClick={() => settings.current?.close()}>完成</button>
        </div>
      </dialog>
    </div>}
    <div className="table-scroll table-wrap" tabIndex={0} role="region" aria-label="数据表格">
      <table className={className}>
        <thead><tr>{headers.map((header, index) =>
          <th key={index} scope="col" hidden={hidden.includes(labels[index])}>{header}</th>)}</tr></thead>
        <tbody>{rows.map(row => {
          if (!isValidElement<{ children: ReactNode }>(row) || row.type !== 'tr') return row
          return cloneElement(row, {}, cells(row.props.children).map((cell, index) => {
            if (!isValidElement<{ 'data-label'?: string; hidden?: boolean }>(cell)) return cell
            const label = labels[index]
            return cloneElement(cell, { key: index, 'data-label': label, hidden: hidden.includes(label) })
          }))
        })}</tbody>
      </table>
    </div>
  </div>
}

export function CopyId({ value }: { value: string }) {
  const [status, update] = useState('')
  async function copy() {
    try {
      await navigator.clipboard.writeText(value)
      update('已复制')
    } catch {
      update('请手动复制')
    }
  }
  return <button type="button" className="copy-id" title="复制订单号" aria-label={'复制订单号 ' + value} onClick={copy}>
    {value}<small aria-live="polite">{status || '复制'}</small>
  </button>
}

export function LoadingRows() {
  return <div className="loading-rows" role="status" aria-label="正在加载数据">
    <div /><div /><div />
  </div>
}
