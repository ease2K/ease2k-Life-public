import { useId, useRef, useState } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { notify, request, useSession } from "../../api";

export function ReportButton({ blog, comment, author }: { blog: number; comment?: number; author?: number }) {
  const signed = useSession((s) => s.signed);
  // 与关注按钮复用当前用户查询，自己的笔记不展示举报入口。
  const me = useQuery({
    queryKey: ["me"],
    queryFn: () => request<{ id: number }>("/user/me"),
    enabled: signed && !!author,
  });
  const modal = useRef<HTMLDialogElement>(null);
  const title = useId();
  const [reason, setReason] = useState("");
  const path = "/reports/" + blog + (comment ? "/comments/" + comment : "");
  const action = useMutation({
    mutationFn: () => request(path, undefined, "POST", { reason: reason.trim() }),
    onSuccess: () => {
      modal.current?.close();
      notify("举报已提交，平台将核查处理");
    },
  });
  if (!signed || (author && (!me.data || me.data.id === author))) return null;
  return (
    <>
      <button type="button" className="muted text-sm" disabled={action.isSuccess}
        onClick={() => modal.current?.showModal()}>
        {action.isSuccess ? "已举报" : comment ? "举报" : "举报笔记"}
      </button>
      <dialog ref={modal} aria-labelledby={title} className="report-dialog"
        onCancel={(event) => { if (action.isPending) event.preventDefault(); }}>
        <form onSubmit={(event) => {
          event.preventDefault();
          if (reason.trim() && !action.isPending) action.mutate();
        }}>
          <h2 id={title}>{comment ? "举报评论" : "举报笔记"}</h2>
          <label>举报原因
            <textarea required value={reason} rows={4} maxLength={300} disabled={action.isPending}
              placeholder="请说明具体问题，避免填写联系方式等个人信息"
              onChange={(event) => setReason(event.target.value)} />
          </label>
          {action.error && <p role="alert">{action.error.message}</p>}
          <div className="between">
            <button type="button" disabled={action.isPending} onClick={() => modal.current?.close()}>取消</button>
            <button className="primary" disabled={!reason.trim() || action.isPending}>
              {action.isPending ? "提交中…" : "提交举报"}
            </button>
          </div>
        </form>
      </dialog>
    </>
  );
}
