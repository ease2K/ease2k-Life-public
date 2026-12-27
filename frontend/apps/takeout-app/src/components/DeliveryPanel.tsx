import { useSignals } from '@preact/signals-react/runtime'
import { useSignal } from '@preact/signals-react'
import { useEffect } from 'react'
import { getDeliverySettings } from '../api/delivery'

// 门店信息独立加载，失败时允许单独重试。
export default function DeliveryPanel({ embedded }: { embedded?: boolean }) {
  useSignals()

  const storeAddress = useSignal<string | null>(null)
  const settingsError = useSignal(false)

  async function loadSettings() {
    settingsError.value = false
    try {
      const settings = await getDeliverySettings()
      storeAddress.value = settings.name ? settings.name + ' · ' + settings.storeAddress : settings.storeAddress
    } catch {
      settingsError.value = true
    }
  }

  useEffect(() => {
    void loadSettings()
  }, [])

  return (
    <div className={'delivery-page' + (embedded ? ' delivery-page-embedded' : '')}>
      <div className="delivery-shell">
        <div className="store-line">
          <span className="store-label">门店地址</span>
          {storeAddress.value !== null ? (
            <span className="store-address">{storeAddress.value}</span>
          ) : settingsError.value ? (
            <button className="store-retry control" onClick={loadSettings}>
              重新获取门店信息
            </button>
          ) : (
            <span className="store-address">正在读取门店信息</span>
          )}
        </div>
      </div>
    </div>
  )
}
