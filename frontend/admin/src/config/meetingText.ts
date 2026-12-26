// 운영 회의실의 글과 에이전트의 모양 한곳 (회의실-1 A, docs/회의실_화면과문구_2026-12-25.md). 색과 글을 바꾸려면 여기만 고친다.
// 서버의 규칙이 찾은 것을 "AI 분석 결과"라고 하지 않는다. 값은 서버가 준 것만 넣고, 재고가 적다고 "부족"이라 단정하지 않는다.
export type AgentFace = { name: string; icon: "chief" | "price" | "sales" | "stock" | "check"; color: string; ink: string; onNavy: string; target: string; done: string };

/** color: 막대와 아이콘, ink: 흰 바탕의 글자(대비 5 이상), onNavy: 남색 위의 큰 수(대비 6 이상) */
export const AGENT_FACE: Record<string, AgentFace> = {
  OPERATIONS_MEETING: { name: "총괄 에이전트", icon: "chief", color: "var(--c-text)", ink: "var(--c-text)", onNavy: "var(--c-on-hero)", target: "업무 배정", done: "업무 배정 완료" },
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
  person: "회의 진행자", checkName: "위반이 나온 검사",
  agents: "전문 에이전트",
  assigning: "업무를 배정하고 있습니다",
  /** others: 다 읽고 끝난 것이 아닌 에이전트마다의 말. 실패를 "완료"에 넣지 않는다 (HX-32) */
  progress: (total: number, done: number, others: string[], skipped: number, merging: boolean) =>
    `${total}개 중 ${done}개 완료${[...new Set(others)].map((x) => ` · ${x} ${others.filter((o) => o === x).length}개`).join("")}${skipped ? ` · 참여하지 않음 ${skipped}개` : ""}${merging ? " · 결과를 종합하고 있습니다" : ""}`,
  status: { ACCEPTED: "대기", RUNNING: "분석 중", SUCCEEDED: "분석 완료", PARTIALLY_SUCCEEDED: "일부 분석 완료", FAILED: "조회 실패", CANCELED: "취소", NOT_PERMITTED: "권한 없음", NOT_AVAILABLE: "사용할 수 없음" } as Record<string, string>,
  steps: ["업무 배정", "병렬 분석", "교차 분석", "완료"],
  empty: "조회 결과 0건", partial: "일부 자료만 조회",
  target: "분석 대상",
  assign: "업무 배정",
  merge: "종합",
  dbValue: "DB 조회값",
  assume: (n: number, unit: string) => `예상 판매 금액: 주문 가능 재고 ${n.toLocaleString("ko-KR")}${unit}${unit === "장" ? "이" : "가"} 모두 팔린다고 가정`, askRound: "확인", refusedRound: "접수 안 됨",
  askTitle: (n: number) => `결재를 기다리는 할인 요청이 ${n}건입니다. 어느 요청을 볼까요?`, askHow: "번호나 할인율을 말하거나 줄을 고르세요. 그다음 보내기를 누르면 조사합니다.",
  askPicked: (n: number, name: string) => `${n}번 ${name}, 이 요청으로 봅니다. 보내기를 누르면 조사합니다.`, askMany: (l: number[]) => `${l.join("번, ")}번이 해당합니다. 어느 것인가요?`, askNone: "목록에 없는 말입니다. 번호로 말하거나 줄을 골라 주세요.",
  slot: "결과를 기다리는 중", slotEnded: "조회를 마쳤습니다. 종합할 때 보입니다", detail: "분석 내용 및 근거", basisOpen: "근거",
  /** 에이전트가 쓴 글은 조회한 값과 어긋날 수 있어 접어 두고 표시한다 (STB-154). 가격 심사의 문장은 서버가 쓴다 */
  aiWritten: "AI 작성",
  answers: "에이전트별 답변",
  answersNote: "AI가 작성한 글이 들어 있습니다. 수량과 금액은 DB 조회값과 표를 기준으로 확인하세요.",
  failed: "데이터 조회 실패",
  rankRead: "판매 순위 조회 완료", periodLater: "조회 기간 확인 중",
  /** "정상"은 쓰지 않는다: 대상 검증이 모두 끝났는지를 서버가 아직 주지 않는다 */
  violated: (n: number) => `위반이 나온 검사 ${n}개`, unverified: (n: number) => `확인하지 못한 검사 ${n}개`, runFailed: (n: number) => `실행 실패 ${n}건`,
  notNormal: "해당 항목은 정상으로 판정되지 않았습니다.",
  rule: "서버가 확인한 결과",
  ruleLong: "업무 규칙 기반 교차 분석",
  incomplete: "종합 분석 미완료",
  // 모델이 자료의 줄을 빠뜨려도 비어 보인다 (STB-158). "없다"고 단정하지 않는다
  none: "교차 분석에서 확인된 상품이 없습니다.",
  noneNote: "답에 나온 품번끼리만 비교한 결과입니다. 답에서 빠진 상품이 있을 수 있으며, 문제가 없다는 뜻은 아닙니다.",
  discount: "요청 할인율", rank: (period: string) => `${period.replace(/간$/, "")} 판매 금액 순위`, stock: "주문 가능 재고", stockOf: (option: string) => `${option} 주문 가능 재고`,
  discountSub: "결재 대기", /** 조회한 기간을 늘 함께: 질문의 기간과 다르면 위의 질문과 나란히 보여 알 수 있다 */
  rankSub: (qty: string, unit: string, asked: string) => `${qty}${unit} 판매 · 조회 기간 ${asked}`, stockSub: (total: string | null, more: boolean) => ["안전 재고 제외", more && "다른 옵션도 적음", total && `모든 옵션 ${total}`].filter(Boolean).join(" · "),
  /** unit: 상품의 대분류로 정한 세는 말 (장, 켤레, 개) */
  basis: (unit: string) => `기준: 판매 금액 10위 이내, 사이즈별 주문 가능 재고 5${unit} 이하`,
  /** 값이 있는 문장만 쓴다. 순위, 할인율, 수량, 기간은 이 실행이 조회한 값이다 */
  rankAndDiscount: (period: string, rank: string, rt: string) => `${period} 판매 금액 ${rank}위인 상품에 ${rt}% 할인 요청이 접수되었습니다.`,
  onlyRank: (period: string, rank: string, qty: string, unit: string) => `${period} 판매 금액 ${rank}위이며 ${qty}${unit}${unit === "장" ? "이" : "가"} 팔렸습니다.`,
  onlyDiscount: (rt: string) => `이 상품에 ${rt}% 할인 요청이 접수되었습니다.`,
  /** 재고는 그 옵션 하나의 것이다. 상품 전체로 읽히지 않게 옵션을 문장에 넣는다 */
  stockNow: (option: string, qty: string, unit: string) => `${option}의 주문 가능 재고는 ${qty}${unit}입니다.`,
  /** 2차의 물음에 답하는 고정 문장. AI가 승인이나 반려를 권하지 않는다 */
  answerLine: "승인할지는 관리자가 정합니다. 판단에 필요한 사실을 다시 확인했습니다.", noRequest: "가격 심사 에이전트가 조회한 할인 요청은 0건입니다. 아래는 함께 조회한 다른 자료의 결과입니다.",
  authority: "최종 승인 권한은 관리자에게 있습니다.",
  links: { stock: "재고 상세", price: "가격 요청 상세", simulate: "할인 시뮬레이션" },
  others: "다른 교차 분석",
  ops: "AI 관제에서 실행 내역 보기", opsClose: "실행 내역 접기", opsTitle: "AI 관제 · 이 실행의 내역", fakeOps: "테스트 모델 · 외부 AI를 호출하지 않음 · 토큰과 비용은 시험용 값", opsOpen: "관제센터에서 열기",
  call: { model: (turn: number) => `AI 모델 ${turn}번째 호출`, tool: (cd: string) => `조회: ${TOOL_NAME[cd] ?? cd}` },
  /** 회차 (HACDS). 에이전트는 서로의 답을 보지 않으므로 토론이나 반론이라고 하지 않는다 */
  keyLines: "조회한 결과", otherPeriod: (label: string, from: string, to: string) => `조회 기간이 질문과 다릅니다. 질문한 기간은 ${label} (${from} ~ ${to})입니다. 아래 값은 그 기간의 것이 아닙니다.`, round: (n: number) => `${n}차`, oldMeeting: "앞 회의 ", human: "회의 진행자의 질문", earlier: "이 회차에서 조회한 값입니다. 지금 값과 다를 수 있습니다.", readAt: (t: string) => `${t}에 조회`,
  phase: (again: boolean, n: number, merging: boolean) => (merging ? "총괄 에이전트가 결과를 모으고 있습니다" : n ? `AI 에이전트 ${n}개가 ${again ? "다시 " : ""}조사하고 있습니다` : "총괄 에이전트가 맡길 업무를 정하고 있습니다"),
  phaseDone: (again: boolean, n: number, sent: number) => (n === 0 ? "조사를 마친 AI 에이전트가 없습니다" : `AI 에이전트 ${n < sent ? `${sent}개 중 ` : ""}${n}개가 ${again ? "다시 " : ""}조사했습니다`),
  /** 총괄의 끝난 상태. 근거를 확보한 에이전트의 수에서만 나온다 */
  chiefDone: (canceled: boolean, n: number, sent: number, whole: boolean, partial: boolean) => (canceled ? "회의가 중단됨" : n === 0 ? "종합하지 못함" : n < sent ? `확인된 ${n}개로 종합` : !whole ? "일부 자료로 종합" : partial ? "일부를 마치지 못함" : "종합 완료"),
  /** 마지막 AI 호출(보여 줄 차례 고르기)만 실패한 때. 조사와 서버의 종합은 끝났다 */
  noOrder: "AI가 결과의 순서를 정하지 못해 정해 둔 순서로 보입니다. 조회한 값과 결론은 그대로입니다.",
  stopped: { MODEL_ERROR: "AI와의 연결이 끊기거나 오류가 나서 이번 질문의 결과를 만들지 못했습니다. 다시 시작하면 같은 질문을 처음부터 조사합니다.", SERVER_STOPPED: "서버가 다시 시작되어 회의가 중간에 멈췄습니다. 다시 시작하면 같은 질문을 처음부터 조사합니다." } as Record<string, string>,
  notAccepted: "지금은 AI 회의를 할 수 없어 질문이 접수되지 않았습니다. 다시 시도해도 같으면 담당자에게 알려 주세요.",
  absent: "이번 회차 미참여", many: (n: number) => `상품 ${n}개를 확인했습니다`,
  fresh: "앞 회차를 이어 볼 수 없어 새 회의로 물었습니다. 시간이 많이 지나면 앞 회의를 이을 수 없습니다. 이 답에는 앞에서 나온 내용이 들어 있지 않습니다.",
  follow: "이어서 물어보세요", followNote: "앞 회차의 맥락을 함께 보내고, 필요한 자료는 지금 다시 조회합니다.", send: "보내기",
  going: (n: number) => `이어지는 회의 · 다음은 ${n}차`, starting: "새 회의",
  endAsk: (n: number) => (n ? `지금 회의(${n}차까지)를 끝내고 새 회의를 시작할까요? 다음 질문은 앞 내용을 이어받지 않습니다.` : "지금 회의를 끝내고 새 회의를 시작할까요?"), endYes: "끝내고 새 회의", endNo: "이 회의 계속하기",
  lost: "앞 회의를 읽지 못해 이어 물을 수 없습니다. [다시 읽기]를 누르거나, 앞 내용이 필요 없으면 새 회의를 시작해 주세요.", again: "다시 읽기",
  changed: (from: string, to: string) => `분석 대상이 바뀌었습니다: ${from} → ${to}`,
  subject: "이 회의의 상품", noSubject: "상품을 정하지 않음", choose: "어느 상품에 대한 질문인지 골라 주세요", detach: "떼기",
  compare: "대안 비교", compareOpen: "대안 비교하기", compareClose: "대안 비교 접기", compareOnly: "요청대로, 한도까지, 할인하지 않음의 세 가지만 비교합니다. 다른 할인율은 지금 비교할 수 없습니다.", compareNote: "서버가 계산한 값이며 실제 매출이 아닙니다. 할인하면 얼마나 더 팔릴지는 자료가 없어 넣지 않았습니다.",
  compareClosed: "결재 대기인 요청만 비교합니다.", compareUnknown: "이 요청의 지금 할인율을 확인하지 못해 비교하지 않습니다.",
  rateChanged: (old: number, now: number) => `회의에서 본 할인율은 ${old}%인데, 다시 조회한 이 상품의 할인율은 ${now}%입니다. 다시 조회한 값으로 비교합니다.`,
  asRequested: "요청대로", inLimit: "한도까지", noDiscount: "할인하지 않음",
  price: "새 판매가", limit: "할인 한도", sellOut: "예상 판매 금액", sellOutNote: "주문 가능 재고가 모두 팔린다고 가정",
  decide: "가격 결재에서 결정하기", request: "요청의 지금 상태",
  /** 없는 것과 볼 수 없는 것을 다르게 말하지 않는다 */
  notFound: "요청한 정보를 찾지 못했습니다 (없거나 담당 범위 밖)",
  wide: "넓게 보기", narrow: "메뉴 보기",
} as const;
