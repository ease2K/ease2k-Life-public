// 只有尚未选定地址时才能沿用默认值。选定地址已失效时必须重新确认配送地点。
export function resolveAddress<T extends { id: number; isDefault: number }>(addresses: T[], selected: number | null) {
  if (selected !== null) return addresses.find(address => address.id === selected)
  return addresses.find(address => address.isDefault === 1) ?? (addresses.length === 1 ? addresses[0] : undefined)
}
