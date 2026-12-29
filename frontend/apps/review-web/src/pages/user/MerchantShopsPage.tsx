import { useState, type FormEvent } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { Link } from "react-router-dom";
import { notify, request } from "../../api";
import { Back, Status } from "../../components/common/ui";

const root = "/merchant/shops";
type Profile = {
  name: string;
  typeId: number;
  images: string;
  city: string;
  area: string;
  address: string;
  x: number;
  y: number;
  avgPrice: number | null;
  openHours: string;
};
type Shop = {
  id: number;
  name: string;
  city?: string;
  area?: string;
  address: string;
};
type Category = { id: number; name: string };

const empty: Profile = {
  name: "",
  typeId: 0,
  images: "",
  city: "",
  area: "",
  address: "",
  x: 0,
  y: 0,
  avgPrice: null,
  openHours: "",
};

// Life 商户先维护店铺资料，是否申请 Takeout 由商户另行决定。
export function MerchantShopsPage() {
  const [editing, setEditing] = useState<number | "new">();
  const list = useQuery({
    queryKey: [root],
    queryFn: () => request<Shop[]>(root),
  });
  const categories = useQuery({
    queryKey: [root, "categories"],
    queryFn: () => request<Category[]>(root + "/categories"),
  });
  const original = useQuery({
    queryKey: [root, editing],
    enabled: typeof editing === "number",
    queryFn: () => request<Profile>(root + "/" + editing),
  });
  const save = useMutation({
    mutationFn: (value: Profile) =>
      editing === "new"
        ? request<Shop>(root, undefined, "POST", value)
        : request(root + "/" + editing, undefined, "PUT", {
            original: original.data,
            value,
          }),
    onSuccess: async () => {
      notify(editing === "new" ? "Life 店铺已创建" : "Life 店铺资料已保存");
      setEditing(undefined);
      await list.refetch();
    },
    onError: (error) => notify(error.message),
  });

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const value: Profile = {
      name: String(data.get("name")).trim(),
      typeId: Number(data.get("typeId")),
      images: String(data.get("images"))
        .split(/[\n,]+/)
        .map((item) => item.trim())
        .filter(Boolean)
        .join(","),
      city: String(data.get("city")).trim(),
      area: String(data.get("area")).trim(),
      address: String(data.get("address")).trim(),
      x: Number(data.get("x")),
      y: Number(data.get("y")),
      avgPrice: String(data.get("avgPrice")).trim()
        ? Number(data.get("avgPrice"))
        : null,
      openHours: String(data.get("openHours")).trim(),
    };
    save.mutate(value);
  }

  const current = editing === "new" ? empty : original.data;
  return (
    <>
      <Back />
      <section>
        <div className="row between">
          <h1>Life 店铺管理</h1>
          {!editing && (
            <button className="primary" onClick={() => setEditing("new")}>
              创建 Life 店铺
            </button>
          )}
        </div>
        <p className="muted">
          这里维护 Life 店铺资料。Takeout
          外卖是可选服务，可在店铺详情页另行申请并等待平台审核。
        </p>
        <Status
          q={list}
          empty="你还没有管理中的 Life 店铺。创建店铺后，可随时选择是否申请 Takeout 服务。"
        >
          <div className="stack">
            {list.data?.map((shop) => (
              <article className="panel" key={shop.id}>
                <div className="row between flex-wrap">
                  <div>
                    <h2>{shop.name}</h2>
                    <p className="muted">
                      {shop.city} {shop.area} · {shop.address}
                    </p>
                  </div>
                  <div className="row">
                    <button onClick={() => setEditing(shop.id)}>
                      维护资料
                    </button>
                    <Link className="button" to={`/shops/${shop.id}`}>
                      查看店铺
                    </Link>
                  </div>
                </div>
              </article>
            ))}
          </div>
        </Status>
      </section>
      {editing && (
        <section className="panel">
          <h2>{editing === "new" ? "创建 Life 店铺" : "维护 Life 店铺资料"}</h2>
          {editing !== "new" && original.isPending ? (
            <p role="status">正在加载店铺资料…</p>
          ) : (
            current && (
              <form className="form" onSubmit={submit}>
                <label>
                  店铺名称
                  <input
                    name="name"
                    required
                    maxLength={128}
                    defaultValue={current.name}
                  />
                </label>
                <label>
                  Life 分类
                  <select
                    name="typeId"
                    required
                    defaultValue={current.typeId || ""}
                  >
                    <option value="">请选择分类</option>
                    {categories.data?.map((category) => (
                      <option key={category.id} value={category.id}>
                        {category.name}
                      </option>
                    ))}
                  </select>
                </label>
                <label>
                  城市
                  <input
                    name="city"
                    required
                    maxLength={64}
                    defaultValue={current.city}
                  />
                </label>
                <label>
                  区域 / 商圈
                  <input
                    name="area"
                    required
                    maxLength={128}
                    defaultValue={current.area}
                  />
                </label>
                <label>
                  详细地址
                  <input
                    name="address"
                    required
                    maxLength={255}
                    defaultValue={current.address}
                  />
                </label>
                <div className="row">
                  <label>
                    经度
                    <input
                      name="x"
                      required
                      type="number"
                      min="0"
                      max="180"
                      step="any"
                      defaultValue={current.x}
                    />
                  </label>
                  <label>
                    纬度
                    <input
                      name="y"
                      required
                      type="number"
                      min="0"
                      max="85.05112878"
                      step="any"
                      defaultValue={current.y}
                    />
                  </label>
                </div>
                <div className="row">
                  <label>
                    人均消费（元）
                    <input
                      name="avgPrice"
                      type="number"
                      min="0"
                      max="100000"
                      defaultValue={current.avgPrice ?? ""}
                    />
                  </label>
                  <label>
                    营业时间
                    <input
                      name="openHours"
                      maxLength={32}
                      placeholder="例如 10:00-22:00"
                      defaultValue={current.openHours}
                    />
                  </label>
                </div>
                <label>
                  店铺图片
                  <textarea
                    name="images"
                    required
                    rows={3}
                    maxLength={1024}
                    defaultValue={current.images.split(",").join("\n")}
                  />
                  <small>每行一个站内路径或 HTTPS 图片地址。</small>
                </label>
                <p className="muted">
                  保存只更新 Life 店铺资料，不会自动开通或变更 Takeout 服务。
                </p>
                <div className="row">
                  <button
                    type="button"
                    disabled={save.isPending}
                    onClick={() => setEditing(undefined)}
                  >
                    取消
                  </button>
                  <button
                    className="primary"
                    disabled={save.isPending || !categories.data?.length}
                  >
                    {save.isPending
                      ? "保存中…"
                      : editing === "new"
                        ? "创建店铺"
                        : "保存资料"}
                  </button>
                </div>
              </form>
            )
          )}
        </section>
      )}
    </>
  );
}
