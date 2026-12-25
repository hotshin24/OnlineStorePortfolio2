import { useQuery } from "@tanstack/react-query";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { fetchPolicies } from "../../lib/discounts";
import { can, useMe } from "../../lib/session";

/** 할인·쿠폰 탭. 결재는 결재할 권한이 있는 사람에게만, 기다리는 건수와 함께 (IM-1405 A) */
export function DiscountTabs() {
  const { data: me } = useMe();
  const approver = can(me, "PRM_DISCOUNT_POLICY", "APPROVE");
  const waiting = useQuery({ queryKey: ["discountPolicies", "waiting"], queryFn: () => fetchPolicies(new URLSearchParams({ approvalStatus: "PENDING", size: "1" })), enabled: approver, staleTime: 60_000 });
  const policy = can(me, "PRM_DISCOUNT_POLICY");
  return <LinkTabs label="할인·쿠폰 화면" tabs={[
    ...(policy ? [{ to: "/discounts", text: "할인 정책" }] : []), ...(approver ? [{ to: "/discounts/approvals", text: "결재", count: waiting.data?.totalCnt }] : []),
    ...(can(me, "PRM_MEMBER_COUPON") ? [{ to: "/discounts/member-coupons", text: "회원 쿠폰" }] : []), ...(policy ? [{ to: "/coupon-packs", text: "쿠폰팩" }, { to: "/campaigns", text: "캠페인" }] : []),
  ]} />;
}
