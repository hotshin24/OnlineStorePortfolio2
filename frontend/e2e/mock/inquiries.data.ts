// 고객센터 화면의 가짜 응답 자료 (29번). 모양은 18번의 18번_고객센터/01_API계약.md(s18-customer-center 7a0dc887d, 실제 DB 시험 전).
// 계약이 바뀌면 이 파일부터 고친다. 여기로 통과한 시험은 실제 연동이 아니다.

const g = (code: string, englishName: string) => ({ code, name: code, englishName });
const t = (code: string, group: string) => ({ code, name: code, englishName: code, group });
export const options = {
  groups: [g("DELIVERY", "Delivery"), g("ORDER_PAYMENT", "Order and Payment"), g("CLAIM", "Exchange and Return"), g("PRODUCT", "Product"), g("MEMBER", "Member and Benefit"), g("ETC", "Other")],
  types: [
    t("DELIVERY_STATUS", "DELIVERY"), t("DELIVERY_ADDRESS_CHANGE", "DELIVERY"), t("DELIVERY_SHORTAGE_DAMAGE", "DELIVERY"), t("ORDER_CHANGE", "ORDER_PAYMENT"), t("PAYMENT_REFUND", "ORDER_PAYMENT"), t("RETURN", "CLAIM"),
    t("PRODUCT_INFO", "PRODUCT"), t("AFTER_SERVICE", "PRODUCT"), t("ACCOUNT", "MEMBER"), t("BENEFIT", "MEMBER"), t("OTHER_INQUIRY", "ETC"),
    { code: "NEW_TYPE", name: "새 유형", englishName: "Something New", group: "ETC" }, // 화면의 문구 표에 없는 코드: englishName으로 보임
  ],
  titleMax: 67, bodyMax: 5000, photoMax: 5, photoMaxBytes: 10 * 1024 * 1024, requestMaxBytes: 51 * 1024 * 1024, reopenDays: 7,
};
export const summary = { waiting: 2, open: 3, unread: 1 };

const row = { inquiryNo: "Q20261225-104233", type: "DELIVERY_STATUS", title: "Where is my order?", status: "RECEIVED", receivedAt: "2026-12-25T10:00:00", answeredAt: null as string | null, lastMessageAt: "2026-12-25T10:00:00", unread: false };
export const inquiryPage = {
  items: [
    { ...row, inquiryNo: "Q20261224-000001", title: "Answered one", status: "ANSWERED", answeredAt: "2026-12-25T09:00:00", unread: true },
    row,
    { ...row, inquiryNo: "Q20261223-000002", title: "In progress one", status: "IN_PROGRESS" },
    { ...row, inquiryNo: "Q20261222-000003", title: "Asked back", status: "WAITING_CUSTOMER", unread: true },
    { ...row, inquiryNo: "Q20261201-000004", title: "Closed one", status: "CLOSED" },
    { ...row, inquiryNo: "Q20261130-000005", title: "Withdrawn one", status: "WITHDRAWN" },
  ],
  nextCursor: null,
};
export const noInquiries = { items: [], nextCursor: null };

const msg = { messageId: 1, writer: "CUSTOMER", body: "It has been a week.\nWhen will it arrive?" as string | null, event: null as string | null, eventDetail: null as object | null, correctedMessageId: null as number | null, sentAt: "2026-12-25T10:00:00", photos: [] as { attachmentId: number; name: string | null; size: number; deleted: boolean }[] };
const one = {
  inquiryNo: row.inquiryNo, type: row.type, title: row.title, status: "RECEIVED", closeReason: null as string | null, receivedAt: row.receivedAt, answeredAt: null as string | null, closedAt: null as string | null,
  orderNo: "20261220-AB12CD" as string | null, orderItemNo: null as string | null, claimNo: null as string | null, styleNo: null as string | null, productName: null as string | null, parentInquiryNo: null as string | null,
  canReply: true, replyUntil: null as string | null, canWithdraw: true, messages: [msg],
};
const answer = { ...msg, messageId: 2, writer: "AGENT", body: "It arrives <b>tomorrow</b>.", sentAt: "2026-12-25T12:00:00" }; // 태그는 글자 그대로
export const inquiries = {
  received: { ...one, messages: [{ ...msg, photos: [{ attachmentId: 11, name: "box.jpg", size: 120000, deleted: false }, { attachmentId: 12, name: null, size: 90000, deleted: true }] }] },
  answered: { ...one, status: "ANSWERED", answeredAt: answer.sentAt, canWithdraw: false, replyUntil: "2099-01-01T12:00:00", messages: [msg, answer, { ...answer, messageId: 3, body: "Sorry, it arrives on Monday.", correctedMessageId: 2 }] },
  askedBack: { ...one, status: "WAITING_CUSTOMER", canWithdraw: false, messages: [msg, { ...answer, body: "Which item is missing?" }] },
  autoClosed: { ...one, status: "CLOSED", closeReason: "ANSWER_PERIOD_PASSED", closedAt: "2027-01-02T00:20:00", canReply: false, canWithdraw: false, messages: [msg, answer, { ...msg, messageId: 4, writer: "SYSTEM", body: null, event: "AUTO_CLOSED" }] },
  events: {
    ...one, orderNo: null,
    messages: [msg, ...["UNPAID_ORDER_DELETED", "SENSITIVE_FILE_DELETED", "NEW_EVENT"].map((event, i) => ({ ...msg, messageId: 5 + i, writer: "SYSTEM", body: null, event }))], // NEW_EVENT: 모르는 값은 그리지 않음
  },
  withdrawn: { ...one, status: "WITHDRAWN", canReply: false, canWithdraw: false },
};

const q = { questionId: 1, type: "SIZE", secret: false, question: "Is M right for 170cm?" as string | null, answer: null as string | null, answeredAt: null as string | null, nickname: "minji" as string | null, purchased: false, createdAt: "2026-12-20T10:00:00" };
export const questions = {
  items: [
    { ...q, answer: "Yes, M fits 168 to 175cm.", answeredAt: "2026-12-21T10:00:00", purchased: true },
    { ...q, questionId: 2, secret: true, question: null, nickname: null, answeredAt: "2026-12-21T11:00:00" }, // 비밀글: 답변이 달렸는지만
    { ...q, questionId: 3, nickname: null },
  ],
  nextCursor: null, totalCount: 3,
};
const my = { questionId: 1, styleNo: "MOCK001", productName: "Lambswool Crewneck", type: "SIZE", secret: false, question: "Is M right for 170cm?", answer: null as string | null, answeredAt: null as string | null, hiddenReason: null as string | null, rowVersion: 0, createdAt: q.createdAt };
export const myQuestions = {
  items: [my, { ...my, questionId: 2, secret: true, question: "Private one", answer: "Only you can see this.", answeredAt: "2026-12-21T11:00:00" }, { ...my, questionId: 4, question: "Hidden one", hiddenReason: "PERSONAL_INFO_EXPOSED" }],
  nextCursor: null,
};
/** 로그인 없이, Next 서버가 읽는다 (mock/server.mjs가 답해야 함). 묶음 CLAIM·MEMBER·ETC에는 글이 없다 */
export const faqs = [
  { faqId: 1, group: "DELIVERY", question: "How long does delivery take?", answer: "Usually 2 to 3 days.\nIslands take longer.", top: true },
  { faqId: 2, group: "DELIVERY", question: "Can I change my address?", answer: "Yes, before we start packing.", top: false },
  { faqId: 3, group: "PRODUCT", question: "How do I wash wool?", answer: "<b>By hand</b> in cold water.", top: false },
];

/** [HTTP 상태, 본문] */
export const errors = {
  photo: (reason: string, photoIndex: number) => [400, { code: "INQUIRY_PHOTO_INVALID", reason, photoIndex }] as const,
  busy: [503, { code: "INQUIRY_PHOTO_BUSY" }], notOpen: [503, { code: "INQUIRY_NOT_OPEN" }], tooLarge: [413, { code: "INQUIRY_REQUEST_TOO_LARGE" }],
  notFound: [404, { code: "INQUIRY_NOT_FOUND" }], closed: [409, { code: "INQUIRY_CLOSED" }], conflict: [409, { code: "INQUIRY_STATE_CONFLICT" }],
  restricted: [403, { code: "INQUIRY_RESTRICTED" }], leaving: [403, { code: "MEMBER_WITHDRAWAL_PENDING" }],
  answered: [409, { code: "QUESTION_ANSWERED" }], changed: [409, { code: "ROW_VERSION_CONFLICT" }], daily: [429, { code: "QUESTION_DAILY_LIMIT" }],
} as const;
