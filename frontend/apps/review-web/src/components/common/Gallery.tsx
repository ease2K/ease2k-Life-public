import { useCallback, useEffect, useRef, useState } from "react";
import useEmblaCarousel from "embla-carousel-react";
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
  const list = photos(images);
  const [viewport, api] = useEmblaCarousel({ loop: list.length > 1, align: "start" });
  const [index, setIndex] = useState(0);
  const dialog = useRef<HTMLDialogElement>(null);
  const onSelect = useCallback(() => setIndex(api?.selectedScrollSnap() ?? 0), [api]);

  useEffect(() => {
    if (!api) return;
    api.on("select", onSelect);
    return () => { api.off("select", onSelect); };
  }, [api, onSelect]);

  // 未上传照片时不渲染空轮播或查看按钮。
  if (!list.length) return <p className="muted">暂无照片</p>;
  const move = (direction: number) => {
    if (direction < 0) api?.scrollPrev();
    else api?.scrollNext();
  };
  const controls = list.length > 1 && (
    <>
      <button aria-label="上一张" className="prev" onClick={() => move(-1)}><ChevronLeft /></button>
      <button aria-label="下一张" className="next" onClick={() => move(1)}><ChevronRight /></button>
      <span className="count" aria-live="polite">{index + 1} / {list.length}</span>
    </>
  );
  // Embla 提供跟手滑动和吸附，缩略图继续保留商铺拼图布局。
  return (
    <>
      <div className={"gallery " + (grid ? "mosaic " : "") + "n" + Math.min(5, list.length)}>
        <div className="gallery-viewport" ref={viewport}>
          <div className="gallery-track">
            {list.map((src, position) => (
              <button key={src + position} className="hero" aria-label={"查看第 " + (position + 1) + " 张图片"}
                onClick={() => { api?.scrollTo(position); dialog.current?.showModal(); }}>
                <Photo src={src} alt={title} />
              </button>
            ))}
          </div>
        </div>
        {grid && list.slice(1, 5).map((_, i) => {
          const position = (index + i + 1) % list.length;
          return <button key={position} className="mini" aria-label={"查看第 " + (position + 1) + " 张图片"}
            onClick={() => { api?.scrollTo(position); dialog.current?.showModal(); }}>
            <Photo src={list[position]} alt={title} />
          </button>;
        })}
        {controls}
      </div>
      <dialog ref={dialog} aria-label="图片预览" onKeyDown={event => {
        if (list.length > 1 && ["ArrowLeft", "ArrowRight"].includes(event.key)) move(event.key === "ArrowLeft" ? -1 : 1);
      }}>
        {list[index] && <Photo src={list[index]} alt={title} />}
        {controls}
        <button className="close" aria-label="关闭" onClick={() => dialog.current?.close()}><X /></button>
      </dialog>
    </>
  );
}
