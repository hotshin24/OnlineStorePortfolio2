import { can, useMe } from "../../lib/session";
import { LinkTabs } from "../../components/ui/LinkTabs";

// 회원 메뉴 탭 2개 (관리자 12, IM-680 C): 목록 쪽에만 둔다(상세에는 없음, IM-575 A와 같게)
export function MemberTabs({ manualCnt }: { manualCnt?: number }) {
  const { data: me } = useMe();
  return (
    <LinkTabs label="회원 메뉴" tabs={[
      ...(can(me, "MBR_MEMBER") ? [{ to: "/members", text: "회원 목록" }, { to: "/members/manual-grades", text: "수동 등급", count: manualCnt }] : []),
      ...(can(me, "MBR_REQUEST") ? [{ to: "/account-merges", text: "계정 합치기" }] : []),
      ...(can(me, "MBR_TAG") ? [{ to: "/members/tags", text: "회원 태그" }] : []),
      ...(can(me, "MBR_SANCTION") ? [{ to: "/members/sanctions", text: "회원 제재" }, { to: "/members/employees", text: "임직원 자격·인증" }] : []),
    ]} />
  );
}
