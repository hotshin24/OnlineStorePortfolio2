import { useState, type FormEvent } from "react";
import { Link, useNavigate } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { SectionCard } from "../../components/ui/SectionCard";
import { errorText } from "../../lib/errors";
import { can, useMe } from "../../lib/session";
import { createSupplier, fetchVendorCandidates, useSupplierAction, type Contact } from "../../lib/suppliers";
import { Forbidden } from "../MenuPage";
import { cleanContacts, ContactFields, contactsReady, EMPTY_CONTACT, EMPTY_TERMS, TermsFields, termsReady, toTerms } from "./SupplierFields";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 협력사 등록 (4차, 30번, 태그 트리 관리자화면/06 4-3). 외부 업체 1행과 협력사 1행을 서버가 한 번에 만든다.
export function SupplierNewPage() {
  const { data: me } = useMe();
  const navigate = useNavigate();
  const writable = can(me, "SCM_SUPPLIER", "WRITE");
  const candidates = useQuery({ queryKey: ["supplierCandidates"], queryFn: fetchVendorCandidates, enabled: writable });
  const [vendorId, setVendorId] = useState("");
  const [v, setV] = useState({ vendorCd: "", vendorNm: "", businessRegistrationNo: "", contractStartDt: "", contractEndDt: "" });
  const [terms, setTerms] = useState(EMPTY_TERMS);
  const [contacts, setContacts] = useState<Contact[]>([EMPTY_CONTACT]);
  const save = useSupplierAction(createSupplier, (s) => navigate(`/suppliers/${s.externalVendorId}`, { replace: true }));
  if (!writable) return <Forbidden />;
  const ok = (vendorId !== "" || (v.vendorCd.trim() !== "" && v.vendorNm.trim() !== "")) && termsReady(terms) && contactsReady(contacts);
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (!ok || save.isPending) return;
    save.mutate({
      externalVendorId: vendorId ? Number(vendorId) : null,
      vendor: vendorId ? null : { vendorCd: v.vendorCd.trim(), vendorNm: v.vendorNm.trim(), businessRegistrationNo: v.businessRegistrationNo.trim() || null, contractStartDt: v.contractStartDt || null, contractEndDt: v.contractEndDt || null },
      terms: toTerms(terms),
      contacts: cleanContacts(contacts),
    });
  };
  const text = (k: keyof typeof v, name: string, max: number, type = "text") => (
    <label className={form.field}>
      <span>{name}</span>
      <input type={type} className={form.control} maxLength={type === "date" ? undefined : max} value={v[k]} onChange={(e) => setV({ ...v, [k]: e.target.value })} />
    </label>
  );
  return (
    <>
      <Link className={styles.back} to="/suppliers">협력사 목록</Link>
      <h1 className={styles.title}>협력사 등록</h1>
      <form onSubmit={submit} aria-label="협력사 등록">
        <SectionCard title="업체">
          <div className={styles.dialogForm}>
            <SelectField label="이미 있는 외부 업체" value={vendorId} onChange={setVendorId} empty="새 업체로 등록" list={(candidates.data ?? []).map((c) => [String(c.externalVendorId), `${c.vendorNm} (${c.vendorCd})`] as const)} />
            {candidates.error && <p className={form.alert} role="alert">외부 업체 목록을 읽지 못했습니다. {errorText(candidates.error)}</p>}
            {!vendorId && (
              <>
                {text("vendorCd", "업체 코드 (필수)", 30)}
                {text("vendorNm", "업체 이름 (필수)", 100)}
                {text("businessRegistrationNo", "사업자등록번호", 12)}
                {text("contractStartDt", "계약 시작일", 10, "date")}
                {text("contractEndDt", "계약 종료일", 10, "date")}
              </>
            )}
          </div>
        </SectionCard>
        <SectionCard title="하는 일과 조건"><TermsFields value={terms} onChange={setTerms} /></SectionCard>
        <SectionCard title="담당자 연락처"><ContactFields value={contacts} onChange={setContacts} /></SectionCard>
        {save.error ? <p className={form.alert} role="alert">{errorText(save.error)}</p> : null}
        <p className={form.small}>등록하면 "신규 검토" 상태입니다. "거래 중"으로 바꿔야 발주할 수 있습니다.</p>
        <button type="submit" className={styles.search} disabled={!ok || save.isPending}>{save.isPending ? "처리 중…" : "등록"}</button>
      </form>
    </>
  );
}
