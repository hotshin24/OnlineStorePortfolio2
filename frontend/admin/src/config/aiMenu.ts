import { AGENT, type AiAgent } from "../lib/ai";
import { AI_MENU } from "../lib/aiAdmin";
import { canOps } from "../lib/opsCenter";
import { can, type Me } from "../lib/session";

// 관리자 메뉴의 AI 세 그룹 (사용자 2026-12-25 AI메뉴-4 A): AI AGENTS 업무를 돕는 AI, AI CONTROL CENTER 관제와 비용, AI LAB 실제 고객이 아닌 시험.
// 주소와 권한은 그대로이고 모으기만 한다. 권한 표의 메뉴가 아니라 MENUS에 넣지 않는다 (대시보드와 같음). 볼 수 있는 화면이 없는 그룹은 나오지 않는다.
/** also: 이 줄이 함께 켜지는 딸린 주소의 앞부분 */
export type AiPage = { path: string; label: string; also?: string };
export type AiMenuGroup = { name: string; pages: AiPage[] };

export function aiMenuGroups(me: Me, agents: AiAgent[], designReview: boolean): AiMenuGroup[] {
  const has = (cd: string) => agents.some((a) => a.agentCd === cd);
  const groups: AiMenuGroup[] = [
    {
      name: "AI AGENTS",
      pages: [
        ...(agents.length > 0 ? [{ path: "/ai/agents", label: "AI 업무 도우미 안내" }] : []),
        ...(can(me, "SYS_STAT_SALES") || can(me, "SYS_STAT_PRODUCT") ? [{ path: "/stats/simulator", label: "할인 시뮬레이터" }] : []),
        ...(has(AGENT.MEETING) ? [{ path: "/ai/meeting", label: "운영 회의실" }] : []),
        ...(designReview ? [{ path: "/design-review", label: "설계·아키텍처 검토", also: "/design-review/" }] : []),
        ...(has(AGENT.DESIGN_DOC) ? [{ path: "/ai/docs", label: "설계 문서 도우미" }] : []),
      ],
    },
    {
      name: "AI CONTROL CENTER",
      pages: [
        ...(canOps(me) ? [{ path: "/ops-center/ai", label: "관제센터", also: "/ops-center/" }] : []),
        ...(can(me, AI_MENU) ? [{ path: "/ai/usage", label: "AI 사용량·비용" }] : []),
      ],
    },
    {
      name: "AI LAB",
      pages: can(me, AI_MENU) ? [{ path: "/ai/test-runs", label: "가상 고객 시험단", also: "/ai/test-runs/" }, { path: "/ai/contests", label: "AI 쇼핑 대회", also: "/ai/contests/" }] : [],
    },
  ];
  return groups.filter((g) => g.pages.length > 0);
}

export const aiPageOn = (p: AiPage, pathname: string) => pathname === p.path || (!!p.also && pathname.startsWith(p.also));

/** 업무 화면 안에 카드로 있는 도우미가 어디에 있는지. 서버 목록에 있는 도우미만 안내 쪽에 나온다 */
export const AGENT_PLACE: Record<string, { does: string; where: string; to?: string }> = {
  [AGENT.OPERATIONS]: { does: "막힌 주문, 부족한 재고처럼 지금 살필 일을 찾아 알려 줍니다.", where: "모든 화면 위쪽의 [AI 도우미]" },
  [AGENT.DAILY_CHECK]: { does: "매일 검증에서 걸린 것을 쉬운 말로 풀어 줍니다.", where: "끝난 배치 실행의 상세", to: "/batches/runs" },
  [AGENT.SALES]: { does: "고른 기간의 매출이 왜 바뀌었는지 살핍니다.", where: "매출 통계", to: "/stats/sales" },
  [AGENT.SIMULATOR]: { does: "할인했을 때의 매출 계산에 설명을 붙입니다.", where: "할인 시뮬레이터", to: "/stats/simulator" },
  [AGENT.PRICE]: { does: "결재할 가격 변경에서 살필 점을 알려 줍니다. 결재는 사람이 합니다.", where: "결재 대기 중인 가격 변경 요청의 상세", to: "/products/price-changes" },
  [AGENT.PRODUCT_DRAFT]: { does: "상품 설명의 초안을 씁니다. 저장은 사람이 합니다.", where: "상품 상세", to: "/products/styles" },
  [AGENT.AD_REVIEW]: { does: "표시와 광고 문구에서 확인할 곳을 찾습니다.", where: "상품 상세", to: "/products/styles" },
  [AGENT.MEETING]: { does: "여러 도우미가 살핀 것을 보고서 하나로 모읍니다.", where: "운영 회의실", to: "/ai/meeting" },
  [AGENT.DESIGN_DOC]: { does: "설계 문서에서 답을 찾아 출처와 함께 보여 줍니다.", where: "설계 문서 도우미", to: "/ai/docs" },
};
