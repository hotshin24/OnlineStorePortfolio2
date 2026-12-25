// 운영 회의실의 글과 에이전트의 모양 한곳 (회의실-1 A, docs/회의실_화면과문구_2026-12-25.md). 색과 글을 바꾸려면 여기만 고친다.
// 서버의 규칙이 찾은 것을 "AI 분석 결과"라고 하지 않는다. 값은 서버가 준 것만 넣고, 재고가 적다고 "부족"이라 단정하지 않는다.
export type AgentFace = { name: string; icon: "chief" | "price" | "sales" | "stock" | "check"; color: string; ink: string; onNavy: string; target: string; done: string };

/** color: 막대와 아이콘, ink: 흰 바탕의 글자(대비 5 이상), onNavy: 남색 위의 큰 수(대비 6 이상) */
export const AGENT_FACE: Record<string, AgentFace> = {
  OPERATIONS_MEETING: { name: "운영 총괄 에이전트", icon: "chief", color: "var(--c-text)", ink: "var(--c-text)", onNavy: "var(--c-on-hero)", target: "업무 배정", done: "업무 배정 완료" },
  PRICE_REVIEW: { name: "가격 심사 에이전트", icon: "price", color: "var(--c-series-1)", ink: "var(--c-ink-1)", onNavy: "var(--c-hero-1)", target: "가격 변경 요청", done: "가격 변경 요청 조회 완료" },
  SALES_ANALYST: { name: "매출 분석 에이전트", icon: "sales", color: "var(--c-series-2)", ink: "var(--c-ink-2)", onNavy: "var(--c-hero-2)", target: "매출 · 상품 판매 순위", done: "판매 통계 조회 완료" },
  OPERATIONS_ASSISTANT: { name: "재고·운영 에이전트", icon: "stock", color: "var(--c-series-3)", ink: "var(--c-ink-3)", onNavy: "var(--c-hero-3)", target: "주문 · 출고 · 재고", done: "운영 자료 조회 완료" },
  DAILY_CHECK_EXPLAINER: { name: "시스템 검증 에이전트", icon: "check", color: "var(--c-series-4)", ink: "var(--c-ink-4)", onNavy: "var(--c-hero-4)", target: "매일 검증 · 배치 결과", done: "조회 완료, 결과는 상세에서" },
};
export const faceOf = (agentCd: string, name: string): AgentFace => AGENT_FACE[agentCd] ?? { ...AGENT_FACE.OPERATIONS_MEETING, name, target: "맡은 자료", done: "조회 완료" };

/** 관제에 남은 도구 이름 → 무엇을 조회했는지 */
const TOOL_NAME: Record<string, string> = {
  price_requests: "가격 요청 목록", price_request: "가격 요청 상세", product_stat: "상품 판매 통계", sales_stat: "매출 통계", stock_search: "재고", stock_exceptions: "재고 예외",
  supply_deadlines: "공급 기한", shipment_stalls: "출고 정체", batch_runs: "배치 실행 이력", batch_run: "배치 실행 상세",
};

export const TEXT = {
  title: "AI 운영 회의실",
  note: "전문 에이전트가 자료를 나누어 조회하고 하나의 보고서로 정리합니다. 조회만 하며 승인이나 재실행은 하지 않습니다.",
  agents: "전문 에이전트",
  assigning: "업무를 배정하고 있습니다",
  progress: (total: number, done: number, unread: number, unknown: number, over: boolean, skipped: number, merging: boolean) =>
    `${total}개 중 ${done}개 완료${unread ? ` · 확인하지 못함 ${unread}개` : ""}${unknown ? ` · ${over ? "조회 여부 알 수 없음" : "조회 확인 중"} ${unknown}개` : ""}${skipped ? ` · 참여하지 않음 ${skipped}개` : ""}${merging ? " · 결과를 종합하고 있습니다" : ""}`,
  status: { ACCEPTED: "대기", RUNNING: "분석 중", SUCCEEDED: "분석 완료", PARTIALLY_SUCCEEDED: "일부 분석 완료", FAILED: "조회 실패", CANCELED: "취소", NOT_PERMITTED: "권한 없음", NOT_AVAILABLE: "사용할 수 없음" } as Record<string, string>,
  steps: ["업무 배정", "병렬 분석", "교차 분석", "완료"],
  /** 자료를 읽은 것으로 확인되지 않은 에이전트 (HX-32). no: 부르지 않았거나 모두 실패, unknown: 지금 오는 값으로는 모름. 0건은 읽은 것이다 */
  notRead: (read: "yes" | "no" | "unknown", over: boolean) => (read === "no" ? "확인하지 못함" : over ? "조회 여부 알 수 없음" : "조회 확인 중"),
  notReadNote: { no: "자료를 조회하지 않았거나 조회에 실패해 답을 보이지 않습니다.", unknown: "조회한 기록을 확인할 수 없어 답을 보이지 않습니다. 조회에 실패했다는 뜻은 아닙니다." },
  target: "분석 대상",
  assign: "업무 배정",
  merge: "종합",
  dbValue: "DB 조회값",
  detail: "분석 내용 및 근거",
  /** 에이전트가 쓴 글은 조회한 값과 어긋날 수 있어 접어 두고 표시한다 (STB-154). 가격 심사의 문장은 서버가 쓴다 */
  aiWritten: "AI 작성",
  answers: "에이전트별 답변",
  answersNote: "AI가 작성한 글이 들어 있습니다. 수량과 금액은 DB 조회값과 표를 기준으로 확인하세요.",
  failed: "데이터 조회 실패",
  rankRead: "판매 순위 조회 완료", periodLater: "조회 기간 확인 중",
  /** "정상"은 쓰지 않는다: 대상 검증이 모두 끝났는지를 서버가 아직 주지 않는다 */
  violated: (n: number) => `위반이 나온 검사 ${n}개`, unverified: (n: number) => `확인하지 못한 검사 ${n}개`, runFailed: (n: number) => `실행 실패 ${n}건`,
  notNormal: "해당 항목은 정상으로 판정되지 않았습니다.",
  rule: "교차 분석 · 업무 규칙",
  ruleLong: "업무 규칙 기반 교차 분석",
  incomplete: "종합 분석 미완료",
  // 모델이 자료의 줄을 빠뜨려도 비어 보인다 (STB-158). "없다"고 단정하지 않는다
  none: "교차 분석에서 확인된 상품이 없습니다.",
  noneNote: "답에 나온 품번끼리만 비교한 결과입니다. 답에서 빠진 상품이 있을 수 있으며, 문제가 없다는 뜻은 아닙니다.",
  discount: "요청 할인율", rank: (period: string) => `${period.replace(/간$/, "")} 판매 금액 순위`, stock: "주문 가능 재고",
  discountSub: "결재 대기", /** 조회한 기간을 늘 함께: 질문의 기간과 다르면 위의 질문과 나란히 보여 알 수 있다 */
  rankSub: (qty: string, asked: string) => `${qty}장 판매 · 조회 기간 ${asked}`, stockSub: (what: string) => `안전 재고 제외 · ${what}`,
  basis: "기준: 판매 금액 10위 이내, 사이즈별 주문 가능 재고 5장 이하",
  /** 값이 있는 문장만 쓴다. 순위, 할인율, 수량, 기간은 이 실행이 조회한 값이다 */
  rankAndDiscount: (period: string, rank: string, rt: string) => `${period} 판매 금액 ${rank}위인 상품에 ${rt}% 할인 요청이 접수되었습니다.`,
  stockNow: (qty: string) => `현재 주문 가능 재고는 ${qty}장입니다.`,
  authority: "최종 승인 권한은 관리자에게 있습니다.",
  links: { stock: "재고 상세", price: "가격 요청 상세", simulate: "할인 시뮬레이션" },
  others: "다른 교차 분석",
  ops: "AI 관제에서 실행 내역 보기", opsClose: "실행 내역 접기", opsTitle: "AI 관제 · 이 실행의 내역", fakeOps: "가짜 모델 · 토큰과 비용은 시험용 값", opsOpen: "관제센터에서 열기",
  call: { model: (turn: number) => `AI 모델 ${turn}번째 호출`, tool: (cd: string) => `조회: ${TOOL_NAME[cd] ?? cd}` },
  wide: "넓게 보기", narrow: "메뉴 보기",
} as const;
