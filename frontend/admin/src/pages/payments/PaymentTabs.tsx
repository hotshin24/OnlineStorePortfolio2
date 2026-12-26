import { can, useMe } from "../../lib/session";
import { useQuery } from "@tanstack/react-query";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { fetchExceptions, fetchWebhookReviews } from "../../lib/payments";

// 결제 목록과 예치금 출금에서 공유한다. 각 메뉴의 조회 권한으로 탭과 건수 조회를 제한한다.
export function PaymentTabs() {
  const { data: me } = useMe();
  const ex = useQuery({ queryKey: ["paymentExceptions", false], queryFn: () => fetchExceptions(false), enabled: can(me, "PAY_PAYMENT") });
  const open = ex.data ? ex.data.payments.length + ex.data.cancels.length : undefined;
  const wh = useQuery({ queryKey: ["webhookReviews", false], queryFn: () => fetchWebhookReviews(false), enabled: can(me, "PAY_PAYMENT") });
  return (
    <LinkTabs
      label="결제 메뉴"
      tabs={[
        ...(can(me, "PAY_PAYMENT") ? [
          { to: "/payments", text: "결제" },
          { to: "/payment-environment", text: "결제 환경·웹훅 한도" },
          { to: "/refund-requests", text: "환불 요청" },
          { to: "/payment-exceptions", text: "예외 처리함", count: open },
          { to: "/payment-webhooks", text: "웹훅 검토", count: wh.data?.length },
        ] : []),
        ...(can(me, "SYS_CODE") ? [{ to: "/codes?group=PAYMENT_POLICY&policy=Y", text: "결제·웹훅 정책값" }] : []),
        ...(can(me, "PAY_PG_SETTING") ? [{ to: "/pg-settings", text: "결제 환경 설정" }] : []),
        ...(can(me, "PAY_DEPOSIT") ? [{ to: "/deposit-payouts", text: "예치금 출금" }] : []),
      ]}
    />
  );
}
