import { useQuery } from "@tanstack/react-query";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { can, useMe } from "../../lib/session";
import { fetchPayments, type ReceivingAccount } from "../../lib/supplierPayments";
import form from "../../components/ui/Form.module.css";

/** 지급과 대금 원장 목록의 탭과 한 번뿐인 안내 (4차, 30번, 태그 트리 관리자화면_4차확장/01 4-2) */
export function PayableTabs() {
  const { data: me } = useMe();
  const mine = useQuery({ queryKey: ["supplierPayments", "MINE"], queryFn: () => fetchPayments(new URLSearchParams("waitingForMe=true&size=1")), enabled: can(me, "SCM_SUPPLIER_PAYMENT", "APPROVE"), staleTime: 60_000 });
  return (
    <>
      <LinkTabs label="협력사 대금" tabs={[{ to: "/supplier-payments", text: "지급", count: mine.data?.totalCnt }, { to: "/purchase-ledger", text: "대금 원장" }]} />
      <p className={form.notice}>지금은 국내 협력사에 원화로 보내는 대금만 됩니다. 시스템이 돈을 보내지는 않습니다.</p>
    </>
  );
}

/** 수취 계좌. 번호는 서버가 가려서 준다. 계좌 등록이 열리기 전에는 값이 없다 */
export const accountText = (a?: ReceivingAccount | null) => (a ? `${a.maskedAccountNo ? `${a.maskedAccountNo}, ` : ""}계좌 ${a.accountSn}, 버전 ${a.accountVer}` : "등록된 계좌가 없습니다. 은행에 등록해 둔 계좌를 확인하세요.");
