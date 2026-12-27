import { goBack } from '../../navigation'
import { changes } from '../../changes'
import './index.css'

// 使用随包生成的顾客端记录，打烊或未登录时也无需请求菜单接口。
export default function ChangesPage() {
  return (
    <div className="shell order-page ui-main changes-page">
      <div className="order-header">
        <button className="quiet control" onClick={() => goBack()}>
          返回菜单
        </button>
        <div className="ui-h1">更新日志</div>
      </div>
      {changes.map(({ date, items }) => (
        <div className="changes-day" key={date}>
          <div className="changes-date">{date}</div>
          {items.map(({ kind, tone, text }) => (
            <div className="changes-row" key={text}>
              <span className={'changes-tag ' + tone}>{kind}</span>
              <span>{text}</span>
            </div>
          ))}
        </div>
      ))}
    </div>
  )
}
