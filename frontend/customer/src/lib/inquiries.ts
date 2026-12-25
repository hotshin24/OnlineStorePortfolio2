"use client";

import { call, photoErrorText, request, type ReviewError } from "@/lib/reviews";

// 고객센터 API (3차). 모양은 18번 계약(docs/db/2-4차구현/18번_고객센터/01_API계약.md). 호출 방식은 상품평과 같다.

export type InquiryType = { code: string; englishName: string; group: string };
export type Options = { groups: { code: string; englishName: string }[]; types: InquiryType[]; titleMax: number; bodyMax: number; photoMax: number; photoMaxBytes: number; requestMaxBytes: number; reopenDays: number };
export type InquiryRow = { inquiryNo: string; type: string; title: string; status: string; receivedAt: string; answeredAt: string | null; lastMessageAt: string; unread: boolean };
export type Message = {
  messageId: number;
  writer: "CUSTOMER" | "AGENT" | "SYSTEM";
  body: string | null;
  event: string | null;
  eventDetail: { status?: string } | null;
  correctedMessageId: number | null;
  sentAt: string;
  photos: { attachmentId: number; name: string | null; size: number; deleted: boolean }[];
};
export type Inquiry = {
  inquiryNo: string;
  type: string;
  title: string;
  status: string;
  receivedAt: string;
  orderNo: string | null;
  styleNo: string | null;
  productName: string | null;
  parentInquiryNo: string | null;
  canReply: boolean;
  replyUntil: string | null;
  canWithdraw: boolean;
  messages: Message[];
  /** 개인정보·권리 요청일 때만. identityRequired: 비회원이 자기 정보를 요구해 본인인증이 더 필요함. 기한은 서버가 정한 날짜 그대로다 */
  rights?: { request: string; dueDate: string; result: string | null; resultReason: string | null; resultAt: string | null; identityRequired?: boolean } | null;
};
export type NewInquiry = {
  type: string;
  title: string;
  body: string;
  orderNo?: string;
  orderItemNo?: string;
  styleNo?: string;
  deliveryReport?: { orderItemNo: string; kind: "SHORTAGE" | "DAMAGE"; qty: number }[];
  parentInquiryNo?: string;
};
export type Page<T> = { items: T[]; nextCursor: string | null; totalCount?: number | null };
export type Question = { questionId: number; type: string; secret: boolean; question: string | null; answer: string | null; answeredAt: string | null; nickname: string | null; purchased: boolean; createdAt: string };
export type MyQuestion = { questionId: number; styleNo: string; productName: string; type: string; secret: boolean; question: string; answer: string | null; answeredAt: string | null; hiddenReason: string | null; rowVersion: number; createdAt: string };

const enc = encodeURIComponent;
const ME = "/api/members/me/inquiries";
const cur = (c: string | null) => (c ? `?cursor=${enc(c)}` : "");

export const getOptions = (): Promise<Options> => call(`${ME}/options`);
export const getInquirySummary = (): Promise<{ waiting: number }> => call(`${ME}/summary`);
export const getInquiries = (c: string | null): Promise<Page<InquiryRow>> => call(ME + cur(c));
export const getInquiry = (no: string): Promise<Inquiry> => call(`${ME}/${enc(no)}`);
/** 새 답이 있는지만 묻는다. 읽은 것으로 적지 않는다 */
export const getInquiryVersion = (no: string): Promise<{ version: string | number; status: string }> => call(`${ME}/${enc(no)}/version`);
export const withdrawInquiry = (no: string): Promise<Inquiry> => call(`${ME}/${enc(no)}/withdraw`, { method: "POST" });
export const postInquiry = (i: NewInquiry, photos: Blob[]): Promise<Inquiry> => call(ME, { method: "POST", body: parts("inquiry", i, photos) });
export const postReply = (no: string, body: string, photos: Blob[]): Promise<Inquiry> => call(`${ME}/${enc(no)}/messages`, { method: "POST", body: parts("message", { body }, photos) });
/** 본인 사진은 토큰이 필요해 <img src>로 열리지 않는다 */
export const getInquiryPhoto = async (no: string | number, id: number): Promise<Blob> => (await request(`${ME}/${enc(no)}/attachments/${id}`)).blob();

/** 문의 한 건을 읽고 답하는 길. 회원은 토큰, 비회원은 그 문의 하나만 여는 쿠키(30분)로 */
export type Desk = { get: (no: string) => Promise<Inquiry>; version: typeof getInquiryVersion; reply: typeof postReply; withdraw: typeof withdrawInquiry; photo: typeof getInquiryPhoto };
export const memberDesk: Desk = { get: getInquiry, version: getInquiryVersion, reply: postReply, withdraw: withdrawInquiry, photo: getInquiryPhoto };

const GUEST = "/api/inquiries/guest";
export const guestDesk: Desk = {
  get: () => call(`${GUEST}/current`, { open: true }),
  version: () => call(`${GUEST}/current/version`, { open: true }),
  reply: (_, body, photos) => call(`${GUEST}/current/messages`, { method: "POST", body: parts("message", { body }, photos), open: true }),
  withdraw: () => call(`${GUEST}/current/withdraw`, { method: "POST", open: true }),
  photo: async (_, id) => (await request(`${GUEST}/current/attachments/${id}`, { open: true })).blob(),
};
/** 휴대폰 확인. 서버에는 번호만 간다: 쓴 글과 이름은 확인이 끝난 뒤에 한 번에 보낸다 (승인 조건 1). 남은 시간은 초로 받는다(고객 시계가 틀려도 되게) */
export type Code = { codeId: string; expiresInSec: number; resendInSec: number };
export type Proof = { codeId: string; code: string };
export const sendCode = (v: { purpose: "SUBMIT" | "VIEW"; mobile: string; inquiryNo?: string }): Promise<Code> => call(`${GUEST}/codes`, { method: "POST", body: JSON.stringify(v), open: true });
export const getGuestOptions = (): Promise<Options & { agreementVersion: string }> => call(`${GUEST}/options`, { open: true });
export type Contact = { name: string; mobile: string; agreementVersion: string };
export const postGuestInquiry = (v: Pick<NewInquiry, "type" | "title" | "body"> & Contact & Proof, photos: Blob[]): Promise<{ inquiryNo: string }> => call(GUEST, { method: "POST", body: parts("inquiry", v, photos), open: true });
export const openGuestInquiry = (v: Proof & { inquiryNo: string }): Promise<void> => call(`${GUEST}/access`, { method: "POST", body: JSON.stringify(v), open: true });
/** 잠겼을 때 주인이 여는 길 (CL-227 수정 A): 본인인증의 이름과 휴대폰이 신청인과 같으면 연다 */
export const recoverGuestInquiry = (inquiryNo: string): Promise<void> => call(`${GUEST}/access/recovery`, { method: "POST", body: JSON.stringify({ inquiryNo }), open: true });
/** 본인 확인 (문의를 연 것은 본인 확인이 아니다). 본인인증 뒤에 부르고, 바뀐 문의를 돌려받는다 */
export const confirmIdentity = (): Promise<Inquiry> => call(`${GUEST}/current/identity`, { method: "POST", open: true });
export const closeGuestInquiry = (): Promise<void> => call(`${GUEST}/access`, { method: "DELETE", open: true });
export type RightsRequest = { request: string; requester: "SELF" | "LEGAL_REPRESENTATIVE" | "DELEGATE"; subjectName?: string; pageUrl?: string; body: string };
export const postRights = (v: RightsRequest & Partial<Contact & Proof>, guest: boolean): Promise<{ inquiryNo: string; receivedAt: string; dueDate: string }> => call("/api/privacy-requests", { method: "POST", body: JSON.stringify(v), open: guest });

function parts(name: string, json: object, photos: Blob[]): FormData {
  const f = new FormData();
  f.append(name, new Blob([JSON.stringify(json)], { type: "application/json" }));
  photos.forEach((p, i) => f.append("photos", p, `photo-${i + 1}.jpg`));
  return f;
}

export const getQuestions = (styleNo: string, c: string | null): Promise<Page<Question>> => call(`/api/products/${enc(styleNo)}/questions${cur(c)}`, { open: true });
export const getMyQuestions = (c: string | null): Promise<Page<MyQuestion>> => call(`/api/members/me/questions${cur(c)}`);
export type QuestionDraft = { type: string; body: string; secret: boolean };
export const postQuestion = (styleNo: string, d: QuestionDraft & { skuId?: number }): Promise<{ questionId: number }> => call(`/api/members/products/${enc(styleNo)}/questions`, { method: "POST", body: JSON.stringify(d) });
export const putQuestion = (id: number, d: QuestionDraft & { rowVersion: number }): Promise<void> => call(`/api/members/me/questions/${id}`, { method: "PUT", body: JSON.stringify(d) });
export const deleteQuestion = (id: number): Promise<void> => call(`/api/members/me/questions/${id}`, { method: "DELETE" });

export const faqViewed = (id: number): Promise<void> => call(`/api/faqs/${id}/view`, { method: "POST", open: true });
export const faqFeedback = (id: number, helpful: boolean): Promise<void> => call(`/api/faqs/${id}/feedback`, { method: "POST", body: JSON.stringify({ helpful }), open: true });

export type InquiryError = ReviewError;

/** 오류 코드 → 고객 문구. 답이 끊긴 것(status 0)은 부르는 화면이 "보냈는지 확인" 링크와 함께 보인다 */
export function inquiryErrorText(e: InquiryError): string {
  switch (e.code) {
    case "INQUIRY_PHOTO_INVALID":
      return photoErrorText(e.reason);
    case "INQUIRY_PHOTO_BUSY":
    case "INQUIRY_NOT_OPEN":
      return "We can't take questions right now. Please try again shortly.";
    case "CODE_INVALID":
      return "That code isn't right. Check it and try again.";
    case "CODE_EXPIRED":
      return "This code has expired. Send a new one.";
    case "GUEST_CODE_LOCKED":
      return "Too many tries. Please try again later, or call us.";
    case "RECOVERY_MISMATCH":
      return "The details don't match. Please check them, or call us.";
    case "CODE_DAILY_LIMIT":
      return "You've reached today's limit. Please try again tomorrow, or call us.";
    case "INQUIRY_NOT_FOUND":
      return "We couldn't find this inquiry.";
    case "ORDER_NOT_FOUND":
      return "We couldn't find this order. Please choose it again.";
    case "PRODUCT_NOT_FOUND":
      return "We couldn't find this item. Please check the product number.";
    case "INQUIRY_CLOSED":
      return "This inquiry was closed. Please ask a new question.";
    case "INQUIRY_STATE_CONFLICT":
      return "We've already replied, so this can't be withdrawn.";
    case "INQUIRY_RESTRICTED":
      return "You can't send this kind of question at the moment. You can still ask about your orders or your account details.";
    case "INQUIRY_INPUT_INVALID":
      return "Please check what you entered.";
    case "QUESTION_ANSWERED":
      return "This question has already been answered.";
    case "ROW_VERSION_CONFLICT":
      return "This question was changed in another window.";
    case "QUESTION_NOT_FOUND":
      return "This question is no longer available.";
    case "QUESTION_DAILY_LIMIT":
      return "You've reached today's limit. Please try again tomorrow.";
    case "MEMBER_WITHDRAWAL_PENDING":
      return "Your account is scheduled for deletion. Cancel the deletion in My Profile, or call us.";
    case "IDENTITY_REVERIFICATION_REQUIRED":
      return "Please verify your identity again first.";
  }
  if (e.status === 0) return "We couldn't confirm that this was sent.";
  if (e.status === 401) return "Please sign in again. What you wrote is still here.";
  if (e.status === 413) return "Your photos are too large to send together. Remove one and try again.";
  if (e.status === 429) return "Too many requests. Please try again in a moment.";
  return "Something went wrong. Please try again.";
}
