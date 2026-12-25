import { useState, type ComponentProps } from "react";
import { useQuery } from "@tanstack/react-query";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { ACCIDENT_CLOSE_REASON, ACCIDENT_DECISION, ACCIDENT_METHOD, ACCIDENT_TYPE } from "../../config/codes";
import {
  acceptAccident, accidentItemName, at, changeAccidentType, claimAccident, closeAccident, CONTENT_MAX, decideAccident, editAccident, fetchAccidentAdmins, isLinked, linkAccidentItems, objectAccident, receiveAccident, requestSupplement, stampAccident, useAccidentAction, wonOf,
  type AccidentDetail, type AccidentKind,
} from "../../lib/accidents";
import { errorText } from "../../lib/errors";
import { num, won } from "../../lib/format";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import own from "./Accidents.module.css";

// 배송 사고 처리 창 (13번, 태그 트리 05 2-4). 행 버전은 늘 지금 읽은 상세의 것을 보낸다: 409 뒤 상세를 다시 읽으면 창과 쓴 글은 그대로 두고 새 버전으로 다시 보낼 수 있다.
type Props = { kind: AccidentKind; detail: AccidentDetail; onClose: () => void; onDone: (text: string) => void };
/** 사고의 처리 창. 사고를 고치면 기다리는 승인 요청이 무효가 되므로 저장하기 전에 알린다 (막지는 않음, 16번 계약) */
function AccidentForm({ detail, children, ...dialogProps }: ComponentProps<typeof FormDialog> & { detail: AccidentDetail }) {
  const waiting = detail.approvals?.pending;
  return (
    <FormDialog {...dialogProps}>
      {waiting && !waiting.stale && <p className={form.alert} role="note">저장하면 기다리는 승인 요청이 무효가 됩니다. 승인이 필요하면 다시 요청해야 합니다.</p>}
      {children}
    </FormDialog>
  );
}

export type Stamp = "notification" | "proof" | "supplement";
const REASON_MAX = 167;

export const DateTimeField = ({ label, value, onChange }: { label: string; value: string; onChange: (v: string) => void }) => (
  <label className={form.field}>
    <span>{label}</span>
    <input type="datetime-local" className={form.control} value={value} onChange={(e) => onChange(e.target.value)} />
  </label>
);
export const DateField = ({ label, value, onChange }: { label: string; value: string; onChange: (v: string) => void }) => (
  <label className={form.field}>
    <span>{label}</span>
    <input type="date" className={form.control} value={value} onChange={(e) => onChange(e.target.value)} />
  </label>
);
export function AdminField({ kind, value, name, onChange }: { kind: AccidentKind; value: string; name?: string | null; onChange: (v: string) => void }) {
  const { data, error } = useQuery({ queryKey: ["accidentAdmins"], queryFn: () => fetchAccidentAdmins(kind), staleTime: 300_000 });
  const list = (data ?? []).map((a) => [String(a.ADMIN_USER_ID), String(a.ADMIN_NM)] as const);
  // 지금 담당이 목록에 없으면(퇴사 등, 또는 목록을 못 읽음) 빈칸으로 보이지 않게 함께 둔다
  const all = value && !list.some(([v]) => v === value) ? [[value, name ?? `관리자 #${value}`] as const, ...list] : list;
  return (
    <>
      <SelectField label="담당" value={value} onChange={onChange} list={all} empty="담당 없음" />
      {error && <p className={form.small}>담당 목록을 읽지 못했습니다. {errorText(error)}</p>}
    </>
  );
}

export function EditDialog({ kind, detail, onClose, onDone }: Props) {
  const a = detail.accident;
  const [content, setContent] = useState(a.accidentCn ?? "");
  const [admin, setAdmin] = useState(a.responsibleAdminUserId ? String(a.responsibleAdminUserId) : "");
  const [first] = useState(a.nextFollowupAt ?? null);
  const [next, setNext] = useState(first?.slice(0, 16) ?? "");
  // 손대지 않은 일시는 받은 값 그대로 보낸다: 지난 일시를 다시 보내 거절되지 않게
  const nextValue = next === "" ? null : next === first?.slice(0, 16) ? first : at(next);
  const m = useAccidentAction(() => editAccident(kind, a.accidentId, { description: content.trim() || null, responsibleAdminId: admin ? Number(admin) : null, nextFollowupAt: nextValue, rowVersion: a.rowVer }), () => onDone("담당과 일정을 고쳤습니다."));
  return (
    <AccidentForm detail={detail} id="accident-edit" title="담당·일정 고치기" okText="저장" ok busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <AdminField kind={kind} value={admin} name={a.responsibleAdminNm} onChange={setAdmin} />
      <DateTimeField label="다음 확인" value={next} onChange={setNext} />
      <MemoField label="내용" value={content} onChange={setContent} maxLength={CONTENT_MAX} />
      <p className={form.small}>고객의 이름과 연락처는 적지 마세요.</p>
    </AccidentForm>
  );
}

export function TypeDialog({ kind, detail, onClose, onDone }: Props) {
  const a = detail.accident;
  const [type, setType] = useState("");
  const [recovered, setRecovered] = useState("");
  const m = useAccidentAction(() => changeAccidentType(kind, a.accidentId, { type, recoveredDt: type === "MISDELIVERY" && recovered ? recovered : null, rowVersion: a.rowVer }), () => onDone("유형을 바꿨습니다. 기한도 다시 계산했습니다."));
  return (
    <AccidentForm detail={detail} id="accident-type" title="유형 바꾸기" okText="바꾸기" ok={type !== "" && type !== a.accidentTypeCd} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <SelectField label="새 유형" value={type} onChange={setType} list={ACCIDENT_TYPE.filter(([v]) => v !== a.accidentTypeCd)} empty="고르세요" />
      {type === "MISDELIVERY" && <DateField label="되찾아 받을 곳에 도착한 날 (모르면 비움)" value={recovered} onChange={setRecovered} />}
    </AccidentForm>
  );
}

export function LinkDialog({ kind, detail, onClose, onDone }: Props) {
  const a = detail.accident, damage = a.accidentTypeCd === "DAMAGE";
  const [picked, setPicked] = useState<number[]>([]);
  // 무엇을 이을 수 있는지는 서버가 다시 본다. 여기서는 고를 수 없는 까닭만 미리 보인다
  const why = (l: AccidentDetail["lines"][number]) =>
    isLinked(l, a.accidentId) ? "이미 이음" : (damage ? l.damageAccidentId : l.lossAccidentId) != null ? "다른 사고에 이음" : (damage ? l.damagedQty : l.lostQty) === 0 ? `확정한 ${damage ? "훼손" : "분실"} 수량 없음` : null;
  const ids = picked.filter((x) => detail.lines.some((l) => l.requestItemId === x && why(l) === null));
  const m = useAccidentAction(() => linkAccidentItems(kind, a.accidentId, { requestItemIds: ids, rowVersion: a.rowVer }), () => onDone("상품을 사고에 이었습니다."));
  return (
    <AccidentForm detail={detail} id="accident-link" title="상품 잇기" okText="잇기" ok={ids.length > 0} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>한 번 이으면 바꿀 수 없습니다.{kind === "shipment" && " 출고 상품 한 줄은 사고 하나에만 이을 수 있습니다."}</p>
      <fieldset className={own.items}>
        <legend className={form.small}>택배사 {damage ? "훼손" : "분실"}로 확정한 상품</legend>
        {detail.lines.map((l) => (
          <label key={l.requestItemId} className={form.check}>
            <input type="checkbox" disabled={why(l) !== null} checked={ids.includes(l.requestItemId)} onChange={(e) => setPicked((x) => (e.target.checked ? [...x, l.requestItemId] : x.filter((y) => y !== l.requestItemId)))} />
            {accidentItemName(l)} · {damage ? `훼손 ${num(l.damagedQty)}` : `분실 ${num(l.lostQty)}`}{why(l) && ` (${why(l)})`}
          </label>
        ))}
      </fieldset>
    </AccidentForm>
  );
}

/** 일시만 받는 처리 셋: 택배사 통지, 서류 제출, 보완 제출 */
export function StampDialog({ kind, detail, step, onClose, onDone }: Props & { step: Stamp }) {
  const [when, setWhen] = useState("");
  const t = {
    notification: { title: "택배사 통지", label: "택배사에 알린 일시 (필수)", done: "택배사에 알린 것을 적었습니다.", lead: "실제로 택배사에 알린 뒤에 적으세요. 이 화면이 택배사에 보내지는 않습니다." },
    proof: { title: "서류 제출", label: "서류를 낸 일시 (필수)", done: "서류 제출을 적었습니다. 배상 기한을 계산했습니다.", lead: "손해를 증명하는 서류를 낸 날부터 배상 기한을 셉니다." },
    supplement: { title: "보완 제출", label: "보완 서류를 낸 일시 (필수)", done: "보완 제출을 적었습니다.", lead: "택배사가 더 달라고 한 서류를 낸 때를 적으세요." },
  }[step];
  const m = useAccidentAction(() => stampAccident(kind, detail.accident.accidentId, step, { at: at(when), rowVersion: detail.accident.rowVer }), () => onDone(t.done));
  return (
    <AccidentForm detail={detail} id="accident-stamp" title={t.title} okText="저장" ok={when !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>{t.lead}</p>
      <DateTimeField label={t.label} value={when} onChange={setWhen} />
    </AccidentForm>
  );
}

export function AcceptDialog({ kind, detail, onClose, onDone }: Props) {
  const [no, setNo] = useState("");
  const [when, setWhen] = useState("");
  const m = useAccidentAction(() => acceptAccident(kind, detail.accident.accidentId, { caseNo: no.trim(), at: at(when), rowVersion: detail.accident.rowVer }), () => onDone("택배사의 접수를 적었습니다."));
  return (
    <AccidentForm detail={detail} id="accident-accept" title="접수 확인" okText="저장" ok={no.trim() !== "" && when !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <label className={form.field}>
        <span>택배사 접수 번호 (필수)</span>
        <input className={form.control} autoComplete="off" maxLength={50} value={no} onChange={(e) => setNo(e.target.value)} />
      </label>
      <DateTimeField label="접수를 확인한 일시 (필수)" value={when} onChange={setWhen} />
    </AccidentForm>
  );
}

export function ClaimDialog({ kind, detail, onClose, onDone }: Props) {
  const [amount, setAmount] = useState("");
  const [when, setWhen] = useState("");
  const [method, setMethod] = useState("");
  const v = wonOf(amount), limit = detail.remainingLimitAmt, over = v !== null && v > limit;
  const m = useAccidentAction(() => claimAccident(kind, detail.accident.accidentId, { amount: v!, at: at(when), expectedMethodCd: method || null, rowVersion: detail.accident.rowVer }), () => onDone(`${won(v)}을 청구한 것으로 적었습니다.`));
  return (
    <AccidentForm detail={detail} id="accident-claim" title="배상 청구" okText="청구" ok={v !== null && v > 0 && !over && when !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>청구할 수 있는 금액 <b>{won(limit)}</b></p>
      <label className={form.field}>
        <span>청구액 (필수, 원)</span>
        <input className={form.control} inputMode="numeric" autoComplete="off" value={amount} aria-invalid={over || undefined} aria-describedby={over ? "accident-claim-over" : undefined} onChange={(e) => setAmount(e.target.value)} />
      </label>
      {over && <p id="accident-claim-over" className={form.small} role="status">청구할 수 있는 금액보다 많습니다.</p>}
      <DateTimeField label="청구 일시 (필수)" value={when} onChange={setWhen} />
      <SelectField label="받을 방법" value={method} onChange={setMethod} list={ACCIDENT_METHOD} empty="아직 모름" />
    </AccidentForm>
  );
}

export function SupplementDialog({ kind, detail, onClose, onDone }: Props) {
  const [when, setWhen] = useState("");
  const [due, setDue] = useState("");
  const m = useAccidentAction(() => requestSupplement(kind, detail.accident.accidentId, { at: at(when), dueDt: due || null, rowVersion: detail.accident.rowVer }), () => onDone("서류 보완 요청을 적었습니다."));
  return (
    <AccidentForm detail={detail} id="accident-supplement" title="보완 요청 받음" okText="저장" ok={when !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <DateTimeField label="요청받은 일시 (필수)" value={when} onChange={setWhen} />
      <DateField label="보완 기한 (알려 주지 않았으면 비움)" value={due} onChange={setDue} />
    </AccidentForm>
  );
}

/** 택배사가 알려 준 결정. correct면 잘못 적은 것을 고친다 (택배사가 마음을 바꾼 것은 이의 제기) */
export function DecisionDialog({ kind, detail, onClose, onDone, correct }: Props & { correct: boolean }) {
  const a = detail.accident, claim = a.compensationClaimAmt ?? 0;
  const [decision, setDecision] = useState(correct ? a.compensationDecisionCd ?? "" : "");
  const [amount, setAmount] = useState(correct && a.compensationDecisionCd === "APPROVED_PARTIAL" ? String(a.compensationApprovedAmt ?? "") : "");
  const [why, setWhy] = useState(correct ? a.compensationRejectionReasonCn ?? "" : "");
  const [when, setWhen] = useState(correct ? a.compensationDecidedAt?.slice(0, 16) ?? "" : "");
  const partial = decision === "APPROVED_PARTIAL", rejected = decision === "REJECTED", typed = wonOf(amount);
  const v = decision === "APPROVED_FULL" ? claim : rejected ? 0 : typed;
  // 전액이면 "일부"가 아니다. 서버도 같은 규칙으로 거절한다
  const bad = partial && typed !== null && (typed <= 0 || typed >= claim), received = a.compensationReceivedAmt ?? 0, less = v !== null && v < received;
  const same = correct && when === a.compensationDecidedAt?.slice(0, 16);
  const m = useAccidentAction(() => decideAccident(kind, a.accidentId, { decisionCd: decision, approvedAmt: v!, rejectionReason: rejected ? why.trim() : null, at: same ? a.compensationDecidedAt! : at(when), rowVersion: a.rowVer }, correct),
    () => onDone(correct ? "결정을 고쳤습니다." : "택배사의 결정을 적었습니다."));
  return (
    <AccidentForm detail={detail} id="accident-decision" title={correct ? "결정 고치기" : "택배사 결정"} okText="저장" ok={decision !== "" && v !== null && !bad && !less && when !== "" && (!rejected || why.trim() !== "")} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>{correct ? "잘못 적은 결정만 고치세요. 택배사가 마음을 바꾼 것이면 이의 제기로 적습니다." : <>청구한 금액 <b>{won(claim)}</b></>}</p>
      <SelectField label="결정 (필수)" value={decision} onChange={setDecision} list={ACCIDENT_DECISION} empty="고르세요" />
      {partial && <label className={form.field}>
        <span>승인액 (필수, 원)</span>
        <input className={form.control} inputMode="numeric" autoComplete="off" value={amount} aria-invalid={bad || undefined} aria-describedby={bad ? "accident-decision-bad" : undefined} onChange={(e) => setAmount(e.target.value)} />
      </label>}
      {bad && <p id="accident-decision-bad" className={form.small} role="status">일부 승인은 1원부터 청구한 금액보다 적은 금액까지입니다.</p>}
      {less && <p className={form.small} role="status">이미 받은 {won(received)}보다 적은 승인액은 적을 수 없습니다. 받은 금액을 먼저 확인해 주세요.</p>}
      {rejected && <MemoField label="거절 까닭 (필수)" value={why} onChange={setWhy} maxLength={REASON_MAX} />}
      <DateTimeField label="결정을 받은 일시 (필수)" value={when} onChange={setWhen} />
      {kind === "pickup" && (decision === "APPROVED_FULL" || partial) && <p className={form.alert} role="note">저장하면 분실된 상품의 고객 환불까지 함께 끝날 수 있습니다. 결정을 나중에 고쳐도 환불은 되돌아가지 않습니다.</p>}
    </AccidentForm>
  );
}

export function ObjectionDialog({ kind, detail, onClose, onDone }: Props) {
  const [ground, setGround] = useState("");
  const [when, setWhen] = useState("");
  const m = useAccidentAction(() => objectAccident(kind, detail.accident.accidentId, { ground: ground.trim(), at: at(when), rowVersion: detail.accident.rowVer }), () => onDone("이의 제기를 적었습니다. 새 결정을 기다리는 상태로 돌아갔습니다."));
  return (
    <AccidentForm detail={detail} id="accident-objection" title="이의 제기" okText="저장" ok={ground.trim() !== "" && when !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>실제로 택배사에 이의를 낸 뒤에 적으세요. 이 화면이 택배사에 보내지는 않습니다.</p>
      <MemoField label="이의의 근거 (필수)" value={ground} onChange={setGround} maxLength={REASON_MAX} />
      <DateTimeField label="이의를 낸 일시 (필수)" value={when} onChange={setWhen} />
    </AccidentForm>
  );
}

export function ReceiveDialog({ kind, detail, onClose, onDone }: Props) {
  const a = detail.accident, before = a.compensationReceivedAmt ?? 0, approved = a.compensationApprovedAmt ?? 0;
  const [amount, setAmount] = useState("");
  const [when, setWhen] = useState("");
  const v = wonOf(amount), over = v !== null && v > approved;
  const m = useAccidentAction(() => receiveAccident(kind, a.accidentId, { totalAmt: v!, at: at(when), rowVersion: a.rowVer }), () => onDone(`받은 합계를 ${won(v)}으로 적었습니다.`));
  return (
    <AccidentForm detail={detail} id="accident-receive" title="받은 금액" okText="저장" ok={v !== null && !over && v !== before && when !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>지금까지 받은 합계를 적습니다. 이번에 받은 돈만 적지 마세요.</p>
      <p>지금 적힌 합계 <b>{won(before)}</b> · 승인액 <b>{won(approved)}</b></p>
      <label className={form.field}>
        <span>받은 합계 (필수, 원)</span>
        <input className={form.control} inputMode="numeric" autoComplete="off" value={amount} aria-invalid={over || undefined} aria-describedby={v !== null ? "accident-receive-help" : undefined} onChange={(e) => setAmount(e.target.value)} />
      </label>
      {v !== null && <p id="accident-receive-help" className={form.small} role="status">{over ? "승인액보다 많습니다." : v === before ? "지금 적힌 합계와 같습니다." : v < before ? "앞서 적은 합계보다 적습니다. 고치는 것이 맞는지 확인하세요." : `이번에 더해지는 금액 ${won(v - before)} · 아직 받지 못한 금액 ${won(approved - v)}`}</p>}
      <DateTimeField label="받은 것을 확인한 일시 (필수)" value={when} onChange={setWhen} />
    </AccidentForm>
  );
}

export function CloseDialog({ kind, detail, onClose, onDone }: Props) {
  const [reason, setReason] = useState("");
  const [memo, setMemo] = useState("");
  const list = ACCIDENT_CLOSE_REASON.filter(([v]) => detail.closeReasons.includes(v));
  const ok = list.some(([v]) => v === reason) && memo.trim() !== "";
  const m = useAccidentAction(() => closeAccident(kind, detail.accident.accidentId, { reasonCd: reason, reasonDesc: memo.trim(), rowVersion: detail.accident.rowVer }), () => onDone("사고를 끝냈습니다."));
  return (
    <AccidentForm detail={detail} id="accident-close" title="끝내기" okText="되돌릴 수 없게 끝내기" ok={ok} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>끝내면 다시 열 수 없습니다.</p>
      <SelectField label="끝내는 까닭 (필수)" value={reason} onChange={setReason} list={list} empty="고르세요" />
      <MemoField label="설명 (필수)" value={memo} onChange={setMemo} maxLength={REASON_MAX} />
    </AccidentForm>
  );
}
