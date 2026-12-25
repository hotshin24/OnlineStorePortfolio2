import { reasonHeaders, type AccessReason } from "./accessReason";
import { adminCall, type ApiError } from "./api";
import { label, REVIEW_HIDDEN_REASON } from "../config/codes";
import { useSafeAction } from "./useSafeAction";

// 관리자 상품평 API (22번, 예시 docs/db/2-4차구현/18번_상품평/04_관리자_응답예시.md, 18번).
// 신고 수·할 수 있는 처리·아직 숨김인 까닭은 서버 값만 쓴다. 판매자 답글·영상·적립금은 꺼 둔 기능이라 자리도 두지 않는다(12-25 07:35 승인).
// 상세와 처리, 사진 한 장까지 모두 열람 사유 머리글이 필요하다. 가린 사진도 주소가 아니라 요청으로 읽는다.

export type ReviewRow = {
  reviewId: number; styleNo: string; productName: string; colorName: string; sizeName: string | null; rating: number; bodyPreview: string | null; photoCount: number;
  status: string; hiddenReason: string | null; hiddenAt: string | null; openReports: { body: number; media: number; sellerReply: number; oldestAt: string | null };
  objection: { at: string; hiddenByAdminName: string | null } | null; tempMeasureEndAt: string | null; createdAt: string; editedAt: string | null;
};
export type ReviewPage = { page: number; size: number; totalCnt: number; items: ReviewRow[] };
export type ReviewCounts = { reportPending: number; objectionPending: number; rightsOpen: number; tempMeasureEndingSoon: number; tempMeasureOverdue: number };
export type ReviewPhoto = {
  mediaId: number; width: number; height: number; status: string; inspection: string; hiddenReason: string | null; hiddenAt: string | null; hiddenByAdminName: string | null; openReportMembers: number;
  /** 숨긴 사진을 다시 보일 수 없는 까닭. null이면 됨 */
  showBlockedReason: string | null;
  /** 고객이 뺐지만 신고·이의·권리침해 때문에 잠시 남겨 둔 것 */
  preserved: { purpose: string; until: string | null } | null;
};
export type ReviewReport = {
  reportId: number; target: string; mediaId: number | null; reason: string; detail: string | null; reporterMemberNo: string | null; reportedAt: string; beforeLastEdit: boolean; notCountedReason: string | null;
  result: string; comment: string | null; falseReport: boolean; processedAt: string | null; processedByAdminName: string | null;
};
export type Moderation = {
  moderationId: number; rowVersion: number; sequence: number; mediaId: number | null; trigger: string; reason: string; detail: string | null; hiddenAt: string; hiddenByAdminName: string | null;
  reportMembersWhenHidden: number | null; tempMeasureEndAt: string | null; state: string; closedAt: string | null;
  objection: { at: string; content: string | null; result: string | null; resultReason: string | null; processedAt: string | null; processedByAdminName: string | null } | null;
};
export type RightsRequest = {
  moderationId: number; mediaId: number | null; receivedAt: string; ownerName: string | null; reason: string | null; dueAt: string; overdue: boolean; escalatedAt: string | null; state: string; closedAt: string | null;
  applicantNotifiedAt: string | null; writerNotifiedAt: string | null;
};
export type Helpful = { count: number; excludedCount: number; filterEnabled: boolean; excluded: { memberNo: string; at: string; reason: string; restorable: boolean; restoredAt: string | null }[] };
export type ReviewAction = { action: "HIDE" | "REPUBLISH" | "DELETE" | "REPORT_PROCESS" | "OBJECTION_JUDGE" | "PHOTO_HIDE" | "RIGHTS_START" | "RIGHTS_JUDGE" | "PRESERVED_VIEW"; allowed: boolean; reason: string | null; message: string | null };
export type ReviewDetail = {
  reviewId: number; rowVersion: number; status: string;
  product: { styleId: number; styleNo: string; productName: string; colorName: string; sizeName: string | null };
  order: { orderNo: string; orderItemNo: string; deliveredAt: string | null; remainingQty: number } | null;
  writer: { memberNo: string | null; displayName: string | null; withdrawn: boolean };
  rating: number; sizeFeedback: string | null; body: string | null; compensationText: string | null; gradeName: string | null; helpfulCount: number;
  createdAt: string; editedAt: string | null; editCount: number;
  photos: ReviewPhoto[]; moderations: Moderation[]; reports: ReviewReport[];
  history: { at: string; from: string | null; to: string; actorType: string; adminName: string | null; reason: string | null }[];
  countedMembers: number; priorityReview: boolean; rightsRequests: RightsRequest[]; helpful: Helpful; preservedViews: { at: string; adminName: string | null; reason: string; mediaId: number }[];
  remainingHoldReasons: string[]; actions: ReviewAction[];
};
export type Target = { target: string; mediaId: number | null };

const BASE = "/api/admin/reviews";

export const fetchReviews = (q: URLSearchParams): Promise<ReviewPage> => adminCall(`${BASE}?${q}`);
export const fetchReviewCounts = (): Promise<ReviewCounts> => adminCall(`${BASE}/counts`);
export const fetchReview = (id: string, reason: AccessReason): Promise<ReviewDetail> => adminCall(`${BASE}/${encodeURIComponent(id)}`, { headers: reasonHeaders(reason) });
/** 고객에게도 보이는 사진의 공개 주소. 접속 기록을 남기지 않는다 */
export const publicPhotoSrc = (reviewId: number, mediaId: number) => `/api/reviews/${reviewId}/media/${mediaId}`;
/** 가린 사진 한 장. 볼 때마다 접속 기록이 남는다. <img>로는 머리글을 보낼 수 없어 읽어서 글자 주소로 바꾼다 */
export async function fetchPhoto(reviewId: number, mediaId: number, reason: AccessReason): Promise<string> {
  const res = await fetch(`${BASE}/${reviewId}/media/${mediaId}`, { credentials: "same-origin", headers: reasonHeaders(reason) });
  if (!res.ok) {
    const body = (await res.json().catch(() => ({}))) as { code?: string; detail?: string } & Record<string, unknown>;
    throw { status: res.status, code: body.code, detail: body.detail, body } satisfies ApiError;
  }
  const blob = await res.blob();
  return new Promise((ok, no) => {
    const r = new FileReader();
    r.onload = () => ok(String(r.result));
    r.onerror = () => no(r.error);
    r.readAsDataURL(blob);
  });
}
/** 상품평 처리: 모두 상세와 같은 모양을 돌려준다. 그래서 화면이 고른 열람 사유도 함께 보낸다 */
export const reviewCall = (id: number, path: string, body: Record<string, unknown>, reason: AccessReason) => adminCall<ReviewDetail>(`${BASE}/${id}/${path}`, { method: "POST", headers: reasonHeaders(reason), body: JSON.stringify(body) });

/** 사진을 보이는 방법. open: 게시 중이라 바로, ask: 가렸거나 고객이 뺀 것이라 [보기]를 눌러야(PM-434 A, PM-436 A), none: 볼 수 없음 */
export function photoView(d: ReviewDetail, p: ReviewPhoto): "open" | "ask" | "none" {
  if (p.inspection !== "PASSED") return "none";
  if (d.status === "PUBLISHED" && p.status === "PUBLISHED") return "open";
  const allowed = (n: ReviewAction["action"]) => d.actions.some((a) => a.action === n && a.allowed);
  if (p.status === "REMOVED_BY_WRITER" && !p.preserved?.until) return "none";
  return allowed("PRESERVED_VIEW") || (allowed("REPORT_PROCESS") && p.status !== "REMOVED_BY_WRITER") ? "ask" : "none";
}

const KEYS = ["review", "reviews", "reviewCounts"];
export const useReviewAction = (fn: () => Promise<ReviewDetail>, onDone: (r: ReviewDetail) => void) => useSafeAction(KEYS, fn, onDone);

/** 처리 뒤에도 숨김이면 남은 까닭을 모두 적는다 (PM-427 A의 조건) */
export function resultText(done: string, r: ReviewDetail): string {
  if (r.status !== "HIDDEN" || r.remainingHoldReasons.length === 0) return done;
  return `${done} 다른 사유가 남아 있어 아직 숨김입니다: ${r.remainingHoldReasons.map((x) => (x === "OBJECTION_PENDING" ? "이의 심사" : label(REVIEW_HIDDEN_REASON, x))).join(", ")}`;
}
/** 처리 전 신고를 대상(글, 사진마다, 답글)으로 묶음. 답글은 처리 방법이 정해지지 않아 뺌 */
export function pendingTargets(d: ReviewDetail): (Target & { key: string; reports: ReviewReport[] })[] {
  const m = new Map<string, Target & { key: string; reports: ReviewReport[] }>();
  for (const r of d.reports) {
    if (r.result !== "PENDING" || r.target === "SELLER_REPLY") continue;
    const key = `${r.target}:${r.mediaId ?? ""}`;
    if (!m.has(key)) m.set(key, { key, target: r.target, mediaId: r.mediaId, reports: [] });
    m.get(key)!.reports.push(r);
  }
  return [...m.values()];
}

export const targetName = (t: Target, d: ReviewDetail) => (t.target === "BODY" ? "글" : `사진 ${d.photos.findIndex((p) => p.mediaId === t.mediaId) + 1 || `#${t.mediaId}`}`);

export const rightsTarget = (x: RightsRequest, d: ReviewDetail) => (x.mediaId === null ? "상품평 전체" : `사진 ${d.photos.findIndex((p) => p.mediaId === x.mediaId) + 1}`);
