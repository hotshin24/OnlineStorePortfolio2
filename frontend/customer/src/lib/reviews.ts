"use client";

import type { ApiError } from "@/lib/auth";
import { channelFromUserAgent } from "@/lib/channel";
import { withToken } from "@/components/layout/session";

// 상품평 API (3차, IM-1350~1355 A, 2026-12-25). 모양은 18번의 서버 코드(MemberReviewController, ProductReviewController,
// ReviewQueryService의 응답, fea3f0321)와 하나씩 맞췄다. 서버는 없는 값을 빼지 않고 null로 보낸다. 실제 서버와는 아직 연결해 보지 않았다.

export type Fit = "SMALL" | "TRUE_TO_SIZE" | "LARGE";
export type DetailRatings = Record<string, string>;
export type Summary = {
  reviewCount: number;
  averageRating: number | null;
  sizeSmall: number;
  sizeTrueToSize: number;
  sizeLarge: number;
};
/** 판매자 답글 (PM-431 A) */
export type Reply = { text: string; repliedAt: string; editedAt: string | null };
/** 키와 평소 사이즈 (PM-417 B): 선택 입력, 처음 값은 비공개. 앞의 상품평에서 가져오지 않는다 (IM-1366 A) */
export type BodyInfo = { heightCm: number | null; usualSize: string | null };
export type MyBodyInfo = BodyInfo & { public: boolean };
export type Review = {
  reviewId: number;
  notice: null;
  writerName: string | null;
  writerWithdrawn: boolean;
  rating: number;
  sizeFeedback: Fit | null;
  detailRatings?: DetailRatings;
  colorName: string;
  sizeName: string;
  gradeName: string | null;
  body: string;
  edited: boolean;
  photos: { mediaId: number; width: number; height: number }[];
  helpfulCount: number;
  compensationText: string | null;
  sellerReply?: Reply | null;
  /** 공개로 고른 것만 온다 */
  bodyInfo?: BodyInfo | null;
  previousGeneration: boolean;
  createdAt: string;
};
/** 권리침해 임시조치 중인 자리: 글과 작성자가 응답에 없다 */
export type ReviewNotice = { reviewId: number; notice: string };
export type ReviewRow = Review | ReviewNotice;
export type ReviewPage = { items: ReviewRow[]; nextCursor: string | null; totalCount: number | null };
export type Reaction = { reviewId: number; mine: boolean; helpfulByMe: boolean; reportedByMe: boolean; replyReportedByMe?: boolean; /** 처리 전이라 거둘 수 있는 내 신고: 글, 판매자 답글, 사진(번호) */ reportCancelable?: boolean; replyReportCancelable?: boolean; cancelablePhotoIds?: number[] };
export type Objection = { allowed: boolean; at: string | null; result: string | null; resultReason: string | null };
export type MyPhoto = {
  mediaId: number;
  width: number;
  height: number;
  status: string;
  inspection: string;
  hiddenReason: string | null;
  marketingUse: boolean;
  /** 숨긴 사진에만 있다 */
  objection: Objection | null;
};
export type Limits = { bodyMin: number; bodyMax: number; photoMax: number; photoMaxBytes: number; requestMaxBytes: number; photoTypes: string[] };
/** 쓰기 화면이 상품마다 달라지는 것. 고치기 화면도 써서 내 상품평에도 온다 */
export type FormRules = { limits: Limits; sizeFeedbackRequired: boolean; detailRatingItems?: string[]; /** 키와 평소 사이즈를 받을 때만 온다. 그 상품의 사이즈 체계에 맞는 값이고, 사이즈가 없는 상품이면 빈 배열(키만) */ bodyInfoOptions?: { usualSizes: string[]; /** 체형 정보 동의를 먼저 받아야 하는 회원 */ consentNeeded?: boolean } | null };
export type Writable = Omit<FormRules, "limits"> & {
  orderNo: string;
  orderItemNo: string;
  productName: string;
  colorName: string;
  sizeName: string;
  imageUrl: string | null;
  deliveredAt?: string;
  writableUntil: string;
};
/** orderNo로 물으면 그 주문에서 이미 쓴 상품평도 written으로 (주문 상세의 "View your review") */
export type WritablePage = { items: Writable[]; nextCursor: string | null; totalCount: number | null; written: { orderItemNo: string; reviewId: number }[] | null; limits: Limits };
export type MyReview = Partial<FormRules> & {
  reviewId: number;
  rowVersion: number;
  orderNo: string;
  orderItemNo: string;
  styleNo: string;
  productName: string;
  colorName: string;
  sizeName: string;
  imageUrl?: string | null;
  rating: number;
  sizeFeedback: Fit | null;
  detailRatings?: DetailRatings;
  body: string;
  photos: MyPhoto[];
  status: string;
  hiddenReason: string | null;
  /** 숨긴 상품평에만 있다 */
  objection: Objection | null;
  sellerReply?: Reply | null;
  /** 신고가 쌓여 답글을 확인하는 중 */
  replyUnderReview?: boolean;
  bodyInfo?: MyBodyInfo | null;
  editable: boolean;
  editableUntil: string | null;
  createdAt: string;
  editedAt: string | null;
};
export type MyReviewPage = { items: MyReview[]; nextCursor: string | null; totalCount: number | null };
export type ReviewError = ApiError & { reviewId?: number; photoIndex?: number; reason?: string; word?: string };

// ---------------------------------------------------------------- 호출

type Init = { method?: string; body?: BodyInit; signal?: AbortSignal; open?: boolean };

/** open: 회원 토큰을 읽지 않는 공개 API. 연결이 끊기면 status 0으로 던진다 */
export async function request(path: string, { method, body, signal, open }: Init = {}): Promise<Response> {
  const go = (t: string | null) =>
    fetch(path, {
      method,
      body,
      signal,
      credentials: "same-origin",
      headers: {
        "X-Sales-Channel": channelFromUserAgent(navigator.userAgent),
        // 파일이 든 본문(FormData)은 브라우저가 경계 값을 넣어 정한다
        ...(typeof body === "string" ? { "Content-Type": "application/json" } : {}),
        ...(t ? { Authorization: `Bearer ${t}` } : {}),
      },
    });
  let res: Response;
  try {
    // 토큰(15분)이 만료됐으면 공용 withToken이 새로 받아 한 번만 다시 보낸다. 긴 글을 쓰는 사이 끝나는 일이 잦다
    res = open ? await go(null) : await withToken(go);
  } catch (e) {
    if (signal?.aborted) throw e;
    throw { status: 0 } satisfies ReviewError;
  }
  if (!res.ok) {
    let b: Partial<ReviewError> = {};
    try {
      b = await res.json();
    } catch {
      // 본문 없는 오류
    }
    throw { status: res.status, code: b.code, detail: b.detail, reviewId: b.reviewId, photoIndex: b.photoIndex, reason: b.reason, word: b.word } satisfies ReviewError;
  }
  return res;
}

export async function call<T>(path: string, init?: Init): Promise<T> {
  const text = await (await request(path, init)).text();
  return (text ? JSON.parse(text) : undefined) as T;
}

const enc = encodeURIComponent;
const ME = "/api/members/me/reviews";

// ---------------------------------------------------------------- 보기

export type Query = { sort: string; colorId: string; sizeCd: string; photoOnly: boolean };

export function getReviews(styleNo: string, q: Query, cursor: string | null, signal?: AbortSignal): Promise<ReviewPage> {
  const p = new URLSearchParams({ sort: q.sort, size: "10" });
  if (q.colorId) p.set("colorId", q.colorId);
  if (q.sizeCd) p.set("sizeCd", q.sizeCd);
  if (q.photoOnly) p.set("photoOnly", "true");
  if (cursor) p.set("cursor", cursor);
  return call(`/api/products/${enc(styleNo)}/reviews?${p}`, { open: true, signal });
}

// 별점 줄과 상품평 구역이 같은 답을 함께 쓴다. 1분이 지나면 다시 읽는다 (서버도 10분마다 다시 셈)
const summaries = new Map<string, { at: number; value: Promise<Summary> }>();
export function getSummary(styleNo: string): Promise<Summary> {
  const hit = summaries.get(styleNo);
  if (hit && Date.now() - hit.at < 60_000) return hit.value;
  const value = call<Summary>(`/api/products/${enc(styleNo)}/reviews/summary`, { open: true });
  summaries.set(styleNo, { at: Date.now(), value });
  value.catch(() => summaries.delete(styleNo));
  return value;
}

export const photoSrc = (reviewId: number, mediaId: number) => `/api/reviews/${reviewId}/media/${mediaId}`;

export function getReactions(ids: number[]): Promise<Reaction[]> {
  return call(`/api/members/me/review-reactions?reviewIds=${ids.join(",")}`);
}

export function setHelpful(reviewId: number, on: boolean): Promise<void> {
  return call(`/api/members/reviews/${reviewId}/helpful`, { method: on ? "PUT" : "DELETE" });
}

export type ReportTarget = "BODY" | "MEDIA" | "SELLER_REPLY";
export function reportReview(reviewId: number, body: { reason: string; target: ReportTarget; mediaId?: number; detail?: string }): Promise<void> {
  return call(`/api/members/reviews/${reviewId}/reports`, { method: "POST", body: JSON.stringify(body) });
}

/** 처리 전의 자기 신고를 거둔다. 다시 신고할 수는 없고, 이미 가려진 글은 담당자가 볼 때까지 그대로다. 그사이 처리됐으면 409 */
export function cancelReport(reviewId: number, target: ReportTarget, mediaId?: number): Promise<void> {
  return call(`/api/members/reviews/${reviewId}/reports?target=${target}${mediaId ? `&mediaId=${mediaId}` : ""}`, { method: "DELETE" });
}

// ---------------------------------------------------------------- 내 상품평

export function getWritable(o: { cursor?: string | null; orderNo?: string; orderItemNo?: string } = {}): Promise<WritablePage> {
  const p = new URLSearchParams();
  for (const [k, v] of Object.entries(o)) if (v) p.set(k, v);
  return call(`${ME}/writable${p.size ? `?${p}` : ""}`);
}

export function getMyReviews(cursor: string | null = null): Promise<MyReviewPage> {
  return call(`${ME}${cursor ? `?cursor=${enc(cursor)}` : ""}`);
}

/** 한 건 읽기: 고치기 화면, 이미 쓴 상품평(409)의 확인 */
export function getMyReview(reviewId: number | string): Promise<MyReview> {
  return call(`${ME}/${enc(reviewId)}`);
}

export type Draft = { rating: number; sizeFeedback: Fit | null; body: string; detailRatings: DetailRatings; /** 서버가 받을 때만 넣는다. 비웠으면 null. consent는 체형 정보 동의가 먼저 필요한 회원만 */ bodyInfo?: (MyBodyInfo & { consent?: boolean }) | null };
export type NewPhoto = { blob: Blob; marketingUse: boolean };

function form(review: object, photos: NewPhoto[]): FormData {
  const f = new FormData();
  f.append("review", new Blob([JSON.stringify({ ...review, newPhotos: photos.map((p) => ({ marketingUse: p.marketingUse })) })], { type: "application/json" }));
  photos.forEach((p, i) => f.append("photos", p.blob, `photo-${i + 1}.jpg`));
  return f;
}

/** 두 번 보내도 상품평은 하나다(주문 상품마다 하나). 이미 썼다는 답이면 그 상품평을 읽어 내용이 같을 때만 성공으로 본다 */
export async function postReview(orderNo: string, orderItemNo: string, d: Draft, photos: NewPhoto[]): Promise<MyReview> {
  try {
    return await call(`/api/members/orders/${enc(orderNo)}/items/${enc(orderItemNo)}/review`, { method: "POST", body: form(d, photos) });
  } catch (e) {
    const err = e as ReviewError;
    if (err.code === "REVIEW_ALREADY_WRITTEN" && err.reviewId) {
      const saved = await getMyReview(err.reviewId).catch(() => null);
      if (saved && same(saved, d) && saved.photos.length === photos.length) return saved;
    }
    throw e;
  }
}

export async function updateReview(r: MyReview, d: Draft, keepMediaIds: number[], photos: NewPhoto[]): Promise<MyReview> {
  try {
    return await call(`${ME}/${r.reviewId}`, { method: "PUT", body: form({ ...d, rowVersion: r.rowVersion, keepMediaIds }, photos) });
  } catch (e) {
    // 답을 못 받고 다시 보내면 버전이 달라 409가 온다: 다시 읽어 보낸 내용 그대로면 저장된 것이다
    if ((e as ReviewError).code === "ROW_VERSION_CONFLICT") {
      const saved = await getMyReview(r.reviewId).catch(() => null);
      const kept = saved?.photos.filter((p) => keepMediaIds.includes(p.mediaId)).length;
      if (saved && same(saved, d) && kept === keepMediaIds.length && saved.photos.length === kept + photos.length) return saved;
    }
    throw e;
  }
}

function same(r: MyReview, d: Draft): boolean {
  const a = r.detailRatings ?? {};
  const keys = new Set([...Object.keys(a), ...Object.keys(d.detailRatings)]);
  return r.rating === d.rating && r.body === d.body && (r.sizeFeedback ?? null) === d.sizeFeedback && [...keys].every((k) => a[k] === d.detailRatings[k]) && sameBody(r.bodyInfo, d.bodyInfo);
}

const sameBody = (a?: MyBodyInfo | null, b?: MyBodyInfo | null) =>
  b === undefined || (a?.heightCm ?? null) === (b?.heightCm ?? null) && (a?.usualSize ?? null) === (b?.usualSize ?? null) && (a?.public ?? false) === (b?.public ?? false);

/** 키와 평소 사이즈 지우기 = 동의 철회. 고칠 수 있는 기간이 지나도 된다 */
export function removeBodyInfo(reviewId: number): Promise<void> {
  return call(`${ME}/${reviewId}/body-info`, { method: "DELETE" });
}

export function deleteReview(reviewId: number): Promise<void> {
  return call(`${ME}/${reviewId}`, { method: "DELETE" });
}

/** 숨김에 이의 (PM-430 A: 사진 한 장에도 한 번) */
export function objectTo(reviewId: number, mediaId: number | null, content: string): Promise<MyReview> {
  return call(`${ME}/${reviewId}/objection`, { method: "POST", body: JSON.stringify({ mediaId, content }) });
}

export function setPhotoConsent(reviewId: number, mediaId: number, consent: boolean): Promise<MyReview> {
  return call(`${ME}/${reviewId}/media/${mediaId}/marketing-consent`, { method: "PUT", body: JSON.stringify({ consent }) });
}

/** 내 사진(숨긴 것 포함)은 토큰이 필요해 <img src>로 열리지 않는다: 받아서 blob: 주소로 보인다 */
export async function getMyPhoto(reviewId: number, mediaId: number): Promise<Blob> {
  return (await request(`${ME}/${reviewId}/media/${mediaId}`)).blob();
}

// ---------------------------------------------------------------- 문구

export const FITS: { value: Fit; label: string }[] = [
  { value: "SMALL", label: "Runs small" },
  { value: "TRUE_TO_SIZE", label: "True to size" },
  { value: "LARGE", label: "Runs large" },
];

/** 세부 평가 (IM-1353 A). 어느 상품에 묻는지는 서버가 정한다 */
export const DETAILS: Record<string, { label: string; options: { value: string; label: string }[] }> = {
  THICKNESS: { label: "Thickness", options: [{ value: "THIN", label: "Thin" }, { value: "MEDIUM", label: "Just right" }, { value: "THICK", label: "Thick" }] },
  STRETCH: { label: "Stretch", options: [{ value: "NONE", label: "None" }, { value: "SLIGHT", label: "A little" }, { value: "YES", label: "Stretchy" }] },
  SHEERNESS: { label: "Sheerness", options: [{ value: "NONE", label: "Not sheer" }, { value: "SLIGHT", label: "A little" }, { value: "HIGH", label: "Very sheer" }] },
  WEIGHT_FEEL: { label: "Weight", options: [{ value: "LIGHT", label: "Light" }, { value: "MEDIUM", label: "Just right" }, { value: "HEAVY", label: "Heavy" }] },
};

/** 세부 평가 한 줄씩. 모르는 항목은 건너뛴다 */
export function detailLines(d: Record<string, string> | undefined): { label: string; value: string }[] {
  return Object.entries(DETAILS).flatMap(([k, v]) => {
    const o = v.options.find((x) => x.value === d?.[k]);
    return o ? [{ label: v.label, value: o.label }] : [];
  });
}

export const HEIGHT = { min: 100, max: 230 };
export const bodyText = (b: BodyInfo) => [b.heightCm && `${b.heightCm} cm`, b.usualSize && `Usually wears ${b.usualSize}`].filter(Boolean).join(" · ");

export const SORTS = [
  { value: "NEW", label: "Newest" },
  { value: "HELPFUL", label: "Most helpful" },
  { value: "RATING_HIGH", label: "Highest rated" },
  { value: "RATING_LOW", label: "Lowest rated" },
];

export const REPORT_REASONS = [
  { value: "ABUSIVE", label: "Abusive language" },
  { value: "PERSONAL_INFO_EXPOSED", label: "Shows personal information" },
  { value: "ADVERTISEMENT", label: "Advertising" },
  { value: "UNRELATED", label: "Not about this item" },
  { value: "COPYRIGHT_PORTRAIT", label: "Copyright or portrait rights" },
  { value: "OTHER", label: "Other" },
];

const HIDDEN_REASON: Record<string, string> = {
  ABUSIVE: "abusive language",
  PERSONAL_INFO_EXPOSED: "it shows personal information",
  ADVERTISEMENT: "advertising",
  UNRELATED: "not about this item",
  COPYRIGHT_PORTRAIT: "copyright or portrait rights",
  REPORT_ACCUMULATED: "it was reported and is waiting for our review",
  RIGHTS_INFRINGEMENT_TEMP: "a rights infringement request",
  ORDER_RETURNED: "you returned this item",
  SANCTIONED: "your account can't post reviews right now",
  // 배송되면 다시 보인다고 약속하지 않는다: 다른 사유가 남아 있을 수 있다 (PM-427 A 조건 7)
  DELIVERY_REVERTED: "the delivery hasn't been completed yet",
};
/** 모르는 사유가 와도 화면이 비지 않게 OTHER의 문구 */
export const hiddenReason = (cd: string | null) => HIDDEN_REASON[cd ?? ""] ?? "our review policy";

/** 닉네임이 없으면 실명 대신 (IM-1355 A) */
export const writer = (r: Review) => (r.writerWithdrawn ? "Former member" : r.writerName || "MONOWAVE member");

/** 오류 코드 → 고객 문구. withPhotos: 사진이 든 요청의 연결 오류는 크기 때문일 수 있다 */
export function reviewErrorText(e: ReviewError, withPhotos = false): string {
  switch (e.code) {
    case "REVIEW_NOT_WRITABLE":
      return e.reason === "NOT_DELIVERED" ? "You can review this item after it is delivered." : "You can't review an item you returned or canceled.";
    case "REVIEW_PERIOD_ENDED":
      return "The review period for this item has ended.";
    case "REVIEW_ALREADY_WRITTEN":
      return "You've already reviewed this item.";
    case "REVIEW_BLOCKED_WORD":
      return `Your review contains ${e.word ? `a word we can't publish: “${e.word}”` : "words we can't publish"}. Please change it and try again. Critical reviews are welcome; we only block abusive language.`;
    case "REVIEW_INPUT_INVALID":
      return "Please check your rating, fit and review.";
    case "REVIEW_PHOTO_INVALID":
      return photoErrorText(e.reason);
    case "REVIEW_PHOTO_BUSY":
      return "We're busy with other photos. Please try again in a moment.";
    case "REVIEW_REQUEST_TOO_LARGE":
      return "Your photos are too large to send together. Remove one and try again.";
    case "ROW_VERSION_CONFLICT":
      return "This review was just updated. Please check it again.";
    case "REVIEW_OBJECTION_NOT_ALLOWED":
      return "You can't ask for another review of this decision.";
    case "REVIEW_STATE_CONFLICT":
      return "This review can't be changed right now. Please load it again.";
    case "REVIEW_NOT_OPEN":
      return "Reviews aren't available right now. Please try again later.";
    case "MEMBER_RESTRICTED":
      return "You can't post or edit reviews right now. You can still delete your reviews or contact Customer Service.";
    case "MEMBER_NOT_ACTIVE":
      return "You can't use reviews with this account right now.";
    case "REVIEW_SELF_REACTION":
      return "You can't do this on your own review.";
    case "REVIEW_NOT_FOUND":
      return "This review is no longer available.";
    case "MEMBER_WITHDRAWAL_PENDING":
      return "Reviews aren't available while account deletion is scheduled.";
    case "IDENTITY_REVERIFICATION_REQUIRED":
      return "Please verify your identity again to use reviews.";
  }
  if (e.status === 0)
    return `We couldn't confirm that this was saved. Please try again.${withPhotos ? " If it keeps happening, try smaller or fewer photos." : ""}`;
  if (e.status === 401) return "Please sign in again. Your changes are still here.";
  if (e.status === 413) return "Your photos are too large to send together. Remove one and try again.";
  if (e.status === 429) return "Too many requests. Please try again in a moment.";
  return "Something went wrong. Please try again.";
}

export function photoErrorText(reason?: string, max = 5): string {
  return reason === "TYPE"
    ? "Please choose a JPEG or PNG photo."
    : reason === "TOO_LARGE" || reason === "TOO_MANY_PIXELS"
      ? "This photo is too large."
      : reason === "TOO_MANY"
        ? `You can add up to ${max} photos.`
        : "We couldn't use this photo. Please try another one.";
}
