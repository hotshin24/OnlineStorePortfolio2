import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 관리자 고객센터 화면 (22번). 가짜 응답이라 여기서 통과해도 실제 연동이 된 것이 아니다. 권한, 상태, 동시 처리의 판단은 서버(18번) 시험의 몫이다.
// 서버가 아직 next에 없어 serverRules가 읽지 못하므로, 열람 사유와 행 버전은 이 가짜 응답이 스스로 확인한다.
const ALL = ["CLM_INQUIRY", "CLM_PRODUCT_QNA", "CLM_FAQ"].flatMap((m) => [`${m}:READ`, `${m}:WRITE`]).concat("MBR_MEMBER:READ", "ORD_ORDER:READ");
const READ = ALL.filter((x) => x.endsWith(":READ"));
const acts = (names: string[], over: Record<string, string> = {}) => names.map((action) => ({ action, allowed: !over[action], reason: over[action] ?? null, message: over[action] === "STATE" ? "지금 상태에서는 할 수 없습니다." : over[action] ? "이 처리를 할 권한이 없습니다." : null }));
const NAMES = ["ASSIGN", "ANSWER", "ASK_BACK", "MEMO", "CLOSE", "AUTO_CLOSE_HOLD", "HIDE_MESSAGE", "DELETE_FILE", "ABUSE_MARK", "ABUSE_UNMARK"];
const msg = (messageId: number, writer: string, body: string | null, o = {}) => ({ messageId, writer, body, event: null, eventDetail: null, correctedMessageId: null, sentAt: "2026-12-25T09:00:00", photos: [], memo: false, adminName: writer === "AGENT" ? "장고객" : null, customerReadAt: null, hiddenAt: null, hiddenReason: null, hideable: writer !== "SYSTEM", ...o });
const row = { inquiryId: 7, inquiryNo: "Q20261225-ABC234", kind: "GENERAL", type: "DELIVERY_SHORTAGE_DAMAGE", title: "소매가 뜯어져 왔어요", status: "IN_PROGRESS", receivedAt: "2026-12-25T09:00:00", dueAt: "2026-12-28T18:00:00", lastMessageAt: "2026-12-25T09:00:00", lastMessageWriter: "CUSTOMER", memberNo: "M0000000001", orderNo: "20261209-EC9BUU", assignedAdminName: null, autoCloseHeld: false, overdue: true };
const detail = {
  inquiryId: 7, rowVersion: 3, inquiryNo: row.inquiryNo, kind: "GENERAL", type: row.type, title: row.title, status: "IN_PROGRESS", receivedAt: row.receivedAt, orderNo: row.orderNo, orderItemNo: "1", styleNo: "MW26FWKN101", productName: "Cable Knit", memberNo: row.memberNo,
  requestChannel: "CUSTOMER_SCREEN", salesChannel: "PC", dueAt: row.dueAt, deliveryReport: [{ orderItemNo: "1", productName: "Cable Knit", sizeName: "M", kind: "DAMAGE", qty: 1 }],
  messages: [msg(1, "CUSTOMER", "소매가 뜯어져 왔어요.\n<b>사진</b> 보냅니다.", { photos: [{ attachmentId: 11, name: "a.jpg", size: 1000, deleted: false }, { attachmentId: 12, name: null, size: 900, deleted: true }] }), msg(2, "AGENT", "확인하겠습니다.", { customerReadAt: "2026-12-25T10:00:00" }), msg(3, "AGENT", "재고 확인 필요", { memo: true, hideable: false })],
  history: [{ beforeStatus: null, afterStatus: "RECEIVED", at: row.receivedAt, byType: "MEMBER" }], otherInquiries: [{ inquiryId: 5, inquiryNo: "Q20261220-ZZZ999", type: "RETURN", title: "반품 문의", status: "CLOSED", receivedAt: "2026-12-20T09:00:00" }], actions: acts(NAMES),
};
const question = { questionId: 21, styleNo: "MW26FWKN101", productName: "Cable Knit", type: "SIZE", secret: false, question: "M이면 어깨가 몇 cm인가요?", createdAt: "2026-12-25T08:00:00" };
const qDetail = { ...question, rowVersion: 1, memberNo: "M0000000002", colorName: "Navy", purchased: false, actions: acts(["ANSWER", "HIDE", "SHOW"], { SHOW: "STATE" }) };
const faq = { faqId: 31, rowVersion: 2, group: "DELIVERY", question: "배송은 얼마나 걸리나요?", answer: "출고 뒤 2~3일입니다.", use: true, sort: 10, top: true, viewCount: 1200, helpfulCount: 30, notHelpfulCount: 2, writtenByName: "장고객", editedByName: null, createdAt: "2026-12-20T09:00:00" };

type Sent = { method: string; path: string; body: Record<string, unknown> };
type Answer = (s: Sent, n: number) => { status?: number; body?: unknown } | "abort" | undefined;
async function setup(page: Page, perms = ALL, now: () => object = () => detail, answer: Answer = () => undefined, faqs: () => object[] = () => [faq]) {
  const sent: Sent[] = [], reads: string[] = [];
  await adminSession(page, perms);
  await page.addInitScript(() => sessionStorage.setItem("adminAccessReason", JSON.stringify({ code: "CUSTOMER_INQUIRY", desc: "" })));
  await page.route(/\/api\/admin\/(inquiries|inquiry-satisfaction|product-questions|faqs)/, async (r) => {
    const q = r.request(), url = new URL(q.url()), path = url.pathname.replace("/api/admin", ""), free = /counts|assignees|faqs|satisfaction/.test(path) || path === "/product-questions";
    if (!free && !(await q.headerValue("x-access-reason"))) return json(r, { code: "ACCESS_REASON_REQUIRED", detail: "사유 없음" }, 400);
    if (q.method() === "GET") {
      reads.push(path + url.search);
      if (path === "/inquiries/counts") return json(r, { unassigned: 3, mine: 5, overdue: 1, open: 12 });
      if (path === "/inquiry-satisfaction") return json(r, [{ month: "2026-12", closedCnt: 40, ratedCnt: 3, responsePercent: 7.5, averageScore: 4.3, smallSample: true }, { month: "2026-11", closedCnt: 0, ratedCnt: 0, responsePercent: null, averageScore: null, smallSample: true }]);
      if (path === "/inquiries/assignees") return json(r, [{ adminUserId: 1, name: "시험" }, { adminUserId: 9, name: "장고객" }]);
      if (path.includes("/attachments/")) return r.fulfill({ status: 200, contentType: "image/png", body: Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==", "base64") });
      return json(r, path === "/inquiries" ? { page: 1, size: 50, totalCnt: 1, items: [row] } : path === "/product-questions" ? { page: 1, size: 50, totalCnt: 1, items: [question] } : path === "/faqs" ? faqs() : path.startsWith("/product") ? (now() === detail ? qDetail : now()) : now());
    }
    const s = { method: q.method(), path: path + url.search, body: (q.postDataJSON() ?? {}) as Record<string, unknown> };
    sent.push(s);
    const a = answer(s, sent.length);
    if (a === "abort") return r.abort();
    if (a) return a.body === undefined ? r.fulfill({ status: a.status ?? 204 }) : json(r, a.body, a.status ?? 200);
    return json(r, now());
  });
  return { sent, reads };
}
const go = (page: Page, path: string) => page.goto(ADMIN + path);
const btn = (page: Page, name: string) => page.getByRole("button", { name, exact: true });
const dialog = (page: Page) => page.getByRole("dialog");
const pick = async (page: Page, name: string, option: string) => {
  await page.getByRole("combobox", { name, exact: true }).click();
  await page.getByRole("option", { name: option, exact: true }).click();
};
const answerBox = (page: Page) => page.getByRole("textbox", { name: "고객에게 보낼 글" });
const conflict = { status: 409, body: { code: "ROW_VERSION_CONFLICT", detail: "x" } };

test("목록: 처음에는 답할 문의만, 보기와 번호 찾기가 서버 조건으로 바뀐다", async ({ page }) => {
  const { reads } = await setup(page);
  await go(page, "/inquiries");
  const r = page.getByRole("row", { name: /Q20261225-ABC234/ });
  await expect(r).toContainText("지남");
  await expect(r).toContainText("미수령·훼손 신고");
  await page.getByRole("button", { name: /^담당 없음/ }).click();
  await expect(page).toHaveURL(/view=unassigned/);
  await page.getByRole("textbox", { name: "주문번호" }).fill("20261209-EC9BUU");
  await btn(page, "검색").click();
  await expect.poll(() => reads.filter((x) => x.startsWith("/inquiries?")).map((x) => x.split("?")[1])).toEqual(["openOnly=true", "openOnly=true&unassigned=true", "orderNo=20261209-EC9BUU&unassigned=true"]);
});

test("악성 표시: 고객의 글 하나와 까닭을 고르고, 창에 만족도를 보이지 않는다", async ({ page }) => {
  let d: object = { ...detail, status: "CLOSED", satisfaction: { score: 1, comment: "답이 늦었어요 <b>", submittedAt: "2026-12-25T11:00:00", until: null } };
  const { sent } = await setup(page, ALL, () => d, () => { d = { ...detail, abuse: { messageId: 1, reason: "INSULT", detail: null, markedByName: "시험", markedAt: "2026-12-25T12:00:00" } }; return undefined; });
  await go(page, "/inquiries/7");
  await expect(page.getByText("1점 (5점 가운데)")).toBeVisible();
  await expect(page.getByText("답이 늦었어요 <b>")).toBeVisible();
  await btn(page, "악성 표시").click();
  await expect(dialog(page)).not.toContainText("만족도");
  await expect(dialog(page).getByRole("radio")).toHaveCount(1);
  await dialog(page).getByRole("radio").check();
  await pick(page, "까닭 (필수)", "욕설·비방");
  await dialog(page).getByRole("button", { name: "표시", exact: true }).click();
  await expect(btn(page, "악성 표시 거두기")).toBeVisible();
  expect(sent).toEqual([{ method: "POST", path: "/inquiries/7/abuse", body: { messageId: 1, reason: "INSULT", detail: null, rowVersion: 3 } }]);
});

test("상담 만족도: 달마다 평균, 평가 건수, 응답률을 서버의 값으로, 표본이 적으면 따로 알린다", async ({ page }) => {
  await setup(page);
  await go(page, "/inquiry-satisfaction");
  const r = page.getByRole("row", { name: /2026-12/ });
  await expect(r).toContainText("4.3점");
  await expect(r).toContainText("평가가 적어");
  await expect(r).toContainText("7.5%");
  await expect(page.getByRole("row", { name: /2026-11/ })).toContainText("평가 없음");
  await expect(page.getByText(/장고객|상담원별/)).toHaveCount(0);
});

test("권한: 자주 묻는 질문만 볼 수 있으면 메뉴는 그 탭으로 열리고, 문의는 주소로도 열리지 않는다", async ({ page }) => {
  await setup(page, ["CLM_FAQ:READ"]);
  await go(page, "/faqs");
  await expect(page.getByRole("navigation", { name: "고객센터 화면" }).getByRole("link")).toHaveText(["자주 묻는 질문"]);
  await expect(btn(page, "새 질문")).toHaveCount(0);
  if (page.viewportSize()!.width < 1024) await page.getByRole("button", { name: "메뉴" }).first().click();   // 좁은 화면은 메뉴를 열어야 보인다
  await expect(page.getByRole("navigation", { name: "관리자 메뉴" }).getByRole("link", { name: "고객센터" })).toHaveAttribute("href", "/faqs");
  await go(page, "/inquiries");
  await expect(page.getByRole("region", { name: "문의 목록" })).toHaveCount(0);
});

test("상세: 고객 글은 글자 그대로, 사진은 눌러야 읽고, 볼 권한만 있으면 답변 칸이 없다", async ({ page }) => {
  const { reads } = await setup(page, READ, () => ({ ...detail, actions: acts(NAMES, Object.fromEntries(NAMES.map((n) => [n, "NO_PERMISSION"]))) }));
  await go(page, "/inquiries/7");
  await expect(page.getByText("<b>사진</b> 보냅니다.")).toBeVisible();
  await expect(page.getByText("내부 메모, 고객에게 보이지 않음")).toBeVisible();
  await expect(page.getByText("사진 2: 지운 파일")).toBeVisible();
  expect(reads.filter((x) => x.includes("attachments"))).toEqual([]);
  await btn(page, "사진 1 보기").click();
  await expect(dialog(page).getByRole("img", { name: "고객이 보낸 사진 1" })).toBeVisible();
  expect(reads.filter((x) => x.includes("attachments"))).toHaveLength(1);
  await page.keyboard.press("Escape");
  await expect(page.getByRole("form", { name: "답변 쓰기" })).toHaveCount(0);
  await expect(btn(page, "문의 끝내기")).toHaveCount(0);
});

test("답변: 쓰는 사이 고객의 새 글이 오면 글은 남고, 확인한 뒤에만 새 판으로 보낸다", async ({ page }) => {
  let now: object = detail;
  const { sent, reads } = await setup(page, ALL, () => now, (s, n) => {
    if (n === 1) {
      now = { ...detail, rowVersion: 4, messages: [...detail.messages, msg(4, "CUSTOMER", "교환도 되나요?")] };
      return conflict;
    }
    return { body: { ...detail, rowVersion: 5, status: "ANSWERED" } };
  });
  await go(page, "/inquiries/7");
  await answerBox(page).fill("교환해 드리겠습니다.");
  await btn(page, "답변 보내기").click();
  await expect(page.getByText("교환도 되나요?")).toBeVisible();
  await expect(page.getByText("그사이 이 문의가 바뀌었습니다.")).toBeVisible();
  await expect(answerBox(page)).toHaveValue("교환해 드리겠습니다.");
  await expect(btn(page, "답변 보내기")).toBeDisabled();
  await btn(page, "확인했습니다").click();
  const before = reads.filter((x) => x === "/inquiries/7").length;
  await btn(page, "답변 보내기").click();
  await expect(page.getByText("답변을 보냈습니다.")).toBeVisible();
  await expect(answerBox(page)).toHaveValue("");
  expect(sent.map((s) => s.body)).toEqual([3, 4].map((rowVersion) => ({ body: "교환해 드리겠습니다.", askBack: false, correctedMessageId: null, rowVersion })));
  expect(reads.filter((x) => x === "/inquiries/7").length, "처리 뒤에 상세를 또 읽지 않는다(접속 기록이 한 줄 더 남음)").toBe(before);
});

test("답변이 가는 사이 끝내기를 누르면: 답변이 끝나도 창과 거절 까닭이 남고, 다시 누르면 새 판으로 끝낸다", async ({ page }) => {
  let now: object = detail, release = () => {};
  const { sent } = await setup(page, ALL, () => now, (s) => (s.path.endsWith("/close") && s.body.rowVersion === 3 ? conflict : undefined));
  // 답변의 응답만 붙잡아 둔다
  await page.route(/\/inquiries\/7\/answer/, async (r) => { await new Promise<void>((x) => { release = x; }); now = { ...detail, rowVersion: 4 }; await json(r, now); });
  await go(page, "/inquiries/7");
  await answerBox(page).fill("교환해 드리겠습니다.");
  await btn(page, "답변 보내기").click();
  await btn(page, "문의 끝내기").click();
  await pick(page, "까닭 (필수)", "상담원 종료");
  await dialog(page).getByRole("button", { name: "끝내기", exact: true }).click();
  await expect(dialog(page).getByRole("alert")).toBeVisible();
  release();
  await expect(page.getByText("답변을 보냈습니다.")).toBeAttached();
  await expect(dialog(page).getByRole("alert")).toBeVisible();   // 고치기 전에는 여기서 창이 닫혀 끝낸 줄 알았다
  await dialog(page).getByRole("button", { name: "끝내기", exact: true }).click();
  await expect(dialog(page)).toHaveCount(0);
  expect(sent.filter((s) => s.path.endsWith("/close")).map((s) => s.body.rowVersion)).toEqual([3, 4]);
});

test("내부 메모: 고객에게 가는 주소로 보내지 않고, 단추 글이 다르다. 바로잡는 답변은 앞 글을 가리킨다", async ({ page }) => {
  const { sent } = await setup(page);
  await go(page, "/inquiries/7");
  await page.getByRole("radio", { name: /^내부 메모/ }).check();
  await expect(btn(page, "답변 보내기")).toHaveCount(0);
  await page.getByRole("textbox", { name: "메모", exact: true }).fill("공장에 확인함");
  await btn(page, "메모 남기기").click();
  await expect(page.getByText("메모를 남겼습니다.")).toBeVisible();
  await page.getByRole("radio", { name: "답변", exact: true }).check();
  await btn(page, "바로잡는 답변 쓰기").click();
  await answerBox(page).fill("날짜를 바로잡습니다.");
  await btn(page, "답변 보내기").click();
  await expect(page.getByText("답변을 보냈습니다.")).toBeVisible();
  expect(sent.map((s) => [s.path, s.body])).toEqual([["/inquiries/7/memos", { body: "공장에 확인함" }], ["/inquiries/7/answer", { body: "날짜를 바로잡습니다.", askBack: false, correctedMessageId: 2, rowVersion: 3 }]]);
});

test("끊김: 보내졌는지 모르면 위의 글을 보라고 알리고, 저절로 다시 보내지 않는다", async ({ page }) => {
  const { sent } = await setup(page, ALL, () => detail, () => "abort");
  await go(page, "/inquiries/7");
  await answerBox(page).fill("답변");
  await btn(page, "답변 보내기").click();
  await expect(page.getByText(/보내졌는지 위의 글에서 먼저 확인하세요/)).toBeVisible();
  expect(sent).toHaveLength(1);
});

test("끝난 문의: 서버가 막은 처리는 꺼지고 메모만 남길 수 있다", async ({ page }) => {
  const over = Object.fromEntries(["ASSIGN", "ANSWER", "ASK_BACK", "CLOSE", "AUTO_CLOSE_HOLD"].map((n) => [n, "STATE"]));
  await setup(page, ALL, () => ({ ...detail, status: "CLOSED", closedAt: "2026-12-26T09:00:00", closeReason: "AGENT_CLOSED", actions: acts(NAMES, over) }));
  await go(page, "/inquiries/7");
  await expect(btn(page, "문의 끝내기")).toBeDisabled();
  await expect(page.getByRole("radio", { name: "답변", exact: true })).toBeDisabled();
  await expect(btn(page, "메모 남기기")).toBeVisible();
});

test("처리 창: 담당, 종료, 자동 종료 보류, 숨기기, 서류 지우기가 정한 칸과 행 버전을 보낸다", async ({ page }) => {
  const { sent } = await setup(page);
  await go(page, "/inquiries/7");
  await btn(page, "담당 정하기").click();
  await pick(page, "담당 (필수)", "장고객");
  await btn(page, "담당으로 정하기").click();
  await btn(page, "문의 끝내기").click();
  await pick(page, "까닭 (필수)", "중복·스팸");
  await btn(page, "끝내기").click();
  await btn(page, "자동 종료 보류").click();
  await expect(btn(page, "보류")).toBeDisabled();
  await page.getByRole("textbox", { name: "까닭 (필수)" }).fill("환불을 다투는 중");
  await btn(page, "보류").click();
  await btn(page, "고객 화면에서 숨기기").last().click();
  await expect(dialog(page)).toContainText("이미 읽은 글입니다");
  await page.getByRole("textbox", { name: "까닭 (필수)" }).fill("다른 고객의 주문번호");
  await btn(page, "숨기기").click();
  await btn(page, "받지 않는 서류로 지우기").click();
  await expect(btn(page, "되돌릴 수 없게 지우기")).toBeDisabled();
  await page.getByRole("checkbox", { name: /되돌릴 수 없다는/ }).check();
  await btn(page, "되돌릴 수 없게 지우기").click();
  await expect(page.getByText("파일을 지웠습니다.")).toBeVisible();
  expect(sent).toEqual([
    { method: "POST", path: "/inquiries/7/assign", body: { adminUserId: 9, rowVersion: 3 } }, { method: "POST", path: "/inquiries/7/close", body: { reason: "DUPLICATE_SPAM", rowVersion: 3 } },
    { method: "POST", path: "/inquiries/7/auto-close-hold", body: { reason: "환불을 다투는 중", rowVersion: 3 } }, { method: "POST", path: "/inquiries/7/messages/2/hide", body: { reason: "다른 고객의 주문번호", rowVersion: 3 } },
    { method: "DELETE", path: "/inquiries/7/attachments/11?rowVersion=3", body: {} },
  ]);
});

test("금칙어: 문의는 걸린 말을 상담원에게 표시만 하고, 상품 Q&A의 답변은 막히면 쓴 글이 남는다", async ({ page }) => {
  const why = "쓸 수 없는 말이 있습니다: 멍텅구리. 이 말을 빼고 다시 저장해 주세요.";
  await setup(page, ALL, () => (page.url().includes("questions") ? qDetail : { ...detail, messages: [{ ...detail.messages[0], roughWords: ["멍텅구리"] }, ...detail.messages.slice(1).map((m) => ({ ...m, roughWords: [] }))] }), () => ({ body: { code: "BANNED_WORD_FOUND", detail: why, words: ["멍텅구리"] }, status: 400 }));
  await go(page, "/inquiries/7");
  await expect(page.getByText(/거친 말로 표시된 낱말: 멍텅구리/)).toHaveCount(1);
  await expect(page.getByRole("form", { name: "답변 쓰기" })).toBeVisible();   // 표시만 하고 처리는 막지 않는다
  await go(page, "/product-questions");
  await btn(page, "M이면 어깨가 몇 cm인가요?").click();
  await page.getByRole("textbox", { name: "답변" }).fill("멍텅구리 45cm");
  await btn(page, "답변 저장").click();
  await expect(page.getByText(why)).toBeVisible();
  await expect(page.getByRole("textbox", { name: "답변" })).toHaveValue("멍텅구리 45cm");
});

test("상품 Q&A: 답변 전부터 오래된 순으로, 공개 글에 개인정보를 쓰지 말라고 알리고, 남이 먼저 답했으면 확인을 받는다", async ({ page }) => {
  let now: object = qDetail;
  const { sent, reads } = await setup(page, ALL, () => now, (s, n) => (n === 1 ? ((now = { ...qDetail, rowVersion: 2, answer: "44cm입니다.", answeredAt: "2026-12-25T11:00:00", answeredByName: "이상담" }), conflict) : { body: { ...qDetail, rowVersion: 3, answer: "45cm입니다." } }));
  await go(page, "/product-questions");
  await btn(page, "M이면 어깨가 몇 cm인가요?").click();
  await expect(page.getByText("이 답변은 모든 고객에게 보입니다.")).toBeVisible();
  await page.getByRole("textbox", { name: "답변" }).fill("45cm입니다.");
  await btn(page, "답변 저장").click();
  await expect(page.getByText("44cm입니다.")).toBeVisible();
  await expect(btn(page, "답변 저장")).toBeDisabled();
  await btn(page, "확인했고, 내가 쓴 글로 저장하겠습니다").click();
  await btn(page, "답변 저장").click();
  await expect(page.getByText("답변을 저장했습니다.")).toBeVisible();
  expect(reads).toContain("/product-questions?state=WAITING");
  expect(sent.map((s) => [s.method, s.path, s.body.rowVersion])).toEqual([["PUT", "/product-questions/21/answer", 1], ["PUT", "/product-questions/21/answer", 2]]);
  await btn(page, "숨기기").click();
  await pick(page, "까닭 (필수)", "기타");
  await expect(dialog(page).getByRole("button", { name: "숨기기", exact: true })).toBeDisabled();
});

test("자주 묻는 질문: 새로 쓰고, 고칠 때 남이 먼저 고쳤으면 확인을 받고, 지운다", async ({ page }) => {
  let list = [faq];
  const { sent } = await setup(page, ALL, () => detail, (s, n) => {
    if (n === 1) return { status: 201, body: { faqId: 32 } };
    if (n === 2) return (list = [{ ...faq, rowVersion: 3, answer: "출고 뒤 1~2일입니다." }]), conflict;
    if (s.method === "PUT") list = [{ ...faq, rowVersion: 4, answer: "출고 뒤 2일입니다.", use: s.body.use as boolean }];
    return { status: 204 };
  }, () => list);
  await go(page, "/faqs");
  await btn(page, "새 질문").click();
  await pick(page, "분류 (필수)", "교환·반품");
  await page.getByRole("textbox", { name: "질문 (필수)" }).fill("반품은 어떻게 하나요?");
  await page.getByRole("textbox", { name: "답변 (필수)" }).fill("주문 상세에서 신청합니다.");
  await btn(page, "저장").click();
  await expect(page.getByText("저장했습니다. 고객 화면에 바로 보입니다.")).toBeVisible();
  await btn(page, faq.question).click();
  await page.getByRole("textbox", { name: "답변 (필수)" }).fill("출고 뒤 2일입니다.");
  await btn(page, "저장").click();
  await expect(page.getByText("출고 뒤 1~2일입니다.")).toBeVisible();
  await btn(page, "확인했고, 내가 쓴 값으로 저장하겠습니다").click();
  await page.getByRole("checkbox", { name: "고객에게 보임" }).uncheck();
  await btn(page, "저장").click();
  await expect(page.getByRole("status")).toContainText("고객에게는 보이지 않습니다.");
  await expect(page.getByText("다른 관리자가 먼저 고쳤습니다.")).toHaveCount(0);   // 내가 저장한 것이고, 고른 질문은 그대로다
  await btn(page, "삭제").click();
  await dialog(page).getByRole("button", { name: "삭제", exact: true }).click();
  await expect(page.getByText("질문을 지웠습니다.")).toBeVisible();
  expect(sent[0].body).toEqual({ group: "CLAIM", question: "반품은 어떻게 하나요?", answer: "주문 상세에서 신청합니다.", use: true, sort: 0, top: false, rowVersion: null });
  expect(sent.slice(1).map((s) => [s.method, s.path, s.body.rowVersion])).toEqual([["PUT", "/faqs/31", 2], ["PUT", "/faqs/31", 3], ["DELETE", "/faqs/31?rowVersion=4", undefined]]);
});

for (const [name, path, open] of [
  ["문의 목록", "/inquiries", null], ["문의 상세", "/inquiries/7", null], ["문의 끝내기 창", "/inquiries/7", "문의 끝내기"], ["상품 Q&A", "/product-questions?id=21", null], ["자주 묻는 질문", "/faqs?id=31", null], ["상담 만족도", "/inquiry-satisfaction", null], ["악성 표시 창", "/inquiries/7", "악성 표시"],
] as const) {
  test(`접근성과 폭: ${name}에 위반이 없고 쪽이 옆으로 넘치지 않는다`, async ({ page }, info) => {
    await setup(page);
    await go(page, path);
    if (open) await btn(page, open).click();
    await expect(page.getByText(path === "/inquiries" ? row.title : path.startsWith("/inquiries/") ? "확인하겠습니다." : path === "/inquiry-satisfaction" ? "4.3점" : path.startsWith("/faqs") ? "저장하면 고객 화면에 바로 보입니다." : "이 답변은 모든 고객에게 보입니다.")).toBeVisible();
    await page.evaluate(() => document.fonts.ready);   // 글꼴이 실린 뒤에 잰다. 공용 머리줄이 390px을 꽉 채워 대신 쓰는 글꼴이면 2px 넘친다 (6번에 알림)
    expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
    expect((await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"]).analyze()).violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.target).join(" ")}`)).toEqual([]);
    await page.screenshot({ path: info.outputPath("shot.png"), fullPage: !open });
  });
}
