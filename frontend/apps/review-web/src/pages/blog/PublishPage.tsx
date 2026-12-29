import { prepareImage, sourceLimit } from "../../utils/imageUpload";
import { useEffect, useRef, useState } from "react";
import { useBlocker, useLocation, useNavigate } from "react-router-dom";
import { ArrowLeft, ArrowRight, ImagePlus, X } from "lucide-react";
import { useMutation } from "@tanstack/react-query";
import { client, notify, request, useShops } from "../../api";
import { More, Status } from "../../components/common/ui";

import { PhotoHandle } from "../../components/blog/PhotoHandle";
import { draftKey, readDraft, shopForPost, reorder, photoError, uploadPhotos, type Draft } from "../../utils/postDraft";

function Preview({ file }: { file: File }) {
  const [src, set] = useState<string>();
  useEffect(() => {
    const url = URL.createObjectURL(file);
    set(url);
    return () => URL.revokeObjectURL(url);
  }, [file]);
  return <img draggable={false} src={src} alt={file.name} />;
}
function SortablePhoto({ file, index, total, status, onRemove, onMove }: {
  file: File; index: number; total: number; status?: string;
  onRemove: () => void; onMove: (target: number) => void;
}) {
  return <div data-photo>
    <Preview file={file} />
    {status && <span className="photo-status">{status}</span>}
    <PhotoHandle index={index} move={onMove} />
    <button type="button" className="upload-move upload-move-left" disabled={!index} aria-label={`第 ${index + 1} 张图片左移`} onClick={() => onMove(index - 1)}><ArrowLeft size={14} /></button>
    <button type="button" className="upload-move upload-move-right" disabled={index === total - 1} aria-label={`第 ${index + 1} 张图片右移`} onClick={() => onMove(index + 1)}><ArrowRight size={14} /></button>
    {!index ? <span className="coverTag">封面</span> : <button type="button" className="coverTag" aria-label={`将第 ${index + 1} 张设为封面`} onClick={(event) => { event.stopPropagation(); onMove(0); }}>设为封面</button>}
    <button type="button" aria-label={`移除第 ${index + 1} 张图片`} onClick={(event) => { event.stopPropagation(); onRemove(); }}><X size={17} /></button>
  </div>;
}
export function Publish() {
  const source = useLocation().state?.postShop;
  const [name, edit] = useState(""),
    [term, search] = useState(""),
    [initial] = useState(() => readDraft(sessionStorage.getItem(draftKey))),
    [entry] = useState(() => shopForPost(initial, source)),
    [shop, choose] = useState(entry.selected),
    [suggestion, suggest] = useState(entry.suggestion);
  const [title, setTitle] = useState(initial.title);
  const [content, setContent] = useState(initial.content);
  const [saved, setSaved] = useState(true);
  const [dragging, setDragging] = useState(false);
  const [uploading, setUploading] = useState<File>();
  const [failed, setFailed] = useState<File>();
  const [account] = useState(() => sessionStorage.getItem("token"));
  const published = useRef(false);
  const [files, set] = useState<File[]>([]);
  const fileIds = useRef(new WeakMap<File, string>());
  const idFor = (file: File) => {
    let id = fileIds.current.get(file);
    if (!id) { id = crypto.randomUUID(); fileIds.current.set(file, id); }
    return id;
  };
  // 仅查看编辑页不写草稿，也不阻拦直接返回。用户主动改选后才保留新商户。
  const hasDraft = !!(title || content || (shop && (!entry.preselected || shop !== entry.selected)));
  const dirty = hasDraft || files.length > 0;
  const dialog = useRef<HTMLDialogElement>(null);
  const blocker = useBlocker(() => dirty && !published.current && !!account && sessionStorage.getItem("token") === account);
  useEffect(() => {
    if (blocker.state === "blocked") dialog.current?.showModal();
    else dialog.current?.close();
  }, [blocker.state]);
  useEffect(() => {
    if (!dirty) return;
    function warn(event: BeforeUnloadEvent) {
      if (published.current) return;
      event.preventDefault();
      event.returnValue = true;
    }
    window.addEventListener("beforeunload", warn);
    return () => window.removeEventListener("beforeunload", warn);
  }, [dirty]);
  useEffect(() => {
    // 图片只留在内存，不把文件、临时地址或登录凭证写入草稿。
    if (published.current || !account || account !== sessionStorage.getItem("token")) return;
    try {
      const draft: Draft = { title, content, shop };
      if (hasDraft) sessionStorage.setItem(draftKey, JSON.stringify(draft));
      else sessionStorage.removeItem(draftKey);
      setSaved(true);
    } catch {
      setSaved(false);
    }
  }, [account, title, content, shop, hasDraft]);
  const go = useNavigate();
  useEffect(() => {
    const t = setTimeout(() => search(name.trim()), 300);
    return () => clearTimeout(t);
  }, [name]);
  const shops = useShops(0, term, !shop);
  // 选图只生成本地预览，提交时才上传。当前表单重试沿用已上传的文件。
  const [uploaded] = useState(() => new WeakMap<File, string>());
  const publish = useMutation({
    mutationFn: async () => {
      function checkAccount() {
        if (!account || sessionStorage.getItem("token") !== account) throw Error("登录已变更，请重新登录");
      }
      setFailed(undefined);
      if (!shop || !files.length) throw Error("请先选择商户并添加照片");
      if (!title.trim() || !content.trim()) throw Error("请填写标题和正文");
      const paths = await uploadPhotos(files, uploaded, async file => {
        checkAccount();
        const body = new FormData();
        setUploading(file);
        try {
          body.append("file", await prepareImage(file, "blog"));
          checkAccount();
          return "/imgs" + await request<string>("/upload/blog", undefined, "POST", body);
        } catch (error) {
          setFailed(file);
          throw error;
        } finally {
          setUploading(undefined);
        }
      });
      checkAccount();
      return request<number>("/blog", undefined, "POST", {
        title: title.trim(),
        content: content.trim(),
        shopId: shop.id,
        images: paths.join(","),
      });
    },

    onSuccess: (id) => {
      if (account !== sessionStorage.getItem("token")) return;
      published.current = true;
      sessionStorage.removeItem(draftKey);
      client.invalidateQueries({ queryKey: ["/blog/hot"] });
      client.invalidateQueries({ queryKey: ["/blog/of/me"] });
      notify("笔记已发布");
      go("/posts/" + id, { replace: true });
    },
  });
  function addPhotos(next: File[]) {
    if (publish.isPending || !next.length) return;
    const error = photoError(next, files.length) || (next.some(file => file.size > sourceLimit) && "单张原图不能超过 10 MB");
    if (error) return notify(error);
    publish.reset();
    set([...files, ...next]);
  }
  const done = files.filter(file => uploaded.has(file)).length;
  return (
    <form
      className="editor"
      onSubmit={(e) => {
        e.preventDefault();
        if (publish.isPending) return;
        publish.mutate();
      }}
    >
      <h1>发布探店笔记</h1>
      <p className="muted" role="status">{!saved ? "草稿保存失败，请勿关闭页面" :
        hasDraft ? "文字和商户已保存到当前标签页，照片需重新选择" : "文字和商户将自动保存到当前标签页"}</p>
      <dialog ref={dialog} className="report-dialog leave-post" aria-labelledby="leave-title"
        onCancel={event => { event.preventDefault(); blocker.reset?.(); }}>
        <h2 id="leave-title">{publish.isPending ? "正在发布，请等待结果" : "离开未发布的笔记？"}</h2>
        <p>{saved ? "当前标签页保留文字和商户，照片需重新选择。" : "未能保存草稿，离开后会丢失内容。"}</p>
        <div className="between">
          <button type="button" className="link" onClick={() => blocker.reset?.()}>返回编辑</button>
          {!publish.isPending && <button type="button" className="primary" onClick={() => blocker.proceed?.()}>离开</button>}
        </div>
      </dialog>
      <fieldset className="form" disabled={publish.isPending}>
        <div>
          <div className="between mb-2">
            <span>探店照片</span>
            <span className="muted" role="status">
              {files.length} / 9
            </span>
          </div>
          <p className="muted">单张原图最多 10 MB，上传前自动压缩至 300 KB 以内。</p>
          <div className="uploads" data-dragging={dragging}
            onDragOver={event => {
              event.preventDefault();
              setDragging(!publish.isPending && event.dataTransfer.types.includes("Files"));
            }}
            onDragLeave={() => setDragging(false)}
            onDrop={event => {
              event.preventDefault();
              setDragging(false);
              addPhotos(Array.from(event.dataTransfer.files));
            }}>
            {files.map((file, index) => <SortablePhoto key={idFor(file)} file={file} index={index} total={files.length}
              status={uploaded.has(file) ? "已上传" : failed === file ? "上传失败" :
                uploading === file ? "上传中" : publish.isPending ? "等待上传" : undefined}
              onRemove={() => { publish.reset(); set(files.filter(item => item !== file)); }}
              onMove={target => { if (!publish.isPending) set(reorder(files, index, target)); }} />)}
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
                    addPhotos(next);
                  }}
                />
              </label>
            )}
          </div>
          <p className="muted mt-2">首图为封面，长按手柄排序。支持 JPG、PNG、WebP</p>
        </div>
        <label>
          <span className="between">标题<small>{title.length} / 255</small></span>
          <input
            name="title" value={title} onChange={event => setTitle(event.target.value)}
            maxLength={255}
            required
            placeholder="给这次探店起个标题"
          />
        </label>
        <label>
          <span className="between">正文<small>{content.length} / 2048</small></span>
          <textarea
            name="content" value={content} onChange={event => setContent(event.target.value)}
            rows={6}
            maxLength={2048}
            required
            placeholder="分享值得一试的菜品、环境或到店建议"
          />
        </label>
        {suggestion && (
          <div className="between flex-wrap gap-2">
            <p className="muted break-all">已保留原草稿，是否关联刚才浏览的「{suggestion.name}」？</p>
            <div className="row">
              <button type="button" className="link" onClick={() => {
                choose(suggestion);
                suggest(undefined);
              }}>关联这家店</button>
              <button type="button" className="pill" onClick={() => suggest(undefined)}>保留原稿</button>
            </div>
          </div>
        )}
        {shop ? (
          <div className="between">
            {shop.name}
            <button
              className="link"
              type="button"
              onClick={() => { choose(undefined); suggest(undefined); }}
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
                  <button key={s.id} type="button" onClick={() => { choose({ id: s.id, name: s.name }); suggest(undefined); }}>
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
        {publish.isError && <p role="alert">{publish.error.message}</p>}
        <button className="primary" disabled={!shop || !files.length}>
          {publish.isPending ? done < files.length ? `已上传 ${done} / ${files.length} 张…` : "正在发布…" : failed && files.includes(failed) ? "重试上传并发布" : "发布笔记"}
        </button>
      </fieldset>
    </form>
  );
}
