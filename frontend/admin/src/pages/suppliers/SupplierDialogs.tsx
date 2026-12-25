import { useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { AccessReasonBar } from "../../components/ui/AccessReasonBar";
import { Dialog } from "../../components/ui/Dialog";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { label, SUPPLIER_OPEN_WORK, SUPPLIER_TRADE_STATUS } from "../../config/codes";
import { reasonReady, useAccessReason } from "../../lib/accessReason";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { daysAgo, phone } from "../../lib/format";
import { changeTradeStatus, editSupplier, termsOf, unmaskContacts, useSupplierAction, type Contact, type SupplierDetail } from "../../lib/suppliers";
import { cleanContacts, ContactFields, contactsReady, EMPTY_CONTACT, TermsFields, termsReady, toDraft, toTerms } from "./SupplierFields";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 협력사 처리 창 (4차, 30번, 태그 트리 관리자화면/06 4-11)
type Props = { s: SupplierDetail; onClose: () => void; onDone: (text: string) => void };

export function TradeStatusDialog({ s, onClose, onDone }: Props) {
  const [to, setTo] = useState("");
  const [reason, setReason] = useState("");
  const [endDt, setEndDt] = useState(daysAgo(0));
  const a = useSupplierAction((b: Parameters<typeof changeTradeStatus>[1]) => changeTradeStatus(s.externalVendorId, b), () => onDone(`거래 상태를 "${label(SUPPLIER_TRADE_STATUS, to)}"(으)로 바꿨습니다.`));
  const end = to === "TERMINATED";
  const open = isApiError(a.error) ? (a.error.body?.openWork as Record<string, unknown[]> | undefined) : undefined;
  return (
    <FormDialog id="supplier-status" title="거래 상태 바꾸기" okText={end ? "거래 종료" : "바꾸기"} ok={!!to && !!reason.trim() && (!end || !!endDt)} busy={a.isPending} error={a.error} onClose={onClose}
      onSubmit={() => a.mutate({ rowVer: s.rowVer, tradeStatusCd: to, reason: reason.trim(), tradeEndDt: end ? endDt : null })}>
      {open && (
        <div role="alert" className={form.alert}>
          {Object.entries(open).map(([k, nos]) => <p key={k}>{label(SUPPLIER_OPEN_WORK, k)} {nos.length}건: {nos.join(", ")}</p>)}
        </div>
      )}
      <InfoList rows={[["지금", label(SUPPLIER_TRADE_STATUS, s.tradeStatusCd)]]} />
      <SelectField label="새 상태" value={to} onChange={setTo} empty="고르세요" list={SUPPLIER_TRADE_STATUS.filter(([c]) => s.nextTradeStatuses.includes(c))} />
      {to === "NEW_ORDER_HOLD" && <p className={form.small}>새 발주만 멈춥니다. 진행 중인 발주의 입고, 검수, 지급은 그대로 갑니다.</p>}
      {end && (
        <>
          <p className={form.small}>끝나지 않은 발주, 입고, 대금, 반품이 하나라도 있으면 끝낼 수 없습니다. 끝낸 거래를 다시 여는 기능은 없습니다.</p>
          <label className={form.field}>
            <span>거래 종료 일자</span>
            <input type="date" className={form.control} max={daysAgo(0)} value={endDt} onChange={(e) => setEndDt(e.target.value)} />
          </label>
        </>
      )}
      <MemoField label="까닭 (필수)" value={reason} onChange={setReason} maxLength={334} />
    </FormDialog>
  );
}

const GRADES = [["A", "A"], ["B", "B"], ["C", "C"], ["D", "D"]] as const;

export function EditTermsDialog({ s, onClose, onDone }: Props) {
  const [terms, setTerms] = useState(() => toDraft(termsOf(s)));
  const [grade, setGrade] = useState(s.evaluationGradeCd ?? "");
  const [gradeDt, setGradeDt] = useState(s.evaluatedDt ?? "");
  const a = useSupplierAction((b: Parameters<typeof editSupplier>[1]) => editSupplier(s.externalVendorId, b), () => onDone("협력사 정보를 고쳤습니다. 이미 확정한 발주의 조건은 바뀌지 않습니다."));
  return (
    <FormDialog id="supplier-edit" title="조건과 규모, 평가 고치기" okText="저장" wide ok={termsReady(terms) && !grade === !gradeDt} busy={a.isPending} error={a.error} onClose={onClose}
      onSubmit={() => a.mutate({ rowVer: s.rowVer, terms: toTerms(terms), evaluationGradeCd: grade || null, evaluatedDt: gradeDt || null, contacts: null })}>
      <TermsFields value={terms} onChange={setTerms} />
      <SelectField label="평가 등급" value={grade} onChange={setGrade} list={GRADES} empty="평가 전" />
      <label className={form.field}>
        <span>평가한 날</span>
        <input type="date" className={form.control} value={gradeDt} onChange={(e) => setGradeDt(e.target.value)} />
      </label>
      {!grade !== !gradeDt && <p className={form.small} role="status">평가 등급과 평가한 날을 함께 넣어 주세요.</p>}
    </FormDialog>
  );
}

/** 상세의 연락처는 가린 값이라 칸에 채우지 않는다. 채우면 별표가 원문을 덮어쓴다 */
export function EditContactsDialog({ s, onClose, onDone }: Props) {
  const [contacts, setContacts] = useState<Contact[]>([EMPTY_CONTACT]);
  const list = cleanContacts(contacts);
  const a = useSupplierAction((b: Parameters<typeof editSupplier>[1]) => editSupplier(s.externalVendorId, b), () => onDone("담당자 연락처를 새로 적었습니다."));
  return (
    <FormDialog id="supplier-contacts" title="담당자 연락처 새로 적기" okText="저장" ok={list.length > 0 && contactsReady(contacts)} busy={a.isPending} error={a.error} onClose={onClose}
      onSubmit={() => a.mutate({ rowVer: s.rowVer, terms: termsOf(s), evaluationGradeCd: s.evaluationGradeCd ?? null, evaluatedDt: s.evaluatedDt ?? null, contacts: list })}>
      <p className={form.alert}>지금 저장된 담당자 {s.contacts.length}명이 아래에 적은 내용으로 모두 바뀝니다.</p>
      <ContactFields value={contacts} onChange={setContacts} />
    </FormDialog>
  );
}

/** 원문은 이 창에만 있고 닫으면 사라진다. 열 때마다 서버가 접속 기록을 남긴다 */
export function ContactViewDialog({ s, onClose }: { s: SupplierDetail; onClose: () => void }) {
  const reason = useAccessReason();
  const m = useMutation({ mutationFn: () => unmaskContacts(s.externalVendorId, reason!), gcTime: 0 });
  const list = m.data;
  return (
    <Dialog title="담당자 연락처 보기" open onClose={onClose} actions={
      <>
        <button type="button" className={styles.cancel} onClick={onClose}>닫기</button>
        {!list && <button type="button" className={styles.ok} disabled={!reasonReady(reason) || m.isPending} onClick={() => m.mutate()}>{m.isPending ? "처리 중…" : "연락처 보기"}</button>}
      </>
    }>
      {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      {list ? list.length === 0 ? <p>저장된 담당자가 없습니다.</p> : list.map((c, i) => (
        <InfoList key={i} rows={[["이름", c.name], ["맡은 일", c.role ?? "-"], ["전화", phone(c.phone)], ["이메일", c.email ?? "-"]]} />
      )) : <AccessReasonBar />}
    </Dialog>
  );
}
