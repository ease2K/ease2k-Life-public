// 金额和销量复用同一比例尺，数值文字保留各自的业务单位。
export function Ranking({ rows }: { rows: { label: string; value: number; text: string }[] }) {
  const peak = Math.max(0, ...rows.map(row => Number.isFinite(row.value) ? row.value : 0))
  return <ol className="sales-ranking">
    {rows.map(({ label, value, text }, index) => <li key={index}>
      <span>{label}</span>
      <div aria-hidden="true"><i style={{ width: peak && value > 0 ? value / peak * 100 + '%' : 0 }} /></div>
      <strong>{text}</strong>
    </li>)}
  </ol>
}
