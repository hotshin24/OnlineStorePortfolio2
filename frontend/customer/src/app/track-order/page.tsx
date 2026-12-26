import { LeaveReset } from "@/components/ui/LeaveReset";
import type { Metadata } from "next";
import { InfoShell } from "@/components/layout/InfoShell";
import { TrackOrder } from "@/components/info/TrackOrder";

// 고객 16 주문 조회 (시안 customerServiceTrackYourOrder.html, 구현 IM-954 A): 로그인 없이 주문번호·우편번호·이메일로 상태와 송장을 본다.
export const metadata: Metadata = { title: "Track Your Order" };

export default function Page() {
  return (
    <InfoShell active="/track-order" title="Track Your Order">
      <LeaveReset><TrackOrder /></LeaveReset>
    </InfoShell>
  );
}
