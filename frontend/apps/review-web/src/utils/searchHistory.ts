const historyKey = "review.search";
const pauseKey = "review.search.paused";

export function validTerm(term: string) {
  return term.length <= 64 && term.split(/\s+/u).length <= 6;
}

// 兼容旧版数组。损坏、重复或无法再次提交的记录不显示。
export function readRecent(storage: Storage): string[] {
  try {
    const list: unknown = JSON.parse(storage.getItem(historyKey) || "[]");
    if (!Array.isArray(list)) return [];
    const terms = list
      .filter((v): v is string => typeof v === "string")
      .map((v) => v.trim())
      .filter((v) => v && validTerm(v));
    return [...new Set(terms)].slice(0, 8);
  } catch {
    return [];
  }
}

export function isPaused(storage: Storage) {
  try {
    return storage.getItem(pauseKey) === "1";
  } catch {
    // 读不到用户偏好时不主动保存关键词。
    return true;
  }
}

export type HistoryAction =
  | { type: "pause"; paused: boolean }
  | { type: "clear" }
  | { type: "remove" | "add"; term: string };

// 写前重读，防止旧标签页重新写回已删除的记录或忽略刚设置的暂停。
export function updateHistory(storage: Storage, action: HistoryAction) {
  if (action.type === "pause") {
    if (action.paused) storage.setItem(pauseKey, "1");
    else storage.removeItem(pauseKey);
    return;
  }
  if (action.type === "clear") {
    storage.removeItem(historyKey);
    return;
  }
  const term = action.term.trim();
  if (!term || !validTerm(term)) return;
  const next = readRecent(storage).filter((v) => v !== term);
  if (action.type === "add") {
    if (isPaused(storage)) return;
    next.unshift(term);
  }
  storage.setItem(historyKey, JSON.stringify(next.slice(0, 8)));
}
