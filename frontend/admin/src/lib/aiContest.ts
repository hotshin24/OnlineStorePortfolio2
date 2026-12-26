import { adminCall } from "./api";
import type { TestStep } from "./aiAdmin";

// AI 쇼핑 대회 (켜기-대회 A, 화면 승인 12-25 12:13). 미리 돌린 결과를 읽기만 한다. 순위와 점수를 만들지 않는다.
export type ContestHead = { id: string; contestNo: string | null; openedAt: string | null; closedAt: string | null; modelNm: string | null; commit: string | null; environmentNm: string | null; /** 한 명이라도 테스트 모델이면 true */ fake: boolean };
export type ContestRow = ContestHead & { customerCnt: number; successCnt: number; costUsd: number | null };
export type ContestCustomer = {
  personaCd: string; personaNm: string; goalNm: string; keyboardOnly?: boolean; fake?: boolean; modelNm?: string | null;
  started: boolean; /** 4번의 확인 코드가 DB로 정한 것. 판정하지 못했으면 null */ success: boolean | null; verdictCd: string | null; verdictNote: string | null;
  used?: { steps: number; costUsd: number } | null; limit?: { steps: number } | null; elapsedMs: number | null;
  route: { path: string; steps: number; elapsedMs: number | null }[]; steps: TestStep[]; problems: { kind: string; where: string; note: string }[];
};
/** comparable: 모델, 코드 버전, 가짜 여부가 모두 같음. 아니면 나란히 견주지 않는다 */
export type Contest = ContestHead & { comparable: boolean; differ: string[]; notes: string[]; customers: ContestCustomer[] };

export const fetchContests = () => adminCall<{ items: ContestRow[]; unreadableCnt: number }>("/api/admin/ai/contests");
export const fetchContest = (id: string) => adminCall<Contest>(`/api/admin/ai/contests/${encodeURIComponent(id)}`);

export const outcome = (c: ContestCustomer) => (!c.started ? "시작하지 않음" : c.success === true ? "성공" : c.success === false ? "실패" : "판정 안 됨");
export const seconds = (ms: number | null | undefined) => (typeof ms !== "number" ? "-" : ms < 60_000 ? `${(ms / 1000).toFixed(1)}초` : `${Math.floor(ms / 60_000)}분 ${Math.round((ms % 60_000) / 1000)}초`);
export function stuck(c: ContestCustomer): string {
  if (!c.started) return "-";
  const s = c.steps.find((x) => x.error);
  return s ? `${s.stepNo}단계, ${s.path}` : "없음";
}
