// AI Control Center (29번, docs/dashboard-upgrade/center_trees.txt): 서비스 15개의 이름, 쓰는 곳, 여는 주소. 화면이 아는 고정된 사실만 적는다.
// 켜짐과 검증은 여기 적지 않는다: 서버 설정과 어긋나기 때문이다. 상태를 알려 주는 조회(센터-2)가 생기면 그 값만 보인다.
export type ServiceIconName = "chief" | "price" | "sales" | "stock" | "check" | "find" | "photo" | "size" | "style" | "voice" | "label" | "sim" | "pen" | "doc" | "people" | "coin" | "done";
export type AiService = { agentCd: string; name: string; en?: string; icon: ServiceIconName; place: string; to?: string; go?: string };
export const AI_SERVICES: { title: string; items: AiService[] }[] = [
  { title: "고객 화면", items: [
    { agentCd: "PRODUCT_FINDER", name: "상품 찾기", en: "Find products", icon: "find", place: "쇼핑몰의 검색 창" },
    { agentCd: "IMAGE_PRODUCT_FINDER", name: "사진으로 찾기", en: "Find by photo", icon: "photo", place: "쇼핑몰의 검색 창" },
    { agentCd: "SIZE_HELPER", name: "사이즈", en: "Find my size", icon: "size", place: "쇼핑몰의 상품 상세" },
    { agentCd: "STYLIST", name: "스타일리스트", en: "Stylist", icon: "style", place: "쇼핑몰의 AI STUDIO" },
    { agentCd: "VOICE_SHOPPING", name: "음성 쇼핑", en: "Voice", icon: "voice", place: "쇼핑몰의 AI STUDIO" },
  ] },
  { title: "관리자 화면", items: [
    { agentCd: "OPERATIONS_MEETING", name: "HACDS 운영 회의실", icon: "chief", place: "운영 회의실", to: "/ai/meeting", go: "회의실 열기" },
    { agentCd: "PRICE_REVIEW", name: "가격 심사", icon: "price", place: "가격 변경 요청 상세", to: "/products/price-changes" },
    { agentCd: "AD_LABEL_REVIEW", name: "표시·광고 점검", icon: "label", place: "상품 상세", to: "/products/styles" },
    { agentCd: "SALES_ANALYST", name: "매출 분석", icon: "sales", place: "매출·상품·회원 통계", to: "/stats/sales" },
    { agentCd: "OPERATIONS_ASSISTANT", name: "재고·운영", icon: "stock", place: "관리자 홈", to: "/" },
    { agentCd: "DAILY_CHECK_EXPLAINER", name: "시스템 검증", icon: "check", place: "배치 실행 상세", to: "/batches/runs" },
    { agentCd: "BUSINESS_SIMULATOR", name: "할인 시뮬레이터 설명", icon: "sim", place: "할인 시뮬레이터", to: "/stats/simulator" },
    { agentCd: "PRODUCT_DRAFT", name: "상품 등록 초안", icon: "pen", place: "상품 상세", to: "/products/styles" },
    { agentCd: "DESIGN_DOC", name: "설계 문서", icon: "doc", place: "설계 문서 도우미" },
  ] },
  { title: "시험", items: [{ agentCd: "VIRTUAL_CUSTOMER", name: "가상 고객 시험단", icon: "people", place: "품질 검증", to: "/ai/test-runs", go: "결과 보기" }] },
];
/** 회의에서 함께 일하는 차례. 이름, 색, 맡은 자료는 회의실의 것(config/meetingText)을 그대로 쓴다 */
export const MEETING_AGENTS = ["OPERATIONS_MEETING", "PRICE_REVIEW", "SALES_ANALYST", "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER"];
