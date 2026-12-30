import { useState } from "react";

// 仅拆分可识别的单时段。旧店的午晚市、休息日等说明原样回填。
export function readHours(value: string) {
  const range = /^([01]\d|2[0-3]):([0-5]\d)\s*[-–—至]\s*(次日)?([01]\d|2[0-3]):([0-5]\d)$/.exec(value);
  if (range) {
    const start = range[1] + ":" + range[2];
    const end = range[4] + ":" + range[5];
    if (start !== end && (!range[3] || end < start)) return { mode: "range", start, end };
  }
  const mode = !value ? "range" : value === "24小时营业" ? "all" : "custom";
  return { mode, start: "", end: "" };
}

// 继续使用原有的营业时间字符串，跨午夜时明确标出次日。
export function formatHours(start: string, end: string) {
  if (!start && !end) return "";
  if (!start || !end) throw Error("请同时填写开门和打烊时间，或将两项都留空");
  if (start === end) throw Error("开门和打烊时间相同，全天营业请选择 24 小时营业");
  return start + "-" + (end < start ? "次日" : "") + end;
}

export function ShopHours({ value = "" }: { value?: string }) {
  const initial = readHours(value);
  const [mode, setMode] = useState(initial.mode);
  const [start, setStart] = useState(initial.start);
  const [end, setEnd] = useState(initial.end);
  const [custom, setCustom] = useState(initial.mode === "custom" ? value : "");
  return <>
    <label>营业时间 <small>选填</small>
      <select name="hoursMode" value={mode} onChange={event => setMode(event.target.value)}>
        <option value="range">选择营业时段</option>
        <option value="all">24 小时营业</option>
        <option value="custom">自定义说明</option>
      </select>
    </label>
    {mode === "range" && <>
      <label>开门时间
        <input type="time" name="opens" required={!!end} value={start} onChange={e => setStart(e.target.value)} />
      </label>
      <label>打烊时间 {start && end && end < start && <small>次日</small>}
        <input type="time" name="closes" required={!!start} value={end} onChange={e => setEnd(e.target.value)} />
      </label>
    </>}
    {mode === "custom" && <label className="col-span-full">营业说明
      <input name="openHours" maxLength={32} placeholder="例如 11:00–14:00，17:00–21:00"
        value={custom} onChange={e => setCustom(e.target.value)} />
    </label>}
  </>;
}
