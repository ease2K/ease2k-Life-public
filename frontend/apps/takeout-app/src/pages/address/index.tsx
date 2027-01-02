import { useContext } from 'react'
import { goBack, PageQuery, useActivePage } from '../../navigation'
import { useSignals } from '@preact/signals-react/runtime'
import { useComputed, useSignal } from '@preact/signals-react'
import {
  addressLabels,
  addressText,
  errorMessage,
  getAddress,
  listAddresses,
  removeAddress,
  saveAddress,
  setDefaultAddress,
} from '../../api/customer'
import type { Address, AddressInput } from '../../api/customer'
import { checkoutAddressId } from '../../components/checkout-data'
import { provinces } from '../../components/regions'
import Choice from '../../components/Choice'
import ConfirmDialog from '../../components/ConfirmDialog'
import { useCustomerChange } from '../../hooks/useCustomerChange'

// 选择地址时返回结算页，普通入口可管理地址簿。
export default function AddressPage() {
  useSignals()

  const selectMode = useContext(PageQuery).get('select') === '1'
  const addresses = useSignal<Address[]>([])
  const loading = useSignal(false)
  const processing = useSignal(false)
  const editing = useSignal(false)
  const editId = useSignal<number>()
  const removingId = useSignal<number | null>(null)
  const error = useSignal('')
  const form = useSignal<AddressInput>({
    consignee: '',
    sex: '0',
    phone: '',
    label: '2',
    detail: '',
    provinceCode: '',
    provinceName: '',
    cityCode: '',
    cityName: '',
    districtCode: '',
    districtName: '',
  })

  const cities = useComputed(
    () => provinces.find((province) => province[0] === form.value.provinceCode)?.[2] ?? [],
  )
  const districts = useComputed(() => cities.value.find((city) => city[0] === form.value.cityCode)?.[2] ?? [])

  useActivePage(() => {
    void load()
  })
  useCustomerChange(() => {
    addresses.value = []
    editing.value = false
  })

  async function load() {
    if (loading.value) return
    error.value = ''
    loading.value = true
    try {
      const list = await listAddresses()
      addresses.value = [...list].sort((a, b) => b.isDefault - a.isDefault)
    } catch (reason) {
      error.value = errorMessage(reason)
    } finally {
      loading.value = false
    }
  }

  async function edit(address?: Address) {
    if (processing.value) return
    error.value = ''
    if (address === undefined) {
      form.value = {
        consignee: '',
        sex: '0',
        phone: '',
        label: '2',
        detail: '',
        provinceCode: '',
        provinceName: '',
        cityCode: '',
        cityName: '',
        districtCode: '',
        districtName: '',
      }
      editId.value = undefined
      editing.value = true
      return
    }
    processing.value = true
    try {
      const saved = await getAddress(address.id)
      form.value = {
        consignee: saved.consignee,
        sex: String(saved.sex ?? '0'),
        phone: saved.phone,
        label: String(saved.label ?? ''),
        detail: saved.detail,
        provinceCode: saved.provinceCode || '',
        provinceName: saved.provinceName || '',
        cityCode: saved.cityCode || '',
        cityName: saved.cityName || '',
        districtCode: saved.districtCode || '',
        districtName: saved.districtName || '',
      }
      editId.value = saved.id
      editing.value = true
    } catch (reason) {
      error.value = errorMessage(reason)
    } finally {
      processing.value = false
    }
  }

  function changeProvince(code: string) {
    const province = provinces.find((option) => option[0] === code)
    form.value = { ...form.value, provinceCode: province?.[0] ?? '', provinceName: province?.[1] ?? '' }
    changeCity('')
  }

  function changeCity(code: string) {
    const city = cities.value.find((option) => option[0] === code)
    form.value = { ...form.value, cityCode: city?.[0] ?? '', cityName: city?.[1] ?? '' }
    changeDistrict('')
  }

  function changeDistrict(code: string) {
    const district = districts.value.find((option) => option[0] === code)
    form.value = { ...form.value, districtCode: district?.[0] ?? '', districtName: district?.[1] ?? '' }
  }

  function choose(address: Address) {
    checkoutAddressId.value = address.id
    goBack('/pages/checkout/index')
  }

  async function mutate(operation: () => Promise<void>, closeEditor = false) {
    if (processing.value) return
    processing.value = true
    error.value = ''
    try {
      await operation()
      if (closeEditor) editing.value = false
      await load()
    } catch (reason) {
      error.value = errorMessage(reason)
    } finally {
      processing.value = false
    }
  }

  // 从保存按钮触发地址校验。
  function save() {
    const consignee = form.value.consignee.trim()
    const phone = form.value.phone.trim()
    const detail = form.value.detail.trim()
    if (consignee.length < 2 || consignee.length > 12) error.value = '请输入 2–12 个字的联系人姓名。'
    else if (!/^1[3-9]\d{9}$/.test(phone)) error.value = '请输入有效的 11 位手机号。'
    else if (!form.value.provinceCode || !form.value.cityCode || !form.value.districtCode)
      error.value = '请选择省、市、区。'
    else if (!detail) error.value = '请填写楼栋、门牌号等详细地址。'
    else void mutate(() => saveAddress({ ...form.value, consignee, phone, detail }, editId.value), true)
  }

  function confirmRemove(id: number) {
    removingId.value = id
  }

  function runRemove() {
    const id = removingId.value
    removingId.value = null
    if (id === null) return
    // 保留已选编号，结算页回查发现地址缺失时要求重新选择。
    void mutate(() => removeAddress(id))
  }

  return (
    <div className="shell order-page ui-main">
      <div className="order-header">
        <button
          className="quiet control"
          disabled={processing.value}
          onClick={() => {
            editing.value ? ((editing.value = false), (error.value = '')) : goBack()
          }}
        >
          返回
        </button>
        <div className="ui-h1">
          {editing.value
            ? editId.value
              ? '修改收货地址'
              : '新增收货地址'
            : selectMode
              ? '选择收货地址'
              : '地址簿'}
        </div>
      </div>
      {editing.value ? (
        <div className="order-panel address-panel">
          <div className="address-fields">
            <div className="order-field">
              <span>联系人</span>
              <input
                className="order-input"
                maxLength={12}
                value={form.value.consignee}
                onChange={(event) => {
                  form.value = { ...form.value, consignee: event.currentTarget.value }
                }}
              />
            </div>
            <div className="order-field">
              <span>称呼</span>
              <Choice
                value={String(form.value.sex)}
                options={[
                  ['0', '先生'],
                  ['1', '女士'],
                ]}
                onChange={(value) => {
                  form.value = { ...form.value, sex: value }
                }}
              />
            </div>
            <div className="order-field">
              <span>手机号</span>
              <input
                className="order-input"
                maxLength={11}
                type="tel" inputMode="numeric"
                value={form.value.phone}
                onChange={(event) => {
                  form.value = { ...form.value, phone: event.currentTarget.value }
                }}
              />
            </div>
            <div className="order-field">
              <span>地址标签</span>
              <Choice
                value={String(form.value.label)}
                options={Object.entries(addressLabels)}
                onChange={(value) => {
                  form.value = { ...form.value, label: value }
                }}
                fallback={form.value.label}
              />
            </div>
          </div>
          <div className="region-fields">
            <div className="order-field">
              <span>省</span>
              <Choice
                value={String(form.value.provinceCode)}
                options={provinces}
                onChange={(value) => {
                  changeProvince(value)
                }}
                fallback={form.value.provinceName}
              />
            </div>
            <div className="order-field">
              <span>市</span>
              <Choice
                disabled={!form.value.provinceCode}
                value={String(form.value.cityCode)}
                options={cities.value}
                onChange={(value) => {
                  changeCity(value)
                }}
                fallback={form.value.cityName}
              />
            </div>
            <div className="order-field">
              <span>区 / 县</span>
              <Choice
                disabled={!form.value.cityCode}
                value={String(form.value.districtCode)}
                options={districts.value}
                onChange={(value) => {
                  changeDistrict(value)
                }}
                fallback={form.value.districtName}
              />
            </div>
          </div>
          <div className="order-field">
            <span>详细地址</span>
            <textarea
              aria-label="详细地址"
              className="order-input order-remark"
              placeholder="小区、楼栋和门牌号"
              maxLength={120}
              value={form.value.detail}
              onChange={(event) => {
                form.value = { ...form.value, detail: event.currentTarget.value }
              }}
            />
          </div>
          {error.value ? (
            <div className="life-error" role="alert">
              {error.value}
            </div>
          ) : null}
          <button className="primary control" onClick={save} disabled={processing.value}>
            {processing.value ? '正在保存…' : '保存地址'}
          </button>
        </div>
      ) : (
        <div className="address-panel">
          {loading.value ? (
            <div className="life-loading" role="status">
              正在读取地址簿…
            </div>
          ) : null}
          {error.value ? (
            <div className="life-error" role="alert">
              <span className="life-message">{error.value}</span>
              <button className="life-action control" onClick={() => load()}>
                重新加载
              </button>
            </div>
          ) : null}
          {!loading.value && !error.value && !addresses.value.length ? (
            <div className="life-empty" role="status">还没有收货地址。</div>
          ) : null}
          {addresses.value.map((address) => (
            <div className="order-panel address-card" key={address.id}>
              <div className="ui-p">
                <span className="ui-strong">
                  {address.consignee} {address.sex === '1' ? '女士' : '先生'}
                </span>{' '}
                <span className="phone">{address.phone}</span>
              </div>
              <div className="ui-p">{addressText(address)}</div>
              <div className="address-meta">
                {address.label ? (
                  <span className="address-tag">{addressLabels[address.label] || address.label}</span>
                ) : null}
                {address.isDefault === 1 ? <span className="address-tag">默认地址</span> : null}
              </div>
              <div className="order-actions">
                {selectMode ? (
                  <button className="primary control" disabled={processing.value} onClick={() => choose(address)}>
                    使用此地址
                  </button>
                ) : null}
                {address.isDefault !== 1 ? (
                  <button
                    className="quiet control"
                    disabled={processing.value}
                    onClick={() => {
                      mutate(() => setDefaultAddress(address.id))
                    }}
                  >
                    设为默认
                  </button>
                ) : null}
                <button className="quiet control" disabled={processing.value} onClick={() => edit(address)}>
                  编辑
                </button>
                <button
                  className="quiet control"
                  disabled={processing.value}
                  onClick={() => confirmRemove(address.id)}
                >
                  删除
                </button>
              </div>
            </div>
          ))}
          <button className="primary control" disabled={loading.value || processing.value} onClick={() => edit()}>
            新增地址
          </button>
        </div>
      )}
      <ConfirmDialog
        open={removingId.value !== null}
        title="删除收货地址"
        message="确定删除这个收货地址？"
        confirmLabel="确认删除"
        busy={processing.value}
        onConfirm={runRemove}
        onCancel={() => {
          removingId.value = null
        }}
      />
    </div>
  )
}
