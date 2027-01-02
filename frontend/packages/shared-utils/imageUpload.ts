// 本地选图和服务器存储分开限额，原图不进入请求体。
export const sourceLimit = 10 * 1024 * 1024;
export const imageLimit = { avatar: 50 * 1024, blog: 300 * 1024 };

export function photoError(files: File[], existing: number) {
  if (existing + files.length > 9) return "最多添加 9 张照片";
  if (files.some(file => !["image/png", "image/jpeg", "image/webp"].includes(file.type)))
    return "请选择 JPG、PNG 或 WebP 图片";
  return "";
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

export async function prepareImage(file: File, kind: keyof typeof imageLimit) {
  if (!["image/jpeg", "image/png", "image/webp"].includes(file.type))
    throw Error("请选择 JPG、PNG 或 WebP 图片");
  if (file.size > sourceLimit) throw Error("原图不能超过 10 MB");
  const bitmap = await createImageBitmap(file).catch(() => {
    throw Error("无法读取图片，请换一张试试");
  });
  try {
    const { width, height } = bitmap;
    const avatar = kind === "avatar";
    const w = avatar ? Math.min(width, height) : width;
    const h = avatar ? w : height;
    const canvas = document.createElement("canvas");
    const context = canvas.getContext("2d");
    if (!context) throw Error("当前浏览器无法处理图片");
    // 头像居中裁方，笔记保持比例。高细节照片逐级降低分辨率。
    for (let edge = avatar ? 320 : 1600; edge >= 128; edge = Math.floor(edge * 0.75)) {
      const scale = Math.min(1, edge / Math.max(w, h));
      canvas.width = Math.max(1, Math.round(w * scale));
      canvas.height = Math.max(1, Math.round(h * scale));
      context.fillStyle = "#fff";
      context.fillRect(0, 0, canvas.width, canvas.height);
      context.drawImage(bitmap, (width - w) / 2, (height - h) / 2, w, h, 0, 0, canvas.width, canvas.height);
      for (const quality of [0.88, 0.76, 0.64]) {
        const result = await new Promise<Blob | null>(resolve => canvas.toBlob(resolve, "image/jpeg", quality));
        if (result && result.size <= imageLimit[kind])
          return new File([result], kind + ".jpg", { type: result.type });
      }
    }
    throw Error("图片压缩失败，请换一张试试");
  } finally {
    bitmap.close();
  }
}
