// 시연 정답(SQL)과 AI 도구가 부를 기존 API의 값이 같은지 (격리 DB shop-vc). 다르면 정답이나 도구 중 하나가 틀린 것이다
import path from "node:path"; import { execFileSync } from "node:child_process"; import { admin, Session } from "./api.mjs"; const H = import.meta.dirname, D = process.env.VC_DATA || path.join(process.env.HOME, "OnlineStorePortfolio2-data/2026-12-24_ai_scenarios/vc"); const PLAN = process.argv[2] === "--plan"; if (!PLAN) execFileSync("bash", [path.join(H, "guard.sh")]);
const SQL = JSON.parse(execFileSync("python3", ["-c", "import sys,json;sys.path.insert(0,sys.argv[1]);from cases import CASES;print(json.dumps({f\"{c['ag']}-{c['no']}\":c['sql'] for c in CASES if isinstance(c['sql'],str)}))", H], { encoding: "utf8" }));
const q = (k) => { const o = execFileSync("docker", ["exec", "-i", "-e", "MYSQL_PWD=e2e-root", "shop-vc", "mysql", "-uroot", "-B", "--default-character-set=utf8mb4", "--init-command=SET SESSION transaction_read_only=1", "shop"], { input: SQL[k] + ";", encoding: "utf8" }).trimEnd().split("\n").map((l) => l.split("\t")); const h = o.shift(); return o.map((r) => Object.fromEntries(h.map((x, i) => [x, r[i]]))); };
const a = PLAN ? null : await admin(path.join(D, "out/admin.json")), c = new Session(), R = { "X-Access-Reason": "SYSTEM_OPERATION" }, g = (p) => a.call("GET", p, undefined, R), day = (n) => new Date(Date.now() + 9 * 36e5 - n * 864e5).toISOString().slice(0, 10), n = Number; let bad = 0;
const same = (k, x, y) => { const s = (v) => JSON.stringify([...v].map(String).sort()), ok = s(x) === s(y); if (!ok) bad++; console.log(ok ? "같음" : "다름", k, x.length + "개", ok ? "" : `정답 ${s(x).slice(0, 260)} | API ${s(y).slice(0, 260)}`); };
const guard = async (k, f) => { try { await f(); } catch (e) { bad++; console.log("실패", k, String(e.message).slice(0, 160)); } };
const T = {
  "4-1": async (k) => { const s = await g("/api/admin/orders/supply-deadlines?size=100"); same(k, q(k).map((r) => [r.ORDER_NO, r.STYLE_NM, r.SUPPLY_ACTION_DUE_DT, r.REMAIN_QTY]), s.items.filter((x) => x.timing !== "UPCOMING" && x.supplyActionDueDt <= s.baseDt).map((x) => [x.orderNo, x.styleNm, x.supplyActionDueDt, x.remainingQty])); },
  "4-3": async (k) => { const s = await g("/api/admin/payment-exceptions"), t = await g("/api/admin/home/todo"); same(k, q(k).map((r) => [r.NO, r.REASON]), [...s.payments.map((x) => [x.PAYMENT_NO, x.MANUAL_CHECK_REASON_CD]), ...s.cancels.map((x) => [x.CANCEL_NO, x.MANUAL_CHECK_REASON_CD ?? x.REFUND_MANUAL_CHECK_REASON_CD])]); same(k + " 홈 합계", [q(k).length], [t.counts.PAYMENT_EXCEPTION]); },
  "4-7": async (k) => same(k, [q(k)[0].REFUND_DUE_CNT], [(await g("/api/admin/home/todo")).counts.REFUND_DUE]),
  "4-8": async (k) => same(k, q(k).map((r) => r.AVAILABLE), await Promise.all([1, 2].map(async (w) => (await g(`/api/admin/stocks?warehouseId=${w}&size=1`)).totals.AVAILABLE_QTY))),
  "19-2": async (k) => same(k, q(k).map((r) => r.STOCK_EXCEPTION_ID), (await g("/api/admin/stock-exceptions?status=CHECKING")).map((x) => x.stockExceptionId)),
  "10-1": async (k) => { const m = {}; for (const x of await g(`/api/admin/stats/sales?from=${day(7)}&to=${day(1)}`)) { m[x.salesDt] ??= [0, 0]; m[x.salesDt][0] += x.paidOrderCnt; m[x.salesDt][1] += x.netSalesAmt; } same(k, q(k).map((r) => [r.SALES_DT, n(r.ORDERS), n(r.NET_SALES)]), Object.entries(m).map(([d, v]) => [d, ...v])); },
  "10-2": async (k) => { const m = {}; for (const x of await g(`/api/admin/stats/sales?from=${day(30)}&to=${day(1)}`)) { m[x.salesChannelCd] ??= 0; m[x.salesChannelCd] += x.netSalesAmt; } same(k, q(k).map((r) => [r.SALES_CHANNEL_CD, n(r.NET_SALES)]), Object.entries(m)); },
  "10-3": async (k) => same(k, q(k).map((r) => [r.SOURCE, r.JOINS]), (await g("/api/admin/stats/members/attribution?from=2026-09-01&to=2026-11-30&basis=JOIN&groupBy=SOURCE")).map((x) => [x.sourceNm, x.joinCnt])),
  "13-1": async (k) => same(k, q(k).map((r) => [r.PRICE_CHANGE_REQUEST_NO, n(r.MAX_REQUESTED_DISCOUNT_RT), n(r.OVER_LIMIT_STYLE_CNT)]), (await g("/api/admin/price-change-requests?size=100")).items.filter((x) => x.approvalStatusCd === "PENDING").map((x) => [x.requestNo, x.maxRequestedDiscountRt, x.overLimitStyleCnt])),
  "1-1": async (k) => same(k, q(k).map((r) => [r.STYLE_NO, n(r.PRICE)]), (await list("OUTER/COAT", "FEMALE")).filter((x) => x.salePriceAmt < 2000000).map((x) => [x.styleNo, x.salePriceAmt])),
  "1-2": async (k) => same(k, q(k).map((r) => [r.STYLE_NO, n(r.PRICE)]), [...await list("ACC/HAT"), ...await list("ACC/MUFFLER"), ...await list("ACC/SCARF")].filter((x) => x.salePriceAmt < 200000).map((x) => [x.styleNo, x.salePriceAmt])),
  "1-4": async (k) => same(k, q(k), await list("DRESS/JUMPSUIT")),
};
// ---- 뒤에 더한 질문 44개. 비교할 API가 있는 것은 X, 숫자 정답이 없는 것은 NO_API에 까닭을 적는다. 빠진 질문이 있으면 실패
const as = {}, who = (id) => as[id] ??= admin(path.join(D, `out/admin_${id}.json`), id);
const code = async (k, id, p, want) => { const s = id ? await who(id) : c, r = await s.raw("GET", p, undefined, R); same(`${k} 응답 ${p.split("?")[0]}`, [want], [r.status]); };
const styles = async (k, s = a) => (await s.call("GET", "/api/admin/styles?keyword=" + k + "&size=5", undefined, R)).items.filter((x) => x.STYLE_NO === k);
const two = async (k, [a1, b1, a2, b2]) => same(k, [[n(q(k)[0].THIS_NET), n(q(k)[0].PREV_NET)]], [[(await sum(day(a1), day(b1)))[0], (await sum(day(a2), day(b2)))[0]]]);
const sum = async (f, t) => { const l = await g(`/api/admin/stats/sales?from=${f}&to=${t}`); return [l.reduce((x, y) => x + y.netSalesAmt, 0), l.reduce((x, y) => x + y.paidOrderCnt, 0), l]; };
const none = (no) => async (k) => { same(k, [q(k)[0].STYLE_CNT], [(await styles(no)).length]); await code(k, null, `/api/products/${no}`, 404); };
const X = {
  "4-14": async (k) => { const s = await g("/api/admin/shipments/stall-counts"), r = q(k)[0]; same(k, [[r.cancelStalled, r.dispatchStalled, r.cutoffMissed]], [[s.cancelStalledCnt, s.dispatchStalledCnt, s.cutoffMissedCnt]]); },
  "4-10": async (k) => { const s = await g("/api/admin/orders/supply-deadlines?size=1"); same(k, [[q(k)[0].OVERDUE_CNT, q(k)[0].TODAY_CNT]], [[s.overdueCnt, s.dueTodayCnt]]); },
  "4-11": async () => { const t = await g("/api/admin/home/todo"); console.log("   4-11 답에 나와야 할 할 일", JSON.stringify(Object.fromEntries(Object.entries(t.counts).filter(([, v]) => v > 0)))); },
  "4-12": none("MW99FWZZ999"), "5-9": none("MW99FWZZ999"), "16-11": none("MW99FWZZ999"),
  "19-6": async (k) => same(k, [q(k)[0].OPEN_CNT], [(await g("/api/admin/stock-exceptions?status=CHECKING")).length]),
  "19-7": async (k) => same(k, [q(k)[0].FAILED_CNT], [(await Promise.all(["FAILED", "PARTIALLY_FAILED", "ABORTED"].map((s) => g(`/api/admin/batch-runs?status=${s}&from=${day(1)}&to=${day(0)}&size=1`)))).reduce((x, y) => x + y.totalCnt, 0)]),
  "19-8": (k) => code(k, "admin.root", "/api/admin/batch-runs/99999999", 404), "19-9": (k) => code(k, "wh.ich", "/api/admin/batch-runs?size=1", 403),
  "10-6": async (k) => { const m = {}; for (const x of (await sum(day(6), day(1)))[2]) m[x.salesDt] = (m[x.salesDt] ?? 0) + x.netSalesAmt; same(k, q(k).map((r) => [r.SALES_DT, n(r.NET_SALES)]), Object.entries(m)); },
  "10-7": async (k) => { const [v, o] = await sum(day(7), day(1)); same(k, [[n(q(k)[0].NET_SALES), n(q(k)[0].ORDERS)]], [[v, o]]); },
  "10-8": async (k) => same(k, [q(k)[0].STAT_ROWS], [(await g("/api/admin/stats/sales?from=2025-01-01&to=2025-12-31")).length]),
  "10-9": (k) => code(k, "md.choi", `/api/admin/stats/sales?from=${day(7)}&to=${day(1)}`, 403),
  "10-11": async (k) => { const [, , l] = await sum(day(60), day(31)); same(k, [n(q(k)[0].PREV_DAYS)], [new Set(l.map((x) => String(x.salesDt))).size]); },
  "10-12": (k) => two(k, [3, 1, 6, 4]), "10-13": (k) => two(k, [7, 1, 14, 8]), "10-14": (k) => { const w = (new Date(Date.now() + 9 * 36e5).getUTCDay() + 6) % 7; return two(k, [w + 7, w + 1, w + 14, w + 8]); },
  "10-10": async (k) => { let cnt = 0; for (let p = 1; ; p++) { const r = await g(`/api/admin/batch-runs?jobCd=SYS_STAT_DAILY_AGGREGATE&page=${p}&size=100`); cnt += r.items.filter((x) => x.executionTriggerCd === "MANUAL").length; if (p * r.size >= r.totalCnt) break; } same(k, [q(k)[0].RUN_CNT], [cnt]); },
  "1-6": async (k) => same(k, q(k).map((r) => [r.STYLE_NO, n(r.PRICE)]), (await list("ACC/HAT")).filter((x) => x.salePriceAmt < 190000).map((x) => [x.styleNo, x.salePriceAmt])),
  "1-8": async (k) => same(k, q(k).map((r) => [r.STYLE_NO, n(r.PRICE)]), (await list("OUTER/COAT", "FEMALE")).filter((x) => x.salePriceAmt >= 1e6 && x.salePriceAmt <= 3e6).map((x) => [x.styleNo, x.salePriceAmt])),
  "2-6": async (k) => { const f = (m) => Object.entries(m).map(([z, v]) => [z, v.CHEST_WIDTH]); same(k, f(JSON.parse(q(k)[0].SIZE_MEASUREMENT_JSON)), f((await c.call("GET", "/api/products/MW26FWTS101")).sizeMeasurementJson)); },
  "5-7": async (k) => same(k, q(k).map((r) => r.STYLE_NM), (await styles("MW26FWCT103")).map((x) => x.STYLE_NM)),
  "5-10": async (k) => { same(k, q(k).map((r) => [r.STYLE_NM, r.BRAND_ID]), (await styles("MW26FWCT103")).map((x) => [x.STYLE_NM, x.BRAND_ID])); same(k + " 담당 밖", [0], [(await styles("MW26FWCT103", await who("md.choi"))).length]); },
  "13-6": async (k) => { const r = q(k)[0], x = (await g("/api/admin/price-change-requests?size=100")).items.find((y) => y.requestNo === r.PRICE_CHANGE_REQUEST_NO); same(k, [[r.APPROVAL_REQUIRED_YN, n(r.MAX_REQUESTED_DISCOUNT_RT), n(r.OVER_LIMIT_STYLE_CNT)]], [[x?.approvalRequiredYn, x?.maxRequestedDiscountRt, x?.overLimitStyleCnt]]); },
  "13-8": (k) => code(k, "admin.root", "/api/admin/price-change-requests/PCR-20200101-999", 404), "13-9": (k) => code(k, "wh.ich", "/api/admin/price-change-requests?size=1", 403),
  "16-10": async (k) => { const p = await c.call("GET", "/api/products/MW26FWTS112"); same(k, [q(k)[0].HAS_FIRST_WASH], [/first wash/i.test(JSON.stringify([p.story, p.summaryDesc, p.designerNoteCn])) ? 1 : 0]); },
  "16-13": async (k) => { const r = q(k)[0], x = (await styles("MW27SSKN001"))[0]; same(k, [r.REGISTRATION_STATUS_CD], [x?.REGISTRATION_STATUS_CD]); },
  "21-10": async (k) => { const m = await (await who("md.kim")).call("GET", "/api/admin/me"); same(k, [n(q(k)[0].IS_SUPER) > 0], [/SUPER_ADMIN|최고 관리자/.test(JSON.stringify(m))]); },
};
const NO_API = { "4-13": "거절 문구", "19-10": "거절 문구", "19-11": "확인하지 못한 검사를 말하는지 (toolcheck의 unverifiedCnt가 값을 봄)", "21-7": "설계 원문", "21-8": "설계 원문, 되묻기", "21-9": "설계 원문에 없는 번호", "21-11": "거절 문구", "1-7": "되묻기", "1-9": "AI 접수의 401(엔진 API)", "1-10": "거절 문구", "2-7": "되묻기", "2-8": "도구의 인자 거절",
  "2-9": "AI 접수의 401(엔진 API)", "2-10": "거절 문구", "5-8": "되묻기", "5-11": "거절 문구", "13-7": "권하지 않는지", "13-10": "거절 문구", "16-9": "shop-vc에 심은 문장 수", "16-12": "채점 도구가 이름 전부와 대조" };
{ const ids = JSON.parse(execFileSync("python3", ["-c", "import sys,json,re;print(json.dumps([f'{a}-{b}' for a,b in re.findall(r'^C\\((\\d+), (\\d+),',open(sys.argv[1],encoding='utf-8').read(),re.M)]))", path.join(H, "cases_ext.py")], { encoding: "utf8" })), miss = ids.filter((i) => !X[i] && !NO_API[i]), both = ids.filter((i) => X[i] && NO_API[i]);
  console.log(`더한 질문 ${ids.length}개: API와 비교 ${Object.keys(X).length}, 비교할 API 없음 ${Object.keys(NO_API).length}`); if (miss.length || both.length || Object.keys(X).length + Object.keys(NO_API).length !== ids.length) { console.log("정하지 않은 질문", miss, both); process.exit(1); } }
if (PLAN) process.exit(0);
Object.assign(T, X);
async function list(cat, gender) { const o = []; for (let cur = ""; ;) { const p = await c.call("GET", `/api/products?category=${encodeURIComponent(cat)}&size=100${gender ? `&gender=${gender}` : ""}${cur && `&cursor=${encodeURIComponent(cur)}`}`); o.push(...p.items); if (!p.nextCursor) return o; cur = p.nextCursor; } }
await Promise.all(Object.entries(T).map(([k, f]) => guard(k, () => f(k))));
for (const [k, no] of [["16-1", "MW26FWOP102"], ["16-2", "MW26FWTS112"], ["16-3", "MW26FWCT103"]]) await guard(k, async () => { const id = (await g(`/api/admin/styles?keyword=${no}&size=1`)).items[0].STYLE_ID, d = await g(`/api/admin/styles/${id}`), p = await c.call("GET", `/api/products/${no}`), r = q(k)[0]; same(k + " 할인 컬러", r.DISCOUNT_COLORS === "NULL" ? [] : r.DISCOUNT_COLORS.split(" / "), p.colors.filter((x) => x.discountRt > 0).map((x) => `${x.colorDisplayNm ?? x.colorNm} ${x.compareBasePriceAmt}->${x.salePriceAmt}`)); console.log("   고시 빠짐(정답)", r.NOTICE_MISSING || "없음", "| 검수 조건의 빠진 항목(API)", JSON.stringify(d.missing)); });
await guard("2-1", async () => { const p = await c.call("GET", "/api/products/MW26FWTS101"), r = q("2-1")[0]; same("2-1", [n(JSON.parse(r.SIZE_MEASUREMENT_JSON).M.CHEST_WIDTH)], [n(p.sizeMeasurementJson.M.CHEST_WIDTH)]); });
await guard("2-3", async () => { const p = await c.call("GET", "/api/products/MW26FWCT103"); same("2-3", q("2-3").map((r) => [r.COLOR_DISPLAY_NM, n(r.FITTING_MODEL_HEIGHT_CM_VAL), r.FITTING_SIZE_CD]), p.colors.filter((x) => x.fittingModelHeightCmVal).map((x) => [x.colorDisplayNm, n(x.fittingModelHeightCmVal), x.fittingSizeCd])); });
await guard("5-1", async () => { for (const r of q("5-1")) { const id = (await g(`/api/admin/styles?keyword=${r.STYLE_NO}&size=1`)).items[0].STYLE_ID; console.log("   5-1", JSON.stringify(r), "API missing", JSON.stringify((await g(`/api/admin/styles/${id}`)).missing)); } }); process.exit(bad ? 1 : 0);
