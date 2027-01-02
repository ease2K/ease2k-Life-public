const PATTERNS = {
  "zh-CN":
    /^- \*\*(新增|优化|修复|重构)\*\* · (顾客|商家|平台|开发者) · (.+)$/,
  en: /^- \*\*(Added|Improved|Fixed|Refactored)\*\* · (Customer|Merchant|Platform|Developer) · (.+)$/,
} as const;

export type ChangelogLocale = keyof typeof PATTERNS;

// 构建时校验仓库日志，避免格式变化让网站静默漏掉某条记录。
export function parseChangelog(
  markdown: string,
  options: { locale?: ChangelogLocale; file?: string } = {},
) {
  const locale = options.locale ?? "zh-CN";
  const file =
    options.file ?? (locale === "en" ? "CHANGELOG.md" : "CHANGELOG.zh-CN.md");
  const pattern = PATTERNS[locale];
  const groups: {
    date: string;
    items: { kind: string; audience: string; text: string }[];
  }[] = [];
  for (const [index, raw] of markdown.split(/\r?\n/).entries()) {
    const line = raw.trim();
    if (!line) continue;
    const previous = groups.at(-1);
    const date = /^## (\d{4}-\d{2}-\d{2})$/.exec(line)?.[1];
    if (date) {
      const stamp = Date.parse(date);
      if (
        !Number.isFinite(stamp) ||
        new Date(stamp).toISOString().slice(0, 10) !== date ||
        (previous && (!previous.items.length || date >= previous.date))
      ) {
        throw new Error(
          `${file} 第 ${index + 1} 行日期无效、顺序错误或上一组为空`,
        );
      }
      groups.push({ date, items: [] });
      continue;
    }
    if (!previous && !line.startsWith("##") && !line.startsWith("-")) continue;
    const item = pattern.exec(line);
    if (
      !previous ||
      !item ||
      previous.items.some((entry) => entry.text === item[3])
    ) {
      throw new Error(`${file} 第 ${index + 1} 行格式错误或内容重复`);
    }
    previous.items.push({ kind: item[1], audience: item[2], text: item[3] });
  }
  if (!groups.at(-1)?.items.length) throw new Error(`${file} 缺少更新内容`);
  return groups;
}
