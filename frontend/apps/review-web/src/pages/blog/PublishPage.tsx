import { useEffect, useState } from "react";
import { useNavigate } from "react-router-dom";
import { ImagePlus, X } from "lucide-react";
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
export function Publish() {
  const [name, edit] = useState(""),
    [term, search] = useState(""),
    [shop, choose] = useState<Shop>();
  const [files, set] = useState<File[]>([]);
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
            {files.map((f, i) => (
              <div key={i}>
                <Preview file={f} />
                {/* 接口按图片顺序识别封面，置顶时保留其余照片的相对顺序。 */}
                {i === 0 ? (
                  <span className="coverTag">封面</span>
                ) : (
                  <button
                    type="button"
                    className="coverTag"
                    aria-label={`将第 ${i + 1} 张设为封面`}
                    onClick={() => set([f, ...files.filter((x) => x !== f)])}
                  >
                    设为封面
                  </button>
                )}
                <button
                  type="button"
                  aria-label={`移除第 ${i + 1} 张图片`}
                  onClick={() => set(files.filter((x) => x !== f))}
                >
                  <X size={17} />
                </button>
              </div>
            ))}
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
