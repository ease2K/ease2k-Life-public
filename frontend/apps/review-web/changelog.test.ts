import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { parseChangelog } from "./changelog.ts";

const item = "- **新增** · 顾客 · 支持按店查单。";
const day = "## 2026-12-19";

test("仓库每条记录都进入网站，保留原始日期和顺序", () => {
  const source = readFileSync(
    new URL("../../../CHANGELOG.md", import.meta.url),
    "utf8",
  );
  const groups = parseChangelog(source);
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

test("不同换行符均可解析，正文始终作为纯文本保留", () => {
  const [{ date, items }] = parseChangelog(
    [day, "", item + "<b>"].join("\r\n"),
  );
  assert.equal(date, "2026-12-19");
  assert.deepEqual(items, [
    { kind: "新增", audience: "顾客", text: "支持按店查单。<b>" },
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
    assert.throws(() => parseChangelog(lines.join("\n")), /CHANGELOG.md/);
});
