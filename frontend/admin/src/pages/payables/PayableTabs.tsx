import { useQuery } from "@tanstack/react-query";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { can, useMe } from "../../lib/session";
import { bankName, fetchAccounts } from "../../lib/supplierAccounts";
import { fetchPayments, type PaymentAccount } from "../../lib/supplierPayments";
import form from "../../components/ui/Form.module.css";

/** 지급과 대금 원장 목록의 탭과 한 번뿐인 안내 (4차, 30번, 태그 트리 관리자화면_4차확장/01 4-2) */
export function PayableTabs() {
  const { data: me } = useMe();
  const wait = useQuery({ queryKey: ["supplierAccounts", "", "VERIFIED"], queryFn: () => fetchAccounts("", "VERIFIED"), enabled: can(me, "SCM_SUPPLIER_PAYMENT", "APPROVE"), staleTime: 60_000 });
  const mine = useQuery({ queryKey: ["supplierPayments", "MINE"], queryFn: () => fetchPayments(new URLSearchParams("waitingForMe=true&size=1")), enabled: can(me, "SCM_SUPPLIER_PAYMENT", "APPROVE"), staleTime: 60_000 });
  return (
    <>
      <LinkTabs label="협력사 대금" tabs={[{ to: "/supplier-payments", text: "지급", count: mine.data?.totalCnt }, { to: "/purchase-ledger", text: "대금 원장" }, { to: "/supplier-bank-accounts", text: "지급 계좌", count: wait.data?.length }]} />
      <p className={form.notice}>시스템이 돈을 보내지는 않습니다. 은행에서 보낸 뒤 결과를 적습니다.</p>
    </>
  );
}

/** 수취 계좌. 번호는 서버가 가려서 준다. 파기한 계좌는 순번과 버전만 남는다 */
export const accountText = (a: PaymentAccount) =>
  a.accountSn == null ? "지급을 요청할 때 정합니다" : [a.maskedAccountNo && `${bankName(a)} ${a.maskedAccountNo}`, a.accountHolderNm, `계좌 ${a.accountSn}`, `버전 ${a.accountVer}`].filter(Boolean).join(", ");
