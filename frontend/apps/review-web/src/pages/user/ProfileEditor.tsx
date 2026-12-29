import { useEffect, useRef, useState } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Camera, UserCircle } from "lucide-react";
import { notify, photos, request, type PublicUser } from "../../api";
import { Photo } from "../../components/common/ui";
import { prepareImage } from "../../utils/imageUpload";

export function ProfileEditor({ user }: { user: PublicUser }) {
  const client = useQueryClient();
  const picker = useRef<HTMLInputElement>(null);
  const [name, edit] = useState(user.nickName ?? "");
  const [avatar, select] = useState<File>();
  const [preview, show] = useState("");
  const [busy, processing] = useState(false);
  const [error, report] = useState("");
  const nickname = name.trim();
  const count = Array.from(nickname).length;
  const dirty = !!avatar || nickname !== user.nickName;

  // 预览最终上传的裁切结果，切换文件或离开时释放本地资源。
  useEffect(() => {
    if (!avatar) { show(""); return; }
    const url = URL.createObjectURL(avatar);
    show(url);
    return () => URL.revokeObjectURL(url);
  }, [avatar]);

  const save = useMutation({
    mutationFn: async () => {
      const body = new FormData();
      body.set("nickName", nickname);
      if (avatar) body.set("avatar", avatar);
      return request<PublicUser>("/user/profile", undefined, "POST", body);
    },
    onSuccess: async (updated) => {
      // 切换账号后不写入上一个用户的资料。
      if (client.getQueryData<PublicUser>(["me"])?.id !== updated.id) return;
      await client.cancelQueries({ queryKey: ["me"] });
      client.setQueryData(["me"], updated);
      void client.invalidateQueries({ predicate: q => q.queryKey[0] !== "me", refetchType: "none" });
      edit(updated.nickName);
      select(undefined);
      notify("个人资料已保存");
    },
    onError: e => report(e.message),
  });

  const src = preview || photos(user.icon)[0];
  return (
    <form className="form profile-editor" onSubmit={e => {
      e.preventDefault();
      if (!dirty || busy || save.isPending || !count || count > 20) return;
      report("");
      save.mutate();
    }}>
      <h2>个人资料</h2>
      <div className="row avatar-field">
        <button type="button" aria-label="更换头像" disabled={busy || save.isPending} onClick={() => picker.current?.click()}>
          {src ? <Photo src={src} className="portrait" /> : <UserCircle size={72} />}
          <span><Camera size={16} /></span>
        </button>
        <input hidden type="file" ref={picker} accept="image/png,image/jpeg,image/webp"
          onChange={async e => {
            const file = e.target.files?.[0];
            e.target.value = "";
            if (!file) return;
            processing(true);
            report("");
            try { select(await prepareImage(file, "avatar")); }
            catch (err) { report(err instanceof Error ? err.message : "图片处理失败"); }
            finally { processing(false); }
          }} />
        <div>
          <button className="avatar-action" type="button" disabled={busy || save.isPending} onClick={() => picker.current?.click()}>
            {busy ? "正在处理…" : "更换头像"}
          </button>
          <p className="muted">JPG、PNG 或 WebP，原图最多 10 MB</p>
          <p className="muted">居中裁剪，自动压缩至 50 KB 以内</p>
        </div>
      </div>
      <label>
        <span className="between">昵称 <span className="muted">{count} / 20</span></span>
        <input value={name} autoComplete="nickname" required disabled={save.isPending}
          onChange={e => { edit(e.target.value); report(""); }} />
      </label>
      {(!count || count > 20 || error) && <p role="alert">{!count || count > 20 ? "请输入 1 至 20 个字符的昵称" : error}</p>}
      <div className="row">
        <button className="primary" disabled={!dirty || busy || save.isPending || !count || count > 20}>
          {save.isPending ? "正在保存…" : "保存修改"}
        </button>
        {dirty && <button type="button" className="pill" disabled={busy || save.isPending}
          onClick={() => { edit(user.nickName); select(undefined); report(""); }}>取消</button>}
      </div>
    </form>
  );
}
