import { useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { Pencil, Plus, Trash2 } from "lucide-react";
import { client, notify, request } from "../../api";

export const groupsPath = "/shop-library/groups";
export const favorites = "/shop-library/favorites";
export type FavoriteGroup = { id: number; name: string };
type Edit = { id?: number; name: string };
type Action = Edit & { remove?: boolean };

// 跨设备的改动在重新进入或手动刷新时同步。移动和删除会影响多个分页缓存。
export async function refreshFavorites() {
  await Promise.all([
    client.invalidateQueries({ queryKey: [groupsPath] }),
    client.invalidateQueries({ queryKey: [favorites] }),
  ]);
}

export function FavoriteGroups({
  groups,
  selected,
  select,
  busy,
}: {
  groups: FavoriteGroup[];
  selected: string;
  select: (id: string) => void;
  busy: boolean;
}) {
  const [draft, edit] = useState<Edit>();
  const current = groups.find((item) => String(item.id) === selected);
  const save = useMutation({
    mutationKey: [groupsPath],
    mutationFn: ({ id, name, remove }: Action) =>
      request(
        id ? groupsPath + "/" + id : groupsPath,
        undefined,
        remove ? "DELETE" : id ? "PUT" : "POST",
        remove ? undefined : { name },
      ),
    onSuccess: (_, action) => {
      edit(undefined);
      notify(
        action.remove
          ? "已删除分类，收藏仍保留"
          : action.id
            ? "已重命名"
            : "已创建分类",
      );
    },
    onError: (error) => notify(error.message),
    onSettled: refreshFavorites,
  });
  const disabled = busy || save.isPending;
  const name = draft?.name.trim() ?? "";
  const invalid =
    name === "全部" || name === "未分类" || Array.from(name).length > 24;

  return (
    <div className="favorite-groups">
      <div className="row flex-wrap sortOptions" role="group" aria-label="按收藏分类筛选">
        {[{ id: "", name: "全部" }, { id: "0", name: "未分类" }, ...groups].map(
          (group) => (
            <button
              key={group.id}
              className="pill"
              aria-pressed={selected === String(group.id)}
              disabled={save.isPending}
              onClick={() => {
                edit(undefined);
                select(String(group.id));
              }}
            >
              {group.name}
            </button>
          ),
        )}
      </div>
      {draft ? (
        <form
          className="row flex-wrap favorite-editor"
          onSubmit={(event) => {
            event.preventDefault();
            if (!disabled && name && !invalid) save.mutate({ ...draft, name });
          }}
        >
          <input
            className="pill min-w-0"
            aria-label="收藏分类名称"
            placeholder="分类名称，最多 24 个字"
            autoFocus
            required
            disabled={save.isPending}
            value={draft.name}
            onChange={(event) => edit({ ...draft, name: event.target.value })}
          />
          <button className="primary" disabled={disabled || !name || invalid}>
            {draft.id ? "保存名称" : "创建分类"}
          </button>
          <button
            type="button"
            className="link"
            disabled={save.isPending}
            onClick={() => edit(undefined)}
          >
            取消
          </button>
          {invalid && (
            <span role="alert">
              分类名最多 24 个字，不能使用“全部”或“未分类”。
            </span>
          )}
        </form>
      ) : (
        <div className="row flex-wrap favorite-actions">
          <button
            className="row favorite-create"
            disabled={disabled}
            onClick={() => edit({ name: "" })}
          >
            <Plus size={16} aria-hidden="true" />
            新建分类
          </button>
          {current && (
            <>
              <button
                className="row favorite-rename"
                disabled={disabled}
                onClick={() => edit(current)}
              >
                <Pencil size={16} aria-hidden="true" />
                重命名
              </button>
              <button
                className="row favorite-delete"
                disabled={disabled}
                onClick={() => {
                  if (
                    window.confirm(
                      "删除「" +
                        current.name +
                        "」？其中的商铺将移到未分类，收藏会保留。",
                    )
                  )
                    save.mutate(
                      { ...current, remove: true },
                      { onSuccess: () => select("") },
                    );
                }}
              >
                <Trash2 size={16} aria-hidden="true" />
                删除分类
              </button>
            </>
          )}
        </div>
      )}
    </div>
  );
}
