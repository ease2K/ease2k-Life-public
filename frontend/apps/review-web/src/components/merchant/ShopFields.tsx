import { useEffect, useState } from "react";
import { ImagePlus, X } from "lucide-react";
import { ShopHours, formatHours } from "./ShopHours";
import { ShopAddress } from "./ShopAddress";
import { sourceLimit } from "../../utils/imageUpload";
import { photoError } from "../../utils/postDraft";

export type Profile = {
  name: string;
  typeId: number;
  images: string;
  city: string;
  area: string;
  address: string;
  x?: number;
  y?: number;
  avgPrice: number | null;
  openHours: string;
};
export type Category = { id: number; name: string };
export const empty: Profile = {
  name: "", typeId: 0, images: "", city: "", area: "", address: "",
  avgPrice: null, openHours: "",
};

// 两端共用店铺资料格式，照片由各自的登录会话上传后补入。
export function readProfile(data: FormData): Profile {
  const text = (name: string) => String(data.get(name) ?? "").trim();
  if (!text("name") || !text("city") || !text("area") || !text("address") || !text("typeId"))
    throw Error("请填写店名、分类和完整地址");
  // 上传前校验营业时段，避免填错时间后留下无用图片。
  const mode = text("hoursMode");
  const openHours = mode === "range" ? formatHours(text("opens"), text("closes"))
    : mode === "all" ? "24小时营业" : text("openHours");
  return {
    name: text("name"), typeId: Number(text("typeId")), images: "",
    city: text("city"), area: text("area"), address: text("address"),
    ...(data.has("x") ? { x: Number(data.get("x")), y: Number(data.get("y")) } : {}),
    avgPrice: text("avgPrice") ? Number(text("avgPrice")) : null,
    openHours,
  };
}

export function ShopFields({ original, categories, disabled, locating, setLocating }: {
  original: Profile; categories: Category[]; disabled: boolean;
  locating: boolean; setLocating: (busy: boolean) => void;
}) {
  return <>
    <fieldset disabled={disabled}>
      <legend>基本信息</legend>
      <div className="shop-fields">
        <label>店铺名称 <small>必填</small>
          <input name="name" required maxLength={128} pattern=".*\S.*" placeholder="请输入未被使用的店名" defaultValue={original.name} />
        </label>
        <label>经营分类 <small>必填</small>
          <select name="typeId" required defaultValue={original.typeId || ""}>
            <option value="">请选择分类</option>
            {categories.map(c => <option key={c.id} value={c.id}>{c.name}</option>)}
          </select>
        </label>
      </div>
    </fieldset>
    <fieldset disabled={disabled}>
      <legend>店铺地址</legend>
      <ShopAddress original={original} busy={locating} setBusy={setLocating} />
    </fieldset>
    <fieldset disabled={disabled}>
      <legend>经营信息</legend>
      <div className="shop-fields">
        <label>人均消费（元） <small>选填</small>
          <input name="avgPrice" type="number" min="0" max="100000" placeholder="例如 35" defaultValue={original.avgPrice ?? ""} />
        </label>
        <ShopHours value={original.openHours} />
      </div>
    </fieldset>
  </>;
}

// 选图阶段只在本机预览，取消或移除时释放临时地址。
function Preview({ file }: { file: File }) {
  const [url, setUrl] = useState<string>();
  useEffect(() => {
    const src = URL.createObjectURL(file);
    setUrl(src);
    return () => URL.revokeObjectURL(src);
  }, [file]);
  return <img src={url} alt={file.name} />;
}

export function ShopPhotos({ existing, files, setExisting, setFiles, onError, disabled }: {
  existing: string[]; files: File[]; setExisting: (urls: string[]) => void;
  setFiles: (files: File[]) => void; onError: (message: string) => void; disabled: boolean;
}) {
  const count = existing.length + files.length;
  return <fieldset disabled={disabled}>
    <legend>店铺照片 <small>选填</small></legend>
    <div>
      <p className="muted">第一张用作封面，也可开店后再补充。最多 9 张，支持 JPG、PNG、WebP，每张不超过 10 MB。</p>
      <div className="shop-photos">
        {[...existing, ...files].map((item, i) => <div key={i} className="shop-thumb">
          {typeof item === "string" ? <img loading="lazy" referrerPolicy="no-referrer" src={item} alt={"店铺照片 " + (i + 1)} /> : <Preview file={item} />}
          {i === 0 && <span>封面</span>}
          <button type="button" aria-label={"移除第 " + (i + 1) + " 张照片"} onClick={() => {
            if (typeof item === "string") setExisting(existing.filter((_, index) => index !== i));
            else setFiles(files.filter(file => file !== item));
            onError("");
          }}><X size={16} /></button>
        </div>)}
        {count < 9 && <label className="shop-picker">
          <ImagePlus size={23} />本地选图
          <input type="file" multiple accept="image/jpeg,image/png,image/webp" onChange={event => {
            const next = Array.from(event.target.files ?? []);
            event.target.value = "";
            const error = photoError(next, count) || (next.some(file => file.size > sourceLimit) && "单张原图不能超过 10 MB");
            if (error) return onError(error);
            onError("");
            setFiles([...files, ...next]);
          }} />
        </label>}
      </div>
    </div>
  </fieldset>;
}
