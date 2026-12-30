import { useState, type FormEvent } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { MerchantShopList, root } from "../../components/merchant/MerchantShopList";
import { ShopFields, ShopPhotos, readProfile, type Category, type Profile } from "../../components/merchant/ShopFields";
import { MerchantRegistration } from "../../components/merchant/MerchantRegistration";
import { notify, photos, request } from "../../api";
import { Back, Status } from "../../components/common/ui";
import { prepareImage } from "../../utils/imageUpload";
import { uploadPhotos } from "../../utils/postDraft";
import "./merchant-form.css";

export function ShopForm({ id, original: initial, close }: {
  id: number; original: Profile; close: () => void;
}) {
  // 固定打开表单时的编辑快照，后台刷新不能覆盖冲突检测依据。
  const [original] = useState(initial);
  const client = useQueryClient();
  const [existing, setExisting] = useState(() => photos(original.images));
  const [files, setFiles] = useState<File[]>([]);
  const [uploaded] = useState(() => new WeakMap<File, string>());
  const [locating, setLocating] = useState(false);
  const [progress, setProgress] = useState("");
  const [account] = useState(() => sessionStorage.getItem("token"));
  const categories = useQuery({
    queryKey: [root, "categories"],
    queryFn: () => request<Category[]>(root + "/categories"),
  });
  const save = useMutation({
    mutationFn: async (data: FormData) => {
      function checkAccount() {
        if (!account || sessionStorage.getItem("token") !== account) throw Error("登录已变更，请重新登录");
      }
      const profile = readProfile(data);
      // 复用探店照片的压缩、上传与失败重试，原有照片无需重新上传。
      const added = await uploadPhotos(files, uploaded, async file => {
        setProgress("正在上传第 " + (files.indexOf(file) + 1) + " 张照片…");
        const body = new FormData();
        body.append("file", await prepareImage(file, "blog"));
        checkAccount();
        return "/imgs" + await request<string>("/upload/blog", undefined, "POST", body);
      });
      const images = [...existing, ...added].join(",");
      if (images.length > 1024) throw Error("图片地址总长度超限，请移除部分照片");
      checkAccount();
      setProgress("保存中…");
      return request(root + "/" + id, undefined, "PUT", { original, value: { ...profile, images } });
    },
    onSuccess: async () => {
      if (account !== sessionStorage.getItem("token")) return;
      notify("店铺资料已保存");
      await client.invalidateQueries({ queryKey: [root] });
      await client.invalidateQueries({ queryKey: ["shop", id] });
      close();
    },
    onSettled: () => setProgress(""),
  });

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!save.isPending && !locating) save.mutate(new FormData(event.currentTarget));
  }

  return <form className="form shop-form" onSubmit={submit}>
    <header>
      <h1>维护店铺资料</h1>
      <p className="muted">保存后将更新公开资料，店名不能与其他店铺或待审核申请重复。</p>
    </header>
    <Status q={categories} errorMessage="分类加载失败">
      <ShopFields original={original} categories={categories.data ?? []} disabled={save.isPending}
        locating={locating} setLocating={setLocating} />
    </Status>
    <ShopPhotos existing={existing} files={files} setExisting={setExisting} setFiles={setFiles}
      disabled={save.isPending} onError={error => error ? notify(error) : save.reset()} />
    {save.isError && <p role="alert">{save.error.message}</p>}
    <footer className="row">
      <button type="button" disabled={save.isPending} onClick={close}>取消</button>
      <button className="primary" disabled={locating || save.isPending || !categories.data?.length}>
        {save.isPending ? progress || "提交中…" : "保存资料"}
      </button>
    </footer>
  </form>;
}

export function MerchantShopsPage() {
  const [editing, setEditing] = useState<number>();
  const original = useQuery({
    queryKey: [root, editing],
    enabled: typeof editing === "number",
    queryFn: () => request<Profile>(root + "/" + editing),
  });
  const close = () => setEditing(undefined);
  // 编辑时隐藏列表，避免切换其他店铺时沿用当前表单。
  if (editing) return <Status q={original}>
    {original.data && <ShopForm key={editing} id={editing} original={original.data} close={close} />}
  </Status>;
  return <>
    <Back />
    <section>
      <div className="row between flex-wrap">
        <h1>Life 店铺管理</h1>
        <MerchantRegistration />
      </div>
      <p className="muted">这里仅显示与顾客账号关联的店铺。新店请到商家后台注册、查看进度和维护资料。</p>
      <MerchantShopList onEdit={setEditing} />
    </section>
  </>;
}
