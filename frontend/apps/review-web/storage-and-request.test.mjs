import assert from "node:assert/strict";
import test from "node:test";
import axios, { AxiosError } from "axios";
import { resolveAxiosError } from "./src/utils/requestError.ts";
import {
  clearMemoryStorage,
  readStorage,
  removeStorage,
  writeStorage,
} from "./src/utils/storage.ts";

// 模拟浏览器隐私模式或禁用本地存储时抛出的 SecurityError。
function withBrokenStorage(kind, run) {
  const prop = kind === "local" ? "localStorage" : "sessionStorage";
  const original = Object.getOwnPropertyDescriptor(globalThis, prop);
  Object.defineProperty(globalThis, prop, {
    configurable: true,
    get() {
      throw new Error("SecurityError: storage disabled");
    },
  });
  try {
    return run();
  } finally {
    if (original) Object.defineProperty(globalThis, prop, original);
    else delete globalThis[prop];
  }
}

test("隐私模式或存储受限时，安全存储读写不崩溃并回退至内存态", () => {
  clearMemoryStorage();
  withBrokenStorage("local", () => {
    assert.equal(readStorage("local", "review.city"), null);
    assert.equal(writeStorage("local", "review.city", "上海"), false);
    assert.equal(readStorage("local", "review.city"), "上海");
    assert.equal(removeStorage("local", "review.city"), false);
    assert.equal(readStorage("local", "review.city"), null);
  });
  withBrokenStorage("session", () => {
    assert.equal(writeStorage("session", "token", "tok-1"), false);
    assert.equal(readStorage("session", "token"), "tok-1");
    assert.equal(removeStorage("session", "token"), false);
    assert.equal(readStorage("session", "token"), null);
  });
});

test("取消请求不误报断网，非 2xx 响应保留后端业务 errorMsg", () => {
  // 主动取消的请求应返回 null，由调用方原样透传取消异常。
  const canceled = new axios.CanceledError("aborted");
  assert.equal(resolveAxiosError(canceled), null);

  // 413 保留图片过大提示。
  const tooLarge = new AxiosError(
    "Request failed",
    "ERR_BAD_REQUEST",
    undefined,
    undefined,
    { status: 413, data: {} },
  );
  assert.equal(resolveAxiosError(tooLarge)?.message, "图片过大，请压缩后重试");

  // 非 2xx 业务错误优先使用后端 errorMsg。
  const biz = new AxiosError(
    "Request failed",
    "ERR_BAD_REQUEST",
    undefined,
    undefined,
    { status: 400, data: { success: false, errorMsg: "验证码已过期" } },
  );
  assert.equal(resolveAxiosError(biz)?.message, "验证码已过期");

  // 无响应体或无 errorMsg 时回退通用连接错误。
  const network = new AxiosError("Network Error", "ERR_NETWORK");
  assert.equal(
    resolveAxiosError(network)?.message,
    "暂时无法连接服务，请稍后重试",
  );
});
