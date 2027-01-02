import Audit from '@ease2k/merchant-web/pages/audit'
import Refunds from '@ease2k/merchant-web/pages/refund'
import Performance from '@ease2k/merchant-web/pages/performance'

// 固定平台视图，售后仅能裁决申诉，日志可按门店查询。
export default function Business({ section }: { section: 'appeals' | 'audit' | 'performance' }) {
  return <div className="platform-business">
    {section === 'appeals' ? <Refunds platform /> : section === 'audit' ? <Audit platform /> : <Performance />}
  </div>
}
