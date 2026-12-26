import { useEffect, useRef } from "react";
import type { PointerEvent } from "react";
import { GripVertical } from "lucide-react";
import { reorder } from "../../utils/postDraft";

type Gesture = {
  timer: number;
  pointer: number;
  x: number;
  y: number;
  tiles: HTMLElement[];
  slots: DOMRect[];
  target: number;
  active: boolean;
};

export function PhotoHandle({ index, move }: { index: number; move: (to: number) => void }) {
  const drag = useRef<Gesture | null>(null);

  function reset() {
    const state = drag.current;
    if (!state) return;
    window.clearTimeout(state.timer);
    for (const tile of state.tiles) {
      tile.style.removeProperty("transform");
      tile.classList.remove("sorting", "lifted");
    }
    drag.current = null;
  }
  useEffect(() => reset, []);

  function start(event: PointerEvent<HTMLButtonElement>) {
    if (!event.isPrimary || event.button !== 0 || drag.current) return;
    const grid = event.currentTarget.closest(".uploads");
    if (!grid) return;
    event.currentTarget.setPointerCapture(event.pointerId);
    const tiles = Array.from(grid.querySelectorAll<HTMLElement>("[data-photo]"));
    const state: Gesture = {
      pointer: event.pointerId, x: event.clientX, y: event.clientY, active: false,
      tiles, slots: tiles.map(tile => tile.getBoundingClientRect()), target: index,
      timer: window.setTimeout(() => {
        state.active = true;
        tiles.forEach(tile => tile.classList.add("sorting"));
        tiles[index].classList.add("lifted");
      }, event.pointerType === "touch" ? 280 : 0),
    };
    drag.current = state;
  }

  function preview(event: PointerEvent<HTMLButtonElement>) {
    const state = drag.current;
    if (!state || state.pointer !== event.pointerId) return;
    const dx = event.clientX - state.x, dy = event.clientY - state.y;
    if (!state.active) {
      if (Math.hypot(dx, dy) > 10) reset();
      return;
    }
    // 命中测试始终使用原始网格，避免图片让位时反复切换目标。
    const { tiles, slots } = state;
    tiles[index].style.transform = `translate(${dx}px, ${dy}px)`;
    const target = slots.findIndex(rect => event.clientX >= rect.left && event.clientX <= rect.right &&
      event.clientY >= rect.top && event.clientY <= rect.bottom);
    if (target < 0 || target === state.target) return;
    state.target = target;
    reorder(tiles, index, target).forEach((tile, position) => {
      if (tile === tiles[index]) return;
      const origin = slots[tiles.indexOf(tile)];
      tile.style.transform = `translate(${slots[position].left - origin.left}px, ${slots[position].top - origin.top}px)`;
    });
  }

  return <button type="button" className="upload-handle" aria-label={`拖动第 ${index + 1} 张图片排序`}
    onContextMenu={event => event.preventDefault()} onPointerDown={start} onPointerMove={preview}
    onLostPointerCapture={reset} onPointerCancel={reset}
    onPointerUp={event => {
      const state = drag.current;
      if (state?.pointer !== event.pointerId) return;
      reset();
      if (state.active) move(state.target);
    }}><GripVertical size={17} /></button>;
}
