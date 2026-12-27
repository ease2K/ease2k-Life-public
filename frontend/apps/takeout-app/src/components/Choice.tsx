interface ChoiceProps {
  value: string
  options: readonly (readonly unknown[])[]
  disabled?: boolean
  fallback?: string
  onChange: (value: string) => void
}

// 以业务编码保存值，地区选项更新后仍能展示旧地址名称。
export default function Choice({ value, options, onChange, disabled, fallback }: ChoiceProps) {
  const index = options.findIndex((option) => option[0] === value)
  return (
    <select
      className="order-input"
      disabled={disabled || !options.length}
      value={index}
      onChange={event => {
        const option = options[Number(event.currentTarget.value)]
        if (option) onChange(String(option[0]))
      }}
    >
      {index < 0 && <option value={-1} disabled>{fallback || '请选择'}</option>}
      {options.map(([code, label], position) => (
        <option key={String(code)} value={position}>{String(label)}</option>
      ))}
    </select>
  )
}
