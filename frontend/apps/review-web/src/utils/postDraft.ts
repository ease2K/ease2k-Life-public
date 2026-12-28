export const draftKey = "review.post.draft";
export type Draft = { title: string; content: string; shop?: { id: number; name: string } };

// 商铺详情只传公开的编号与名称。已有文字即视为草稿，不自动替用户关联门店。
export function shopForPost(draft: Draft, source: unknown) {
  const candidate = source as Partial<NonNullable<Draft["shop"]>> | null;
  const suggested = candidate && typeof candidate.id === "number" && Number.isSafeInteger(candidate.id)
    && candidate.id > 0 && typeof candidate.name === "string" && candidate.name.trim()
    ? { id: candidate.id, name: candidate.name } : undefined;
  const restored = !!(draft.shop || draft.title || draft.content);
  return {
    selected: restored ? draft.shop : suggested,
    suggestion: restored && suggested && suggested.id !== draft.shop?.id ? suggested : undefined,
    preselected: !restored && !!suggested,
  };
}

// 仅恢复表单所需字段，过期格式或损坏数据不应阻断重新编辑。
export function readDraft(raw: string | null): Draft {
  const empty = { title: "", content: "" };
  if (!raw) return empty;
  try {
    const { title, content, shop } = JSON.parse(raw);
    if (typeof title !== "string" || typeof content !== "string") return empty;
    return {
      title: title.slice(0, 255),
      content: content.slice(0, 2048),
      shop: Number.isSafeInteger(shop?.id) && shop.id > 0 && typeof shop.name === "string"
        ? { id: shop.id, name: shop.name } : undefined,
    };
  } catch {
    return empty;
  }
}

export function photoError(files: File[], existing: number) {
  if (existing + files.length > 9) return "最多添加 9 张照片";
  if (files.some(file => !["image/png", "image/jpeg", "image/webp"].includes(file.type)))
    return "请选择 JPG、PNG 或 WebP 图片";
  return "";
}

// 封面始终是第一张，触屏、鼠标和左右移动按钮共用相同的排序规则。
export function reorder<T>(items: T[], from: number, to: number) {
  if (from < 0 || to < 0 || from >= items.length || to >= items.length || from === to) return items;
  const result = [...items];
  result.splice(to, 0, ...result.splice(from, 1));
  return result;
}

// 重试按当前封面顺序组装路径，只复用已经成功的同一文件。
export async function uploadPhotos(files: File[], cache: WeakMap<File, string>, send: (file: File) => Promise<string>) {
  const paths: string[] = [];
  for (const file of files) {
    let path = cache.get(file);
    if (!path) {
      path = await send(file);
      cache.set(file, path);
    }
    paths.push(path);
  }
  return paths;
}
