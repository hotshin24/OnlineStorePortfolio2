import { adminCall, isApiError } from "./api";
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

/** 이름은 운영 회의실의 에이전트 이름과 같다 (AI관제-3 A) */
export const AI_AGENT: CodeList = [
  ["OPERATIONS_MEETING", "HACDS 운영 회의실"], ["PRICE_REVIEW", "가격 심사"], ["SALES_ANALYST", "매출 분석"], ["OPERATIONS_ASSISTANT", "재고·운영"], ["DAILY_CHECK_EXPLAINER", "시스템 검증"],
  ["AD_LABEL_REVIEW", "표시·광고 점검"], ["BUSINESS_SIMULATOR", "할인 시뮬레이터"], ["PRODUCT_DRAFT", "상품 등록 초안"], ["DESIGN_DOC", "설계 문서"],
  ["PRODUCT_FINDER", "상품 찾기 (고객)"], ["IMAGE_PRODUCT_FINDER", "사진으로 찾기 (고객)"], ["SIZE_HELPER", "사이즈 (고객)"], ["STYLIST", "스타일리스트 (고객)"], ["VOICE_SHOPPING", "음성 쇼핑 (고객)"], ["VIRTUAL_CUSTOMER", "가상 고객 시험"],
];
export const AI_BUDGET: CodeList = [["TOTAL", "전체"], ["CUSTOMER", "고객"], ["ADMIN", "관리자"], ["TEST", "시험"]];
export const AI_RUN_STATUS: CodeList = [
  ["ACCEPTED", "대기"], ["RUNNING", "실행 중"], ["SUCCEEDED", "성공"], ["PARTIALLY_SUCCEEDED", "부분 성공"], ["FAILED", "실패"], ["CANCELED", "취소"],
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

/** 날마다의 집계 (센터-1 A, 18번). runCnt = 성공 + 부분 성공 + 실패 + 취소 + 진행 중. openDt는 아직 집계 중인 날(기간에 오늘이 없으면 null)이고, 서버가 날마다 주는 counting에서 읽는다. 자정을 걸친 실행은 접수한 날에 들어가므로 activeCnt가 남은 지난 날의 수도 더 바뀔 수 있다 */
export type DayCount = { runCnt: number; succeededCnt: number; partialCnt: number; failedCnt: number; canceledCnt: number; activeCnt: number; modelCallCnt: number; retryCnt: number; actualUsd: number; estimatedUsd: number; reservedUsd: number };
export type Daily = { readAt: string; openDt: string | null; days: { dt: string; counting: boolean; real: DayCount; fake: DayCount }[]; total: { real: DayCount; fake: DayCount }; agents: ({ dt: string; fake: boolean; agentCd: string } & DayCount)[] };
/** 서비스마다의 운영 상태 (7번의 조회, 늘 15개). running은 새 요청을 받는가이고 보는 사람의 권한이나 하루 한도와 다르다. worksInMeeting은 회의에 참여하는 넷만 참·거짓, 나머지는 null */
export type ServiceState = { agentCd: string; use: "CUSTOMER" | "ADMIN" | "TEST"; running: boolean; reasons: string[]; worksInMeeting: boolean | null; fake: boolean | null; agentVer: number | null; useStartedAt: string | null };
/** 독립 검증의 결과 (센터-2 A, 20번의 조회). 테스트 모델의 통과와 실제 AI의 통과는 다른 상태다 */
export type VerifyState = "VERIFIED_TEST" | "VERIFIED_REAL" | "RECHECK" | "UNVERIFIED";
export type Verification = {
  agentCd: string; state: VerifyState; agentVer: string | number | null; commit: string | null; modelNm: string | null; promptVer: string | number | null; fake: boolean | null;
  result: string | null; verifiedDt: string | null; verifiedBy: string | null; unverifiedItems: string[]; limits: string[]; recheckReason: string | null;
};
export type Services = { readAt: string; modelMode: string; services: ServiceState[] };
/** 없는 조회(404)는 오류가 아니라 "아직 없음"이다. 다른 실패는 그대로 던진다 */
const orNull = <T,>(p: Promise<T>) => p.catch((e: unknown) => { if (isApiError(e) && e.status === 404) return null; throw e; });
export const fetchDaily = (from: string, to: string) => orNull(adminCall<Omit<Daily, "openDt">>(`/api/admin/ai/usage/daily?${q({ from, to })}`).then((d): Daily => ({ ...d, openDt: d.days.find((x) => x.counting)?.dt ?? null })));
export const fetchVerifications = () => orNull(adminCall<{ readAt: string; items: Verification[] }>("/api/admin/ai/verifications"));
export const fetchServices = () => orNull(adminCall<Services>("/api/admin/ai/services"));
export const STOP_REASON: CodeList = [
  ["MODEL_OFF", "AI 모델 사용 안 함"], ["SPEND_LIMIT", "AI 업체 지출 한도 도달"], ["NOT_REGISTERED", "이 서버에 등록되지 않음"], ["VERSION_NOT_STARTED", "설정 버전 사용 시작 전"], ["VERSION_CHANGED", "설정 변경 후 재시작 필요"], ["HIDDEN", "단독 사용 중지 설정"],
  ["PHOTO_CLOSED", "사진 접수 중지 설정"], ["PHOTO_NOT_EXTERNAL", "외부 모델로 사진 전송 안 함"], ["CUSTOMER_CLOSED", "고객 공개 전"],
];
