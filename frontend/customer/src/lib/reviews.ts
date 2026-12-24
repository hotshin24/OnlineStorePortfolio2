"use client";

import type { ApiError } from "@/lib/auth";
import { channelFromUserAgent } from "@/lib/channel";
import { accessToken } from "@/components/layout/session";

// 상품평 API (3차, IM-1350~1355 A, 2026-12-25). 모양은 18번 계약
// (docs/db/2-4차구현/18번_상품평/01_API계약_초안.md)과 18번이 2026-12-25에 답한 칸이다. 실제 서버와는 아직 연결해 보지 않았다.

export type Fit = "SMALL" | "TRUE_TO_SIZE" | "LARGE";
export type DetailRatings = Record<string, string>;
export type Summary = {
  reviewCount: number;
  averageRating: number | null;
  sizeFeedback: { small: number; trueToSize: number; large: number };
};
export type Review = {
  reviewId: number;
  notice?: undefined;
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
  previousGeneration: boolean;
  createdAt: string;
};
/** 권리침해 임시조치 중인 자리: 글과 작성자가 응답에 없다 */
export type ReviewNotice = { reviewId: number; notice: string };
export type ReviewRow = Review | ReviewNotice;
export type ReviewPage = { items: ReviewRow[]; nextCursor: string | null; totalCount?: number };
export type Reaction = { reviewId: number; mine: boolean; helpfulByMe: boolean; reportedByMe: boolean };
export type Objection = { allowed: boolean; at: string | null; result: string | null; resultReason: string | null };
export type MyPhoto = {
  mediaId: number;
  width: number;
  height: number;
  status: string;
  inspection: string;
  hiddenReason: string | null;
  marketingUse: boolean;
  objection?: Objection;
};
export type Limits = { bodyMin: number; bodyMax: number; photoMax: number; photoMaxBytes: number; requestMaxBytes: number; photoTypes: string[] };
/** 쓰기 화면이 상품마다 달라지는 것. 고치기 화면도 써서 내 상품평에도 온다 */
export type FormRules = { limits: Limits; sizeFeedbackRequired: boolean; detailRatingItems?: string[] };
export type Writable = FormRules & {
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
export type WritablePage = { items: Writable[]; nextCursor: string | null; totalCount?: number; written?: { orderItemNo: string; reviewId: number }[] };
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
  objection: Objection;
  editable: boolean;
  editableUntil: string;
  createdAt: string;
  editedAt: string | null;
};
export type MyReviewPage = { items: MyReview[]; nextCursor: string | null; totalCount?: number };
export type ReviewError = ApiError & { reviewId?: number; photoIndex?: number; reason?: string; word?: string };

// ---------------------------------------------------------------- 호출

// 액세스 토큰은 15분이라 긴 글을 쓰는 사이 끝날 수 있다. 401이면 한 번만 새로 받아 다시 보낸다.
// 로그인 상태(session.ts)는 바꾸지 않는다: 로그아웃으로 바뀌면 내 계정 틀이 쓰던 글과 함께 화면을 닫기 때문이다.
let renewed: { from: string; to: string } | null = null;
let renewing: Promise<string | null> | null = null;

function token(): string | null {
  const t = accessToken();
  return renewed && renewed.from === t ? renewed.to : t;
}

function renew(): Promise<string | null> {
  renewing ??= (async () => {
    const from = accessToken();
    for (let i = 0; from && i < 2; i++) {
      const res = await fetch("/api/members/token/refresh", {
        method: "POST",
        credentials: "same-origin",
        headers: { "X-Sales-Channel": channelFromUserAgent(navigator.userAgent) },
      });
      if (res.ok) {
        const to = (await res.json()).accessToken as string;
        renewed = { from, to };
        return to;
      }
      if (res.status !== 409) return null; // 409: 다른 탭이 같은 순간 새로 받음 (C-111 B)
      await new Promise((r) => setTimeout(r, 1500));
    }
    return null;
  })()
    .catch(() => null)
    .finally(() => (renewing = null));
  return renewing;
}

type Init = { method?: string; body?: BodyInit; signal?: AbortSignal; open?: boolean };

/** open: 회원 토큰을 읽지 않는 공개 API. 연결이 끊기면 status 0으로 던진다 */
async function request(path: string, { method, body, signal, open }: Init = {}): Promise<Response> {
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
    res = await go(open ? null : token());
    if (res.status === 401 && !open) {
      const t = await renew();
      if (t) res = await go(t);
    }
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

async function call<T>(path: string, init?: Init): Promise<T> {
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

export function getReactions(ids: number[]): Promise<{ items: Reaction[] }> {
  return call(`/api/members/me/review-reactions?reviewIds=${ids.join(",")}`);
}

export function setHelpful(reviewId: number, on: boolean): Promise<void> {
  return call(`/api/members/reviews/${reviewId}/helpful`, { method: on ? "PUT" : "DELETE" });
}

export function reportReview(reviewId: number, body: { reason: string; target: "BODY" | "MEDIA"; mediaId?: number; detail?: string }): Promise<void> {
  return call(`/api/members/reviews/${reviewId}/reports`, { method: "POST", body: JSON.stringify(body) });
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

export type Draft = { rating: number; sizeFeedback: Fit | null; body: string; detailRatings: DetailRatings };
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
  return r.rating === d.rating && r.body === d.body && (r.sizeFeedback ?? null) === d.sizeFeedback && [...keys].every((k) => a[k] === d.detailRatings[k]);
}

export function deleteReview(reviewId: number): Promise<void> {
  return call(`${ME}/${reviewId}`, { method: "DELETE" });
}

/** 숨김에 이의 (PM-430 A: 사진 한 장에도 한 번) */
export function objectTo(reviewId: number, mediaId: number | null, content: string): Promise<MyReview> {
  return call(`${ME}/${reviewId}${mediaId == null ? "" : `/media/${mediaId}`}/objection`, { method: "POST", body: JSON.stringify({ content }) });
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

/** 서버의 한국 시각 글자를 날짜만 (기기 시간대에 밀리지 않게) */
const DAY = new Intl.DateTimeFormat("en-US", { year: "numeric", month: "short", day: "numeric", timeZone: "UTC" });
export const day = (at: string) => DAY.format(new Date(`${at.slice(0, 10)}T00:00:00Z`));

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
      return e.word ? `Please remove: ${e.word}` : "Please remove words that aren't allowed in reviews.";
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
