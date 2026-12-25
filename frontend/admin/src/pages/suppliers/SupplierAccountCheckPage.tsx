import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { DateTimeField, MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { LoadingRow } from "../../components/ui/Loading";
import { ACCOUNT_CONTACT_SOURCE, ACCOUNT_VERIFY_METHOD } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { dateTime } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { bankName, fetchAccountsToVerify, useAccountAction, verifyAccount, type SupplierAccount, type VerifyForm } from "../../lib/supplierAccounts";
import { fetchSupplier } from "../../lib/suppliers";
import { Forbidden } from "../MenuPage";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 계좌 확인 (4차, 30번, IM-1599 A, 태그 트리 관리자화면_4차확장/04 3장). 생산 담당이 협력사에 전화해 들은 번호를 직접 넣는다. 등록한 번호와 대금은 이 화면에 오지 않는다.
export function SupplierTabs() {
  const { data: me } = useMe();
  const check = can(me, "SCM_SUPPLIER", "WRITE");
  const list = useQuery({ queryKey: ["accountsToVerify"], queryFn: fetchAccountsToVerify, enabled: check, staleTime: 60_000 });
  return check ? <LinkTabs label="협력사 메뉴" tabs={[{ to: "/suppliers", text: "협력사" }, { to: "/supplier-account-checks", text: "계좌 확인", count: list.data?.length }]} /> : null;
}

export function SupplierAccountCheckPage() {
  const { data: me } = useMe();
  const { data, error, isLoading, refetch } = useQuery({ queryKey: ["accountsToVerify"], queryFn: fetchAccountsToVerify });
  const [a, setA] = useState<SupplierAccount | null>(null);
  const [notice, setNotice] = useState("");
  if (!can(me, "SCM_SUPPLIER", "WRITE")) return <Forbidden />;
  return (
    <>
      <h1 className={styles.title}>협력사</h1>
      <SupplierTabs />
      <p className={form.notice}>협력사에 전화해 계좌번호를 직접 듣고 넣습니다. 계좌를 바꿔 달라는 메일이나 문자에 적힌 번호로는 전화하지 마세요.</p>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && data && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
      <div className={table.wrap} tabIndex={0} role="region" aria-label="확인을 기다리는 계좌">
        <table className={table.table}>
          <thead><tr><th scope="col">협력사</th><th scope="col">통화</th><th scope="col">은행</th><th scope="col">예금주</th><th scope="col">알려 온 시각</th><th scope="col">등록한 사람</th><th scope="col">확인</th></tr></thead>
          <tbody>
            {isLoading ? <LoadingRow cols={7} /> : !data ? <tr><td colSpan={7} className={table.empty}><p role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></td></tr>
              : data.length === 0 ? <tr><td colSpan={7} className={table.empty}>확인을 기다리는 계좌가 없습니다.</td></tr> : data.map((x) => {
                const mine = x.registeredByAdminUserId === me?.adminUserId;
                return (
                  <tr key={x.supplierBankAccountId}>
                    <td>{x.supplierNm}</td><td>{x.currencyCd}</td><td className={table.nowrap}>{bankName(x)}</td><td>{x.accountHolderNm ?? "-"}</td><td className={table.nowrap}>{dateTime(x.changeRequestedAt)}</td><td className={table.nowrap}>{x.registeredByAdminNm}</td>
                    <td><button type="button" className={styles.toolSmall} disabled={mine} aria-label={`${x.supplierNm} 확인하기`} onClick={() => { setNotice(""); setA(x); }}>확인하기</button>{mine && <p className={form.small}>내가 등록한 계좌입니다.</p>}</td>
                  </tr>
                );
              })}
          </tbody>
        </table>
      </div>
      {a && <VerifyAccountDialog a={a} onClose={() => setA(null)} onDone={(t) => { setA(null); setNotice(t); }} />}
    </>
  );
}

function VerifyAccountDialog({ a, onClose, onDone }: { a: SupplierAccount; onClose: () => void; onDone: (t: string) => void }) {
  const s = useQuery({ queryKey: ["supplier", String(a.supplierVendorId)], queryFn: () => fetchSupplier(String(a.supplierVendorId)) });
  const [v, setV] = useState({ how: "", from: "", contact: "", phone: "", seen: "", heard: "", memo: "" });
  const set = (k: keyof typeof v) => (x: string) => setV((o) => ({ ...o, [k]: x }));
  const saved = v.from === "SUPPLIER_CONTACT", contacts = (s.data?.contacts ?? []).map((c, i) => [String(i), `${c.name} ${c.role ?? ""} ${c.phone ?? "번호 없음"}`] as const);
  const ok = !!v.how && !!v.from && (saved ? v.contact !== "" : /^[0-9+()\- ]{7,20}$/.test(v.phone) && !!v.seen) && !!v.heard.trim() && !!v.memo.trim();
  // 틀리면 들은 번호만 비우고 나머지는 남긴다. 몇 번 남았는지는 서버의 글로 보인다
  const m = useAccountAction(async (b: VerifyForm) => {
    try { return await verifyAccount(a.supplierBankAccountId, a.rowVer, b); } catch (e) { set("heard")(""); throw e; }
  }, () => onDone(`${a.supplierNm}의 계좌를 확인했습니다. 재무 승인자가 승인하면 지급에 씁니다.`));
  return (
    <FormDialog id="account-verify" title="계좌 확인" okText="확인" ok={ok} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate({
      heardAccountNumber: v.heard.trim(), verificationMethodCd: v.how, verificationContactSourceCd: v.from, contactIndex: saved ? Number(v.contact) : null, contactNo: saved ? null : v.phone.trim(), contactConfirmedAt: saved ? null : `${v.seen}:00`, verificationResultCn: v.memo.trim(),
    })}>
      <p>{a.supplierNm}, {bankName(a)}, 예금주 {a.accountHolderNm}</p>
      <p className={form.notice}>등록한 번호는 여기에 보이지 않습니다. 들은 번호가 등록한 번호와 같아야 확인됩니다.</p>
      <SelectField label="확인 방법" value={v.how} onChange={set("how")} empty="고르세요" list={ACCOUNT_VERIFY_METHOD} />
      <SelectField label="연락처를 찾은 곳" value={v.from} onChange={set("from")} empty="고르세요" list={ACCOUNT_CONTACT_SOURCE} />
      {saved && (contacts.length > 0 ? <SelectField label="전화한 담당자" value={v.contact} onChange={set("contact")} empty="고르세요" list={contacts} /> : <p className={form.alert}>{s.error ? errorText(s.error) : s.isLoading ? "담당자를 불러오는 중입니다." : "저장된 담당자가 없습니다. 계약서나 공공 등록 정보의 번호로 확인하세요."}</p>)}
      {v.from && !saved && (
        <>
          <label className={form.field}><span>전화번호</span><input type="tel" className={form.control} autoComplete="off" maxLength={20} value={v.phone} onChange={(e) => set("phone")(e.target.value)} /></label>
          <DateTimeField label="그 번호를 확인한 시각" value={v.seen} onChange={set("seen")} />
        </>
      )}
      <label className={form.field}><span>협력사가 불러 준 계좌번호</span><input className={form.control} autoComplete="off" spellCheck={false} maxLength={34} value={v.heard} onChange={(e) => set("heard")(e.target.value)} /></label>
      <MemoField label="확인한 내용 (필수)" value={v.memo} onChange={set("memo")} maxLength={334} />
      <p className={form.small}>확인한 내용에 계좌번호나 전화번호를 적지 마세요.</p>
    </FormDialog>
  );
}
