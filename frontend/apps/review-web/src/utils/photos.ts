// 旧笔记可能保存完整路径，新上传接口返回 /blogs/ 相对路径。
export function photos(value = "") {
  return (value || "")
    .split(",")
    .filter(Boolean)
    .map((s) =>
      s.startsWith("/blogs/") || s.startsWith("/icons/") ? "/imgs" + s : s,
    );
}
