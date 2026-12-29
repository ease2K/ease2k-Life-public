import { spotlight } from '@life/shared-theme/spotlight'
import { captureNavigation, navigate } from '../navigation'
import { useSignals } from '@preact/signals-react/runtime'
import { useComputed, useSignal } from '@preact/signals-react'
import { getMode, subscribeTheme, themeButton } from '@life/shared-theme/mode'
import { useEffect, useRef, useSyncExternalStore } from 'react'
import { customerSession } from '../api/customer'
import { returnToLife } from '../api/platform'
import logo from '../assets/e-code.png'
import kitchen from '../assets/customer-kitchen.webp'
import CartLines from './CartLines'
import {
  addItem,
  adjustQuantity,
  cart,
  cartBusy,
  refreshingCart,
  cartCount,
  cartError,
  cartSubtotal,
  clearCart,
  guestCart,
  refreshCart,
  reloadCart,
} from './order-state'
import { fetchMenu, fetchShopStatus, formatPrice, shopStatusError, showShopClosed } from './menu'
import type { Category, MenuItem } from './menu'
import { addMenuSelection, groupMenuMatches, menuState } from './menu-state'
import DeliveryPanel from './DeliveryPanel'

// 菜单和弹层状态属于当前页面，购物袋与结算页共享。
export default function CustomerMenu() {
  useSignals()
  const mode = useSyncExternalStore(subscribeTheme, getMode)

  const preview = useRef<HTMLDialogElement>(null)
  const categories = useSignal<Category[]>([])
  const items = useSignal<MenuItem[]>([])
  const activeCategory = useSignal<number | null>(null)
  const isOpen = useSignal<boolean | null>(null)
  const busy = useSignal(true)
  const loadError = useSignal(false)
  const checkingCheckout = useSignal(false)
  const moreOpen = useSignal(false)
  const selectedItem = useSignal<MenuItem | null>(null)
  const missingImages = useSignal(new Set<string>())
  const bagOpen = useSignal(false)
  const selectedOptions = useSignal<string[]>([])
  const selectedDrinks = useSignal<string[]>([])
  const missingOption = useComputed(
    () =>
      selectedItem.value?.flavors.some((_, index) => !selectedOptions.value[index]) ||
      selectedDrinks.value.some((drink) => !drink),
  )
  const detailPrice = useComputed(
    () =>
      (selectedItem.value?.unitPrice ?? 0) +
      selectedDrinks.value.reduce(
        (sum, name) => sum + (selectedItem.value?.drinks.find((drink) => drink.name === name)?.extraCents ?? 0),
        0,
      ),
  )
  const canCheckout = useComputed(() => cartCount.value > 0 || guestCart.value.length > 0)

  // 仅展示无规格的服务端购物袋行，本机待导入的选品不能直接改数量。
  const plainLines = useComputed(
    () =>
      new Map(
        cart.value
          .filter((line) => line.selection && !line.selection.dishFlavor)
          .map((line) => [line.itemKey, line]),
      ),
  )

  const keyword = useSignal('')
  const matches = useComputed(() => groupMenuMatches(items.value, keyword.value))
  const filteredMenu = useComputed(() => activeCategory.value === null
    ? matches.value.all
    : matches.value.groups.get(activeCategory.value) ?? [])
  const searching = useComputed(() => Boolean(keyword.value.trim()))
  const otherMatches = useComputed(() => searching.value && activeCategory.value !== null && !filteredMenu.value.length
    ? matches.value.all.length : 0)
  const phase = useComputed(() => menuState(isOpen.value, busy.value, loadError.value, filteredMenu.value.length))
  const shopStatus = useComputed(() =>
    isOpen.value === null ? '营业状态待更新' : isOpen.value ? '营业中' : '已打烊',
  )

  async function load() {
    busy.value = true
    loadError.value = false
    try {
      isOpen.value = await fetchShopStatus().catch(() => null)
      if (isOpen.value === null) return
      if (!isOpen.value) {
        showShopClosed()
        return
      }
      const menu = await fetchMenu()
      categories.value = menu.categories
      items.value = menu.items
      refreshCart(menu.items)
      missingImages.value = new Set()
      if (!categories.value.some((category) => category.id === activeCategory.value)) activeCategory.value = null
    } catch {
      loadError.value = true
    } finally {
      busy.value = false
    }
  }

  function openItem(item: MenuItem) {
    selectedItem.value = item
    selectedOptions.value = item.flavors.map(() => '')
    selectedDrinks.value = Array(item.drinkCount).fill('')
  }

  // 列表操作失败时直接提示，购物袋内仍保留错误详情和刷新入口。
  async function addFromMenu(item: MenuItem, change: 1 | -1 = 1) {
    if (item.flavors.length || item.drinks.length) {
      void openItem(item)
      return
    }
    const line = plainLines.value.get(item.key)
    if (change === -1 && !line) return
    const updated = await (line ? adjustQuantity(line.key, change) : addItem(item))
    if (!updated && cartError.value) window.alert(cartError.value)
  }

  async function addSelectedItem() {
    if (missingOption.value) return
    await addMenuSelection(selectedItem, selectedOptions, selectedDrinks, addItem)
  }

  async function checkout() {
    if (!canCheckout.value || cartBusy.value || checkingCheckout.value) return
    const stillHere = captureNavigation()
    checkingCheckout.value = true
    try {
      const open = await fetchShopStatus().catch(() => null)
      if (!stillHere()) return
      bagOpen.value = false
      if (open === null) {
        window.alert(shopStatusError)
        return
      }
      isOpen.value = open
      if (!open) {
        showShopClosed()
        return
      }
      navigate('/pages/checkout/index')
    } finally {
      checkingCheckout.value = false
    }
  }

  function showOrders() {
    navigate('/pages/orders/index')
  }

  function showAddresses() {
    navigate('/pages/address/index')
  }

  function confirmClearCart() {
    if (!window.confirm('将清空当前账号的购物袋。')) return
    void clearCart()
  }

  function backToMenu() {
    keyword.value = ''
    activeCategory.value = null
    window.scrollTo(0, 0)
  }

  useEffect(() => {
    void load()
    function outside(event: Event) {
      if (!(event.target as Element)?.closest?.('.account-menu')) moreOpen.value = false
    }
    function escape(event: KeyboardEvent) {
      if (event.key === 'Escape' && !preview.current?.open) {
        moreOpen.value = false
        selectedItem.value = null
        bagOpen.value = false
      }
    }
    document.addEventListener('pointerdown', outside)
    document.addEventListener('focusin', outside)
    document.addEventListener('keydown', escape)
    return () => {
      document.removeEventListener('pointerdown', outside)
      document.removeEventListener('focusin', outside)
      document.removeEventListener('keydown', escape)
    }
  }, [])

  return (
    <div className="customer-h5">
      <div className="topline">
        <div className="shell header">
          <button className="brand control" onClick={backToMenu}>
            <img className="brand-logo" src={logo} alt="" aria-hidden="true" />
            <span>ease2k</span><span className="brand-product">Takeout</span>
          </button>
          <div className="customer-actions" aria-label="顾客账号">
            <button {...themeButton(mode)} />
            <button className="quiet control" onClick={showOrders}>
              我的订单
            </button>
            <div className="account-menu">
              <button
                className="quiet more-toggle control"
                aria-expanded={moreOpen.value}
                onClick={() => {
                  moreOpen.value = !moreOpen.value
                }}
              >
                更多
              </button>
              <div
                className={'account-links' + (moreOpen.value ? ' is-open' : '')}
                id="account-links"
                onClick={() => {
                  moreOpen.value = false
                }}
              >
                {/* 更新日志无需登录，访客也可直接查看。 */}
                <button className="quiet control" onClick={() => navigate('/pages/changes/index')}>
                  更新日志
                </button>
                <button className="quiet control" onClick={showAddresses}>
                  地址簿
                </button>
                {customerSession.value?.kind === 'life' ? (
                  <button className="quiet control" disabled={cartBusy.value} onClick={() => returnToLife()}>
                    返回 Life
                  </button>
                ) : null}
              </div>
            </div>
          </div>
        </div>
      </div>
      <div className="shell ui-main">
        <div className="hero" aria-labelledby="hero-title">
          <img className="hero-photo ui-img" src={kitchen} alt="" />
          <div className="hero-copy">
            <span className={'status' + (!isOpen.value ? ' status-muted' : '')}>{shopStatus.value}</span>
            <div className="ui-h1" id="hero-title">
              <span className="headline-line">今天吃点</span>
              <span className="headline-line">热乎的</span>
            </div>
            {isOpen.value ? <div className="ui-p">在售菜品与套餐</div> : null}
          </div>
        </div>
        <DeliveryPanel embedded></DeliveryPanel>
        {phase.value === 'closed' ? (
          <div className="life-empty" role="status">
            <span>本店已打烊，仍可查看历史订单。</span>
            <button className="life-action control" disabled={busy.value} onClick={() => load()}>
              {busy.value ? '正在查询…' : '刷新营业状态'}
            </button>
          </div>
        ) : phase.value === 'checking' ? (
          <div className="life-loading" role="status">正在查询营业状态…</div>
        ) : phase.value === 'unavailable' ? (
          <div className="life-error" role="alert">
            <span className="life-message">{shopStatusError}</span>
            <button className="life-action control" onClick={() => load()}>重新加载</button>
          </div>
        ) : (
          <div className="ordering-layout">
            <div className="menu" aria-labelledby="menu-heading">
              <div className="section-heading">
                <div className="ui-h2" id="menu-heading">菜单</div>
                <div className="menu-search">
                  <input value={keyword.value} placeholder="搜索菜品或套餐" aria-label="搜索本店商品"
                    enterKeyHint="search" maxLength={80} onChange={event => { keyword.value = event.currentTarget.value }} />
                  {keyword.value && <button className="control" onClick={() => { keyword.value = '' }}>清除</button>}
                </div>
              </div>
              {searching.value && phase.value === 'ready' &&
                <div role="status" className="menu-matches">找到 {filteredMenu.value.length} 件商品</div>}
              {categories.value.length ? (
                <div className="tabs" aria-label="菜品分类" role="group">
                  <button
                    className={activeCategory.value === null ? 'tab control active' : 'tab control'}
                    aria-pressed={activeCategory.value === null}
                    onClick={() => {
                      activeCategory.value = null
                    }}
                  >
                    全部{searching.value && `（${matches.value.all.length}）`}
                  </button>
                  {categories.value.map((category) => (
                    <button
                      className={activeCategory.value === category.id ? 'tab control active' : 'tab control'}
                      key={category.id}
                      aria-pressed={activeCategory.value === category.id}
                      onClick={() => {
                        activeCategory.value = category.id
                      }}
                    >
                      {category.name}{searching.value && `（${matches.value.groups.get(category.id)?.length ?? 0}）`}
                    </button>
                  ))}
                </div>
              ) : null}
              {phase.value === 'failed' ? (
                <div className="life-error" role="alert">
                  <span className="life-message">菜单加载失败。</span>
                  <button className="life-action control" onClick={() => load()}>重新加载</button>
                </div>
              ) : phase.value === 'loading' ? (
                <div className="life-loading" role="status">正在加载菜单…</div>
              ) : phase.value === 'empty' ? (
                <div className="life-empty" role="status">
                  {otherMatches.value ? (
                    <>
                      当前分类没有匹配商品，其他分类有结果
                      <button className="life-action control" onClick={() => { activeCategory.value = null }}>
                        查看全店 {otherMatches.value} 件匹配商品
                      </button>
                    </>
                  ) : items.value.length ? (
                    <>
                      {searching.value ? '本店没有匹配商品，请更换关键词' : '当前分类暂无在售商品'}
                      <button className="life-action control" onClick={() => { keyword.value = ''; activeCategory.value = null }}>
                        查看全部商品
                      </button>
                    </>
                  ) : (
                    <>
                      本店暂无在售商品
                      <button className="life-action control" onClick={() => load()}>刷新菜单</button>
                    </>
                  )}
                </div>
              ) : (
                <div className="menulist">
                  {filteredMenu.value.map((item) => (
                    <div className="dish" {...spotlight} key={item.key}>
                      {item.image && !missingImages.value.has(item.key) ? (
                        <img
                          className="dish-photo ui-img"
                          src={item.image}
                          alt=""
                          onError={() => {
                            missingImages.value = new Set(missingImages.value).add(item.key)
                          }}
                        />
                      ) : (
                        <div className="dish-photo dish-placeholder" aria-hidden="true">
                          暂无图片
                        </div>
                      )}
                      <div className="dish-info">
                        <div>
                          <div className="dish-name ui-h3">
                            <button
                              className="control"
                              aria-label={'查看详情：' + item.name}
                              onClick={() => openItem(item)}
                            >
                              {item.name}
                            </button>
                          </div>
                          {item.description ? <div className="dish-desc ui-p">{item.description}</div> : null}
                        </div>
                        <div className="dish-footer">
                          <span className="price ui-strong">
                            <span className="unit">¥</span>
                            {formatPrice(item.unitPrice)}
                          </span>
                          {!item.flavors.length && !item.drinks.length && plainLines.value.has(item.key) ? (
                            <div className="quantity">
                              <button
                                className="control"
                                disabled={refreshingCart.value}
                                aria-label={'减少' + item.name}
                                onClick={() => addFromMenu(item, -1)}
                              >
                                −
                              </button>
                              <span>{plainLines.value.get(item.key)?.quantity}</span>
                              <button
                                className="details add-icon control"
                                disabled={refreshingCart.value}
                                aria-label={'增加' + item.name}
                                onClick={() => addFromMenu(item)}
                              >
                                <span className="add-symbol" aria-hidden="true" />
                              </button>
                            </div>
                          ) : (
                            <button
                              className={
                                'details control' +
                                (!item.flavors.length && !item.drinks.length ? ' add-icon' : '')
                              }
                              disabled={refreshingCart.value}
                              aria-label={
                                (item.drinks.length
                                  ? '选饮品：'
                                  : item.flavors.length
                                    ? '选口味：'
                                    : '加入购物袋：') + item.name
                              }
                              onClick={() => addFromMenu(item)}
                            >
                              {item.drinks.length ? '选饮品' : item.flavors.length ? '选口味' : (
                                <span className="add-symbol" aria-hidden="true" />
                              )}
                            </button>
                          )}
                        </div>
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </div>
            <div className="desktop-bag" aria-label="购物袋">
              <div className="bag-heading">
                <div className="ui-h2">购物袋</div>
                <span className="item-count">{cartCount.value} 件</span>
              </div>
              {cartCount.value ? (
                <CartLines editable lines={cart.value}></CartLines>
              ) : (
                <div className="bag-empty ui-p">选几道菜，加入购物袋。</div>
              )}
              {customerSession.value && guestCart.value.length ? (
                <div className="order-note ui-p">有本机选品，可在结算时导入。</div>
              ) : null}
              {cartError.value ? (
                <div className="life-error" role="alert">
                  <span className="life-message">{cartError.value}</span>
                  <button className="life-action control" onClick={() => reloadCart(true)}>
                    重新加载
                  </button>
                </div>
              ) : null}
              <div className="bag-total" aria-live="polite">
                <span>菜品小计</span>
                <span className="price ui-strong">¥{formatPrice(cartSubtotal.value)}</span>
              </div>
              <button
                className="primary control"
                disabled={!canCheckout.value || cartBusy.value || checkingCheckout.value}
                onClick={checkout}
              >
                去结算
              </button>
              {customerSession.value && cartCount.value ? (
                <button className="quiet control" disabled={cartBusy.value} onClick={confirmClearCart}>
                  清空购物袋
                </button>
              ) : null}
            </div>
          </div>
        )}
      </div>
      {isOpen.value ? (
        <div className="mobile-bag">
          <div className="shell mobile-bag-inner">
            <button
              className="cart-toggle control"
              aria-label="查看购物袋"
              onClick={() => {
                bagOpen.value = true
              }}
            >
              <span className="bag-icon" aria-hidden="true"></span>
              <span className="mobile-bag-info" aria-live="polite">
                <span className="price ui-strong">¥{formatPrice(cartSubtotal.value)}</span>
                <span className="ui-small">
                  {cartCount.value ? '购物袋 · ' + cartCount.value + ' 件' : '购物袋为空'}
                </span>
              </span>
            </button>
            <button
              className="primary control"
              disabled={!canCheckout.value || cartBusy.value || checkingCheckout.value}
              onClick={checkout}
            >
              去结算
            </button>
          </div>
        </div>
      ) : null}
      {selectedItem.value ? (
        <div
          className="modal-layer"
          onClick={() => {
            selectedItem.value = null
          }}
        >
          <div className="ui-dialog" onClick={(event) => event.stopPropagation()}>
            <div className="dialog-head">
              <div className="ui-h2" id="dish-name">
                {selectedItem.value.name}
              </div>
              <button
                className="close control"
                aria-label="关闭"
                onClick={() => {
                  selectedItem.value = null
                }}
              >
                ×
              </button>
            </div>
            {selectedItem.value.image && !missingImages.value.has(selectedItem.value!.key) ? (
              <>
                <button className="control preview-trigger" aria-label="查看商品大图" onClick={() => preview.current?.showModal()}>
                  <img className="detail-photo ui-img" alt={selectedItem.value.name} src={selectedItem.value.image}
                    onError={() => {
                      missingImages.value = new Set(missingImages.value).add(selectedItem.value!.key)
                    }} />
                </button>
                <dialog ref={preview} aria-label="商品大图" className="photo-preview" onClick={() => preview.current?.close()}>
                  <img alt={selectedItem.value.name} src={selectedItem.value.image} />
                  <button className="control" aria-label="关闭大图">×</button>
                </dialog>
              </>
            ) : null}
            {selectedItem.value.description ? (
              <div className="detail-desc ui-p">{selectedItem.value.description}</div>
            ) : null}
            {selectedItem.value.flavors.map((group, index) => (
              <div className="flavor-field" key={group.id}>
                <div className="ui-legend">{group.name}</div>
                <div className="flavor-options">
                  {group.options.map((option) => (
                    <button
                      className={
                        'flavor-choice control' + (selectedOptions.value[index] === option ? ' is-selected' : '')
                      }
                      key={option}
                      onClick={() => {
                        selectedOptions.value = selectedOptions.value.map((value, position) =>
                          position === index ? option : value,
                        )
                      }}
                    >
                      {option}
                    </button>
                  ))}
                </div>
              </div>
            ))}
            {selectedDrinks.value.map((_, index) => (
              <div className="flavor-field" key={'drink-' + index}>
                <div className="ui-legend">
                  {selectedDrinks.value.length === 1 ? '套餐饮品' : '第 ' + (index + 1) + ' 杯饮品'}
                </div>
                <div className="flavor-options">
                  {selectedItem.value!.drinks.map((drink) => (
                    <button
                      className={
                        'flavor-choice control' +
                        (selectedDrinks.value[index] === drink.name ? ' is-selected' : '')
                      }
                      key={drink.name}
                      onClick={() => {
                        selectedDrinks.value = selectedDrinks.value.map((value, position) =>
                          position === index ? drink.name : value,
                        )
                      }}
                    >
                      {drink.name}
                      {drink.extraCents ? ` +¥${formatPrice(drink.extraCents)}` : ''}
                    </button>
                  ))}
                </div>
              </div>
            ))}
            {cartError.value ? (
              <div className="life-error" role="alert">
                {cartError.value}
              </div>
            ) : null}
            <div className="detail-action">
              <span key={detailPrice.value} className="price detail-price ui-strong">
                <span className="unit">¥</span>
                {formatPrice(detailPrice.value)}
              </span>
              <button
                className="primary control"
                disabled={missingOption.value || cartBusy.value}
                onClick={addSelectedItem}
              >
                加入购物袋
              </button>
            </div>
          </div>
        </div>
      ) : null}
      {bagOpen.value ? (
        <div
          className="modal-layer"
          onClick={() => {
            bagOpen.value = false
          }}
        >
          <div className="ui-dialog" onClick={(event) => event.stopPropagation()}>
            <div className="dialog-head">
              <div className="ui-h2" id="cart-title">
                购物袋
              </div>
              <button
                className="close control"
                aria-label="关闭"
                onClick={() => {
                  bagOpen.value = false
                }}
              >
                ×
              </button>
            </div>
            {cartCount.value ? (
              <CartLines editable lines={cart.value}></CartLines>
            ) : (
              <div className="bag-empty ui-p">选几道菜，加入购物袋。</div>
            )}
            {customerSession.value && guestCart.value.length ? (
              <div className="order-note ui-p">有本机选品，可在结算时导入。</div>
            ) : null}
            {cartError.value ? (
              <div className="life-error" role="alert">
                <span className="life-message">{cartError.value}</span>
                <button className="life-action control" onClick={() => reloadCart(true)}>
                  重新加载
                </button>
              </div>
            ) : null}
            <div className="bag-total" aria-live="polite">
              <span>菜品小计</span>
              <span className="price ui-strong">¥{formatPrice(cartSubtotal.value)}</span>
            </div>
            <button
              className="primary control"
              disabled={!canCheckout.value || cartBusy.value || checkingCheckout.value}
              onClick={checkout}
            >
              去结算
            </button>
            {customerSession.value && cartCount.value ? (
              <button className="quiet control" disabled={cartBusy.value} onClick={confirmClearCart}>
                清空购物袋
              </button>
            ) : null}
          </div>
        </div>
      ) : null}
    </div>
  )
}
