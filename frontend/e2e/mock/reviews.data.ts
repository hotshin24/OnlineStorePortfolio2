// 상품평 화면의 가짜 응답 자료 (21번). 실제 서버의 답이 아니라 18번 서버 코드(ReviewQueryService의 응답, fea3f0321)의 모양이다.
// 서버는 없는 값을 빼지 않고 null로 보내므로 여기도 null로 적는다. 여기로 통과한 시험은 실제 연동이 아니다.

export const summary = {
  reviewCount: 13, averageRating: 4.6,
  sizeSmall: 1, sizeTrueToSize: 9, sizeLarge: 2, // 답 12 + 사이즈를 묻지 않은 것 1
  updatedAt: "2026-12-25T09:50:00",
};
export const emptySummary = { reviewCount: 0, averageRating: null, sizeSmall: 0, sizeTrueToSize: 0, sizeLarge: 0, updatedAt: "2026-12-25T09:50:00" };

const row = {
  reviewId: 9001, notice: null as string | null, writerName: "minji" as string | null, writerWithdrawn: false, rating: 5, sizeFeedback: "TRUE_TO_SIZE", detailRatings: { THICKNESS: "THICK" }, colorName: "Black", sizeName: "M", gradeName: "Silver",
  body: "Fits well on the shoulders and keeps me warm.", edited: false, photos: [] as { mediaId: number; width: number; height: number }[],
  helpfulCount: 12, sellerReply: null, compensationText: null as string | null, previousGeneration: false, createdAt: "2026-12-20T14:05:00",
};

/** 첫 쪽 10개. 요약 13개와 목록 12개가 다른 것은 정상이다 (신고 누적 숨김은 별점에는 남고 목록에서는 빠짐, PM-133 A) */
export const page1 = {
  totalCount: 12, nextCursor: "c2",
  items: [
    { ...row, photos: [{ mediaId: 501, width: 1500, height: 2000 }, { mediaId: 502, width: 2000, height: 1500 }] },
    { ...row, reviewId: 9002, writerName: null, rating: 4, sizeFeedback: "LARGE", edited: true, helpfulCount: 0 }, // 별명 없음: 보일 이름은 IM-1355의 답 뒤
    { ...(Object.fromEntries(Object.keys(row).map((k) => [k, null])) as unknown as typeof row), reviewId: 9003, notice: "TEMPORARY_MEASURE" }, // 권리침해 임시조치: 글과 작성자가 응답에 없음
    { ...row, reviewId: 9004, body: "아주 긴 글입니다. ".repeat(90).trim() }, // 1,000자 가까이, 한국어 그대로
    { ...row, reviewId: 9005, previousGeneration: true },
    { ...row, reviewId: 9006, sizeFeedback: null, sizeName: "FREE" }, // 사이즈를 묻지 않는 상품
    { ...row, reviewId: 9007, compensationText: "임직원 구매 후기" },
    { ...row, reviewId: 9008, rating: 1, body: "<b>not bold</b> <script>alert(1)</script>" }, // 글자 그대로 보여야 함
    { ...row, reviewId: 9009 },
    { ...row, reviewId: 9010, writerName: null, writerWithdrawn: true }, // 탈퇴한 회원
  ],
};
export const page2 = { totalCount: null, nextCursor: null, items: [{ ...row, reviewId: 9011 }, { ...row, reviewId: 9012 }] }; // totalCount는 첫 쪽에만
export const noMatch = { totalCount: 0, nextCursor: null, items: [] };

/** 로그인했을 때만 따로 읽음. 9009는 내 리뷰라 도움돼요와 신고가 없다 */
export const reactions = [
    { reviewId: 9001, mine: false, helpfulByMe: true, reportedByMe: false },
    { reviewId: 9002, mine: false, helpfulByMe: false, reportedByMe: true },
    { reviewId: 9009, mine: true, helpfulByMe: false, reportedByMe: false },
];

const limits = {
  bodyMin: 10, bodyMax: 1000, photoMax: 5, photoMaxBytes: 10 * 1024 * 1024, // PM-415, PM-423의 추천값. 답 전
  requestMaxBytes: 51 * 1024 * 1024, photoTypes: ["image/jpeg", "image/png"],
};
export const writable = {
  nextCursor: null, totalCount: 2, written: null, limits,
  items: [
    { orderNo: "20261201-AB12CD", orderItemNo: "20261201-AB12CD-01", productName: "Wool Coat", colorName: "Black", sizeName: "M", imageUrl: null, deliveredAt: "2026-12-01T10:00:00", writableUntil: "2027-03-01T23:59:59", sizeFeedbackRequired: true, detailRatingItems: ["THICKNESS", "WEIGHT_FEEL"] },
    { orderNo: "20261201-AB12CD", orderItemNo: "20261201-AB12CD-02", productName: "Loafer Bag", colorName: "Tan", sizeName: "FREE", imageUrl: null, writableUntil: "2027-03-01T23:59:59", sizeFeedbackRequired: false, detailRatingItems: [] },
  ],
};

const mine = {
  reviewId: 9009, rowVersion: 3, orderNo: "20261110-EF34GH", orderItemNo: "20261110-EF34GH-01", styleNo: "MOCK001", productName: "Wool Coat",
  colorName: "Black", sizeName: "M", rating: 4, sizeFeedback: "TRUE_TO_SIZE", body: "Warm enough for December.",
  photos: [] as { mediaId: number; width: number; height: number; status: string; inspection: string; hiddenReason: string | null; marketingUse: boolean; objection: object | null }[],
  status: "PUBLISHED", hiddenReason: null as string | null,
  objection: null as { allowed: boolean; at: string | null; result: string | null; resultReason: string | null } | null, // 숨긴 것에만 있음
  limits, sizeFeedbackRequired: true, detailRatingItems: ["THICKNESS"], detailRatings: { THICKNESS: "MEDIUM" } as Record<string, string>,
  sellerReply: null, editable: true, editableUntil: "2027-02-10T23:59:59", createdAt: "2026-12-01T10:00:00", editedAt: null as string | null,
};
const photo = { mediaId: 601, width: 1500, height: 2000, status: "PUBLISHED", inspection: "PASSED", hiddenReason: null as string | null, marketingUse: false, objection: null as object | null };
const closed = { allowed: false, at: null, result: null, resultReason: null };
const hidden = { ...mine, status: "HIDDEN", editable: false, objection: closed };

/** 문서의 "상태마다 보이는 것" 표와 한 줄씩 짝이다 */
export const myReviews = {
  published: { ...mine, photos: [photo, { ...photo, mediaId: 602, marketingUse: true }] },
  periodEnded: { ...mine, editable: false, editableUntil: "2026-12-10T23:59:59" },
  photoNotReady: { ...mine, photos: [{ ...photo, inspection: "PENDING" }] }, // PM-418이 A면 저장하는 요청 안에서 검사가 끝나 나오지 않음. 와도 "Not visible"만 보임
  photoBlocked: { ...mine, photos: [{ ...photo, inspection: "BLOCKED" }] },
  photoHidden: { ...mine, photos: [{ ...photo, status: "HIDDEN", hiddenReason: "COPYRIGHT_PORTRAIT", objection: { allowed: true, at: null, result: null, resultReason: null } }, { ...photo, mediaId: 602 }] },
  hiddenByReports: { ...hidden, hiddenReason: "REPORT_ACCUMULATED", objection: { ...closed, allowed: true } },
  savedButHidden: { ...hidden, hiddenReason: "PERSONAL_INFO_EXPOSED", objection: { ...closed, allowed: true } }, // 쓰기·고치기의 201 답으로도 옴 (PM-116 A)
  objectionPending: { ...hidden, hiddenReason: "ABUSIVE", objection: { allowed: false, at: "2026-12-22T09:00:00", result: null, resultReason: null } },
  objectionAccepted: { ...mine, objection: { allowed: false, at: "2026-12-22T09:00:00", result: "ACCEPTED", resultReason: null } }, // 지금 서버는 다시 보인 글에 이의를 주지 않는다(null). 오면 보이는지만 본다
  objectionRejected: { ...hidden, hiddenReason: "ABUSIVE", objection: { allowed: false, at: "2026-12-22T09:00:00", result: "REJECTED", resultReason: "It contains abusive language." } },
  returned: { ...hidden, hiddenReason: "ORDER_RETURNED" },
  deliveryReverted: { ...hidden, hiddenReason: "DELIVERY_REVERTED" }, // PM-427 A
  unknownReason: { ...hidden, hiddenReason: "SOMETHING_NEW" }, // 모르는 사유가 와도 화면이 깨지지 않아야 함
  deletedByAdmin: { ...hidden, status: "DELETED_BY_ADMIN", hiddenReason: "ADVERTISEMENT" },
};

/** 오류 답: [HTTP 상태, 본문] */
export const errors = {
  alreadyWritten: [409, { code: "REVIEW_ALREADY_WRITTEN", reviewId: 9009 }],
  periodEnded: [409, { code: "REVIEW_PERIOD_ENDED" }],
  notWritable: [409, { code: "REVIEW_NOT_WRITABLE", reason: "NO_REMAINING_QTY" }],
  notDelivered: [409, { code: "REVIEW_NOT_WRITABLE", reason: "NOT_DELIVERED" }],
  blockedWord: [400, { code: "REVIEW_BLOCKED_WORD", word: "badword" }], // PM-419 답 전이라 처음에는 나오지 않을 수 있음
  photoType: [400, { code: "REVIEW_PHOTO_INVALID", photoIndex: 1, reason: "TYPE" }],
  photoBusy: [503, { code: "REVIEW_PHOTO_BUSY" }],
  photoTooLarge: [400, { code: "REVIEW_PHOTO_INVALID", photoIndex: 0, reason: "TOO_LARGE" }],
  requestTooLarge: [413, { code: "REVIEW_REQUEST_TOO_LARGE" }],
  changed: [409, { code: "ROW_VERSION_CONFLICT" }],
  alreadyReported: [409, { code: "REVIEW_ALREADY_REPORTED" }],
  objectionNotAllowed: [409, { code: "REVIEW_OBJECTION_NOT_ALLOWED" }],
  notFound: [404, { code: "REVIEW_NOT_FOUND" }],
  tooMany: [429, {}],
  server: [500, {}],
} as const;
