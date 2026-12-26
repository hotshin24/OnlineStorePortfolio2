import { useQuery } from "@tanstack/react-query";
import { adminCall } from "./api";
import { useMe, type Me } from "./session";

// 설계·아키텍처 검토 조회 (화면 13번, 설계검토-화면 A, 검토-5 수정 B). 모두 GET이고 고치는 호출은 없다.
// 자료의 약속은 docs/AI서비스검토/14_검토에이전트_설계.md 4장. null은 "재지 못함"이다. 0으로 바꾸지 않는다.

export type Result = "MATCH" | "MISMATCH" | "KNOWN" | "NOT_CHECKED" | "ERROR";
export type DesignStatus = "CONFIRMED" | "DRAFT" | "HISTORY" | "UNKNOWN";
export type FoundBy = "RULE" | "AI" | "HUMAN";
export type Side = "DOC" | "ERD" | "FILE" | "DB" | "CODE" | "DESIGN" | "ALL";
export type ScreenCd = "SUMMARY" | "DOMAIN" | "TABLE" | "FINDINGS" | "COMPARE" | "HISTORY" | "IMPACT";
export type ScreenState = "ON" | "TRIAL" | "OFF";
export type Counts = Record<Result, number | null>;
export type Evidence = { side?: Side | null; path: string; line: number | null; commit: string | null; value: string | null };

/** 어느 실행의 결과인가. 모든 화면의 머리 줄이 이것을 보인다 */
export type Run = {
  runId: string; commit: string; endedAt: string; checkVersion: string; environment: string | null; status: "DONE" | "PARTIAL" | "FAILED";
  scope: { tableCnt: number | null; phases: number[]; areas: string[]; notComparedWhy: string | null };
};
/** rejectedWhy: 마지막 결과 파일이 약속에 맞지 않아 서버가 쓰지 않은 까닭 */
export type Head = { run: Run | null; serverCommit: string | null; rejectedWhy: string | null };

export type DomainRow = { domain: string; tableCnt: number | null; counts: Counts; aiOpinionCnt: number | null; confirmedCnt: number | null; draftCnt: number | null };
export type CheckRow = { check: string; label: string; status: "DONE" | "ERROR"; examinedCnt: number | null; cannotSay: string };
/** 답을 아는 시험 문제로 잰 정확도. 재지 않았으면 비율이 null */
export type AccuracyRow = { area: string; foundBy: FoundBy; publicCaseCnt: number | null; hiddenCaseCnt: number | null; recallPct: number | null; falsePct: number | null; targetRecallPct: number | null; targetFalsePct: number | null; fakeModel: boolean | null; modelNm: string | null; measuredAt: string | null };
export type Summary = Head & { counts: Counts; aiOpinionCnt: number | null; domains: DomainRow[]; checks: CheckRow[]; accuracy: AccuracyRow[] };

export type TableRow = { table: string; label: string | null; phase: number | null; columnCnt: number | null; designStatus: DesignStatus; counts: Counts };
export type Finding = {
  id: string; area: string; item: string; domain: string | null; table: string | null; column: string | null; sides: Side[]; evidence: Evidence[]; designStatus: DesignStatus; result: Result; foundBy: FoundBy;
  severity: "HIGH" | "MEDIUM" | "LOW" | null; impact: string | null; options: { title: string; pros: string | null; cons: string | null; recommended: boolean }[]; note: string | null;
  handling: { status: string; adminNm: string | null } | null; firstFoundAt: string | null; history: { at: string; what: string; commit: string | null; result: Result | null }[];
};
export type DomainView = Head & { domain: string; counts: Counts; aiOpinionCnt: number | null; tables: TableRow[]; findings: Finding[] };
export type ColumnRow = { column: string; doc: string | null; file: string | null; db: string | null; usageCnt: number | null; result: Result; evidence: Evidence[] };
export type TableView = Head & {
  table: string; label: string | null; domain: string; designStatus: DesignStatus; columns: ColumnRow[]; areas: { area: string; result: Result; foundBy: FoundBy; designStatus: DesignStatus; evidence: Evidence[]; note: string | null }[];
  decisions: { no: string; title: string; designStatus: DesignStatus; replacedBy: string | null }[]; findings: Finding[];
};
export type FindingList = Head & { page: number; size: number; totalCnt: number; items: Finding[]; selected: Finding | null };
export type CompareRow = { table: string; column: string | null; item: string; left: string | null; right: string | null; result: Result; evidence: Evidence[] };
/** 단추를 눌렀을 때 이 서버가 쓰는 DB와 견준 것. 결과 파일이 아니라 지금 값이다 */
export type SchemaCheck = CompareView & { baselineCommit: string; notice: string };
export type CompareView = Head & { comparedCnt: number | null; counts: Counts; page: number; size: number; totalCnt: number; items: CompareRow[] };
export type HistoryView = Head & {
  runs: { runId: string; endedAt: string; commit: string; checkVersion: string; counts: Counts; newCnt: number | null; goneCnt: number | null }[];
  rechecks: { findingId: string; item: string; table: string | null; fixedCommit: string | null; recheckedCommit: string; result: Result; at: string }[];
};
export type UsageKind = "DB" | "SERVER" | "SCREEN" | "DOC";
export type ImpactView = Head & { table: string; column: string | null; columns: string[]; usages: { kind: UsageKind; path: string; line: number | null; how: "READ" | "WRITE" | "CONDITION" | "UNKNOWN"; match: "EXACT" | "SIMILAR" }[]; limits: string[] };

export const RESULT: Record<Result, string> = { MATCH: "맞음", MISMATCH: "다름", KNOWN: "알고 둔 차이", NOT_CHECKED: "검사하지 않음", ERROR: "검사가 돌지 못함" };
export const DESIGN_STATUS: Record<DesignStatus, string> = { CONFIRMED: "확정", DRAFT: "초안 (승인 전)", HISTORY: "당시 기록", UNKNOWN: "확정인지 모름" };
export const FOUND_BY: Record<FoundBy, string> = { RULE: "기계 검증", AI: "AI의 의견 (확인 전)", HUMAN: "사람" };
export const SEVERITY = { HIGH: "높음", MEDIUM: "보통", LOW: "낮음" } as const;
export const SIDE: Record<Side, string> = { DOC: "설계 문서", ERD: "관계도", FILE: "마이그레이션 파일", DB: "실제 DB", CODE: "코드", DESIGN: "설계 원본", ALL: "" };
export const USAGE_KIND: Record<UsageKind, string> = { DB: "DB (외래 키·인덱스·값 검사·프로시저)", SERVER: "서버 코드", SCREEN: "화면", DOC: "문서와 결정" };
export const HOW = { READ: "읽기", WRITE: "쓰기", CONDITION: "조건", UNKNOWN: "모름" } as const;
export const HANDLING: Record<string, string> = { OPEN: "아직", ASSIGNED: "담당 정함", FIXED: "고침 (재검증 전)", RECHECKED: "재검증함", CLOSED: "종결" };
export const AREAS: [string, string][] = [
  ["SCHEMA_MATCH", "문서·파일·실제 DB 비교"], ["INTEGRITY", "무결성"], ["POLICY_MATCH", "정책값과 코드"], ["DECISION_TRACE", "결정의 이력"], ["NORMALIZATION", "정규화"],
  ["TABLE_SPLIT", "나누기와 합치기"], ["COLUMN_DESIGN", "컬럼 구성"], ["LOCK_ORDER", "잠금 차례와 동시성"], ["POLICY_CONFLICT", "업무 정책 충돌"], ["IMPACT", "변경 영향도"],
];
export const DOMAINS: [string, string][] = [["MBR", "회원"], ["PRD", "상품"], ["ORD", "주문"], ["PAY", "결제"], ["INV", "재고"], ["DLV", "배송"], ["CLM", "고객 지원"], ["PRM", "마케팅·전시"], ["SCM", "공급·정산"], ["SYS", "운영 기반"]];
/** 견줄 두 쪽. 값은 서버의 left,right */
export const PAIRS: [string, string][] = [["DOC,FILE", "설계 문서와 파일"], ["FILE,DB", "파일과 실제 DB"], ["DOC,DB", "설계 문서와 실제 DB"], ["DB,CODE", "실제 DB와 코드"], ["ERD,FILE", "관계도와 파일"]];
export const nameOf = (list: [string, string][], cd: string | null) => list.find(([c]) => c === cd)?.[1] ?? cd ?? "정하지 않음";
export const commit8 = (c: string | null | undefined) => c?.slice(0, 8) ?? "모름";

const BASE = "/api/admin/design-review";
export const get = <T>(path: string, q?: URLSearchParams) => adminCall<T>(`${BASE}/${path}${q?.size ? `?${q}` : ""}`);

export const fetchSchemaCheck = () => get<SchemaCheck>("schema-check");

/** VITE_DESIGN_REVIEW=on인 검토 서버 빌드에서만 화면 목록을 읽는다. 꺼진 서버에는 요청하지 않는다. 권한의 최종 판단은 서버가 한다. */
export function useReviewScreens(me: Me | undefined) {
  return useQuery({ queryKey: ["design-review", "screens"], queryFn: () => get<{ screens: Record<ScreenCd, ScreenState> }>("screens"), enabled: import.meta.env.VITE_DESIGN_REVIEW === "on" && me?.superAdmin === true, staleTime: Infinity, retry: false });
}

/** 화면 하나의 자료. 저절로 다시 묻지 않는다 (커밋마다 한 번 만드는 결과라 열 때 한 번이면 된다) */
export const useReview = <T,>(path: string, q?: URLSearchParams, enabled = true) => {
  const { data: me } = useMe();
  const screens = useReviewScreens(me);
  const screenByPath: Record<string, ScreenCd> = { summary: "SUMMARY", domains: "DOMAIN", tables: "TABLE", findings: "FINDINGS", compare: "COMPARE", history: "HISTORY", impact: "IMPACT" };
  const screen = screenByPath[path.split("/")[0]];
  return useQuery({ queryKey: ["design-review", path, q?.toString() ?? ""], queryFn: () => get<T>(path, q), enabled: enabled && import.meta.env.VITE_DESIGN_REVIEW === "on" && me?.superAdmin === true && !!screens.data && !!screens.data.screens[screen] && screens.data.screens[screen] !== "OFF", refetchOnWindowFocus: false, retry: false });
};

export const target = (f: { table: string | null; column: string | null }) => [f.table, f.column].filter(Boolean).join(".") || "표를 가리키지 않음";
export const severity = (f: Finding) => f.severity ? SEVERITY[f.severity] : "정하지 않음";
export const handling = (f: Finding) => f.handling ? HANDLING[f.handling.status] ?? f.handling.status : "기록 없음";
