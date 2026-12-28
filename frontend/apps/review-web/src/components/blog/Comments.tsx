import { ReportButton } from "./ReportButton";
import { LoadError } from "../common/ui";
import { createContext, useContext, useState } from "react";
import { useStore } from "zustand";
import { createCommentDrafts } from "../../utils/commentDrafts";
import { useInfiniteQuery, useMutation } from "@tanstack/react-query";
import { Link } from "react-router-dom";
import { Heart, ChevronDown, ChevronUp } from "lucide-react";
import { client, notify, request, useSession } from "../../api";

type Item = {
  id: number;
  userId?: number;
  name?: string;
  content?: string;
  parentId: number;
  answerId: number;
  answerName?: string;
  liked: number;
  isLike: boolean;
  mine: boolean;
  deleted: boolean;
  createTime: string;
  replies: number;
};
type Page = { items: Item[]; total: number; hasMore: boolean };
type Sort = "latest" | "hot";
const base = "/blog-comments";
const DraftContext = createContext<ReturnType<typeof createCommentDrafts> | null>(null);

function useDrafts() {
  const drafts = useContext(DraftContext);
  if (!drafts) throw Error("评论区未初始化");
  return drafts;
}

// 楼层和回复共享刷新范围，增删后同步详情页的评论总数。
async function refresh(blog: number) {
  await Promise.all([
    client.invalidateQueries({ queryKey: [base, blog] }),
    client.invalidateQueries({ queryKey: ["/blog", blog] }),
  ]);
}

function Composer({
  blog,
  target,
  done,
}: {
  blog: number;
  target?: Item;
  done: () => void;
}) {
  const drafts = useDrafts();
  const id = target?.id ?? 0;
  const draft = useStore(drafts.store, (state) => state.get(id));
  const content = draft?.content ?? "";
  const pending = !!draft?.pending;
  const action = useMutation({
    mutationFn: (text: string) =>
      request<number>(base + "/" + blog, undefined, "POST", {
        content: text,
        answerId: target?.id,
      }),
    onSuccess: async () => {
      drafts.finish(id, true);
      done();
      await refresh(blog);
    },
    onError: (e) => {
      drafts.finish(id, false);
      notify(e.message);
    },
  });
  const label = target ? "回复 " + (target.name || "用户") : "写下你的评论";
  return (
    <form
      className="my-4"
      onSubmit={(e) => {
        e.preventDefault();
        const text = drafts.begin(id);
        if (text) action.mutate(text);
      }}
    >
      <textarea
        aria-label={label}
        placeholder={label}
        autoFocus={!!target}
        rows={2}
        maxLength={255}
        value={content}
        disabled={pending}
        onChange={(e) => drafts.edit(id, e.target.value)}
      />
      <div className="between mt-2">
        <span className="muted text-sm">{content.length} / 255</span>
        <button
          className="primary"
          disabled={!content.trim() || pending}
        >
          {pending ? "发送中…" : target ? "发送回复" : "发表评论"}
        </button>
      </div>
    </form>
  );
}

function CommentRow({ blog, item }: { blog: number; item: Item }) {
  const signed = useSession((s) => s.signed);
  const drafts = useDrafts();
  const hasDraft = useStore(drafts.store, (state) => state.has(item.id));
  const [reply, setReply] = useState(false);
  const [open, setOpen] = useState(false);
  const path = base + "/" + blog + "/item/" + item.id;
  const action = useMutation({
    mutationFn: (kind: "like" | "delete") =>
      kind === "delete"
        ? request(path, undefined, "DELETE")
        : request(path + "/like", { liked: !item.isLike }, "PUT"),
    onSuccess: (_, kind) =>
      kind === "delete"
        ? refresh(blog)
        : client.invalidateQueries({ queryKey: [base, blog] }),
    onError: (e) => notify(e.message),
  });
  const heart = (
    <>
      <Heart size={15} fill={item.isLike ? "currentColor" : "none"} />
      {item.liked || "赞"}
    </>
  );
  return (
    <li className="border-t border-[var(--line)] py-4">
      {item.deleted ? (
        <p className="muted">原评论已删除</p>
      ) : (
        <>
          <div className="row flex-wrap text-sm">
            <Link
              className="font-medium hover:underline"
              to={"/users/" + item.userId}
            >
              {item.name || "用户"}
            </Link>
            {item.parentId > 0 && item.answerId !== item.parentId && (
              <span className="muted">
                回复 {item.answerName || "已删除的评论"}
              </span>
            )}
            <time className="muted ml-auto" dateTime={item.createTime}>
              {item.createTime?.replace("T", " ").slice(0, 16)}
            </time>
          </div>
          <p className="my-2 whitespace-pre-wrap leading-6">{item.content}</p>
          <div className="row muted gap-5 text-sm">
            {signed ? (
              <>
                <button
                  type="button"
                  className={item.isLike ? "row link" : "row"}
                  aria-pressed={item.isLike}
                  aria-label={item.isLike ? "取消评论点赞" : "点赞评论"}
                  disabled={action.isPending}
                  onClick={() => action.mutate("like")}
                >
                  {heart}
                </button>
                <button aria-expanded={reply} onClick={() => setReply(!reply)}>
                  {reply ? "收起输入框" : hasDraft ? "继续回复" : "回复"}
                </button>
                {!item.mine && <ReportButton blog={blog} comment={item.id} />}
                {item.mine && (
                  <button
                    className="ml-auto"
                    disabled={action.isPending}
                    onClick={() => {
                      if (
                        window.confirm(
                          "确定删除这条评论吗？其他人的回复会保留。",
                        )
                      )
                        action.mutate("delete");
                    }}
                  >
                    删除
                  </button>
                )}
              </>
            ) : (
              <Link className="row" to="/login" state={{ back: true }}>
                {heart} · 登录后回复
              </Link>
            )}
          </div>
          {signed && reply && (
            <Composer
              blog={blog}
              target={item}
              done={() => {
                setReply(false);
                setOpen(true);
              }}
            />
          )}
        </>
      )}
      {/* 回复始终只展开一层，直接回复对象通过名字区分。 */}
      {!item.parentId && item.replies > 0 && (
        <>
          <button
            className="row link mt-3 text-sm"
            aria-expanded={open}
            onClick={() => setOpen(!open)}
          >
            {open ? <ChevronUp size={15} /> : <ChevronDown size={15} />}
            {open ? "收起回复" : "展开 " + item.replies + " 条回复"}
          </button>
          {open && (
            <div className="mt-3 border-l-2 border-[var(--line)] pl-4">
              <Thread blog={blog} parent={item.id} />
            </div>
          )}
        </>
      )}
    </li>
  );
}

function Thread({ blog, parent = 0 }: { blog: number; parent?: number }) {
  const signed = useSession((s) => s.signed);
  const [sort, setSort] = useState<Sort>("latest");
  const q = useInfiniteQuery({
    queryKey: [base, blog, parent, sort, signed],
    initialPageParam: 1,
    queryFn: ({ pageParam, signal }) =>
      request<Page>(
        base + "/of/" + blog,
        { parent, sort, current: pageParam },
        "GET",
        undefined,
        signal,
      ),
    getNextPageParam: (last, pages) =>
      last.hasMore ? pages.length + 1 : undefined,
    staleTime: 0,
  });
  const first = q.data?.pages[0];
  const items = q.data?.pages.flatMap((page) => page.items) || [];
  return (
    <>
      {!parent && (
        <>
          <div className="between">
            <h2>评论 {first?.total}</h2>
            <div className="row muted gap-4">
              {(["latest", "hot"] as const).map((value) => (
                <button
                  key={value}
                  className={sort === value ? "link" : ""}
                  aria-pressed={sort === value}
                  onClick={() => setSort(value)}
                >
                  {value === "latest" ? "最新" : "热门"}
                </button>
              ))}
            </div>
          </div>
          {signed ? (
            <Composer blog={blog} done={() => setSort("latest")} />
          ) : (
            <p className="muted my-5">
              <Link to="/login" state={{ back: true }} className="link">
                登录
              </Link>{" "}
              后参与讨论
            </p>
          )}
        </>
      )}
      {q.isPending && <p className="life-loading" role="status">正在加载…</p>}
      {first && !items.length && (
        <p className="muted">
          {parent ? "暂无回复" : "还没有评论，来分享你的看法吧"}
        </p>
      )}
      <ul>
        {items.map((item) => (
          <CommentRow key={item.id} blog={blog} item={item} />
        ))}
      </ul>
      {q.isError && !q.isFetchNextPageError && (
        <LoadError message={parent ? "回复加载失败。" : "评论加载失败。"} q={q} />
      )}
      {q.hasNextPage && (
        <button
          className="link"
          disabled={q.isFetching}
          onClick={() => q.fetchNextPage()}
        >
          {q.isFetching
            ? "正在加载…"
            : q.isFetchNextPageError
              ? "重新加载"
              : parent
                ? "更多回复"
                : "更多评论"}
        </button>
      )}
    </>
  );
}

function Discussion({ blog }: { blog: number }) {
  const [drafts] = useState(createCommentDrafts);
  return (
    <DraftContext.Provider value={drafts}>
      <Thread blog={blog} />
    </DraftContext.Provider>
  );
}

export function Comments({ blog }: { blog: number }) {
  const signed = useSession((s) => s.signed);
  return (
    <section aria-label="笔记评论">
      <Discussion key={`${blog}-${signed}`} blog={blog} />
    </section>
  );
}
