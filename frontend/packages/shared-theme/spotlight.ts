// 仅在支持精确悬停的设备上跟随指针，不触发 React 重渲染。
const enabled = globalThis.matchMedia?.('(hover: hover) and (pointer: fine) and (prefers-reduced-motion: no-preference)')

export const spotlight = {
  'data-life-spotlight': '',
  onPointerMove(event: { currentTarget: HTMLElement; pointerType: string; clientX: number; clientY: number }) {
    if (!enabled?.matches || event.pointerType === 'touch') return
    const card = event.currentTarget
    const rect = card.getBoundingClientRect()
    card.style.setProperty('--life-spot', `${event.clientX - rect.left}px ${event.clientY - rect.top}px`)
  },
}
