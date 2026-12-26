import { adminCall } from "./api";
import type { CodeList } from "../config/codes";

// AI 사용량·비용과 가상 고객 시험 결과 조회.
// [임시 계약] 3번 세션의 조회 API가 아직 없어 6번이 정한 모양이다 (docs/AI화면_상태표와임시계약_2026-12-24.md). 바뀌면 이 파일과 두 쪽만 고친다.
// 비용은 달러(AI-88 A). 질문·답 본문은 어디에도 없다. 숫자는 모두 서버 값이고 화면에서 더하거나 빼지 않는다.

/** 메뉴 권한 SYS_AI READ (V30, 최고 관리자만, IM-1004 A). 설계 문서 도우미도 같은 메뉴다. 서버도 같은 메뉴로 거절해야 한다 */
export const AI_MENU = "SYS_AI";

const q = (v: Record<string, string | number | undefined>) => new URLSearchParams(Object.entries(v).filter(([, x]) => x !== undefined && x !== "").map(([k, x]) => [k, String(x)])).toString();

export type Paged<T> = { page: number; size: number; totalCnt: number; items: T[] };
type Failure = { code?: string; message?: string } | null;
type Budget = { code: string; limitUsd: number; actualUsd: number; estimatedUsd: number; reservedUsd: number; remainingUsd: number };
type Usage = { modelCallCnt: number; retryCnt: number; inputTokens: number; outputTokens: number; actualUsd: number; estimatedUsd: number };
export type AiUsage = {
  /** 어느 DB의 기록인지 서버 설정값 (예: "로컬 데모", "가상 고객 shop-vc"). 없으면 화면이 "이름 없음"으로 적는다 */
  environmentNm: string | null;
  budgetDt: string; budgets: Budget[];
  runs: { totalCnt: number; activeCnt: number; succeededCnt: number; partialCnt: number; failedCnt: number; canceledCnt: number };
  tokens: { input: number; output: number; cacheRead: number; cacheWrite: number };
  cost: { actualUsd: number; estimatedUsd: number; reservedUsd: number };
  models: (Usage & { vendorNm: string; modelNm: string; fake: boolean })[];
  agents: (Usage & { agentCd: string; runCnt: number; succeededCnt: number; partialCnt: number; failedCnt: number; canceledCnt: number })[];
  failures: { code: string; cnt: number }[];
};
export type AiRunRow = {
  runNo: string; agentCd: string; budgetCd: string; status: string; failure?: Failure; fake: boolean; modelNm: string | null; acceptedAt: string; finishedAt: string | null;
  modelCallCnt: number; retryCnt: number; toolCallCnt: number; inputTokens: number; outputTokens: number; reservedUsd: number; actualUsd: number; estimatedUsd: number;
};
export const fetchAiUsage = (from: string, to: string) => adminCall<AiUsage>(`/api/admin/ai/usage?${q({ from, to })}`);
export const fetchAiRuns = (from: string, to: string, f: { agentCd?: string; status?: string; page: number; size: number }) =>
  adminCall<Paged<AiRunRow>>(`/api/admin/ai/usage/runs?${q({ from, to, ...f })}`);

export type Meter = { steps: number; modelCalls: number; retries: number; inputTokens: number; outputTokens: number; costUsd: number };
export type TestRunRow = { runNo: string; openedAt: string; closedAt: string | null; modelNm: string | null; fake: boolean; environmentNm: string | null; customerCnt: number; activeCnt: number; passedCnt: number; limitedCnt: number; defectCnt: number; notStartedCnt: number; costUsd: number };
export type TestCustomer = {
  runNo: string; personaCd: string; personaNm: string; scenarioCd: string; scenarioNm: string; keyboardOnly: boolean; status: string; failure?: Failure;
  /** 4번의 확인 코드가 정한 판정. 모델이 한 말이 아니다. 아직 판정 전이면 null */
  verdictCd: string | null; verdictNote: string | null;
  /** 상한에 닿은 까닭 (4번 run.json limitCause, 코드가 가림). 상한이 아니면 null */
  limitCauseCd: string | null;
  /** retries는 modelCalls 안에 든 수 */
  used: Meter; limit: { steps: number; modelCalls: number; inputTokens: number; outputTokens: number; costUsd: number }; reservedUsd: number; estimatedUsd: number;
  startedAt: string | null; finishedAt: string | null;
};
export type TestRun = TestRunRow & { customers: TestCustomer[]; notStarted: { personaCd: string; personaNm: string; scenarioCd: string; reasonCd: string }[] };
export type TestStep = { stepNo: number; at: string; path: string; action: string; reason: string | null; result: string | null; elapsedMs: number | null; error: string | null };
export const fetchTestRuns = (page: number, size: number) => adminCall<Paged<TestRunRow>>(`/api/admin/ai/test-runs?${q({ page, size })}`);
export const fetchTestRun = (runNo: string) => adminCall<TestRun>(`/api/admin/ai/test-runs/${encodeURIComponent(runNo)}`);
export const fetchTestSteps = (runNo: string, customerNo: string) =>
  adminCall<TestStep[]>(`/api/admin/ai/test-runs/${encodeURIComponent(runNo)}/customers/${encodeURIComponent(customerNo)}/steps`);

/** 기록이 테스트 모델의 것인지: 실제 모델 성적·비용으로 읽히지 않게 쪽마다 맨 위에 적는다 */
export function modelNotice(fakes: boolean[]): string | null {
  if (fakes.length === 0) return null;
  if (fakes.every(Boolean)) return "모두 테스트 모델의 기록입니다. 외부 AI를 호출하지 않는 시험용 응답이라 요금이 나가지 않았고 실제 AI의 성적이 아닙니다.";
  return fakes.some(Boolean) ? "실제 모델과 테스트 모델의 기록이 섞여 있습니다. \"테스트 모델\" 표지가 있는 줄은 외부 AI를 호출하지 않는 시험용 응답이고 실제 AI의 성적이 아닙니다." : "실제 모델의 기록입니다.";
}

/** 달러 소수 4자리. 0보다 크지만 더 작으면 "<$0.0001" */
export function usd(n: unknown): string {
  if (typeof n !== "number") return "-";
  if (n !== 0 && Math.abs(n) < 0.0001) return n > 0 ? "<$0.0001" : ">-$0.0001";
  return `${n < 0 ? "-" : ""}$${Math.abs(n).toFixed(4)}`;
}

export const AI_AGENT: CodeList = [
  ["OPERATIONS_ASSISTANT", "운영 도우미"], ["DAILY_CHECK_EXPLAINER", "매일 검증 해설"], ["DESIGN_DOC", "설계 문서"], ["SALES_ANALYST", "매출 분석"], ["PRODUCT_FINDER", "상품 찾기 (고객)"],
  ["SIZE_HELPER", "사이즈 (고객)"], ["PRODUCT_DRAFT", "상품 등록"], ["PRICE_REVIEW", "가격 결재"], ["BUSINESS_SIMULATOR", "할인 시뮬레이터"], ["OPERATIONS_MEETING", "운영 회의실"], ["AD_LABEL_REVIEW", "표시·광고 점검"], ["VIRTUAL_CUSTOMER", "가상 고객 시험"],
];
export const AI_BUDGET: CodeList = [["TOTAL", "전체"], ["CUSTOMER", "고객"], ["ADMIN", "관리자"], ["TEST", "시험"]];
export const AI_RUN_STATUS: CodeList = [
  ["ACCEPTED", "대기"], ["RUNNING", "실행 중"], ["SUCCEEDED", "성공"], ["PARTIALLY_SUCCEEDED", "일부 성공"], ["FAILED", "실패"], ["CANCELED", "취소"],
];
export const AI_FAILURE: CodeList = [
  ["MODEL_ERROR", "모델 업체 오류"], ["MODEL_REFUSED", "모델이 답을 거절"], ["ANSWER_CUT", "답이 끊김"], ["TIMEOUT", "시간 초과"], ["SERVER_STOPPED", "서버 중단"], ["CALL_LIMIT", "호출 수 상한"],
  ["TOKEN_LIMIT", "토큰 상한"], ["COST_LIMIT", "비용 상한"], ["SPEND_LIMIT", "업체 지출 한도"], ["SUBJECT_REVOKED", "권한·로그인 회수"], ["BAD_REPLY", "답 형식 오류"], ["INTERNAL", "내부 오류"],
];
/** 4번 세션의 결과 구분 (VIRTUAL_CUSTOMERS.md 4장·6장) */
export const TEST_VERDICT: CodeList = [
  ["PASSED", "통과"], ["LIMITED", "상한으로 중단"], ["ENVIRONMENT", "환경 오류"], ["INTEGRITY", "데이터 무결성 결함"], ["FUNCTION", "기능 결함"], ["EXPERIENCE", "경험 문제"], ["MODEL_MISTAKE", "모델 실수"], ["UNDECIDED", "판정 못 함"],
];
/** 이름과 코드는 tools/pdfgen/ai/vc_limit_cause.py */
export const LIMIT_CAUSE: CodeList = [["NORMAL", "정상 소진"], ["LOOP", "반복 행동"], ["CONTEXT", "컨텍스트 관리 실패"], ["ENVIRONMENT", "환경"]];
export const DEFECTS = ["INTEGRITY", "FUNCTION"];
export const TEST_REJECT: CodeList = [["BUDGET", "남은 예산 부족"], ["CUSTOMER_LIMIT", "동시 고객 4명 초과"], ["ENVIRONMENT", "시험 환경이 아님"], ["RUN_CLOSED", "시험 차례가 닫힘"]];
