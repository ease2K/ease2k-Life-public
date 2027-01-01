import { useEffect, useRef } from 'react'
import { customerSession } from '../api/customer'

// 只在账号变化时清空页面数据，保持单一订阅并在卸载时取消。
export function useCustomerChange(reset: (current?: number, previous?: number) => void) {
  const callback = useRef(reset)
  callback.current = reset
  useEffect(() => {
    let previous = customerSession.value?.id
    return customerSession.subscribe(current => {
      if (current?.id !== previous) callback.current(current?.id, previous)
      previous = current?.id
    })
  }, [])
}
