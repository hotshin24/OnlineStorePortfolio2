import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { DOCUMENT_ISSUE_METHOD, DOCUMENT_SIGN_METHOD, PRICE_LINKAGE } from "../../config/codes";
import type { Deduction, OrderDocument, TermsForm } from "../../lib/purchaseOrders";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 발주서 조건 칸 (4차, 30번). 발주 작성과 변경 발주서가 함께 쓴다. 조건은 발주서의 판마다 남는다 (WC-406 A)

export type TermsDraft = { inspection: string; payment: string; deductions: Deduction[]; linkage: string; linkageReason: string; linkageText: string; issue: string; sign: string };
export const EMPTY_ORDER_TERMS: TermsDraft = { inspection: "", payment: "", deductions: [], linkage: "", linkageReason: "", linkageText: "", issue: "", sign: "" };

/** 연동 조건 JSON을 사람이 읽는 글로. 이 화면은 content 한 칸으로 저장한다 */
export const linkageText = (v?: Record<string, unknown> | null) => (!v ? "" : typeof v.content === "string" ? v.content : JSON.stringify(v));

export const toTermsDraft = (d?: OrderDocument): TermsDraft => !d ? EMPTY_ORDER_TERMS : {
  inspection: d.inspectionMethodCn ?? "", payment: d.paymentMethodCn ?? "", deductions: d.deductionCondition ?? [], linkage: d.priceLinkageCd ?? "", linkageReason: d.priceLinkageReasonCn ?? "",
  linkageText: linkageText(d.priceLinkage), issue: d.issueMethodCd ?? "", sign: d.signMethodCd ?? "",
};
const orNull = (s: string) => s.trim() || null;
export const toTermsForm = (t: TermsDraft): TermsForm => ({
  inspectionMethodCn: orNull(t.inspection), paymentMethodCn: orNull(t.payment), deductions: t.deductions.map((x) => ({ key: x.key.trim(), content: x.content.trim() })), priceLinkageCd: t.linkage || null,
  // 구분을 바꾸면 앞서 쓴 글이 칸에 남아 있어도 보내지 않는다. 함께 보내면 서버가 거절한다
  priceLinkageReasonCn: t.linkage === "NOT_LINKED_AGREED" ? orNull(t.linkageReason) : null,
  priceLinkage: t.linkage === "LINKED" && t.linkageText.trim() ? { content: t.linkageText.trim() } : null,
  issueMethodCd: t.issue || null, signMethodCd: t.sign || null,
});

const KEY = /^[A-Z][A-Z0-9_]{0,29}$/;
export const termsFilled = (t: TermsDraft) =>
  t.deductions.every((x) => KEY.test(x.key.trim()) && x.content.trim() !== "") && new Set(t.deductions.map((x) => x.key.trim())).size === t.deductions.length
  && (t.linkage !== "NOT_LINKED_AGREED" || t.linkageReason.trim() !== "") && (t.linkage !== "LINKED" || t.linkageText.trim() !== "");

export function OrderTermsFields({ value: t, onChange }: { value: TermsDraft; onChange: (t: TermsDraft) => void }) {
  const set = <K extends keyof TermsDraft>(k: K, v: TermsDraft[K]) => onChange({ ...t, [k]: v });
  const setRow = (i: number, x: Partial<Deduction>) => set("deductions", t.deductions.map((d, k) => (k === i ? { ...d, ...x } : d)));
  return (
    <>
      <MemoField label="검사 방법과 시기" value={t.inspection} onChange={(v) => set("inspection", v)} maxLength={334} />
      <MemoField label="대금 지급 방법과 기일" value={t.payment} onChange={(v) => set("payment", v)} maxLength={334} />
      <fieldset className={form.fieldset}>
        <legend className={form.legend}>감액 조건</legend>
        <div className={styles.dialogForm}>
          <p className={form.small}>여기에 적은 조건으로만 나중에 대금을 깎을 수 있습니다. 대금에서 고르는 이름이라 조건 이름은 겹치지 않는 영문 대문자로 적습니다 (예: LATE_DELIVERY).</p>
          {t.deductions.map((d, i) => (
            <div key={i} role="group" aria-label={`감액 조건 ${i + 1}`} className={styles.dialogForm}>
              <label className={form.field}>
                <span>조건 이름</span>
                <input className={form.control} maxLength={30} value={d.key} onChange={(e) => setRow(i, { key: e.target.value.toUpperCase() })} aria-invalid={(d.key !== "" && !KEY.test(d.key.trim())) || undefined} />
              </label>
              <label className={form.field}>
                <span>까닭과 계산 방법</span>
                <input className={form.control} maxLength={334} value={d.content} onChange={(e) => setRow(i, { content: e.target.value })} />
              </label>
              <button type="button" className={styles.toolSmall} onClick={() => set("deductions", t.deductions.filter((_, k) => k !== i))}>조건 {i + 1} 빼기</button>
            </div>
          ))}
          {t.deductions.length < 20 && <button type="button" className={styles.tool} onClick={() => set("deductions", [...t.deductions, { key: "", content: "" }])}>조건 더하기</button>}
        </div>
      </fieldset>
      <SelectField label="하도급 대금 연동" value={t.linkage} onChange={(v) => set("linkage", v)} list={PRICE_LINKAGE} empty="정하지 않음" />
      {t.linkage === "NOT_LINKED_AGREED" && <MemoField label="미연동 사유 (필수)" value={t.linkageReason} onChange={(v) => set("linkageReason", v)} maxLength={334} />}
      {t.linkage === "LINKED" && <MemoField label="연동 조건 (필수): 원재료, 기준 가격, 조정 시기" value={t.linkageText} onChange={(v) => set("linkageText", v)} maxLength={1000} />}
      <SelectField label="발급 방법" value={t.issue} onChange={(v) => set("issue", v)} list={DOCUMENT_ISSUE_METHOD} empty="정하지 않음" />
      <SelectField label="서명 방법" value={t.sign} onChange={(v) => set("sign", v)} list={DOCUMENT_SIGN_METHOD} empty="정하지 않음" />
    </>
  );
}
