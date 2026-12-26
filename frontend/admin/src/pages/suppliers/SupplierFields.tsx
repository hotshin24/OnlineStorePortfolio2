import { SelectField } from "../../components/ui/DialogParts";
import { COMPANY_SIZE, countriesWith, INCOTERMS, PAYMENT_TERM, PRODUCTION_METHOD, TRADE_CURRENCY } from "../../config/codes";
import { foreignTerms, type Contact, type SupplierTerms } from "../../lib/suppliers";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 협력사 등록과 편집이 함께 쓰는 칸 (4차, 30번). 숫자 칸은 글자로 들고 있다가 보낼 때 바꾼다: 빈칸과 0을 구분한다.

const NUMBERS = ["paymentDayCnt", "taxInvoiceAgreedDayNo", "priorYearRevenueAmt", "agreedLeadDayCnt", "defaultMoqPerColorQty", "defaultMoqPerOrderQty"] as const;
type NumberKey = (typeof NUMBERS)[number];
export type TermsDraft = Omit<SupplierTerms, NumberKey> & Record<NumberKey, string>;

export const EMPTY_TERMS: TermsDraft = {
  sewing: false, fabric: false, trim: false, fullPackage: false, productionCountryCd: "KR", paymentTermCd: "", paymentDayCnt: "", defaultProductionMethodCd: "", representativeNm: null,
  taxInvoiceAgreedDayNo: "", companySizeCd: "", companySizeConfirmedDt: null, priorYearRevenueAmt: "", agreedLeadDayCnt: "", defaultMoqPerColorQty: "", defaultMoqPerOrderQty: "",
};

export const toDraft = (t: SupplierTerms): TermsDraft => ({ ...t, ...(Object.fromEntries(NUMBERS.map((k) => [k, t[k] === null ? "" : String(t[k])])) as Record<NumberKey, string>) });
const parse = (s: string) => (s.trim() === "" ? null : Number(s.trim()));
export const toTerms = ({ tradeCurrencyCd, incotermsCd, ...d }: TermsDraft): SupplierTerms => ({ ...d, ...foreignTerms(tradeCurrencyCd, incotermsCd), representativeNm: d.representativeNm?.trim() || null, ...(Object.fromEntries(NUMBERS.map((k) => [k, parse(d[k])])) as Record<NumberKey, number | null>) });

/** 보내기 전에 화면이 보는 것은 빈칸과 숫자 모양뿐이다. 나머지 판정은 서버 */
export const termsReady = (d: TermsDraft) =>
  (d.sewing || d.fabric || d.trim || d.fullPackage) && !!d.paymentTermCd && d.paymentDayCnt.trim() !== "" && !!d.defaultProductionMethodCd && !!d.companySizeCd && NUMBERS.every((k) => /^\d{0,15}$/.test(d[k].trim()));

const ROLES = [["sewing", "봉제"], ["fabric", "원단 공급"], ["trim", "부자재 공급"], ["fullPackage", "완사입"]] as const;
const INVOICE_DAYS = [...Array.from({ length: 31 }, (_, i) => [String(i + 1), `매월 ${i + 1}일`] as const), ["99", "매월 말일"] as const];

export function TermsFields({ value: d, onChange }: { value: TermsDraft; onChange: (d: TermsDraft) => void }) {
  const set = <K extends keyof TermsDraft>(k: K, v: TermsDraft[K]) => onChange({ ...d, [k]: v });
  const number = (k: NumberKey, text: string) => (
    <label className={form.field}>
      <span>{text}</span>
      <input className={form.control} inputMode="numeric" maxLength={15} value={d[k]} onChange={(e) => set(k, e.target.value)} aria-invalid={!/^\d{0,15}$/.test(d[k].trim()) || undefined} />
    </label>
  );
  return (
    <>
      <fieldset className={form.fieldset}>
        <legend className={form.legend}>하는 일 (하나 이상)</legend>
        {ROLES.map(([k, text]) => (
          <label key={k} className={form.check}>
            <input type="checkbox" checked={d[k]} onChange={(e) => set(k, e.target.checked)} />
            {text}
          </label>
        ))}
      </fieldset>
      <fieldset className={form.fieldset}>
        <legend className={form.legend}>거래 조건</legend>
        <div className={styles.dialogForm}>
          <SelectField label="거래 통화" value={d.tradeCurrencyCd ?? "KRW"} onChange={(v) => onChange({ ...d, tradeCurrencyCd: v, incotermsCd: v === "KRW" ? "DOMESTIC" : d.incotermsCd ?? "DOMESTIC" })} list={TRADE_CURRENCY} />
          {(d.tradeCurrencyCd ?? "KRW") === "KRW" ? <p className={form.small}>원화 거래는 국내 납품만 됩니다.</p> : <SelectField label="인도 조건" value={d.incotermsCd ?? "DOMESTIC"} onChange={(v) => set("incotermsCd", v)} list={INCOTERMS} />}
          <SelectField label="기본 생산 방식 (필수)" value={d.defaultProductionMethodCd} onChange={(v) => set("defaultProductionMethodCd", v)} list={PRODUCTION_METHOD} empty="고르세요" />
          <SelectField label="생산 국가" value={d.productionCountryCd} onChange={(v) => set("productionCountryCd", v)} list={countriesWith([d.productionCountryCd])} />
          <SelectField label="결제 조건 (필수)" value={d.paymentTermCd} onChange={(v) => set("paymentTermCd", v)} list={PAYMENT_TERM} empty="고르세요" />
          {number("paymentDayCnt", "지급 일수 (필수)")}
          <SelectField label="세금계산서 발행일 약정" value={d.taxInvoiceAgreedDayNo} onChange={(v) => set("taxInvoiceAgreedDayNo", v)} list={INVOICE_DAYS} empty="약정 없음" />
          {number("agreedLeadDayCnt", "약정 납기 일수")}
          {number("defaultMoqPerColorQty", "컬러당 최소 수량")}
          {number("defaultMoqPerOrderQty", "발주당 최소 수량")}
        </div>
      </fieldset>
      <fieldset className={form.fieldset}>
        <legend className={form.legend}>기업 규모</legend>
        <div className={styles.dialogForm}>
          <p className={form.small}>하도급법이 적용되는 거래인지 서버가 정할 때 씁니다.</p>
          <SelectField label="규모 (필수)" value={d.companySizeCd} onChange={(v) => set("companySizeCd", v)} list={COMPANY_SIZE} empty="고르세요" />
          <label className={form.field}>
            <span>확인한 날</span>
            <input type="date" className={form.control} value={d.companySizeConfirmedDt ?? ""} onChange={(e) => set("companySizeConfirmedDt", e.target.value || null)} />
          </label>
          {number("priorYearRevenueAmt", "직전 사업연도 매출액 (원)")}
          <label className={form.field}>
            <span>대표자 이름</span>
            <input className={form.control} maxLength={34} value={d.representativeNm ?? ""} onChange={(e) => set("representativeNm", e.target.value)} />
          </label>
        </div>
      </fieldset>
    </>
  );
}

export const EMPTY_CONTACT: Contact = { name: "", role: null, phone: null, email: null };
/** 이름이 빈 줄은 빼고 보낸다. 다른 칸만 적힌 줄은 contactsReady가 막는다 */
export const cleanContacts = (l: Contact[]): Contact[] => l.filter((c) => c.name.trim()).map((c) => ({ name: c.name.trim(), role: c.role?.trim() || null, phone: c.phone?.trim() || null, email: c.email?.trim() || null }));
export const contactsReady = (l: Contact[]) => l.every((c) => c.name.trim() || !(c.role?.trim() || c.phone?.trim() || c.email?.trim()));

export function ContactFields({ value, onChange }: { value: Contact[]; onChange: (c: Contact[]) => void }) {
  const set = (i: number, k: keyof Contact, v: string) => onChange(value.map((c, n) => (n === i ? { ...c, [k]: v } : c)));
  return (
    <>
      {value.map((c, i) => (
        <fieldset key={i} className={form.fieldset}>
          <legend className={form.legend}>담당자 {i + 1}</legend>
          <div className={styles.dialogForm}>
            {([["name", "이름", 50, "text"], ["role", "맡은 일", 50, "text"], ["phone", "전화", 20, "tel"], ["email", "이메일", 100, "email"]] as const).map(([k, text, max, type]) => (
              <label key={k} className={form.field}>
                <span>{text}</span>
                <input type={type} className={form.control} maxLength={max} autoComplete="off" value={c[k] ?? ""} onChange={(e) => set(i, k, e.target.value)} />
              </label>
            ))}
            {value.length > 1 && <button type="button" className={styles.toolSmall} onClick={() => onChange(value.filter((_, n) => n !== i))}>담당자 {i + 1} 빼기</button>}
          </div>
        </fieldset>
      ))}
      {value.length < 5 && <button type="button" className={styles.toolSmall} onClick={() => onChange([...value, EMPTY_CONTACT])}>담당자 더하기</button>}
      <p className={form.small}>암호로 저장하고, 거래가 끝난 뒤 12개월이 지나면 지웁니다.</p>
    </>
  );
}
