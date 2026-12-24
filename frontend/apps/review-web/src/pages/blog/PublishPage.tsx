import { useEffect, useRef, useState } from "react";
import { useNavigate } from "react-router-dom";
import { ArrowLeft, ArrowRight, GripVertical, ImagePlus, X } from "lucide-react";
import { useMutation } from "@tanstack/react-query";
import { client, notify, request, useShops, type Shop } from "../../api";
import { More, Status } from "../../components/common/ui";

function Preview({ file }: { file: File }) {
  const [src, set] = useState<string>();
  useEffect(() => {
    const url = URL.createObjectURL(file);
    set(url);
    return () => URL.revokeObjectURL(url);
  }, [file]);
  return <img src={src} alt={file.name} />;
}
function SortablePhoto({ id, file, index, total, cover, onCover, onRemove, onMove, onDrop }: { id: string; file: File; index: number; total: number; cover: boolean; onCover: () => void; onRemove: () => void; onMove: (direction: number) => void; onDrop: (source: string, target: string) => void }) {
  return <div onDragOver={event => event.preventDefault()} onDrop={event => { event.preventDefault(); onDrop(event.dataTransfer.getData("text/plain"), id); }}>
    <Preview file={file} />
    <button type="button" draggable className="upload-handle" aria-label={`拖动第 ${index + 1} 张图片排序`} onDragStart={event => { event.dataTransfer.effectAllowed = "move"; event.dataTransfer.setData("text/plain", id); }}><GripVertical size={17} /></button>
    <button type="button" className="upload-move upload-move-left" disabled={!index} aria-label={`第 ${index + 1} 张图片左移`} onClick={() => onMove(-1)}><ArrowLeft size={14} /></button>
    <button type="button" className="upload-move upload-move-right" disabled={index === total - 1} aria-label={`第 ${index + 1} 张图片右移`} onClick={() => onMove(1)}><ArrowRight size={14} /></button>
    {cover ? <span className="coverTag">封面</span> : <button type="button" className="coverTag" aria-label={`将第 ${index + 1} 张设为封面`} onClick={(event) => { event.stopPropagation(); onCover(); }}>设为封面</button>}
    <button type="button" aria-label={`移除第 ${index + 1} 张图片`} onClick={(event) => { event.stopPropagation(); onRemove(); }}><X size={17} /></button>
  </div>;
}
export function Publish() {
  const [name, edit] = useState(""),
    [term, search] = useState(""),
    [shop, choose] = useState<Shop>();
  const [files, set] = useState<File[]>([]);
  const fileIds = useRef(new WeakMap<File, string>());
  const idFor = (file: File) => {
    let id = fileIds.current.get(file);
    if (!id) { id = crypto.randomUUID(); fileIds.current.set(file, id); }
    return id;
  };
  const go = useNavigate();
  useEffect(() => {
    const t = setTimeout(() => search(name.trim()), 300);
    return () => clearTimeout(t);
  }, [name]);
  const shops = useShops(0, term, !shop);
  // 选图只生成本地预览，提交时才上传。当前表单重试沿用已上传的文件。
  const [uploaded] = useState(() => new WeakMap<File, string>());
  const publish = useMutation({
    mutationFn: async (form: FormData) => {
      if (!shop || !files.length) throw Error("请先选择商户并添加照片");
      const title = String(form.get("title")).trim(),
        content = String(form.get("content")).trim();
      if (!title || !content) throw Error("请填写标题和正文");
      const paths: string[] = [];
      for (const file of files) {
        let path = uploaded.get(file);
        if (!path) {
          const body = new FormData();
          body.append("file", file);
          path =
            "/imgs" +
            (await request<string>("/upload/blog", undefined, "POST", body));
          uploaded.set(file, path);
        }
        paths.push(path);
      }
      return request<number>("/blog", undefined, "POST", {
        title,
        content,
        shopId: shop.id,
        images: paths.join(","),
      });
    },
    onError: (e) => notify(e.message),
    onSuccess: (id) => {
      client.invalidateQueries({ queryKey: ["/blog/hot"] });
      client.invalidateQueries({ queryKey: ["/blog/of/me"] });
      notify("笔记已发布");
      go("/posts/" + id, { replace: true });
    },
  });
  function finishDrag(source: string, target: string) {
    const from = files.findIndex(file => idFor(file) === source);
    const to = files.findIndex(file => idFor(file) === target);
    movePhoto(from, to);
  }
  function movePhoto(from: number, to: number) {
    if (from < 0 || to < 0 || from === to) return;
    const reordered = [...files];
    const [file] = reordered.splice(from, 1);
    reordered.splice(to, 0, file);
    set(reordered);
  }
  return (
    <form
      className="editor"
      onSubmit={(e) => {
        e.preventDefault();
        if (publish.isPending) return;
        publish.mutate(new FormData(e.currentTarget));
      }}
    >
      <h1>发布探店笔记</h1>
      <fieldset className="form" disabled={publish.isPending}>
        <div>
          <div className="between mb-2">
            <span>探店照片</span>
            <span className="muted" role="status">
              {files.length} / 9
            </span>
          </div>
          <div className="uploads">
            {files.map((file, index) => <SortablePhoto key={idFor(file)} id={idFor(file)} file={file} index={index} total={files.length} cover={!index}
              onCover={() => set([file, ...files.filter(item => item !== file)])}
              onRemove={() => set(files.filter(item => item !== file))}
              onMove={direction => movePhoto(index, index + direction)}
              onDrop={finishDrag} />)}
            {files.length < 9 && (
              <label>
                <ImagePlus />
                添加照片
                <input
                  className="sr-only"
                  type="file"
                  multiple
                  accept="image/png,image/jpeg,image/webp"
                  onChange={(e) => {
                    const next = Array.from(e.target.files || []);
                    e.target.value = "";
                    if (
                      files.length + next.length > 9 ||
                      next.some(
                        (f) =>
                          !["image/png", "image/jpeg", "image/webp"].includes(
                            f.type,
                          ),
                      )
                    )
                      return notify("最多 9 张，请选择 JPG、PNG 或 WebP");
                    next.forEach(idFor);
                    set([...files, ...next]);
                  }}
                />
              </label>
            )}
          </div>
          <p className="muted mt-2">支持 JPG、PNG、WebP，第一张用作封面</p>
        </div>
        <label>
          标题
          <input
            name="title"
            maxLength={255}
            required
            placeholder="给这次探店起个标题"
          />
        </label>
        <label>
          正文
          <textarea
            name="content"
            rows={6}
            maxLength={2048}
            required
            placeholder="分享值得一试的菜品、环境或到店建议"
          />
        </label>
        {shop ? (
          <div className="between">
            {shop.name}
            <button
              className="link"
              type="button"
              onClick={() => choose(undefined)}
            >
              更换商户
            </button>
          </div>
        ) : (
          <>
            <label>
              关联商户
              <input
                type="search"
                value={name}
                placeholder="搜索并选择到访的商户"
                onChange={(e) => edit(e.target.value)}
              />
            </label>
            <div className="options">
              <Status q={shops} empty={!shops.items.length ? "未找到商户" : ""}>
                {shops.items.map((s) => (
                  <button key={s.id} type="button" onClick={() => choose(s)}>
                    {s.name}{" "}
                    <span className="muted">
                      {[s.city, s.area].filter(Boolean).join(" · ")}
                    </span>
                  </button>
                ))}
              </Status>
              <More auto={false} q={shops} />
            </div>
          </>
        )}
        <button className="primary" disabled={!shop || !files.length}>
          {publish.isPending ? "正在发布…" : "发布笔记"}
        </button>
      </fieldset>
    </form>
  );
}
