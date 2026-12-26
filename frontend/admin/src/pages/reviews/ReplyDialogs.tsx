import { useState } from "react";
import { MemoField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { label, REVIEW_HIDDEN_REASON } from "../../config/codes";
import type { AccessReason } from "../../lib/accessReason";
import { shortDateTime } from "../../lib/format";
import { replyReports, reviewCall, useReviewAction, type ReviewDetail } from "../../lib/reviews";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import own from "./Reviews.module.css";

// 판매자 답글의 창 셋 (22번, 태그 트리 12 2-2, 서버 ReviewReplyService 18번).
// 처리할 신고가 있을 때 고치거나 내리면 신고를 인정한 것이 된다. 그래서 창을 연 때 본 신고만 보내고, 더 왔으면 확인을 받는다.
type Props = { d: ReviewDetail; reason: AccessReason; onClose: () => void; onDone: (text: string) => void };

/** 창을 연 때의 판과 신고. 그사이 바뀌면 확인하기 전에는 보내지 않는다 */
function useSeen(d: ReviewDetail) {
  const now = { ver: d.rowVersion, ids: replyReports(d).map((r) => r.reportId), text: d.sellerReply?.text ?? null, body: d.body };
  const [seen, setSeen] = useState(now);
  return { seen, moved: now.ver !== seen.ver || now.ids.join() !== seen.ids.join(), confirm: () => setSeen(now) };
}

function Context({ d, s }: { d: ReviewDetail; s: ReturnType<typeof useSeen> }) {
  const reports = replyReports(d);
  return (
    <>
      <p className={form.small}>{d.product.productName} · {d.rating}점</p>
      <p className={own.text}>{d.body ?? "내용 없음"}</p>
      {d.sellerReply && <><p className={form.small}>지금 답글</p><p className={own.text}>{d.sellerReply.text}</p></>}
      {reports.length > 0 && <ul className={own.reports} aria-label="처리할 답글 신고">{reports.map((r) => <li key={r.reportId}>{shortDateTime(r.reportedAt)} · {label(REVIEW_HIDDEN_REASON, r.reason)}{r.detail && ` · ${r.detail}`}</li>)}</ul>}
      {s.moved && (
        <p className={form.alert} role="alert">
          창을 연 뒤 상품평, 답글, 신고 가운데 바뀐 것이 있습니다. 위의 내용을 확인하세요.{" "}
          <button type="button" className={form.textLink} onClick={s.confirm}>확인했습니다</button>
        </p>
      )}
    </>
  );
}

export function ReplyDialog({ d, reason, onClose, onDone }: Props) {
  const s = useSeen(d);
  const [had] = useState(!!d.sellerReply);
  const [text, setText] = useState(d.sellerReply?.text ?? "");
  const [why, setWhy] = useState("");
  const editing = !!d.sellerReply;
  const m = useReviewAction(() => reviewCall(d.reviewId, "reply", { content: text.trim(), reason: why.trim() || null, seenReportIds: s.seen.ids, rowVersion: s.seen.ver }, reason, "PUT"), () => onDone(editing ? "답글을 고쳤습니다." : "답글을 달았습니다."));
  const ok = !s.moved && text.trim() !== "" && text.trim() !== d.sellerReply?.text && (!editing || why.trim() !== "");
  return (
    <FormDialog id="review-reply" title={editing ? "답글 고치기" : "답글 쓰기"} okText={editing ? "고친 답글 저장" : "답글 달기"} ok={ok} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)} wide>
      <Context d={d} s={s} />
      {had !== editing && <p className={form.notice}>{editing ? "다른 관리자가 먼저 답글을 달았습니다. 저장하면 그 답글을 고칩니다." : "그사이 답글이 내려갔습니다. 저장하면 새 답글이 됩니다."}</p>}
      <MemoField label="답글 (필수)" value={text} onChange={setText} maxLength={1000} />
      {editing && <MemoField label="고치는 까닭 (필수)" value={why} onChange={setWhy} maxLength={167} />}
      <p className={form.small}>모든 고객에게 보입니다. 회원번호, 주문번호, 연락처를 적지 마세요.</p>
      {s.seen.ids.length > 0 && <p className={form.small}>저장하면 처리할 신고 {s.seen.ids.length}건을 인정한 것으로 끝냅니다.</p>}
    </FormDialog>
  );
}

export function ReplyRemoveDialog({ d, reason, onClose, onDone }: Props) {
  const s = useSeen(d);
  const [why, setWhy] = useState("");
  const m = useReviewAction(() => reviewCall(d.reviewId, "reply/remove", { reason: why.trim(), seenReportIds: s.seen.ids, rowVersion: s.seen.ver }, reason), () => onDone("답글을 내렸습니다."));
  return (
    <FormDialog id="review-reply-remove" title="답글 내리기" okText="답글 내리기" ok={!s.moved && !!d.sellerReply && why.trim() !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <Context d={d} s={s} />
      <MemoField label="까닭 (필수)" value={why} onChange={setWhy} maxLength={167} />
      <p className={form.small}>답글이 고객 화면에서 사라집니다. 고객의 상품평은 그대로 보입니다.</p>
      {s.seen.ids.length > 0 && <p className={form.small}>처리할 신고 {s.seen.ids.length}건을 인정한 것으로 끝냅니다.</p>}
    </FormDialog>
  );
}

export function ReplyDismissDialog({ d, reason, onClose, onDone }: Props) {
  const s = useSeen(d);
  const [comment, setComment] = useState("");
  const [fake, setFake] = useState<number[]>([]);
  const hidden = !!d.sellerReply?.hiddenAt;
  const list = replyReports(d).filter((r) => s.seen.ids.includes(r.reportId));
  const none = hidden && s.seen.ids.length === 0;   // 신고가 모두 거두어진 숨김
  const m = useReviewAction(() => reviewCall(d.reviewId, "reply/reports/dismiss", { seenReportIds: s.seen.ids, falseReportIds: fake.filter((x) => s.seen.ids.includes(x)), comment: comment.trim(), rowVersion: s.seen.ver }, reason),
    (r) => onDone(none ? "답글을 다시 보이게 했습니다." : r.sellerReply?.hiddenAt ? "신고를 기각했습니다. 답글은 아직 숨김입니다." : hidden ? "신고를 기각했습니다. 답글이 다시 보입니다." : "신고를 기각했습니다."));
  return (
    <FormDialog id="review-reply-dismiss" title={none ? "확인하고 다시 보이기" : hidden ? "신고 기각하고 다시 보이기" : "답글 신고 기각"} okText={none ? "다시 보이기" : "기각"} ok={!s.moved && (none || list.length > 0) && comment.trim() !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <Context d={d} s={s} />
      {none && <p className={form.small}>처리할 신고는 없습니다. 신고한 회원이 거두었어도 가린 답글은 저절로 보이지 않습니다.</p>}
      {!none && <fieldset className={form.fieldset}>
        <legend className={form.legend}>거짓 신고라고 판단한 것 (없으면 비워 둠)</legend>
        <div className={styles.checkList}>{list.map((r) => <label key={r.reportId} className={form.check}><input type="checkbox" checked={fake.includes(r.reportId)} onChange={(e) => setFake((o) => (e.target.checked ? [...o, r.reportId] : o.filter((x) => x !== r.reportId)))} />{r.reporterMemberNo ?? "-"} · {label(REVIEW_HIDDEN_REASON, r.reason)}</label>)}</div>
      </fieldset>}
      <MemoField label="까닭 (필수)" value={comment} onChange={setComment} maxLength={167} />
    </FormDialog>
  );
}
