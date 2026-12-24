// 가상 고객 한 명 진행 프로그램. 판단은 엔진(또는 시험용 대본)이, 화면 조작은 여기서, 판정은 verify.py가 한다. 모델이나 DB를 직접 부르지 않는다.
// node runner.mjs --run r01-P1-S01-1 --decider script:<대본.json> | engine   (엔진 연결은 engine.mjs, 한 명을 처음부터 끝까지 돌리는 것은 customer.mjs)
import { createRequire } from "node:module"; import fs from "node:fs"; import path from "node:path"; import { createHash } from "node:crypto"; import { summarize } from "./screen.js"; import { scrub, scrubJson, safeUrl } from "./scrub.mjs";
const E2E = process.env.VC_E2E || path.resolve(import.meta.dirname, "../../frontend/e2e");
const { chromium } = createRequire(`${E2E}/package.json`)("playwright-core");
export const LIMIT = { steps: 40, keyboardSteps: 50, ms: 600_000, input: 120_000, output: 8_000 };        // AI-90 B, AI-91 B
export const estTokens = (t) => Math.ceil([...t].reduce((n, c) => n + (c.charCodeAt(0) > 0x2e7f ? 1 : 0.28), 0));  // 어림값. 실제 값은 엔진이 돌려준 것을 씀
const POSTCODE = `window.daum={Postcode:function(o){this.embed=function(el){var b=document.createElement("button");b.type="button";b.textContent="Use test address";b.onclick=function(){o.oncomplete({zonecode:"06236",roadAddress:"서울 강남구 테헤란로 152",jibunAddress:"서울 강남구 역삼동 737",autoJibunAddress:"",bcode:"1168010100"})};el.appendChild(b)}}};`;
/** 지난 행동: 최근 5개는 그대로, 그 앞은 사실만 */
export function digest(h) {
  const old = h.slice(0, -5), o = []; if (old.length) { o.push(`Earlier: ${old.length} steps, pages ${[...new Set(old.map((s) => s.url))].slice(-6).join(" ")}`); const bad = old.filter((s) => s.error); if (bad.length) o.push(`Failed before: ${bad.slice(-3).map((s) => s.action).join("; ")}`); }
  return [...o, ...h.slice(-5).map((s) => `${s.n}. ${s.action}${s.error ? ` -> FAILED: ${s.error}` : ""}`)].slice(-10).join("\n");
}
export async function runCustomer({ base, persona, task, inputs = {}, secrets = {}, designated = false, keyboard = false, viewport, decide, dir, onSignup, lookFor = [], personal = {}, onStep, limit = LIMIT, settle = 700 }) {
  const origin = new URL(base).origin; if (!/^http:\/\/(127\.0\.0\.1|localhost):\d+$/.test(origin)) throw new Error("시험 주소가 이 컴퓨터가 아님");
  const br = await chromium.launch(); const ctx = await br.newContext({ viewport, locale: "en-US" }); const page = await ctx.newPage();
  const net = [], orders = []; let signup = null;
  // 비밀번호는 모델에 보내지 않는다. 모델은 {{password}}라고 쓰고 여기서 바꿔 넣는다. 기록에도 가린다
  const real = (v) => Object.entries(secrets).reduce((t, [k, x]) => t.replaceAll(`{{${k}}}`, x), String(v ?? "")), hide = (v) => v == null ? null : Object.entries(secrets).reduce((t, [k, x]) => t.replaceAll(x, `{{${k}}}`), String(v));
  await ctx.route("**/*", async (r) => {
    const u = new URL(r.request().url());
    if (/t1\.(kakaocdn|daumcdn)\.net$/.test(u.hostname)) return r.fulfill({ contentType: "application/javascript", body: POSTCODE });
    if (u.protocol.startsWith("http") && u.origin !== origin) return r.abort();                              // 바깥 주소는 모두 막음
    // 테스트 계정으로 지정하기 전에는 주문을 보내지 않음 (통계에 섞이지 않게)
    if (r.request().method() === "POST" && u.pathname === "/api/members/orders" && !designated) { net.push({ status: 0, path: u.pathname, note: "테스트 계정 지정 전이라 막음" }); return r.abort(); }
    return r.continue();
  });
  page.on("response", (r) => { const u = new URL(r.url()); if (!u.pathname.startsWith("/api/")) return; const m = r.request().method(); if (r.status() >= 400 || m !== "GET") net.push({ method: m, path: u.pathname, status: r.status() }); if (m === "POST" && u.pathname === "/api/members/orders" && r.ok()) r.json().then((j) => { if (j.orderNo && !orders.includes(j.orderNo)) orders.push(j.orderNo); }).catch(() => {}); if (m === "POST" && u.pathname === "/api/members/signup" && r.ok()) signup = true; });
  page.on("pageerror", (e) => net.push({ status: "화면 오류", path: String(e).slice(0, 200) }));
  const used = { steps: 0, modelCalls: 0, retries: 0, inputTokens: 0, outputTokens: 0, estimated: true }, hist = [], t0 = Date.now(), max = keyboard ? limit.keyboardSteps : limit.steps;
  const log = (o) => { fs.appendFileSync(path.join(dir, "steps.jsonl"), scrubJson({ at: new Date(Date.now() + 9 * 3600_000).toISOString().slice(0, 19), ...o }, { ...secrets, ...personal }) + "\n"); onStep?.(); };
  let end = null, chrome = true, more = 0;
  try {
    await page.goto(base, { waitUntil: "domcontentloaded" }); await page.waitForTimeout(settle);
    while (!end) {
      if (used.steps >= max || used.modelCalls >= max) { end = "CALL_LIMIT"; break; } if (Date.now() - t0 > limit.ms) { end = "TIMEOUT"; break; }
      if (signup && !designated) { if (!onSignup) throw new Error("테스트 계정 지정 방법이 없음"); await onSignup(); designated = true; }
      const h = await page.evaluateHandle(summarize, { keyboard, chrome, page: more }); const s = await h.evaluate((x) => ({ text: x.text, actions: x.actions, omitted: x.omitted, full: x.full, focus: document.activeElement === document.body ? null : (document.activeElement.getAttribute("aria-label") || document.activeElement.innerText || document.activeElement.name || document.activeElement.tagName).slice(0, 40), pw: document.activeElement.type === "password" }));
      s.text = hide(s.text);
      const extra = [...(keyboard ? ["Tab", "Shift+Tab", "Enter", "Space", "ArrowDown", "ArrowUp", "Escape"].map((k) => ({ id: `key:${k}`, kind: "key", label: `press ${k}` })).concat({ id: "type", kind: "type", label: "type text into the focused field" }) : []),
        { id: "back", label: "go back" }, { id: "reload", label: "reload the page" }, ...(chrome ? [] : [{ id: "menu", label: "look at the site menu and footer" }]), ...(s.omitted ? [{ id: "more", label: "show more of this page" }] : []), { id: "give_up", label: "give up" }, { id: "done", label: "the task is complete" }];
      const actions = [...s.actions.filter((a) => !a.disabled), ...extra];
      const input = [`Customer: ${persona}`, `Task: ${task}`, Object.keys(inputs).length ? `Test details: ${JSON.stringify(inputs)}` : "", hist.length ? `Past steps:\n${digest(hist)}` : "", `Current screen:\n${s.text}`, `Other actions: ${extra.map((a) => a.id).join(", ")}`].filter(Boolean).join("\n\n");
      const est = estTokens(input) + 330;                                                                    // 330 = 지시문 어림값
      if (used.inputTokens + est > limit.input) { end = "TOKEN_LIMIT"; break; }
      const n = used.steps + 1, tw = Date.now(), a = await decide({ stepNo: n, input, screen: s.text, actions, lastResult: hist.at(-1) ?? null }), waitMs = a.waitMs ?? Date.now() - tw;
      if (a.end) { end = a.end; used.modelCalls += a.calls ?? 0; used.retries += a.retries ?? 0; for (const k of ["costUsd", "reservedUsd", "estimatedUsd"]) if (a[k] != null) used[k] = a[k]; log({ note: "엔진이 끝냄", end, modelError: a.modelError ?? null, waitMs }); if (hist.length && a.modelError) hist.at(-1).modelError = a.modelError; break; }
      used.steps++; used.modelCalls += a.calls ?? 1; used.retries += a.retries ?? 0; used.inputTokens += a.inputTokens ?? est; used.outputTokens += a.outputTokens ?? estTokens(JSON.stringify(a)); if (a.inputTokens) used.estimated = false; for (const k of ["costUsd", "reservedUsd", "estimatedUsd"]) if (a[k] != null) used[k] = a[k];
      const pick = actions.find((x) => x.id === a.action), rec = { n, url: safeUrl(page.url(), origin), action: pick ? `${a.action} ${pick.label.replace(/value=[^\],]*…?/, "filled")}` : String(a.action).slice(0, 60), value: a.value == null ? null : (pick?.label.toLowerCase().includes("password") || (a.action === "type" && s.pw)) ? "(가림)" : pick?.kind === "select" ? String(a.value).slice(0, 80) : `(${String(a.value).length}자 입력)`, why: String(a.reason || "").slice(0, 200), calls: a.calls ?? 1, retries: a.retries ?? 0, inputTokens: a.inputTokens ?? est, outputTokens: a.outputTokens ?? estTokens(JSON.stringify(a)), screenHash: createHash("sha256").update(s.text).digest("hex").slice(0, 12), focus: keyboard ? scrub(s.focus ?? "", personal) : undefined, waitMs, error: null }; const t = Date.now();
      if (!pick) rec.error = "that action was not on the list"; else if (a.action === "done" || a.action === "give_up") end = a.action; else try {
        const el = s.actions.some((x) => x.id === a.action) ? await h.evaluateHandle((x, i) => x.els[i], Number(a.action.slice(1)) - 1) : null; chrome = a.action === "menu"; more = a.action === "more" ? more + 1 : 0;
        if (a.action === "back") await page.goBack({ timeout: 8000 }); else if (a.action === "reload") await page.reload({ timeout: 15000 }); else if (pick.kind === "key") await page.keyboard.press(a.action.slice(4)); else if (a.action === "type") await page.keyboard.type(real(a.value));
        else if (pick.kind === "type") await el.asElement().fill(real(a.value), { timeout: 5000 }); else if (pick.kind === "select") await el.asElement().selectOption(String(a.value ?? "")); else if (el) await el.asElement().click({ timeout: 5000 });
        await page.waitForTimeout(settle);
      } catch (e) { rec.error = String(e.message).split("\n")[0].slice(0, 160); }
      rec.ms = Date.now() - t; rec.net = net.splice(0); hist.push(rec); log(rec); await h.dispose();
      if (end === "give_up") { const lost = lookFor.filter((w) => s.full.toLowerCase().includes(w.toLowerCase()) && !s.text.toLowerCase().includes(w.toLowerCase())); if (lost.length) end = "SUMMARY_MISSED"; if (lost.length) log({ note: "화면에는 있었는데 요약에서 빠진 말", lost }); }   // 환경 오류로 적음
    }
  } catch (e) { end = "ENV_ERROR"; log({ note: "진행 중 오류", error: String(e.message).slice(0, 300) }); }
  // 끝난 뒤에는 새 행동을 하지 않고 마지막 화면만 남긴다
  // 화면 그림은 이름·주소를 가릴 수 없어 남기지 않고, 가린 글만 남긴다
  let last = null; try { last = safeUrl(page.url(), origin); const h = await page.evaluate(summarize, { chrome: false }).catch(() => null); if (h) fs.writeFileSync(path.join(dir, "last.txt"), scrub(hide(h.text), personal)); } catch { /* 화면이 이미 닫힘 */ }
  await br.close(); const errors = [...new Set(hist.flatMap((x) => x.net ?? []).filter((n) => n.status === "화면 오류" || n.status >= 500).map((n) => n.status === "화면 오류" ? "화면 오류" : `${n.status} ${n.path}`))];
  return { end, used, errors, orders, products: [...new Set(hist.map((x) => x.url).concat(last ?? []).filter((u) => u?.startsWith("/products/")))], lastUrl: last, ms: Date.now() - t0, keyboard };
}
