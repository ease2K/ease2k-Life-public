import Audit from '../../merchant-web/src/pages/audit/AuditPage'
import Refunds from '../../merchant-web/src/pages/refund/RefundsPage'
import Performance from '../../merchant-web/src/pages/platform/PerformancePage'

// 固定平台视图，售后仅能裁决申诉，日志可按门店查询。
export default function Business({ section }: { section: 'appeals' | 'audit' | 'performance' }) {
  return <div className="platform-business">
    {section === 'appeals' ? <Refunds platform /> : section === 'audit' ? <Audit platform /> : <Performance />}
  </div>
}
