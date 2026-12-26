import { useQuery, useQueryClient } from "@tanstack/react-query";
import { INQUIRY_STATUS, label } from "../config/codes";
import { reasonHeaders, type AccessReason } from "./accessReason";
import type { ActionView } from "./actionView";
import { adminCall } from "./api";
import { fetchPrivateImage } from "./privateImage";
import { can, useMe } from "./session";
import { useSafeAction } from "./useSafeAction";

// 관리자 고객센터 API (22번, 서버 com.shop.admin.api.AdminInquiryController·AdminQuestionController, 18번).
// 문의의 목록·상세·사진과 모든 처리, 상품 Q&A의 상세와 처리에는 열람 사유가 필요하다. 값이 없는 칸은 null이거나 빠진다.
// 목표가 지났는지, 무엇을 할 수 있는지는 서버 값이다.

type Maybe<T> = T | null | undefined;
export type InquiryRow = {
  inquiryId: number; inquiryNo: string; kind: string; type: string; title: string; status: string; receivedAt: string; dueAt: Maybe<string>; lastMessageAt: string; lastMessageWriter: string;
  memberNo: Maybe<string>; orderNo: Maybe<string>; assignedAdminName: Maybe<string>; autoCloseHeld: boolean; overdue: boolean; abuse?: boolean;
};
export type InquiryPhoto = { attachmentId: number; name: Maybe<string>; size: number; deleted: boolean };
export type InquiryMessage = {
  messageId: number; writer: string; body: Maybe<string>; event: Maybe<string>; eventDetail: Maybe<{ status?: string }>; correctedMessageId: Maybe<number>; sentAt: string; photos: InquiryPhoto[];
  memo: boolean; adminName: Maybe<string>; customerReadAt: Maybe<string>; hiddenAt: Maybe<string>; hiddenReason: Maybe<string>; hideable: boolean;
  /** 고객의 글에서 금칙어에 걸린 말. 문의는 막지 않고 상담원에게 표시만 한다 (IM-1422 A) */
  roughWords?: string[];
};
export type InquiryDetail = {
  inquiryId: number; rowVersion: number; inquiryNo: string; kind: string; type: string; title: string; status: string; closeReason: Maybe<string>; receivedAt: string; answeredAt: Maybe<string>; closedAt: Maybe<string>;
  orderNo: Maybe<string>; orderItemNo: Maybe<string>; claimNo: Maybe<string>; styleNo: Maybe<string>; productName: Maybe<string>; parentInquiryNo: Maybe<string>; memberNo: Maybe<string>;
  assignedAdminName: Maybe<string>; assignedAdminUserId: Maybe<number>; assignedAt: Maybe<string>; requestChannel: string; salesChannel: Maybe<string>; dueAt: Maybe<string>; firstRespondedAt: Maybe<string>;
  autoCloseHoldReason: Maybe<string>; deliveryReport: Maybe<{ orderItemNo?: string; productName?: string; sizeName?: string; kind: string; qty: number }[]>; messages: InquiryMessage[];
  history: { beforeStatus: Maybe<string>; afterStatus: string; at: string; byType: string }[]; otherInquiries: { inquiryId: number; inquiryNo: string; type: string; title: string; status: string; receivedAt: string }[];
  applicant?: Maybe<{ type: string; nameMasked: Maybe<string>; hasMobile: boolean; mobileVerifiedAt: Maybe<string>; lookupLocked: boolean }>;
  legalRequest?: Maybe<{ rowVersion: number; request: string; scope: Maybe<string>; legalDueAt: Maybe<string>; identityMethod: Maybe<string>; identityVerifiedAt: Maybe<string>; representationBasis: Maybe<string>; result: Maybe<string>; resultReason: Maybe<string>; resultAt: Maybe<string>; notifiedAt: Maybe<string>; deferredUntil: Maybe<string>; settled: boolean }>;
  actions: ActionView[];
  /** 아래 둘은 화면의 제안이고 서버에 아직 없다 (CL-224 A, 관리자화면/13). until: 남길 수 있는 마지막 날, 지났으면 없음 */
  satisfaction?: Maybe<{ score: Maybe<number>; comment: Maybe<string>; submittedAt: Maybe<string>; until: Maybe<string> }>;
  abuse?: Maybe<{ messageId: number; reason: string; detail: Maybe<string>; markedByName: Maybe<string>; markedAt: string }>;
};
/** 달마다의 만족도 (IM-1419 B). 평균과 응답률, 표본이 적은지는 서버가 정한다 */
export type SatisfactionMonth = { month: string; closedCnt: number; ratedCnt: number; responsePercent: Maybe<number>; averageScore: Maybe<number>; smallSample: boolean };
export type InquiryCounts = { unassigned: number; mine: number; overdue: number; open: number };
export type Paged<T> = { page: number; size: number; totalCnt: number; items: T[] };

const BASE = "/api/admin/inquiries";
export const fetchInquiries = (q: URLSearchParams, reason: AccessReason): Promise<Paged<InquiryRow>> => adminCall(`${BASE}?${q}`, { headers: reasonHeaders(reason) });
export const fetchInquiryCounts = (): Promise<InquiryCounts> => adminCall(`${BASE}/counts`);
export const useInquiryCounts = () => {
  const { data: me } = useMe();
  return useQuery({ queryKey: ["inquiryCounts"], queryFn: fetchInquiryCounts, enabled: can(me, "CLM_INQUIRY"), staleTime: 30_000 }).data;
};
export const fetchSatisfaction = (months: string): Promise<SatisfactionMonth[]> => adminCall(`/api/admin/inquiry-satisfaction?months=${months}`);
export const fetchAssignees = (): Promise<{ adminUserId: number; name: string }[]> => adminCall(`${BASE}/assignees`);
export const fetchInquiry = (id: string, reason: AccessReason): Promise<InquiryDetail> => adminCall(`${BASE}/${encodeURIComponent(id)}`, { headers: reasonHeaders(reason) });
export const fetchInquiryPhoto = (id: number, attachmentId: number, reason: AccessReason) => fetchPrivateImage(`${BASE}/${id}/attachments/${attachmentId}`, reason);
export const inquiryCall = (id: number, path: string, body: Record<string, unknown>, reason: AccessReason) =>
  adminCall<InquiryDetail>(`${BASE}/${id}/${path}`, { method: "POST", headers: reasonHeaders(reason), body: JSON.stringify(body) });
export const deleteInquiryFile = (id: number, attachmentId: number, rowVersion: number, reason: AccessReason) =>
  adminCall<InquiryDetail>(`${BASE}/${id}/attachments/${attachmentId}?rowVersion=${rowVersion}`, { method: "DELETE", headers: reasonHeaders(reason) });

export type QuestionRow = {
  questionId: number; styleNo: string; productName: string; type: string; secret: boolean; question: Maybe<string>; answeredAt: Maybe<string>; answeredByName: Maybe<string>; hiddenReason: Maybe<string>; createdAt: string;
};
export type QuestionDetail = QuestionRow & {
  rowVersion: number; memberNo: Maybe<string>; colorName: Maybe<string>; skuNo: Maybe<string>; purchased: boolean; questionEditedAt: Maybe<string>; answer: Maybe<string>; answerEditedAt: Maybe<string>;
  hiddenDetail: Maybe<string>; hiddenAt: Maybe<string>; actions: ActionView[];
};
const QUESTIONS = "/api/admin/product-questions";
export const fetchQuestions = (q: URLSearchParams): Promise<Paged<QuestionRow>> => adminCall(`${QUESTIONS}?${q}`);
export const fetchQuestion = (id: string, reason: AccessReason): Promise<QuestionDetail> => adminCall(`${QUESTIONS}/${encodeURIComponent(id)}`, { headers: reasonHeaders(reason) });
export const questionCall = (method: "PUT" | "POST", id: number, path: string, body: Record<string, unknown>, reason: AccessReason) =>
  adminCall<QuestionDetail>(`${QUESTIONS}/${id}/${path}`, { method, headers: reasonHeaders(reason), body: JSON.stringify(body) });

export type Faq = {
  faqId: number; rowVersion: number; group: string; question: string; answer: string; use: boolean; sort: number; top: boolean; viewCount: number; helpfulCount: number; notHelpfulCount: number;
  writtenByName: string; editedByName: Maybe<string>; createdAt: string; updatedAt: Maybe<string>;
};
export type FaqInput = Pick<Faq, "group" | "question" | "answer" | "use" | "sort" | "top"> & { rowVersion: number | null };
export const fetchFaqs = (): Promise<Faq[]> => adminCall("/api/admin/faqs");
export const saveFaq = (id: number | null, b: FaqInput): Promise<{ faqId: number } | undefined> =>
  id === null ? adminCall("/api/admin/faqs", { method: "POST", body: JSON.stringify(b) }) : adminCall(`/api/admin/faqs/${id}`, { method: "PUT", body: JSON.stringify(b) });
export const deleteFaq = (id: number, rowVersion: number): Promise<void> => adminCall(`/api/admin/faqs/${id}?rowVersion=${rowVersion}`, { method: "DELETE" });

/**
 * 처리 응답은 상세와 모양이 다를 수 있다. 저장 뒤 등록된 상세 조회를 완료한 후에만 완료를 알린다.
 * 문의·법정 요구·상품 Q&A 모두 같은 규칙을 따른다. 조회 실패 시 이전 상세를 유지한다.
 * key는 지금 보고 있는 상세의 조회 키
 */
export function useDetailAction<R>(key: unknown[], lists: string[], fn: () => Promise<R>, onDone: (r: R) => void) {
  const qc = useQueryClient();
  return useSafeAction<undefined, R>(lists, async () => {
    try {
      await fn();
      return await qc.fetchQuery<R>({ queryKey: key, staleTime: 0 });
    } catch (e) {
      void qc.invalidateQueries({ queryKey: key });
      throw e;
    }
  }, onDone);
}

export function eventText(m: InquiryMessage): string {
  switch (m.event) {
    case "AUTO_CLOSED": return "기간이 지나 자동으로 끝났습니다.";
    case "STATUS_CHANGED": return `상태가 "${label(INQUIRY_STATUS, m.eventDetail?.status)}"(으)로 바뀌었습니다.`;
    case "SENSITIVE_FILE_DELETED": return "받지 않는 서류를 지웠습니다.";
    case "UNPAID_ORDER_DELETED": return "고른 주문이 결제되지 않아 30일 뒤 지워졌습니다.";
    default: return m.event ?? "";
  }
}
