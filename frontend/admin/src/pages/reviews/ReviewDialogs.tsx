import { useState } from "react";
import { Dialog } from "../../components/ui/Dialog";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { label, REVIEW_HIDDEN_REASON, REVIEW_HIDE_CHOICE } from "../../config/codes";
import { shortDateTime } from "../../lib/format";
import { pendingTargets, photoSrc, resultText, reviewCall, targetName, useReviewAction, type Moderation, type ReviewDetail, type ReviewPhoto } from "../../lib/reviews";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import own from "./Reviews.module.css";

// 상품평 처리 창 (22번, 태그 트리 01 3-6). 행 버전은 지금 읽은 상세의 것을 보낸다.
type Props = { d: ReviewDetail; onClose: () => void; onDone: (text: string) => void };
const MAX = 167;

const Summary = ({ d }: { d: ReviewDetail }) => <p className={form.small}>상품평 {d.reviewId} · {d.product.productName} · {d.rating}점 · {(d.body ?? "내용 없음").slice(0, 40)}</p>;

/** 숨기기, 관리자 삭제, 사진 숨기기: 사유 + 상세(기타면 필수) */
export function HideDialog({ d, kind, photo, onClose, onDone }: Props & { kind: "hide" | "delete" | "photo"; photo?: ReviewPhoto }) {
  const [reason, setReason] = useState("");
  const [detail, setDetail] = useState("");
  const [typed, setTyped] = useState("");
  const t = {
    hide: { title: "상품평 숨기기", ok: "숨기기", path: "hide", done: "상품평을 숨겼습니다." },
    delete: { title: "상품평 삭제", ok: "되돌릴 수 없게 삭제", path: "delete", done: "상품평을 삭제했습니다." },
    photo: { title: "사진 숨기기", ok: "사진 숨기기", path: `media/${photo?.mediaId}/hide`, done: "사진을 숨겼습니다. 상품평은 그대로 보입니다." },
  }[kind];
  const m = useReviewAction(() => reviewCall(d.reviewId, t.path, { reason, detail: detail.trim() || null, rowVersion: d.rowVersion }), () => onDone(t.done));
  const ok = reason !== "" && (reason !== "OTHER" || detail.trim() !== "") && (kind !== "delete" || typed.trim() === String(d.reviewId));
  return (
    <FormDialog id="review-hide" title={t.title} okText={t.ok} ok={ok} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <Summary d={d} />
      {photo && <img className={own.big} src={photoSrc(d.reviewId, photo.mediaId)} alt="숨길 사진" />}
      <SelectField label="사유 (필수)" value={reason} onChange={setReason} list={REVIEW_HIDE_CHOICE} empty="고르세요" />
      <MemoField label={reason === "OTHER" ? "상세 (필수)" : "상세"} value={detail} onChange={setDetail} maxLength={MAX} />
      {kind === "delete" && (
        <label className={form.field}>
          <span>삭제하면 되돌릴 수 없습니다. 확인하려면 상품평 번호 {d.reviewId}을(를) 적으세요</span>
          <input className={form.control} value={typed} onChange={(e) => setTyped(e.target.value)} autoComplete="off" />
        </label>
      )}
    </FormDialog>
  );
}

export function RepublishDialog({ d, onClose, onDone }: Props) {
  const [comment, setComment] = useState("");
  const m = useReviewAction(() => reviewCall(d.reviewId, "republish", { comment: comment.trim(), rowVersion: d.rowVersion }), (r) => onDone(resultText(r.status === "PUBLISHED" ? "상품평을 다시 게시했습니다." : "처리를 저장했습니다.", r)));
  return (
    <FormDialog id="review-republish" title="다시 게시" okText="다시 게시" ok={comment.trim() !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <Summary d={d} />
      <MemoField label="까닭 (필수)" value={comment} onChange={setComment} maxLength={MAX} />
    </FormDialog>
  );
}

/** 신고 처리: 대상 하나씩. 이 창에서 본 신고만 처리하고, 그사이 새 신고가 오면 확인하기 전에는 보내지 않는다 */
export function ReportDialog({ d, onClose, onDone }: Props) {
  const targets = pendingTargets(d);
  const [key, setKey] = useState(targets[0]?.key ?? "");
  const [seen, setSeen] = useState<Record<string, number[]>>(() => Object.fromEntries(targets.map((t) => [t.key, t.reports.map((r) => r.reportId)])));
  const [result, setResult] = useState<"" | "accept" | "dismiss">("");
  const [reason, setReason] = useState("");
  const [comment, setComment] = useState("");
  const [fake, setFake] = useState<number[]>([]);
  const cur = targets.find((t) => t.key === key);
  const now = cur?.reports.map((r) => r.reportId) ?? [];
  const ids = seen[key] ?? [];
  const changed = !!cur && (now.length !== ids.length || now.some((x) => !ids.includes(x)));
  const m = useReviewAction(
    () => reviewCall(d.reviewId, `reports/${result}`, {
      target: cur!.target, mediaId: cur!.mediaId, seenReportIds: ids, rowVersion: d.rowVersion,
      ...(result === "accept" ? { reason } : { comment: comment.trim(), falseReportIds: fake.filter((x) => ids.includes(x)) }),
    }),
    (r) => onDone(resultText(`${targetName(cur!, d)} 신고를 ${result === "accept" ? "인정" : "기각"}했습니다.`, r)),
  );
  const ok = !!cur && !changed && (result === "accept" ? reason !== "" : result === "dismiss" && comment.trim() !== "");
  const radio = (name: string, value: string, now: string, on: (v: string) => void, text: string) => (
    <label key={value} className={form.check}>
      <input type="radio" name={name} checked={now === value} onChange={() => on(value)} />
      {text}
    </label>
  );
  return (
    <FormDialog id="review-report" title="신고 처리" okText="처리" ok={ok} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)} wide>
      <Summary d={d} />
      {!cur && <p className={form.notice} role="status">이 대상의 처리할 신고가 없습니다. 다른 관리자가 먼저 처리했을 수 있습니다.</p>}
      <fieldset className={form.fieldset}>
        <legend className={form.legend}>어느 신고를 처리하나요</legend>
        <div className={styles.checkList}>
          {targets.map((t) => radio("target", t.key, key, (v) => { setKey(v); setFake([]); }, `${targetName(t, d)} · 신고한 회원 ${new Set(t.reports.map((r) => r.reporterMemberNo ?? r.reportId)).size}명`))}
        </div>
      </fieldset>
      {cur?.target === "MEDIA" && d.photos.some((p) => p.mediaId === cur.mediaId && p.status === "PUBLISHED" && p.inspection === "PASSED") && <img className={own.big} src={photoSrc(d.reviewId, cur.mediaId!)} alt={`신고된 ${targetName(cur, d)}`} />}
      {changed && (
        <p className={form.alert} role="alert">
          창을 연 뒤 신고가 바뀌었습니다. 아래 목록을 확인하세요.{" "}
          <button type="button" className={form.textLink} onClick={() => setSeen((s) => ({ ...s, [key]: now }))}>확인했습니다</button>
        </p>
      )}
      {cur && (
        <ul className={own.reports} aria-label="처리할 신고">
          {cur.reports.map((r) => (
            <li key={r.reportId}>
              {shortDateTime(r.reportedAt)} · {label(REVIEW_HIDDEN_REASON, r.reason)}{r.detail && ` · ${r.detail}`}{r.beforeLastEdit && " · 글을 고치기 전의 신고"}
              {result === "dismiss" && (
                <label className={form.check}>
                  <input type="checkbox" checked={fake.includes(r.reportId)} onChange={(e) => setFake((f) => (e.target.checked ? [...f, r.reportId] : f.filter((x) => x !== r.reportId)))} />
                  고의적인 허위 신고
                </label>
              )}
            </li>
          ))}
        </ul>
      )}
      <fieldset className={form.fieldset}>
        <legend className={form.legend}>결과</legend>
        <div className={styles.checkList}>
          {radio("result", "accept", result, () => setResult("accept"), cur?.target === "MEDIA" ? "인정 (그 사진만 숨김)" : "인정 (상품평 숨김)")}
          {radio("result", "dismiss", result, () => setResult("dismiss"), "기각")}
        </div>
      </fieldset>
      {result === "accept" && <SelectField label="숨김 사유 (필수)" value={reason} onChange={setReason} list={REVIEW_HIDE_CHOICE.filter(([c]) => c !== "OTHER")} empty="고르세요" />}
      {result === "dismiss" && (
        <>
          <p className={form.small}>표시하지 않은 신고는 단순 기각입니다. 고의가 분명한 것만 허위 신고로 표시하세요. 허위로 확정된 신고만 그 회원의 제한 기준에 들어갑니다.</p>
          <MemoField label="까닭 (필수)" value={comment} onChange={setComment} maxLength={MAX} />
        </>
      )}
    </FormDialog>
  );
}

export function ObjectionDialog({ d, mod, onClose, onDone }: Props & { mod: Moderation }) {
  const [result, setResult] = useState<"" | "accept" | "reject">("");
  const [why, setWhy] = useState("");
  const m = useReviewAction(
    () => reviewCall(d.reviewId, `objection/${result}`, { resultReason: why.trim() || null, moderationId: mod.moderationId, moderationRowVersion: mod.rowVersion, rowVersion: d.rowVersion }),
    (r) => onDone(result === "accept" ? resultText("이의를 인정했습니다.", r) : "이의를 기각했습니다. 숨김이 유지됩니다."),
  );
  const handled = d.reports.filter((x) => x.target === "BODY");
  return (
    <FormDialog id="review-objection" title="이의 처리" okText="처리" ok={result === "accept" || (result === "reject" && why.trim() !== "")} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <Summary d={d} />
      <p className={styles.lead}>숨김 사유: {label(REVIEW_HIDDEN_REASON, mod.reason)}{mod.detail && ` · ${mod.detail}`}</p>
      <p className={own.text}>{mod.objection?.content ?? "이의 내용이 없습니다."}</p>
      {handled.length > 0 && handled.every((x) => x.result === "DISMISSED") && <p className={form.notice}>이 상품평의 글 신고가 모두 기각됐습니다.</p>}
      <fieldset className={form.fieldset}>
        <legend className={form.legend}>결과</legend>
        <div className={styles.checkList}>
          <label className={form.check}><input type="radio" name="objection" checked={result === "accept"} onChange={() => setResult("accept")} />인정 (다시 게시)</label>
          <label className={form.check}><input type="radio" name="objection" checked={result === "reject"} onChange={() => setResult("reject")} />기각 (숨김 유지)</label>
        </div>
      </fieldset>
      <MemoField label={result === "reject" ? "까닭 (필수, 작성자에게 보임)" : "까닭 (작성자에게 보임)"} value={why} onChange={setWhy} maxLength={MAX} />
    </FormDialog>
  );
}

/** 사진 크게 보기: 처음과 끝에서 멈춤, ←/→ */
export function PhotoDialog({ d, photos, start, onClose }: { d: ReviewDetail; photos: ReviewPhoto[]; start: number; onClose: () => void }) {
  const [n, setN] = useState(start);
  const [failed, setFailed] = useState(0);
  const p = photos[n];
  const move = (by: number) => {
    setFailed(0);
    setN((x) => Math.min(photos.length - 1, Math.max(0, x + by)));
  };
  return (
    <Dialog title={`상품평 사진 ${n + 1} / ${photos.length}`} open onClose={onClose} wide>
      <div onKeyDown={(e) => { if (e.key === "ArrowLeft") move(-1); if (e.key === "ArrowRight") move(1); }}>
        {failed % 2 === 1 ? (
          <p className={form.alert} role="alert">사진을 불러오지 못했습니다. <button type="button" className={form.textLink} onClick={() => setFailed((x) => x + 1)}>다시 시도</button></p>
        ) : (
          <img key={`${p.mediaId}-${failed}`} className={own.big} src={photoSrc(d.reviewId, p.mediaId)} alt={`상품평 사진 ${n + 1}`} onError={() => setFailed((x) => x + 1)} />
        )}
        {photos.length > 1 && (
          <p className={own.nav}>
            <button type="button" className={styles.toolSmall} disabled={n === 0} onClick={() => move(-1)}>이전</button>
            <button type="button" className={styles.toolSmall} disabled={n === photos.length - 1} onClick={() => move(1)}>다음</button>
          </p>
        )}
      </div>
    </Dialog>
  );
}
