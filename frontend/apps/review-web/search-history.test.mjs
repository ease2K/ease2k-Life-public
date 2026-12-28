import assert from "node:assert/strict";
import test from "node:test";
import {
  isPaused,
  readRecent,
  updateHistory,
} from "./src/utils/searchHistory.ts";

// 用共享存储模拟多个标签页，避免读写真实浏览器历史。
function fixture(initial = "[]") {
  const values = new Map([["review.search", initial]]);
  return {
    getItem: (key) => values.get(key) ?? null,
    setItem: (key, value) => values.set(key, value),
    removeItem: (key) => values.delete(key),
  };
}

test("兼容旧历史，忽略损坏、重复和超限词，按最近提交保留八项", () => {
  assert.deepEqual(readRecent(fixture("{")), []);
  const storage = fixture(
    JSON.stringify([" 茶 ", null, "茶", " ", "a b c d e f g", "面".repeat(65)]),
  );
  assert.deepEqual(readRecent(storage), ["茶"]);
  for (let i = 0; i < 9; i++)
    updateHistory(storage, { type: "add", term: String(i) });
  updateHistory(storage, { type: "add", term: " 3 " });
  assert.deepEqual(readRecent(storage), [
    "3",
    "8",
    "7",
    "6",
    "5",
    "4",
    "2",
    "1",
  ]);
});

test("暂停对其他标签页生效，允许删除与清空，恢复后仅新增本次记录", () => {
  const storage = fixture('["面","茶"]');
  updateHistory(storage, { type: "pause", paused: true });
  updateHistory(storage, { type: "add", term: "咖啡" });
  assert.deepEqual(readRecent(storage), ["面", "茶"]);
  updateHistory(storage, { type: "remove", term: "面" });
  assert.deepEqual(readRecent(storage), ["茶"]);
  updateHistory(storage, { type: "clear" });
  assert.equal(isPaused(storage), true);
  assert.deepEqual(readRecent(storage), []);
  updateHistory(storage, { type: "pause", paused: false });
  updateHistory(storage, { type: "add", term: "饭" });
  assert.deepEqual(readRecent(storage), ["饭"]);
});

test("读取偏好失败时不写入关键词", () => {
  const storage = {
    getItem() {
      throw Error("拒绝读取");
    },
    setItem: () => assert.fail(),
  };
  updateHistory(storage, { type: "add", term: "茶" });
  assert.equal(isPaused(storage), true);
});
