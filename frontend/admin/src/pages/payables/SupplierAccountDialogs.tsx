import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { DateTimeField, MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { ACCOUNT_CONTACT_SOURCE, ACCOUNT_VERIFY_METHOD, BANK, label, TRADE_CURRENCY } from "../../config/codes";
import { dateTime } from "../../lib/format";
import { approveAccount, bankName, registerAccount, stopAccount, useAccountAction, type AccountForm, type AccountStop, type SupplierAccount } from "../../lib/supplierAccounts";
import { fetchSuppliers } from "../../lib/suppliers";
import { fetchPayableSuppliers } from "../../lib/supplierPayments";
import { can, useMe } from "../../lib/session";
import form from "../../components/ui/Form.module.css";

// 지급 계좌의 등록, 승인, 멈추기 창 (4차, 30번, IM-1599 A). 넣은 번호는 저장하거나 창을 닫으면 사라지고 임시 저장하지 않는다.
type Base = { onClose: () => void; onDone: (text: string) => void };
const SWIFT = /^[A-Z0-9]{8}([A-Z0-9]{3})?$/, squash = (s: string) => s.replace(/\s/g, "").toUpperCase();

export function RegisterAccountDialog({ accounts, renew, onClose, onDone }: Base & { accounts: SupplierAccount[]; /** 이 계좌의 새 버전으로 시작 */ renew?: SupplierAccount }) {
  const { data: me } = useMe();
  const all = useQuery({ queryKey: ["suppliers", "size=100"], queryFn: () => fetchSuppliers(new URLSearchParams("size=100")), enabled: can(me, "SCM_SUPPLIER"), staleTime: 60_000 });
  const owed = useQuery({ queryKey: ["payableSuppliers"], queryFn: fetchPayableSuppliers, staleTime: 60_000 });
  // 협력사 메뉴를 볼 수 없는 재무 담당은 갚을 돈이나 계좌가 있는 협력사 가운데 고른다
  const names = new Map<string, string>([
    ...accounts.map((a) => [String(a.supplierVendorId), a.supplierNm] as const), ...(owed.data ?? []).map((s) => [String(s.supplierVendorId), s.supplierNm] as const), ...(all.data?.items ?? []).map((s) => [String(s.externalVendorId), s.vendorNm] as const),
  ]);
  const [v, setV] = useState({ supplier: renew ? String(renew.supplierVendorId) : "", sn: renew ? String(renew.accountSn) : "", currency: "KRW", bank: "", swift: "", no: "", holder: "", different: "", asked: "", why: "" });
  const set = (k: keyof typeof v) => (x: string) => setV((o) => ({ ...o, [k]: x }));
  const versions = [...new Map(accounts.filter((a) => String(a.supplierVendorId) === v.supplier).map((a) => [a.accountSn, a])).values()];
  const old = versions.find((a) => String(a.accountSn) === v.sn), currency = old?.currencyCd ?? v.currency, abroad = currency !== "KRW" && !v.bank;
  const differs = !!v.holder.trim() && squash(v.holder) !== squash(names.get(v.supplier) ?? "");
  const ok = !!v.supplier && (v.bank ? true : currency !== "KRW" && SWIFT.test(v.swift)) && !!v.no.trim() && !!v.holder.trim() && (!differs || !!v.different.trim()) && !!v.asked && !!v.why.trim();
  const a = useAccountAction((b: AccountForm) => registerAccount(b), () => onDone("계좌를 등록했습니다. 생산 담당이 협력사에 전화해 확인해야 합니다."));
  return (
    <FormDialog id="account-register" title="계좌 등록" okText="등록" ok={ok} busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => a.mutate({
      supplierVendorId: Number(v.supplier), accountSn: old?.accountSn ?? null, currencyCd: currency, bankCd: v.bank || null, bankIdentifierCd: v.bank ? null : v.swift, accountNumber: v.no.trim(), accountHolderNm: v.holder.trim(),
      accountHolderDifferenceReasonCn: differs ? v.different.trim() : null, changeRequestedAt: `${v.asked}:00`, changeReasonCn: v.why.trim(),
    })}>
      <p className={form.alert}>시연용 번호만 받습니다. 실제 계좌번호를 넣지 마세요.</p>
      <SelectField label="협력사" value={v.supplier} onChange={(x) => setV((o) => ({ ...o, supplier: x, sn: "" }))} empty="고르세요" list={[...names.entries()]} />
      {versions.length > 0 && <SelectField label="어느 계좌" value={v.sn} onChange={set("sn")} empty="새 계좌" list={versions.map((x) => [String(x.accountSn), `계좌 ${x.accountSn}의 새 버전 (${x.currencyCd}, ${bankName(x)})`] as const)} />}
      <SelectField label="통화" value={currency} onChange={set("currency")} list={TRADE_CURRENCY} disabled={!!old} />
      <SelectField label={currency === "KRW" ? "은행" : "국내 은행 (해외 은행이면 비움)"} value={v.bank} onChange={set("bank")} empty="고르세요" list={BANK} />
      {abroad && <label className={form.field}><span>해외 은행 코드 (SWIFT, 8자리나 11자리)</span><input className={form.control} maxLength={11} value={v.swift} onChange={(e) => set("swift")(e.target.value.toUpperCase())} /></label>}
      <label className={form.field}><span>계좌번호</span><input className={form.control} autoComplete="off" spellCheck={false} maxLength={34} value={v.no} onChange={(e) => set("no")(e.target.value)} /></label>
      <label className={form.field}><span>예금주</span><input className={form.control} autoComplete="off" maxLength={100} value={v.holder} onChange={(e) => set("holder")(e.target.value)} /></label>
      {differs && <><p className={form.alert}>예금주가 협력사 이름과 다릅니다.</p><MemoField label="예금주가 다른 까닭 (필수)" value={v.different} onChange={set("different")} maxLength={167} /></>}
      <DateTimeField label="협력사가 계좌를 알려 온 시각" value={v.asked} onChange={set("asked")} />
      <MemoField label="등록하거나 바꾸는 까닭 (필수)" value={v.why} onChange={set("why")} maxLength={334} />
      <p className={form.small}>까닭에 계좌번호나 전화번호를 적지 마세요.</p>
    </FormDialog>
  );
}

export function ApproveAccountDialog({ a, before, onClose, onDone }: Base & { a: SupplierAccount; before?: SupplierAccount }) {
  const m = useAccountAction(() => approveAccount(a.supplierBankAccountId, a.rowVer), () => onDone("계좌를 승인했습니다. 이제 지급에 쓸 수 있습니다."));
  return (
    <FormDialog id="account-approve" title="계좌 승인" okText="승인" ok busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <InfoList rows={[
        ["협력사", a.supplierNm], ["은행", bankName(a)], ["번호", a.maskedAccountNo ?? "-"], ["예금주", a.accountHolderNm ?? "-"], ...(a.accountHolderDifferenceReasonCn ? [["예금주가 다른 까닭", a.accountHolderDifferenceReasonCn] as [string, string]] : []),
        ["등록", `${a.registeredByAdminNm}, ${dateTime(a.createdAt)}`], ["까닭", a.changeReasonCn], ["협력사가 알려 온 시각", dateTime(a.changeRequestedAt)],
        ["확인", `${a.verifiedByAdminNm ?? "-"}, ${dateTime(a.verifiedAt)}, ${label(ACCOUNT_VERIFY_METHOD, a.verificationMethodCd)}`],
        ["확인한 연락처", `${a.maskedVerificationContactNo ?? "-"} (${label(ACCOUNT_CONTACT_SOURCE, a.verificationContactSourceCd)}, ${dateTime(a.verificationContactConfirmedAt)} 기준)`], ["확인한 내용", a.verificationResultCn ?? "-"],
      ]} />
      {a.sharedYn === "Y" && <p className={form.alert}>다른 협력사가 같은 번호를 쓰고 있습니다. 까닭을 확인하세요.</p>}
      {before && <p className={form.notice}>승인하면 지금 쓰는 버전 {before.accountVer}은 바로 끝납니다. 그 버전으로 요청한 지급은 돌려보내 다시 요청해야 합니다.</p>}
    </FormDialog>
  );
}

const STOP: Record<AccountStop, { title: string; ok: string; memo: string; lead: string; done: string }> = {
  reject: { title: "계좌 반려", ok: "반려", memo: "반려하는 까닭 (필수)", lead: "이 버전은 쓸 수 없게 됩니다. 다시 쓰려면 새로 등록해야 합니다.", done: "계좌를 반려했습니다." },
  suspend: { title: "계좌 멈추기", ok: "멈추기", memo: "멈추는 까닭 (필수)", lead: "이 계좌를 적은 지급은 승인과 송금 시작이 바로 막힙니다. 다시 쓰려면 새 버전을 등록해 확인과 승인을 다시 받아야 합니다.", done: "계좌를 멈췄습니다." },
  end: { title: "계좌 끝내기", ok: "끝내기", memo: "끝내는 까닭 (필수)", lead: "더 쓰지 않는 계좌입니다. 되돌릴 수 없습니다.", done: "계좌를 끝냈습니다." },
};

export function StopAccountDialog({ a, how, onClose, onDone }: Base & { a: SupplierAccount; how: AccountStop }) {
  const t = STOP[how], [why, setWhy] = useState("");
  const m = useAccountAction((x: string) => stopAccount(a.supplierBankAccountId, how, a.rowVer, x), () => onDone(t.done));
  return (
    <FormDialog id="account-stop" title={t.title} okText={t.ok} ok={!!why.trim()} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(why.trim())}>
      <p>{a.supplierNm}, {bankName(a)}, 계좌 {a.accountSn} 버전 {a.accountVer}</p>
      <p className={form.alert}>{t.lead}</p>
      <MemoField label={t.memo} value={why} onChange={setWhy} maxLength={167} />
    </FormDialog>
  );
}
