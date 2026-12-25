import { adminCall } from "./api";
import { label, type CodeList } from "../config/codes";
import { can, type Me } from "./session";
import { AI_MENU } from "./aiAdmin";

// 운영 관제센터 조회 (13번 세션). 모두 GET이고 고치는 호출은 없다. 계약은 docs/아키텍처고도화/13번_조사와설계.md 5장.
// 시각이 둘이다: respondedAt은 서버가 답한 때, at·readAt은 그 값을 잰 때나 DB에서 읽은 때. 화면은 둘을 따로 보인다.
// null은 "잴 수 없음"이다. 0으로 바꾸지 않는다.

/** 메뉴와 쪽을 보일지. 모든 화면이 최고 관리자 역할만 (사용자 조건 4). SYS_AI나 SYS_BATCH 조회 권한만으로는 열리지 않고, 서버도 역할까지 본다 */
export const canOps = (me: Me | undefined) => me?.superAdmin === true && can(me, AI_MENU);

export type Reading<T> = { value: T | null; readAt: string | null; stale: boolean };

export type OpsRun = {
  runNo: string; parentRunNo: string | null; childSn: number; agentCd: string; agentVer: string; modelNm: string | null; fake: boolean; budgetCd: string; status: string; failureCd: string | null; stepCd: string | null;
  acceptedAt: string; startedAt: string | null; endedAt: string | null; cancelRequestedAt: string | null; expiresAt: string | null; expectedUsd: number; actualUsd: number | null; overdue?: boolean;
};
/** 회의에서 부르지 못한 도우미의 까닭 (AI-226 B). 저장은 FAILED지만 모델을 부르지 않았으므로 실패로 보이지 않는다 */
export const NOT_JOINED: CodeList = [["NOT_PERMITTED", "권한 없음"], ["NOT_AVAILABLE", "쓸 수 있는 설정 없음"]];
export const notJoined = (failureCd: string | null) => NOT_JOINED.find(([c]) => c === failureCd)?.[1];
export type OpsToday = {
  statuses: { test: boolean; status: string; failureCd: string | null; cnt: number }[];
  notJoined: { failureCd: string; cnt: number }[];
  calls: { modelCallCnt: number; retryCnt: number; failedCallCnt: number; inputTokens: number; outputTokens: number; maxPermitWaitMs: number | null };
  limitUsd: number; settledUsd: number; reservedUsd: number; remainingUsd: number;
};
export type OpsAi = {
  respondedAt: string; enabled: boolean;
  engine: { running: number; runningMax: number; modelCalls: number; modelCallsMax: number; dbAccesses: number; dbAccessesMax: number };
  runs: Reading<{ active: OpsRun[]; ended: OpsRun[] }>; today: Reading<OpsToday>;
};
export type ModelCall = { kind: "MODEL"; sn: number; turn: number; attempt: number; stopCd: string | null; vendorResult: string | null; waitMs: number; inputTokens: number; outputTokens: number; usageVerified: boolean; costUsd: number };
export type ToolCall = { kind: "TOOL"; sn: number; askedBySn: number | null; toolCd: string; menuCd: string | null; rejectionCd: string | null; resultCnt: number | null; truncated: boolean };
export type Call = { status: string; failureCd: string | null; startedAt: string; endedAt: string | null; durationMs: number | null } & (ModelCall | ToolCall);
export type Used = { modelCallCnt: number; toolCallCnt: number; inputTokens: number; outputTokens: number; costUsd: number };
/** 자료를 읽었는지. 서버가 저장된 도구 호출로 정한 값을 그대로 받는다 (HX-32). 회의실의 카드와 같은 값이고 화면이 따로 판정하지 않는다 */
export type RunReading = { state: string; writing: string; reasons: string[] };
const READING: CodeList = [["NOT_READ", "조회하지 않음"], ["FAILED", "조회 실패"], ["EMPTY", "조회 완료 · 0건 (없거나 볼 수 없음)"], ["PARTIAL", "일부만 조회함"], ["COMPLETE", "조회 완료"]];
/** 조회와 답의 글은 다른 상태라, 조회를 마쳤어도 글이 없으면 그렇다고 적는다. 도는 중이거나 자식에서 모으는 총괄이거나 도구가 없는 가상 고객이면 null */
export const readingText = (r: RunNode) => {
  if (!r.reading || r.budgetCd === "TEST") return null;
  const { state, writing } = r.reading, name = label(READING, state);
  return writing === "FAILED" ? `${name}, 답은 만들지 못함` : name;
};
export type RunNode = OpsRun & { reading?: RunReading | null; queueMs: number | null; durationMs: number | null; calls: Call[]; times: { permitWaitMs: number; modelMs: number; toolMs: number; openCallCnt: number }; usage: Used };
export type RunTree = { run: RunNode; children: RunNode[]; total: Used };

export type Area = "CUSTOMER" | "ADMIN" | "WEBHOOK" | "AI" | "OPS";
export type ApiPoint = { requests: number; clientErrors: number; serverErrors: number; p50: number | null; p95: number | null; p99: number | null };
export type SysPoint = {
  at: string; seconds: number; processCpuPct: number | null; systemCpuPct: number | null; heapUsedMb: number | null; gcCount: number | null; gcMs: number | null; threads: number | null;
  dbActive: number | null; dbIdle: number | null; dbWaiting: number | null; ai: { dbAccesses: number } | null; api: Record<Area, ApiPoint>;
};
export type OpsSystem = {
  startedAt: string; respondedAt: string; collecting: boolean; everySeconds: number; windowSeconds: number; now: SysPoint | null; points: SysPoint[]; heapMaxMb: number | null; cpuCount: number;
  db: { max: number | null; timeouts: number | null; acquireAvgMs: number | null; acquireMaxMs: number | null; usageAvgMs: number | null };
  sinceStart: Record<Area, { requests: number; clientErrors: number; serverErrors: number }>;
  slowest: { area: Area; method: string; uri: string; requests: number; serverErrors: number; avgMs: number; recentMaxMs: number | null }[];
};

export type CheckStatus = "DEFECT" | "UNVERIFIED" | "KNOWN_EXCEPTION" | "NORMAL";
export type Rule = { domain: string; jobCd: string | null; ruleCd: string; status: CheckStatus; why: string | null; violations: number | null; meaning: string | null; screen: string | null; todo: string | null; knownReason: string | null; knownEvidence: string | null; checkedAt: string | null; previous: boolean; extent: { baseAt: string | null; slices: number | null; failedSlices: string | null; rowsSeen: number | null; rowsTotal: number | null; notCompared: number | null; violationsAtLeast: boolean } | null };
export type Domain = { domain: string; status: CheckStatus; why: string | null; defectCnt: number; unverifiedCnt: number; notRunCnt: number; failedCnt: number; outdatedCnt: number; notBuiltCnt: number; knownExceptionCnt: number; normalCnt: number; openExceptionCnt?: number; reconUnverifiedCnt?: number; jobFailed?: boolean; rules: Rule[] };
export type OpsIntegrity = {
  domains: Domain[];
  jobs: { jobCd: string; jobNm: string; schedule: string; stopped: boolean; running: boolean; lastRunId: number | null; lastStatus: string | null; lastStartedAt: string | null; lastEndedAt: string | null; lastSuccessAt: string | null; outdated: boolean }[];
  stockExceptions: { typeCd: string; statusCd: string; cnt: number }[];
  /** why가 null일 때만 끝까지 돈 새 결과. 기록이 없는 대사는 typeCd와 why만 있다 */
  recons: { typeCd: string; why: string | null; targetCd?: string; baseDt?: string; status?: string; endedAt?: string | null; comparedCnt?: number | null; skippedCnt?: number | null; differenceCnt?: number | null; newExceptionCnt?: number | null }[];
  planned: { phase: number; ruleCd: string; meaning: string; designStatus: string }[];
};

export const fetchOpsAi = () => adminCall<OpsAi>("/api/admin/ops/ai");
export const fetchOpsRun = (runNo: string) => adminCall<Reading<RunTree>>(`/api/admin/ops/ai/runs/${encodeURIComponent(runNo)}`);
export const fetchOpsSystem = (points: number) => adminCall<OpsSystem>(`/api/admin/ops/system?points=${points}`);
export const fetchOpsIntegrity = () => adminCall<Reading<OpsIntegrity>>("/api/admin/ops/integrity");

// ---- 장애 시험 (관제-1 A) ----
/** 미리 잰 기록이고 지금 상태가 아니다. 시험마다 마지막 줄 하나이고, 시간을 앞당긴 시험은 따로 온다 */
export type TestResult = { block: string; result: "PASS" | "FAIL" | "UNDECIDED"; accelerated: boolean; commit: string; at: string; env: string; model: string; runs: number; values: Record<string, number | boolean>; recordedCnt: number; failedCnt: number };
export const fetchOpsTests = () => adminCall<{ enabled: boolean; items: TestResult[]; unreadableLineCnt: number }>("/api/admin/ops/test-results");

export const fetchOpsStorage = () => adminCall<OpsStorage>("/api/admin/ops/storage");

/** "20:15:03" */
export const clock = (s: string | null | undefined) => (s && s.length >= 19 ? s.slice(11, 19) : "-");
/** 크기. 1,000배씩 (Docker와 맥이 보이는 단위와 같게). 모르면 "-"이고 0은 0B */
export function bytes(n: number | null | undefined): string {
  if (n === null || n === undefined) return "-";
  const at = [[1e12, "TB"], [1e9, "GB"], [1e6, "MB"], [1e3, "KB"]] as [number, string][];
  const u = at.find(([x]) => Math.abs(n) >= x);
  return u ? `${(n / u[0]).toLocaleString("ko-KR", { minimumFractionDigits: 1, maximumFractionDigits: 1 })}${u[1]}` : `${n}B`;
}
/** 서버 시각 두 개의 차이(ms). 브라우저 시계는 쓰지 않는다 */
export const gap = (from: string, to: string) => Date.parse(to) - Date.parse(from);
/** 0도 그대로 보이고, 모르면 "-" */
export function ms(n: number | null | undefined): string {
  if (n === null || n === undefined) return "-";
  if (n < 1000) return `${Math.round(n)}ms`;
  return n < 60_000 ? `${(n / 1000).toFixed(1)}초` : `${Math.floor(n / 60_000)}분 ${Math.floor((n % 60_000) / 1000)}초`;
}

export const AREA: CodeList = [["CUSTOMER", "고객"], ["ADMIN", "관리자"], ["WEBHOOK", "결제 웹훅"], ["AI", "AI"], ["OPS", "관제 화면"]];
export const DOMAIN: CodeList = [["ORDER", "주문"], ["PAYMENT", "결제"], ["STOCK", "재고"], ["DELIVERY", "배송"], ["PRODUCT", "상품"], ["MEMBER", "회원"], ["SYSTEM", "운영"], ["AI", "AI 기록"]];
export const CHECK_STATUS: CodeList = [["DEFECT", "결함"], ["UNVERIFIED", "미검증"], ["KNOWN_EXCEPTION", "정상 예외"], ["NORMAL", "정상"]];
/** 규칙 한 줄에 보이는 결과. 미검증을 까닭으로 나눈 것이고, 통과는 새 결과가 0건일 때뿐이다 */
export type Shown = "PASS" | "VIOLATION" | "KNOWN" | "NOT_RUN" | "FAILED" | "OUTDATED" | "NOT_BUILT";
export const SHOWN: [Shown, string][] = [["PASS", "통과"], ["VIOLATION", "위반"], ["KNOWN", "정상 예외"], ["FAILED", "실패"], ["OUTDATED", "오래된 결과"], ["NOT_RUN", "아직 돌지 않음"], ["NOT_BUILT", "아직 만들지 않음"]];
const BY_WHY: Record<string, Shown> = { NEVER_RUN: "NOT_RUN", RULE_NOT_RUN: "NOT_RUN", RUN_FAILED: "FAILED", INCOMPLETE: "FAILED", OUTDATED: "OUTDATED", NOT_BUILT: "NOT_BUILT" };
export const shown = (r: Rule): Shown => (r.status === "NORMAL" ? "PASS" : r.status === "DEFECT" ? "VIOLATION" : r.status === "KNOWN_EXCEPTION" ? "KNOWN" : BY_WHY[r.why ?? ""] ?? "NOT_RUN");
export const WHY: CodeList = [["NEVER_RUN", "작업이 한 번도 돌지 않음"], ["RULE_NOT_RUN", "마지막 실행에 이 규칙이 없음"], ["RUN_FAILED", "마지막 실행이 실패함"], ["INCOMPLETE", "결과가 온전하지 않음 (일부를 읽지 못함)"], ["OUTDATED", "기대한 간격을 넘김"]];
export const STOP: CodeList = [["END", "답함"], ["TOOL_USE", "도구 요청"], ["LENGTH", "길이 상한"], ["REFUSED", "거절"]];
export const REJECTION: CodeList = [["SUBJECT", "이용자 확인 실패"], ["TOOL", "없는 도구"], ["ARGUMENT", "인자가 틀림"], ["PERMISSION", "권한 없음"], ["SCOPE", "담당 범위 밖"]];
/** "7시간 지남" */
export function ago(from: string, to: string): string {
  const m = Math.max(0, Math.floor(gap(from, to) / 60_000));
  return m < 60 ? `${m}분 지남` : m < 2880 ? `${Math.floor(m / 60)}시간 지남` : `${Math.floor(m / 1440)}일 지남`;
}

// ---- 저장 공간 ----
// 크기와 행 수는 MySQL의 어림값이고 센 값이 아니다. 칸이 null이면 "재지 못함"이고 빈 목록과 다르다.
export type StorageSize = { name: string | null; domain: string | null; tableCnt: number | null; dataBytes: number; indexBytes: number; totalBytes: number; freeBytes: number; estimatedRows: number };
export type StorageAlarm = { kind: string; level: "DANGER" | "WARN" | "UNKNOWN"; target: string | null; value: number | null };
export type StorageDisk = { code: string; available: boolean; totalBytes: number | null; freeBytes: number | null };
export type StorageFiles = { db: string; available: boolean; tables: number | null; binlog: number | null; redo: number | null; undo: number | null; temp: number | null; system: number | null };
export type StorageCopy = { name: string; db: string; place: string; kind: string; copiedAt: string; bytes: number; checksumSaved: boolean; restoreResult: string; restoreTestedAt: string | null; ledgerMismatchRows: number | null };
export type StorageDay = { date: string; daily: boolean; totalBytes: number | null; domains: Record<string, number> | null; /** 디스크마다 쓴 양 */ disks: Record<string, number> | null };
export type StorageKeep = {
  table: string; domain: string; what: string; periodText: string; periodValue: string | null; periodUnit: string | null; basis: string; jobCd: string | null;
  job: { jobNm: string; schedule: string; stopped: boolean | number; lastRunId: number | null; lastStatus: string | null; lastEndedAt: string | null; targetCnt: number | null; successCnt: number | null; failureCnt: number | null } | null;
};
/** 값은 collectedAt의 것이다. state가 OK가 아니면 서버가 값을 모두 비우고 때만 남긴다 */
export type StorageView = {
  state: "OFF" | "MISSING" | "BROKEN" | "OUTDATED" | "DISCONNECTED" | "OK"; collectedAt: string | null; disks: StorageDisk[] | null; docker: { type: string; count: number; bytes: number; reclaimableBytes: number }[] | null; files: StorageFiles[] | null;
  places: { name: string; available: boolean; unfinishedCnt: number }[] | null; copies: StorageCopy[] | null;
  /** 항목마다 마지막으로 잰 때(없으면 한 번도 못 잼)와 재지 못하기 시작한 때(없으면 지금 재고 있음) */
  health?: { kind: string; name: string; lastOkAt: string | null; failedSince: string | null }[] | null;
  /** fileBytes는 파일의 길이, usedBytes는 안에서 쓴 양. 둘은 다른 값이라 견주지 않는다 */
  virtualDisks: { code: string; disk: string; available: boolean; fileBytes: number | null; usedBytes: number | null }[] | null;
  /** 홈서버만 */
  connection: { triedAt: string; ok: boolean; failure: string | null; failedSince: string | null; lastOkAt: string | null } | null;
  /** 맥북만 */
  sessions: { measuredAt: string; items: { session: number; bytes: number | null }[] | null } | null;
};
export type OpsStorage = {
  respondedAt: string; enabled: boolean;
  database: { readAt: string | null; failedAt: string | null; outdated: boolean; everyMinutes: number; statsCacheHours: number; total?: StorageSize; domains?: StorageSize[]; tables?: StorageSize[] };
  /** 맥북 */
  outside: StorageView;
  /** 홈서버 */
  home: StorageView;
  testGates: Record<string, "STOP" | "CLEAR" | "UNKNOWN" | "NONE">;
  growth: Record<string, { baseDate: string | null; day: number | null; week: number | null }> | null;
  expectedBackupDbs: string[]; alarms: StorageAlarm[];
  limits: { warnFreePct: number; dangerFreePct: number; warnDays: number; dangerDays: number; backupDays: number; dangerFreeBytes: Record<string, number>; warnFreeBytes: Record<string, number>; testStopBytes: Record<string, number>; goalFreeBytes: Record<string, number> };
  forecasts: Record<string, { guess: "NO_DATA" | "NOT_GROWING" | "JUMP" | "GAP" | "DAYS"; days: number | null; bytesPerDay: number | null; dayCnt: number }>;
  history: StorageDay[] | null; retention: StorageKeep[];
};
export const STORAGE_DOMAIN: CodeList = [["MEMBER", "회원"], ["PRODUCT", "상품"], ["ORDER", "주문"], ["PAYMENT", "결제"], ["STOCK", "재고"], ["DELIVERY", "배송"], ["CLAIM", "클레임"], ["PROMOTION", "마케팅·전시"], ["SUPPLY", "공급·정산"], ["CODE", "공통코드"], ["ADMIN", "관리자"], ["SYSTEM", "시스템"], ["BATCH", "배치"], ["NOTIFICATION", "알림"], ["STATISTICS", "통계"], ["AI", "AI"], ["OTHER", "그 밖"]];
export const DISK: CodeList = [["INTERNAL", "내장 디스크"], ["EXTERNAL", "외장 디스크"], ["HOME_C", "홈서버 C드라이브"], ["HOME_D", "홈서버 D드라이브"], ["HOME", "홈서버"]];
export const DOCKER: CodeList = [["IMAGES", "이미지"], ["CONTAINERS", "컨테이너"], ["VOLUMES", "볼륨"], ["BUILD_CACHE", "빌드 캐시"]];
export const VIRTUAL: CodeList = [["DOCKER", "Docker"], ["WSL_UBUNTU", "WSL Ubuntu"], ["WSL_SWAP", "WSL 스왑"]];
export const CONNECT_FAILURE: CodeList = [["NETWORK_OFF", "전용망이 꺼짐"], ["UNREACHABLE", "닿지 않음"], ["AUTH", "들어가지 못함"], ["TIMEOUT", "시간 초과"], ["COMMAND", "재는 명령이 실패"], ["BAD_OUTPUT", "받은 값의 모양이 다름"]];
export const TEST_GATE: CodeList = [["STOP", "⛔ 제한"], ["CLEAR", "해도 됨"], ["UNKNOWN", "판정하지 않음"], ["NONE", "기준 없음"]];
export const COPY_KIND: CodeList = [["VOLUME_COPY", "볼륨 전체"], ["DUMP", "SQL"]];
export const PERIOD_UNIT: CodeList = [["DAY", "일"], ["MONTH", "개월"], ["YEAR", "년"]];
