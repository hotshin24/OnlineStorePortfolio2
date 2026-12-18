import { LinkTabs } from "../../components/ui/LinkTabs";

// 회원 통계 메뉴의 탭 2개 (관리자 20 IM-771 A): 유입 경로는 기간 상한(3개월)이 회원 통계(366일)와 달라 쪽을 나눈다
export function MemberStatTabs() {
  return (
    <LinkTabs
      label="회원 통계 메뉴"
      tabs={[
        { to: "/stats/members", text: "가입·탈퇴·휴면" },
        { to: "/stats/members/attribution", text: "유입 경로" },
      ]}
    />
  );
}
