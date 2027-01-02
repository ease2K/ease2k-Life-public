import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { parseChangelog } from "./changelog.ts";

const item = "- **新增** · 顾客 · 支持按店查单。";
const enItem = "- **Added** · Customer · Support filtering orders by store.";
const day = "## 2026-12-19";

const KIND_EN_TO_ZH: Record<string, string> = {
  Added: "新增",
  Improved: "优化",
  Fixed: "修复",
  Refactored: "重构",
};
const AUDIENCE_EN_TO_ZH: Record<string, string> = {
  Customer: "顾客",
  Merchant: "商家",
  Platform: "平台",
  Developer: "开发者",
};

test("中文仓库日志每条记录都进入网站，保留原始日期和顺序", () => {
  const source = readFileSync(
    new URL("../../../CHANGELOG.zh-CN.md", import.meta.url),
    "utf8",
  );
  assert.match(source, /\[English\]\(CHANGELOG\.md\) \| \*\*简体中文\*\*/);
  const groups = parseChangelog(source, { locale: "zh-CN" });
  const items = groups.flatMap(({ date, items }) => [
    "## " + date,
    ...items.map(
      ({ kind, audience, text }) => `- **${kind}** · ${audience} · ${text}`,
    ),
  ]);
  assert.deepEqual(
    items,
    source.split(/\r?\n/).filter((line) => /^(## |- )/.test(line)),
  );
});

test("默认英文更新日志与中文版日期、条数及分类完全对齐", () => {
  const enSource = readFileSync(
    new URL("../../../CHANGELOG.md", import.meta.url),
    "utf8",
  );
  const zhSource = readFileSync(
    new URL("../../../CHANGELOG.zh-CN.md", import.meta.url),
    "utf8",
  );
  assert.match(
    enSource,
    /\*\*English\*\* \| \[简体中文\]\(CHANGELOG\.zh-CN\.md\)/,
  );
  const enGroups = parseChangelog(enSource, { locale: "en" });
  const zhGroups = parseChangelog(zhSource, { locale: "zh-CN" });

  assert.deepEqual(
    enGroups.map(({ date, items }) => ({
      date,
      shape: items.map(
        ({ kind, audience }) =>
          `${KIND_EN_TO_ZH[kind]}:${AUDIENCE_EN_TO_ZH[audience]}`,
      ),
    })),
    zhGroups.map(({ date, items }) => ({
      date,
      shape: items.map(({ kind, audience }) => `${kind}:${audience}`),
    })),
  );
});

test("不同换行符均可解析，正文始终作为纯文本保留", () => {
  const [{ date, items }] = parseChangelog(
    [day, "", item + "<b>"].join("\r\n"),
  );
  assert.equal(date, "2026-12-19");
  assert.deepEqual(items, [
    { kind: "新增", audience: "顾客", text: "支持按店查单。<b>" },
  ]);

  const [{ date: enDate, items: enItems }] = parseChangelog(
    [day, "", enItem + "<b>"].join("\r\n"),
    { locale: "en" },
  );
  assert.equal(enDate, "2026-12-19");
  assert.deepEqual(enItems, [
    {
      kind: "Added",
      audience: "Customer",
      text: "Support filtering orders by store.<b>",
    },
  ]);
});

test("阻止空分组、乱序、非法日期、未知角色和重复条目", () => {
  for (const lines of [
    [],
    [day],
    [item],
    [day, day, item],
    [day, item, day, item],
    [day, item, "## 2026-12-20", item],
    ["## 2026-02-30", item],
    [day, item.replace("顾客", "未知")],
    [day, item, item],
  ])
    assert.throws(() => parseChangelog(lines.join("\n")), /CHANGELOG\.zh-CN\.md/);

  for (const lines of [
    [day, enItem.replace("Customer", "Unknown")],
    [day, enItem, enItem],
  ])
    assert.throws(
      () => parseChangelog(lines.join("\n"), { locale: "en" }),
      /CHANGELOG\.md/,
    );
});
