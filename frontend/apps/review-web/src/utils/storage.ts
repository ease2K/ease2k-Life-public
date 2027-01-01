export type StorageKind = "local" | "session";

const fallback: Record<StorageKind, Map<string, string>> = {
  local: new Map(),
  session: new Map(),
};

function nativeStorage(kind: StorageKind): Storage | null {
  try {
    return kind === "local" ? globalThis.localStorage : globalThis.sessionStorage;
  } catch {
    return null;
  }
}

// 隐私模式或存储受限时回退到内存态，避免页面启动或写操作直接崩溃。
export function readStorage(kind: StorageKind, key: string): string | null {
  const store = nativeStorage(kind);
  if (store) {
    try {
      const value = store.getItem(key);
      if (value !== null) {
        fallback[kind].set(key, value);
        return value;
      }
      fallback[kind].delete(key);
      return null;
    } catch {
      // 存储不可读时降级使用当前会话内存值。
    }
  }
  return fallback[kind].get(key) ?? null;
}

export function writeStorage(kind: StorageKind, key: string, value: string): boolean {
  fallback[kind].set(key, value);
  const store = nativeStorage(kind);
  if (!store) return false;
  try {
    store.setItem(key, value);
    return true;
  } catch {
    return false;
  }
}

export function removeStorage(kind: StorageKind, key: string): boolean {
  fallback[kind].delete(key);
  const store = nativeStorage(kind);
  if (!store) return false;
  try {
    store.removeItem(key);
    return true;
  } catch {
    return false;
  }
}

export function clearMemoryStorage() {
  fallback.local.clear();
  fallback.session.clear();
}
