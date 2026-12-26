import { useState } from "react";
import { Dialog } from "../../components/ui/Dialog";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { label, REVIEW_HIDDEN_REASON, REVIEW_HIDE_CHOICE, REVIEW_RIGHTS_NOTIFY } from "../../config/codes";
import type { AccessReason } from "../../lib/accessReason";
import { dateTime, shortDateTime } from "../../lib/format";
import { toServerTime } from "../../lib/prices";
import { pendingTargets, photoView, resultText, rightsTarget, reviewCall, targetName, useReviewAction, type Moderation, type ReviewDetail, type ReviewPhoto, type RightsRequest } from "../../lib/reviews";
import { ReviewPhotoImage } from "./ReviewPhotoImage";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import own from "./Reviews.module.css";

// 상품평 처리 창 (22번, 태그 트리 01 3-6). 행 버전은 지금 읽은 상세의 것을 보낸다.
type Props = { d: ReviewDetail; reason: AccessReason; onClose: () => void; onDone: (text: string) => void };
const MAX = 167;

const Summary = ({ d }: { d: ReviewDetail }) => <p className={form.small}>상품평 {d.reviewId} · {d.product.productName} · {d.rating}점 · {(d.body ?? "내용 없음").slice(0, 40)}</p>;

/** 숨기기, 관리자 삭제, 사진 숨기기: 사유 + 상세(기타면 필수) */
export function HideDialog({ d, reason: access, kind, photo, onClose, onDone }: Props & { kind: "hide" | "delete" | "photo"; photo?: ReviewPhoto }) {
  const [reason, setReason] = useState("");
  const [detail, setDetail] = useState("");
  const [typed, setTyped] = useState("");
  const t = {
    hide: { title: "상품평 숨기기", ok: "숨기기", path: "hide", done: "상품평을 숨겼습니다." },
    delete: { title: "상품평 삭제", ok: "되돌릴 수 없게 삭제", path: "delete", done: "상품평을 삭제했습니다." },
    photo: { title: "사진 숨기기", ok: "사진 숨기기", path: `media/${photo?.mediaId}/hide`, done: "사진을 숨겼습니다. 상품평은 그대로 보입니다." },
  }[kind];
  const m = useReviewAction(() => reviewCall(d.reviewId, t.path, { reason, detail: detail.trim() || null, rowVersion: d.rowVersion }, access), () => onDone(t.done));
  const ok = reason !== "" && (reason !== "OTHER" || detail.trim() !== "") && (kind !== "delete" || typed.trim() === String(d.reviewId));
  return (
    <FormDialog id="review-hide" title={t.title} okText={t.ok} ok={ok} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <Summary d={d} />
      {photo && photoView(d, photo) !== "none" && <ReviewPhotoImage className={own.big} d={d} p={photo} alt="숨길 사진" />}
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

export function RepublishDialog({ d, reason: access, onClose, onDone }: Props) {
  const [comment, setComment] = useState("");
  const m = useReviewAction(() => reviewCall(d.reviewId, "republish", { comment: comment.trim(), rowVersion: d.rowVersion }, access), (r) => onDone(resultText(r.status === "PUBLISHED" ? "상품평을 다시 게시했습니다." : "처리를 저장했습니다.", r)));
  return (
    <FormDialog id="review-republish" title="다시 게시" okText="다시 게시" ok={comment.trim() !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <Summary d={d} />
      <MemoField label="까닭 (필수)" value={comment} onChange={setComment} maxLength={MAX} />
    </FormDialog>
  );
}

/** 신고 처리: 대상 하나씩. 이 창에서 본 신고만 처리하고, 그사이 새 신고가 오면 확인하기 전에는 보내지 않는다 */
export function ReportDialog({ d, reason: access, onClose, onDone }: Props) {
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
    }, access),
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
      {cur?.target === "MEDIA" && d.photos.filter((p) => p.mediaId === cur.mediaId && photoView(d, p) !== "none").map((p) => <ReviewPhotoImage key={p.mediaId} className={own.big} d={d} p={p} alt={`신고된 ${targetName(cur, d)}`} />)}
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

export function ObjectionDialog({ d, reason: access, mod, onClose, onDone }: Props & { mod: Moderation }) {
  const [result, setResult] = useState<"" | "accept" | "reject">("");
  const [why, setWhy] = useState("");
  // 이 창을 연 때 본 신고. 인정하면 서버가 이것만 함께 기각하고, 그사이 온 신고는 남긴다
  const [seen] = useState(() => d.reports.filter((r) => r.result === "PENDING" && r.target !== "SELLER_REPLY" && r.mediaId === mod.mediaId).map((r) => r.reportId));
  const m = useReviewAction(
    () => reviewCall(d.reviewId, `objection/${result}`, { resultReason: why.trim() || null, moderationId: mod.moderationId, moderationRowVersion: mod.rowVersion, seenReportIds: seen, rowVersion: d.rowVersion }, access),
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
  const p = photos[n];
  const move = (by: number) => setN((x) => Math.min(photos.length - 1, Math.max(0, x + by)));
  return (
    <Dialog title={`상품평 사진 ${n + 1} / ${photos.length}`} open onClose={onClose} wide>
      <div onKeyDown={(e) => { if (e.key === "ArrowLeft") move(-1); if (e.key === "ArrowRight") move(1); }}>
        <ReviewPhotoImage key={p.mediaId} className={own.big} d={d} p={p} alt={`상품평 사진 ${n + 1}`} />
        {photoView(d, p) === "ask" && <p className={form.small}>가린 사진입니다. 이 사진을 본 사람과 때, 사유가 기록에 남았습니다.</p>}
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

// ---- 권리침해 요청 (PM-416 A). 신청인의 이름과 연락처는 받지 않는다

export function RightsStartDialog({ d, reason: access, onClose, onDone }: Props) {
  const [target, setTarget] = useState("BODY");
  const [at, setAt] = useState("");
  const [detail, setDetail] = useState("");
  const list = [["BODY", "상품평 전체"] as const, ...d.photos.map((p, n) => [String(p.mediaId), `사진 ${n + 1}`, p.status] as const).filter(([, , s]) => s === "PUBLISHED").map(([v, t]) => [v, t] as const)];
  const m = useReviewAction(() => reviewCall(d.reviewId, "rights", { mediaId: target === "BODY" ? null : Number(target), receivedAt: toServerTime(at), detail: detail.trim(), rowVersion: d.rowVersion }, access), () => onDone("권리침해 요청을 적고 가렸습니다. 작성자에게는 서버가 알립니다."));
  return (
    <FormDialog id="review-rights" title="권리침해로 가리기" okText="적고 가리기" ok={at !== "" && detail.trim() !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <Summary d={d} />
      <SelectField label="가릴 것" value={target} onChange={setTarget} list={list} />
      <label className={form.field}><span>요청을 받은 때 (필수)</span><input type="datetime-local" className={form.control} value={at} onChange={(e) => setAt(e.target.value)} /></label>
      <MemoField label="요청 내용 (필수)" value={detail} onChange={setDetail} maxLength={MAX} />
      <p className={form.small}>신청인의 이름과 연락처는 적지 마세요.</p>
    </FormDialog>
  );
}

export function RightsJudgeDialog({ d, reason: access, onClose, onDone }: Props) {
  const list = d.rightsRequests.filter((x) => x.state === "ACTIVE");
  const [id, setId] = useState(String(list[0]?.moderationId ?? ""));
  const [result, setResult] = useState<"" | "REMOVE" | "RESTORE">("");
  const [why, setWhy] = useState("");
  const [typed, setTyped] = useState("");
  const cur = list.find((x) => String(x.moderationId) === id);
  const m = useReviewAction(() => reviewCall(d.reviewId, "rights/judge", { moderationId: Number(id), result, resultReason: why.trim(), rowVersion: d.rowVersion }, access), (r) => onDone(result === "REMOVE" ? `${rightsTarget(cur!, d)}을(를) 지웠습니다.` : resultText("권리침해 심사를 마쳤습니다.", r)));
  return (
    <FormDialog id="review-rights-judge" title="권리침해 심사" okText={result === "REMOVE" ? "되돌릴 수 없게 지우기" : "심사 저장"} ok={!!cur && result !== "" && why.trim() !== "" && (result !== "REMOVE" || typed.trim() === String(d.reviewId))} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <Summary d={d} />
      <SelectField label="요청" value={id} onChange={setId} list={list.map((x) => [String(x.moderationId), `${rightsTarget(x, d)} · ${dateTime(x.receivedAt)} 접수`])} />
      {cur && <p className={own.text}>{cur.reason ?? "요청 내용이 없습니다."}</p>}
      <fieldset className={form.fieldset}>
        <legend className={form.legend}>결과</legend>
        <div className={styles.checkList}>
          <label className={form.check}><input type="radio" name="rights" checked={result === "REMOVE"} onChange={() => setResult("REMOVE")} />권리침해가 맞음 (지우기)</label>
          <label className={form.check}><input type="radio" name="rights" checked={result === "RESTORE"} onChange={() => setResult("RESTORE")} />권리침해가 아님 (다시 보이기)</label>
        </div>
      </fieldset>
      <MemoField label="판단한 까닭 (필수)" value={why} onChange={setWhy} maxLength={MAX} />
      {result === "REMOVE" && <label className={form.field}><span>지우면 되돌릴 수 없습니다. 확인하려면 상품평 번호 {d.reviewId}을(를) 적으세요</span><input className={form.control} value={typed} onChange={(e) => setTyped(e.target.value)} autoComplete="off" /></label>}
    </FormDialog>
  );
}

export function RightsNotifiedDialog({ d, reason: access, request, onClose, onDone }: Props & { request: RightsRequest }) {
  const [method, setMethod] = useState("");
  const m = useReviewAction(() => reviewCall(d.reviewId, "rights/applicant-notified", { moderationId: request.moderationId, method }, access), () => onDone("신청인에게 알린 것을 적었습니다."));
  return (
    <FormDialog id="review-rights-notified" title="신청인에게 알린 것 적기" okText="적기" ok={method !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>이 화면은 알림을 보내지 않습니다. 담당자가 신청인에게 직접 알린 뒤 적으세요. 때는 지금으로 남습니다.</p>
      <SelectField label="알린 방법 (필수)" value={method} onChange={setMethod} list={REVIEW_RIGHTS_NOTIFY} empty="고르세요" />
    </FormDialog>
  );
}

/** 잘못 거른 도움돼요 되돌리기. 회원번호가 없으면 거른 것 모두 */
export function HelpfulDialog({ d, reason: access, memberNo, onClose, onDone }: Props & { memberNo: string | null }) {
  const [why, setWhy] = useState("");
  const m = useReviewAction(() => reviewCall(d.reviewId, "helpful/restore", { memberNo, reason: why.trim() }, access), () => onDone("거른 도움돼요를 되돌렸습니다."));
  return (
    <FormDialog id="review-helpful" title="도움돼요 되돌리기" okText="되돌리기" ok={why.trim() !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>{memberNo ? `${memberNo}의 도움돼요를` : `거른 도움돼요 ${d.helpful.excludedCount}개를 모두`} 다시 셉니다. 되돌린 것은 다시 거르지 않습니다.</p>
      <MemoField label="까닭 (필수)" value={why} onChange={setWhy} maxLength={MAX} />
    </FormDialog>
  );
}
