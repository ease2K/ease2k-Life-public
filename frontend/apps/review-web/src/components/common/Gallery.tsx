import { useRef, useState } from "react";
import { ChevronLeft, ChevronRight, X } from "lucide-react";
import { photos } from "../../api";
import { Photo } from "./ui";

export function Gallery({
  images,
  title,
  grid = false,
}: {
  images: string;
  title: string;
  grid?: boolean;
}) {
  const list = photos(images),
    [index, set] = useState(0);
  const dialog = useRef<HTMLDialogElement>(null),
    start = useRef(0);
  const move = (n: number) => set((i) => (i + n + list.length) % list.length);
  // 内联轮播与大图预览共用当前位置，原生对话框支持 Esc 和焦点恢复。
  const controls = list.length > 1 && (
    <>
      <button aria-label="上一张" className="prev" onClick={() => move(-1)}>
        <ChevronLeft />
      </button>
      <button aria-label="下一张" className="next" onClick={() => move(1)}>
        <ChevronRight />
      </button>
      <span className="count">
        {index + 1} / {list.length}
      </span>
    </>
  );
  const touch = {
    onTouchStart: (e: React.TouchEvent) =>
      (start.current = e.touches[0].clientX),
    onTouchEnd: (e: React.TouchEvent) => {
      const dx = start.current - e.changedTouches[0].clientX;
      if (Math.abs(dx) > 50 && list.length > 1) move(Math.sign(dx));
    },
  };
  return (
    <>
      <div
        {...touch}
        className={
          "gallery " + (grid ? "mosaic " : "") + "n" + Math.min(5, list.length)
        }
      >
        <button className="hero" onClick={() => dialog.current?.showModal()}>
          <Photo src={list[index]} alt={title} />
        </button>
        {grid &&
          list.slice(1, 5).map((_, i) => {
            const pos = (index + i + 1) % list.length;
            return (
              <button
                key={i}
                className="mini"
                onClick={() => {
                  set(pos);
                  dialog.current?.showModal();
                }}
              >
                <Photo src={list[pos]} alt={"查看第" + (pos + 1) + "张"} />
              </button>
            );
          })}
        {controls}
      </div>
      <dialog
        ref={dialog}
        {...touch}
        aria-label="图片预览"
        onKeyDown={(e) => {
          if (list.length > 1 && ["ArrowLeft", "ArrowRight"].includes(e.key))
            move(e.key === "ArrowLeft" ? -1 : 1);
        }}
      >
        <Photo src={list[index]} alt={title} />
        {controls}
        <button
          className="close"
          aria-label="关闭"
          onClick={() => dialog.current?.close()}
        >
          <X />
        </button>
      </dialog>
    </>
  );
}
