import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { LoadingRow } from "../../components/ui/Loading";
import { label, SUPPLIER_ACCOUNT_STATUS } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, num } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { bankName, fetchAccounts, type SupplierAccount } from "../../lib/supplierAccounts";
import { useSearchForm } from "../../lib/useSearchForm";
import { PayableTabs } from "./PayableTabs";
import { ApproveAccountDialog, RegisterAccountDialog, StopAccountDialog } from "./SupplierAccountDialogs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 협력사 지급 계좌 (4차, 30번, IM-1599 A, 태그 트리 관리자화면_4차확장/04 2장). 재무 담당이 등록하고 재무 승인자가 승인한다. 확인은 생산 담당의 다른 화면이다.
const COLS = 10;
type Open = { how: "register"; a?: SupplierAccount } | { how: "approve" | "reject" | "suspend" | "end"; a: SupplierAccount };

export function SupplierAccountListPage() {
  const { data: me } = useMe();
  const sf = useSearchForm(["supplierId", "status"] as const, () => ({}));
  const supplierId = sf.query.get("supplierId") ?? "", status = sf.query.get("status") ?? "";
  const all = useQuery({ queryKey: ["supplierAccounts", "", ""], queryFn: () => fetchAccounts("", "") });
  const { data, error, isLoading, isFetching, refetch } = useQuery({ queryKey: ["supplierAccounts", supplierId, status], queryFn: () => fetchAccounts(supplierId, status) });
  const [open, setOpen] = useState<Open | null>(null);
  const [notice, setNotice] = useState("");
  const write = can(me, "SCM_SUPPLIER_PAYMENT", "WRITE"), approve = can(me, "SCM_SUPPLIER_PAYMENT", "APPROVE");
  const suppliers = [...new Map((all.data ?? []).map((a) => [String(a.supplierVendorId), a.supplierNm])).entries()];
  const show = (o: Open) => () => { setNotice(""); setOpen(o); };
  const close = { onClose: () => setOpen(null), onDone: (t: string) => { setOpen(null); setNotice(t); } };
  /** 등록하거나 확인한 사람은 승인할 수 없다. 최종 판단은 서버 */
  const mine = (a: SupplierAccount) => a.registeredByAdminUserId === me?.adminUserId || a.verifiedByAdminUserId === me?.adminUserId;
  return (
    <>
      <h1 className={styles.title}>협력사 대금</h1>
      <PayableTabs />
      <p className={form.small}>계좌번호는 끝자리만 보입니다. 원래 번호를 다시 보는 기능은 없습니다. 등록, 전화 확인, 승인은 서로 다른 세 사람이 합니다.</p>
      <form className={styles.filters} aria-label="지급 계좌 검색" onSubmit={sf.submit(refetch)}>
        <SelectField label="협력사" value={sf.draft.supplierId} onChange={(v) => sf.set("supplierId", v)} empty="전체" list={suppliers} />
        <SelectField label="상태" value={sf.draft.status} onChange={(v) => sf.set("status", v)} empty="전체" list={SUPPLIER_ACCOUNT_STATUS} />
        <div className={styles.buttons}>
          <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
          <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
        </div>
      </form>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {data?.some((a) => a.proofFailed) && (
        <div className={form.alert} role="alert">
          <strong>승인한 뒤에 내용이 바뀐 계좌가 있습니다. 이 계좌로 가는 지급은 모두 막혔습니다.</strong>
          <ol>
            <li>계좌를 멈춥니다. 왜 바뀌었는지 모르면 까닭에 "침입 의심"이라고 적고 바로 알리세요.</li>
            <li>바뀐 내용을 되돌려 쓰지 않습니다. 새 버전을 등록합니다.</li>
            <li>다른 사람이 전부터 알던 번호로 협력사에 전화해 확인합니다.</li>
            <li>또 다른 사람이 승인합니다. 막힌 지급은 취소하고 새 지급을 만들어 다시 요청합니다.</li>
          </ol>
        </div>
      )}
      {data?.some((a) => a.proofFailed === null) && <p className={form.alert} role="alert">계좌가 승인한 내용 그대로인지 지금은 확인할 수 없어 지급을 막았습니다. 서버 설정(비밀키)을 확인해야 하니 시스템 담당자에게 알리세요.</p>}
      {error && data && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
      <div className={styles.countRow}>
        <p className={styles.count}>{data && <>목록 <span>{num(data.length)}</span>건</>}</p>
        {write && <button type="button" className={styles.tool} onClick={show({ how: "register" })}>계좌 등록</button>}
      </div>
      <div className={table.wrap} tabIndex={0} role="region" aria-label="지급 계좌 목록">
        <table className={table.table}>
          <thead><tr><th scope="col">협력사</th><th scope="col">계좌 / 버전</th><th scope="col">통화</th><th scope="col">은행</th><th scope="col">번호</th><th scope="col">예금주</th><th scope="col">쓰는 기간</th><th scope="col">등록 / 확인 / 승인</th><th scope="col">상태</th><th scope="col">처리</th></tr></thead>
          <tbody>
            {isLoading ? <LoadingRow cols={COLS} /> : !data ? (
              <tr><td colSpan={COLS} className={table.empty}><p role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></td></tr>
            ) : data.length === 0 ? <tr><td colSpan={COLS} className={table.empty}>등록된 계좌가 없습니다.</td></tr> : data.map((a) => {
              const st = a.supplierBankAccountStatusCd, name = `${a.supplierNm} 계좌 ${a.accountSn} 버전 ${a.accountVer}`;
              const btn = (how: Exclude<Open["how"], "register">, text: string, off = false) => <button key={how} type="button" className={styles.toolSmall} disabled={off} aria-label={`${name} ${text}`} onClick={show({ how, a })}>{text}</button>;
              return (
                <tr key={a.supplierBankAccountId}>
                  <td>{a.supplierNm}</td><td className={table.nowrap}>{a.accountSn} / {a.accountVer}</td><td>{a.currencyCd}</td><td className={table.nowrap}>{bankName(a)}</td>
                  <td className={table.nowrap}>{a.maskedAccountNo ?? (st === "REGISTERED" ? "확인 전이라 안 보임" : "파기됨")}{a.sharedYn === "Y" && <><br /><span className={table.badgeStrong}>다른 협력사와 같은 번호</span></>}</td>
                  <td>{a.accountHolderNm ?? "파기됨"}{a.accountHolderDifferenceReasonCn && <><br /><span className={table.badgeStrong}>협력사 이름과 다름</span><p className={form.small}>{a.accountHolderDifferenceReasonCn}</p></>}</td>
                  <td className={table.nowrap}>{a.applyStartAt ? `${date(a.applyStartAt)} ~ ${a.applyEndAt ? date(a.applyEndAt) : ""}` : "-"}</td>
                  <td className={table.nowrap}>{a.registeredByAdminNm} / {a.verifiedByAdminNm ?? "-"} / {a.approvedByAdminNm ?? "-"}</td>
                  <td className={table.nowrap}><span className={table.badge}>{label(SUPPLIER_ACCOUNT_STATUS, st)}</span>{a.proofFailed && <><br /><span className={table.badgeStrong}>승인한 내용과 다름</span></>}{a.statusChangeReasonCn && <p className={form.small}>{a.statusChangeReasonCn}</p>}</td>
                  <td>
                    <span className={styles.rowTools}>
                      {approve && st === "VERIFIED" && btn("approve", "승인", mine(a))}
                      {approve && (st === "REGISTERED" || st === "VERIFIED") && btn("reject", "반려")}
                      {(write || approve) && st === "APPROVED" && btn("suspend", "멈추기")}
                      {write && st === "SUSPENDED" && <button type="button" className={styles.toolSmall} aria-label={`${name} 새 버전 등록`} onClick={show({ how: "register", a })}>새 버전 등록</button>}
                      {approve && (st === "APPROVED" || st === "SUSPENDED") && btn("end", "끝내기")}
                    </span>
                    {approve && st === "VERIFIED" && mine(a) && <p className={form.small}>내가 등록하거나 확인한 계좌입니다.</p>}
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
      {open?.how === "register" && <RegisterAccountDialog {...close} accounts={all.data ?? []} renew={open.a} />}
      {open?.how === "approve" && <ApproveAccountDialog {...close} a={open.a} before={(all.data ?? []).find((x) => x.supplierVendorId === open.a.supplierVendorId && x.accountSn === open.a.accountSn && x.supplierBankAccountStatusCd === "APPROVED")} />}
      {open && open.how !== "register" && open.how !== "approve" && <StopAccountDialog {...close} a={open.a} how={open.how} />}
    </>
  );
}
