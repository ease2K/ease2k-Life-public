import { useEffect, useRef, useState } from "react";
import { ChevronLeft, ChevronRight, X } from "lucide-react";
import { useQuery } from "@tanstack/react-query";
import { request } from "../../api";
import { LoadError } from "../../components/common/ui";

type Calendar = { month: string; today: string; days: number[] };

// 读取服务端的业务日期，避免跨时区用户看到不同的「今天」。
export function SignCalendar({ close }: { close: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [offset, move] = useState(0);
  const calendar = useQuery({
    queryKey: ["sign-calendar", offset],
    queryFn: () => request<Calendar>("/user/sign/calendar", { monthsAgo: offset }),
    staleTime: 0,
    refetchOnWindowFocus: true,
    refetchInterval: () => 86400000 - ((Date.now() + 8 * 3600000) % 86400000),
  });
  useEffect(() => { dialog.current?.showModal(); }, []);
  const data = calendar.data;
  const [year, month] = data?.month.split("-").map(Number) ?? [0, 0];
  const first = (new Date(Date.UTC(year, month - 1, 1)).getUTCDay() + 6) % 7;
  const length = new Date(Date.UTC(year, month, 0)).getUTCDate();
  return (
    <dialog className="report-dialog sign-calendar" ref={dialog} onClose={close} aria-label="签到日历">
      <div className="between">
        <h2>签到日历</h2>
        <button aria-label="关闭日历" onClick={() => dialog.current?.close()}><X size={20} /></button>
      </div>
      <div className="between">
        <button disabled={offset === 119} aria-label="上个月" onClick={() => move(offset + 1)}><ChevronLeft /></button>
        <strong aria-live="polite">{data ? year + " 年 " + month + " 月" : calendar.isError ? "加载失败" : "正在加载…"}</strong>
        <button disabled={!offset} aria-label="下个月" onClick={() => move(offset - 1)}><ChevronRight /></button>
      </div>
      {calendar.isError && <LoadError q={calendar} message="签到记录加载失败" />}
      {data && <>
        <div className="sign-grid">
          {Array.from("一二三四五六日", day => <span key={day} className="muted">{day}</span>)}
          {Array.from({ length }, (_, i) => {
            const day = i + 1;
            const date = data.month + "-" + String(day).padStart(2, "0");
            const signed = data.days.includes(day);
            return <span key={day} style={i === 0 ? { gridColumnStart: first + 1 } : undefined}
              data-signed={signed} data-future={date > data.today}
              aria-current={date === data.today ? "date" : undefined}>
              {day}<span className="sr-only">{date > data.today ? "未到" : signed ? "已签到" : "未签到"}</span>
            </span>;
          })}
        </div>
        <div className="between">
          <span className="muted">蓝底为已签到 · 共 {data.days.length} 天</span>
          {offset > 0 && <button onClick={() => move(0)}>回到本月</button>}
        </div>
      </>}
    </dialog>
  );
}
