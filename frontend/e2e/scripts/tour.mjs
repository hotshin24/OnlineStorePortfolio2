// 사이트 한 바퀴: 고객·관리자 화면을 PC와 모바일로 차례로 열어 사진을 찍고, 넘침·콘솔 오류·실패한 요청·오류 쪽을 표로 적는다.
// 누르는 것은 로그인, 장바구니 담기(브라우저에만 남음), 상세 링크뿐이다. 주문·결제·저장·처리 단추는 누르지 않는다.
// 다만 로그인 기록, 관리자 접속 기록(열람 사유 "시스템 운영")은 그 서버의 DB에 남는다. 함께 쓰는 서버에서는 주인에게 먼저 묻는다.
// 사용: TOUR_CUSTOMER=<고객 주소> TOUR_ADMIN=<관리자 주소> node scripts/tour.mjs <결과 폴더> [customer|admin]
// 주소는 꼭 준다: 정해 둔 주소가 있으면 함께 쓰는 사이트에 기록을 남기기 쉽다. TOUR_MEMBER(이메일:비밀번호), TOUR_ADMIN_LOGIN은 데모 계정이 처음 값
import { mkdirSync, writeFileSync } from "node:fs";
import { chromium } from "playwright";

const O = process.argv[2], ONLY = process.argv[3];
if (!O) throw new Error("결과 폴더가 필요합니다");
const C = process.env.TOUR_CUSTOMER, A = process.env.TOUR_ADMIN;
if ((ONLY !== "admin" && !C) || (ONLY !== "customer" && !A)) throw new Error("TOUR_CUSTOMER와 TOUR_ADMIN에 볼 사이트의 주소를 주세요");
const cut = (s) => [s.slice(0, s.indexOf(":")), s.slice(s.indexOf(":") + 1)];
const [mId, mPw] = cut(process.env.TOUR_MEMBER ?? "demo@monowave.test:Demo1234!"), [aId, aPw] = cut(process.env.TOUR_ADMIN_LOGIN ?? "admin.root:Admin1234!");
const SIZES = [["pc", { width: 1280, height: 800 }], ["mobile", { width: 390, height: 844 }], ...(process.env.TOUR_TABLET ? [["tablet", { width: 768, height: 1024 }]] : [])];
const rows = [], wait = (ms) => new Promise((r) => setTimeout(r, ms));
mkdirSync(O, { recursive: true });
const b = await chromium.launch();

/** 쪽 하나: 열고, 다 그려지면 찍고, 본 것을 적는다. expect는 이 쪽에서 나와도 되는 응답 코드 */
async function visit(page, size, no, name, url, { expect = [], before } = {}) {
  const errors = [], bad = [];
  const onConsole = (m) => m.type() === "error" && !/Failed to load resource/.test(m.text()) && errors.push(m.text().slice(0, 120));
  const onPage = (e) => errors.push(String(e.message).slice(0, 120));
  const onRes = (r) => r.status() >= 400 && !expect.includes(r.status()) && bad.push(`${r.status()} ${new URL(r.url()).pathname}`);
  page.on("console", onConsole); page.on("pageerror", onPage); page.on("response", onRes);
  let note = "", h1 = "", over = 0;
  try {
    await page.goto(url, { waitUntil: "domcontentloaded", timeout: 30_000 });
    await page.waitForLoadState("networkidle", { timeout: 3_000 }).catch(() => {});   // 로그인 확인 401의 본문을 읽지 않아 "끝나지 않은 요청"으로 남는다. 결함이 아니다
    if (before) await before(page);
    await page.getByText(/^(불러오는 중…|Loading…)$/).first().waitFor({ state: "hidden", timeout: 15_000 }).catch(() => (note = "15초 뒤에도 불러오는 중"));
    await wait(500);
    h1 = (await page.locator("h1").allInnerTexts()).join(" / ").replace(/\s+/g, " ").slice(0, 60);
    over = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
    await page.screenshot({ path: `${O}/${no}_${size}.png`, fullPage: true });
  } catch (e) { note = `열지 못함: ${String(e.message).split("\n")[0].slice(0, 120)}`; }
  page.off("console", onConsole); page.off("pageerror", onPage); page.off("response", onRes);
  const ok = !note && !errors.length && !bad.length && over <= 0;
  rows.push({ no, name, size, url: url.replace(/^https?:\/\/[^/]+/, "") || "/", h1, ok, 넘침: over, 실패한요청: [...new Set(bad)], 콘솔오류: [...new Set(errors)], note });
  console.log(ok ? "O" : "X", no, size, name, "|", h1, over > 0 ? `넘침 ${over}px` : "", [...new Set(bad)].join(", "), [...new Set(errors)].join(" / "), note);
}
/** 지금 쪽의 표에서 그 경로의 첫 상세 주소 */
const firstLink = (page, prefix) => page.locator(`main a[href^="${prefix}"]`).evaluateAll((a, p) => a.map((x) => x.getAttribute("href")).find((h) => /^[^/?#]*\d/.test(h.slice(p.length))), prefix).catch(() => undefined);
const miss = (no, size, name) => (rows.push({ no, name, size, url: "-", h1: "", ok: false, 넘침: 0, 실패한요청: [], 콘솔오류: [], note: "자료가 없어 못 봄" }), console.log("-", no, size, name, "자료가 없어 못 봄"));

if (ONLY !== "admin") {
  let state;
  for (const [size, viewport] of SIZES) {
    const opt = { viewport, locale: "en-US", timezoneId: "Asia/Seoul" };
    const out = await b.newContext(opt), p = await out.newPage();   // 로그인 전. 재발급 401은 로그인하지 않았다는 뜻
    const no = { expect: [401, 400] };   // 400은 본인인증 전에 연 가입 쪽(signup/identity)
    const cards = await (await out.request.get(`${C}/api/products?size=20`, { headers: { "X-Sales-Channel": "PC" } })).json();
    const styleNo = cards.items[0].styleNo;
    for (const [n, name, u] of [["C01", "메인", "/"], ["C02", "상품 목록 전체", "/category"], ["C03", "아우터 여성", "/category/OUTER?gender=FEMALE"], ["C04", "상품 상세", `/products/${styleNo}`], ["C05", "빈 장바구니", "/bag"],
      ["C06", "로그인", "/login"], ["C07", "가입", "/join"], ["C08", "계정 찾기", "/find-account"], ["C09", "비밀번호 재설정(주소에 토큰 없음)", "/reset-password"], ["C10", "주문 조회", "/track-order"],
      ["C11", "고객 안내", "/customer-service"], ["C12", "배송·반품 안내", "/shipping-returns"], ["C13", "이용약관", "/terms"], ["C14", "개인정보 처리방침", "/privacy"]]) await visit(p, size, n, name, C + u, no);
    await visit(p, size, "C15", "없는 상품", `${C}/products/NOPE`, { expect: [401, 404] });
    await out.close();

    const x = await b.newContext({ ...opt, storageState: state }), q = await x.newPage();
    if (!state) {
      await q.goto(`${C}/login`);
      await q.waitForLoadState("networkidle").catch(() => {});
      await q.getByLabel("Email address*").fill(mId);
      await q.getByLabel("Password*").fill(mPw);
      await q.locator("main").getByRole("button", { name: "Sign in", exact: true }).click();
      await q.waitForURL((u) => !u.pathname.startsWith("/login"), { timeout: 15_000 });
    }
    for (const [n, name, u] of [["C16", "내 정보", "/account"], ["C17", "내 정보 고치기", "/account/edit"], ["C18", "주소록", "/account/addresses"], ["C19", "주문 목록", "/account/orders?months=12"]]) await visit(q, size, n, name, C + u);
    const order = await firstLink(q, "/account/orders/");
    if (order) await visit(q, size, "C20", "주문 상세", C + order); else miss("C20", size, "주문 상세");
    if (order) await visit(q, size, "C21", "반품 신청", `${C}${order.split("?")[0]}/return`, { expect: [409] }); else miss("C21", size, "반품 신청");
    await visit(q, size, "C22", "탈퇴", `${C}/account/delete`);
    const sku = cards.items.flatMap((i) => i.colors ?? []).flatMap((c) => c.sizes ?? []).find((s) => s.purchasable);
    if (sku) {
      await q.evaluate((id) => localStorage.setItem("monowave.bag", JSON.stringify([{ skuId: id, qty: 1, addedAt: Date.now() }])), sku.skuId);
      await visit(q, size, "C23", "담긴 장바구니", `${C}/bag`);
      await visit(q, size, "C24", "체크아웃 (주문하지 않음)", `${C}/checkout`);
    } else miss("C23", size, "담긴 장바구니·체크아웃");
    state = await x.storageState();
    await x.close();
  }
}

if (ONLY !== "customer") {
  const x0 = await b.newContext({ locale: "ko-KR", timezoneId: "Asia/Seoul" }), r0 = x0.request;
  const need = async (r, what) => { if (!r.ok()) throw new Error(`${what} ${r.status()} ${(await r.text()).slice(0, 120)}`); return r; };
  await need(await r0.post(`${A}/api/admin/auth/login`, { data: { loginId: aId, password: aPw } }), "관리자 로그인");
  let code;
  for (let i = 0; i < 20 && !code; i++) { const c = await r0.get(`${A}/api/admin/auth/mfa/demo-code`); code = c.ok() ? Object.values(await c.json()).find((v) => /^\d{6}$/.test(String(v))) : undefined; if (!code) await wait(1000); }
  const csrf = decodeURIComponent((await x0.cookies()).find((c) => c.name === "SHOP_ADMIN_CSRF")?.value ?? "");
  await need(await r0.post(`${A}/api/admin/auth/mfa`, { data: { code: String(code) }, headers: { "X-CSRF-Token": csrf } }), "2차 인증");
  const state = await x0.storageState();
  // [번호, 이름, 주소, 첫 줄에서 열 상세의 앞머리]
  const PAGES = [["A01", "홈", "/"], ["A02", "홈 메뉴 탭", "/?tab=menu"],
    ...[["products", "상품"], ["members", "회원"], ["orders", "주문"], ["inventory", "재고·물류"], ["stats", "통계"], ["analytics", "애널리틱스"], ["notifications", "메시지"], ["security", "관리자·보안"]].map(([p, n], i) => [`A${String(3 + i).padStart(2, "0")}`, `${n} 대시보드`, `/dashboards/${p}`]),
    ["A11", "상품", "/products/styles", "/products/styles/"], ["A12", "가격 변경", "/products/price-changes", "/products/price-changes/"], ["A13", "가격 요청 만들기", "/products/price-changes/new"], ["A14", "가격 엑셀", "/products/price-changes/upload"],
    ["A15", "브랜드", "/products/masters/brands"], ["A16", "시즌", "/products/masters/seasons"], ["A17", "관리 분류", "/products/masters/categories"], ["A18", "컬러", "/products/masters/colors"],
    ["A21", "회원", "/members", "/members/"], ["A22", "수동 등급", "/members/manual-grades"], ["A23", "주문", "/orders", "/orders/"], ["A24", "공급 기한", "/orders/supply-deadlines"], ["A25", "반품", "/returns"],
    ["A26", "결제", "/payments", "/payments/"], ["A27", "환불 요청", "/refund-requests", "/refund-requests/"], ["A28", "예외 처리함", "/payment-exceptions"], ["A29", "웹훅 검토", "/payment-webhooks"], ["A30", "PG 라우팅", "/pg-settings"], ["A31", "카드사 계약", "/pg-settings/card-contracts"], ["A32", "코드 대응", "/pg-settings/code-mappings"],
    ["A41", "재고", "/stocks", "/stocks/"], ["A42", "재고 예외", "/stock-exceptions", "/stock-exceptions/"], ["A43", "창고 이동", "/stock-transfers", "/stock-transfers/"], ["A44", "세트 풀기·되묶기", "/set-conversions"], ["A45", "대사 실행", "/stock-recon-runs"], ["A46", "기초 재고", "/opening-stocks"], ["A47", "기초 재고 입력", "/opening-stocks/new"], ["A48", "재고 등급 기준", "/stocks/grade-standards"],
    ["A49", "출고", "/shipments", "/shipments/"], ["A50", "비주문 출고 만들기", "/shipments/non-order/new"], ["A51", "창고", "/warehouses", "/warehouses/"],
    ["A61", "매출 통계", "/stats/sales"], ["A62", "상품 통계", "/stats/products"], ["A63", "회원 통계", "/stats/members"], ["A64", "유입 경로", "/stats/members/attribution"],
    ["A71", "알림 발송", "/notifications"], ["A72", "알림 템플릿", "/notifications/templates"], ["A73", "배치 작업", "/batches"], ["A74", "실행 이력", "/batches/runs", "/batches/runs/"], ["A75", "공통코드", "/codes"], ["A76", "영업일 달력", "/business-calendar"], ["A77", "외부 업체", "/vendors"],
    ["A81", "관리자 계정", "/admin-users", "/admin-users/"], ["A82", "역할·권한", "/admin-roles"], ["A83", "정기 점검", "/admin-roles/review"], ["A84", "접속 기록", "/pii-access-logs"], ["A85", "접속 기록 점검", "/pii-access-logs/review"], ["A86", "파기 확인", "/pii-access-logs/purge-review"], ["A87", "작업 로그", "/action-logs"], ["A88", "변경 로그", "/action-logs/data-changes"], ["A89", "유출 대응", "/pii-breaches", "/pii-breaches/"],
    ["A91", "관제센터", "/ops-center"], ["A92", "AI 관제", "/ops-center/ai"], ["A93", "시스템 관제", "/ops-center/system"], ["A94", "무결성 관제", "/ops-center/integrity"], ["A95", "AI 사용량", "/ai/usage"], ["A96", "가상 고객 시험", "/ai/test-runs", "/ai/test-runs/"], ["A97", "설계 문서 도우미", "/ai/docs"]];
  for (const [size, viewport] of SIZES) {
    const x = await b.newContext({ viewport, storageState: state, locale: "ko-KR", timezoneId: "Asia/Seoul" }), p = await x.newPage();
    await p.addInitScript(() => sessionStorage.setItem("adminAccessReason", JSON.stringify({ code: "SYSTEM_OPERATION", desc: "" })));
    for (const [no, name, u, prefix] of PAGES) {
      await visit(p, size, no, name, A + u);
      if (!prefix) continue;
      const href = await firstLink(p, prefix);
      if (href) await visit(p, size, `${no}d`, `${name} 상세`, A + href); else miss(`${no}d`, size, `${name} 상세`);
    }
    await x.close();
  }
}
await b.close();

const bad = rows.filter((r) => !r.ok);
writeFileSync(`${O}/result.json`, JSON.stringify(rows, null, 1));
writeFileSync(`${O}/result.md`, [`# 한 바퀴 결과 ${new Date().toLocaleString("ko-KR", { timeZone: "Asia/Seoul" })}`, "", `본 화면 ${rows.length}, 살펴볼 것 ${bad.length}`, "", "| 번호 | 화면 | 크기 | 주소 | 살펴볼 것 |", "|---|---|---|---|---|",
  ...bad.map((r) => `| ${r.no} | ${r.name} | ${r.size} | \`${r.url}\` | ${[r.넘침 > 0 && `가로 넘침 ${r.넘침}px`, ...r.실패한요청, ...r.콘솔오류, r.note].filter(Boolean).join("<br>").replace(/\|/g, "\\|")} |`), ""].join("\n"));
console.log(`본 화면 ${rows.length}, 살펴볼 것 ${bad.length}: ${O}/result.md`);
