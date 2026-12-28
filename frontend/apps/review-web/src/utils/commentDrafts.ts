import { createStore } from "zustand/vanilla";

type Draft = { content: string; pending: boolean };

// 每次打开笔记创建独立存储。0 表示顶层评论，回复按目标编号隔离。
export function createCommentDrafts() {
  const store = createStore(() => new Map<number, Draft>());
  function write(id: number, draft: Draft) {
    const next = new Map(store.getState());
    if (draft.content) next.set(id, draft);
    else next.delete(id);
    store.setState(next, true);
  }
  return {
    store,
    edit(id: number, content: string) {
      if (!store.getState().get(id)?.pending) write(id, { content, pending: false });
    },
    // 排序或收起回复会卸载输入框，请求锁要随草稿保留到响应返回。
    begin(id: number) {
      const draft = store.getState().get(id);
      if (!draft?.content.trim() || draft.pending) return;
      write(id, { ...draft, pending: true });
      return draft.content.trim();
    },
    finish(id: number, success: boolean) {
      const draft = store.getState().get(id);
      if (draft?.pending) write(id, { content: success ? "" : draft.content, pending: false });
    },
  };
}
