import { useEffect, useState } from 'react'
import type { Id } from '../api'
import newOrderSound from '../assets/new-order.mp3'
import orderReminderSound from '../assets/order-reminder.mp3'

type LiveNotice = { orderId?: Id; type: number; content: string }

// 会话切换时关闭旧连接，并阻止已退出的账号重新订阅。
export function useOrderSocket(token: string) {
  const [notice, setNotice] = useState<LiveNotice>()
  useEffect(() => {
    let socket: WebSocket | undefined
    let timer: number | undefined
    let heartbeat: number | undefined
    let retryDelay = 1000
    let stopped = false

    function stopHeartbeat() {
      if (heartbeat !== undefined) {
        window.clearInterval(heartbeat)
        heartbeat = undefined
      }
    }

    function connect() {
      const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:'
      const connection = new WebSocket(`${protocol}//${window.location.host}/ws/orders`)
      socket = connection
      connection.onopen = () => {
        retryDelay = 1000
        connection.send(token)
        // 定时发送轻量保活帧，配合服务端心跳与反代超时配置避免空闲断连。
        stopHeartbeat()
        heartbeat = window.setInterval(() => {
          if (!stopped && connection.readyState === WebSocket.OPEN) {
            connection.send('ping')
          }
        }, 30000)
      }
      connection.onmessage = ({ data }) => {
        if (stopped) return
        try {
          const value = JSON.parse(data)
          if ([1, 2].includes(value?.type) && typeof value.content === 'string') {
            setNotice(value)
            const sound = new Audio(value.type === 1 ? newOrderSound : orderReminderSound)
            void sound.play().catch(() => {})
          }
        } catch {
          // 忽略格式无效的通知。
        }
      }
      connection.onclose = ({ code }) => {
        stopHeartbeat()
        if (stopped || code === 1008) return
        timer = window.setTimeout(connect, retryDelay)
        retryDelay = Math.min(retryDelay * 2, 30000)
      }
    }

    timer = window.setTimeout(connect, 0)
    return () => {
      stopped = true
      stopHeartbeat()
      window.clearTimeout(timer)
      socket?.close()
    }
  }, [token])
  return { notice, dismiss: () => setNotice(undefined) }
}
