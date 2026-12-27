import { useSignals } from '@preact/signals-react/runtime'
import { formatPrice } from './menu'
import { adjustQuantity, refreshingCart } from './order-state'
import type { CartLine } from './order-state'

// 编辑模式下通过购物袋队列串行修改数量。
export default function CartLines({ lines, editable }: { lines: CartLine[]; editable?: boolean }) {
  useSignals()

  return (
    <div className="cart-lines" aria-label="已选菜品">
      {lines.map((line) => (
        <div className="cart-line" key={line.key}>
          <div className="row-container">
            <span className="ui-strong">{line.name}</span>
            {line.displayFlavor || line.drink || line.options.length ? (
              <div className="cart-options ui-p">
                {line.displayFlavor || line.drink || line.options.map((option) => option.value).join('、')}
              </div>
            ) : null}
            <span className="cart-unit">¥{formatPrice(line.unitPrice)}</span>
          </div>
          {editable ? (
            <div className="quantity">
              <button
                className="control"
                disabled={refreshingCart.value}
                aria-label={'减少' + line.name}
                onClick={() => adjustQuantity(line.key, -1)}
              >
                −
              </button>
              <span aria-label={'数量 ' + line.quantity}>{line.quantity}</span>
              <button
                className="control"
                disabled={refreshingCart.value}
                aria-label={'增加' + line.name}
                onClick={() => adjustQuantity(line.key, 1)}
              >
                +
              </button>
            </div>
          ) : (
            <span className="cart-unit">× {line.quantity}</span>
          )}
        </div>
      ))}
    </div>
  )
}
