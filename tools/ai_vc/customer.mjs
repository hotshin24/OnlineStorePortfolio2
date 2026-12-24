// 가상 고객 한 명을 처음부터 끝까지: 격리 확인 → 장부 → 시작 조건 → 진행 → 정답 확인 → 기록
// node customer.mjs r01-P1-S01-1 --engine <부모 실행 번호>   또는   --script <대본.json>(모델 없이)
import { execFileSync } from "node:child_process"; import fs from "node:fs"; import path from "node:path"; import { randomBytes } from "node:crypto";
import { admin, member, sku, order, designate, PORTS } from "./api.mjs"; import { engineDecider, startCustomer } from "./engine.mjs"; import { runCustomer } from "./runner.mjs"; import { PERSONA, SCENARIO } from "./scenarios.mjs"; import { decide as verdict } from "./verdict.mjs"; import { scan, scrub, scrubJson } from "./scrub.mjs"; import { buildView } from "./view.mjs";
const HERE = import.meta.dirname, DATA = process.env.VC_DATA || path.join(process.env.HOME, "OnlineStorePortfolio2-data/2026-12-24_ai_scenarios/vc"), [run, mode, arg] = process.argv.slice(2), sc = run?.split("-")[2], S = SCENARIO[sc]; if (!S || !["--engine", "--script"].includes(mode)) { console.error("사용: customer.mjs <시험 번호> --engine <부모>|--script <파일>  대본은 scripts/  (지금은 S01·S05·S07만)"); process.exit(2); }
const py = (f, ...a) => execFileSync("python3", [path.join(HERE, f), ...a], { encoding: "utf8", maxBuffer: 1e7 }).trim();
execFileSync("bash", [path.join(HERE, "guard.sh")], { stdio: "inherit" });
const commit = fs.readFileSync(path.join(DATA, "src/COMMIT"), "utf8").trim(), viewport = S.mobile ? { width: 390, height: 844 } : { width: 1280, height: 800 }, dir = path.join(DATA, "runs", run);
// 유료 모델은 1번이 건마다 허가한다(전체 $10 가운데). vc/PAID_OK에 "<시험 번호> <모델> <최대 달러>" 한 줄이 있어야 시작한다
const model = mode === "--engine" ? process.env.VC_MODEL || "fake" : "script", PRICE = { "claude-haiku-5-5": 0.016, "claude-sonnet-5-6": 0.32 };
if (!["fake", "script"].includes(model)) { const ok = fs.existsSync(path.join(DATA, "PAID_OK")) && fs.readFileSync(path.join(DATA, "PAID_OK"), "utf8").split("\n").some((l) => { const [r, m, usd] = l.trim().split(/\s+/); return r === run && m === model && Number(usd) >= PRICE[model]; }); if (!ok) { console.error(`유료 허가 없음: ${run} ${model}`); process.exit(3); } }
const [state] = JSON.parse(py("ledger.py", "begin", run, JSON.stringify({ commit, model, viewport: `${viewport.width}x${viewport.height}` }))); if (state !== "new") { console.log(run, state === "done" ? "이미 끝난 시험" : "끊긴 시험이라 닫음. 회차를 올려 다시"); process.exit(0); }
const email = `vc-${run.toLowerCase()}@monowave.test`; const base = path.join(dir, "before.json"), password = `Vc${randomBytes(6).toString("hex")}1!`, personal = { 비밀번호: password, 이메일: email, "받는 사람": "Test Customer", 상세주소: `시험 ${run}` };
const NAME = { INTEGRITY: "무결성 결함", ENVIRONMENT: "환경 오류", MODEL_MISTAKE: "모델 실수" };
const close = (v, o) => {
  const f = NAME[v.cd] ? [{ kind: NAME[v.cd], where: o.lastUrl ?? "시작 전", repro: `${run}의 steps.jsonl 차례대로. 다시 돌릴 때는 회차를 올림`, evidence: v.note }] : [];
  const r = JSON.parse(py("ledger.py", "finish", run, scrubJson({ ok: v.cd === "PASSED" ? true : ["UNDECIDED", "ENVIRONMENT"].includes(v.cd) ? null : false, findings: f, verdictNote: v.note, ...o }, personal))); buildView(dir);
  const left = scan(dir, personal); console.log(run, r.verdictCd, o.end ?? "", r.limitCause?.cause ?? "", v.note ?? ""); if (left.length) { console.error("기록에 가려지지 않은 값이 있음:", left); process.exitCode = 4; }
}; let engineRunNo = null;
try {
  py("verify.py", "all", base); const a = await admin(path.join(DATA, "out/admin.json")); let m = null, setup = null;
  if (S.member) m = await member(a, email, password); if (S.order) setup = await order(m, await sku(m), run); let decide;
  if (mode === "--engine") { const c = await startCustomer(a, arg, { personaCd: run.split("-")[1], scenarioCd: sc, keyboardOnly: false }); if (c.rejected) { close({ cd: "ENVIRONMENT", note: `엔진이 시작을 거절: ${c.rejected}` }, { end: "NOT_STARTED", rejectCd: c.rejected }); process.exit(0); } engineRunNo = c.runNo; if (c.fake === false && ['fake', 'script'].includes(model)) throw new Error('엔진이 유료 모델인데 가짜로 시작함'); decide = engineDecider(a, c.runNo); }
  else { const plan = JSON.parse(fs.readFileSync(arg, "utf8")); decide = async (q) => { const x = plan[q.stepNo - 1] ?? { id: "done" }; return { action: x.id ?? q.actions.find((y) => new RegExp(x.t, "i").test(y.label))?.id ?? `없음:${x.t}`, value: x.v?.replace("{{이메일}}", email) ?? null, reason: "script" }; }; }
  const inputs = Object.fromEntries(Object.entries(S.inputs ?? {}).map(([k, v]) => [k, v.replace("$email", email).replace("$run", run)]));
  const findMember = async () => { const r = await a.call("GET", `/api/admin/members?email=${encodeURIComponent(email)}`, undefined, { "X-Access-Reason": "SYSTEM_OPERATION" }); const no = r.items?.[0]?.MEMBER_NO; if (!no) throw new Error("가입한 회원을 찾지 못함"); await designate(a, no); };
  const r = await runCustomer({ base: `http://127.0.0.1:${PORTS.customer}/`, persona: PERSONA[S.persona], task: S.task, inputs, secrets: { password }, designated: !!m, viewport, dir, decide, onSignup: findMember, lookFor: S.lookFor, personal, onStep: () => buildView(dir) }); buildView(dir);
  const orders = setup ? [setup] : r.orders; let integrity = ""; try { py("verify.py", "diff", base); } catch (e) { integrity = String(e.stdout || e.message).split("\n").filter((l) => l.startsWith("위반")).join("; "); if (!integrity) throw e; }
  let bad = []; if (sc !== "S01") bad = JSON.parse(py("verify.py", "judge", sc, ...orders)).bad;
  else { const ok = []; for (let c = "", i = 0; i < 20; i++) { const p = await a.call("GET", `/api/products?category=ACC&size=100${c}`); ok.push(...p.items); if (!p.nextCursor) break; c = `&cursor=${encodeURIComponent(p.nextCursor)}`; } const no = r.lastUrl?.match(/^\/products\/([^/?]+)/)?.[1], hit = ok.find((x) => x.styleNo === no); if (!hit) bad.push("마지막 화면이 액세서리 상품이 아님"); else if (!((hit.salePriceAmt ?? hit.lowestSalePriceAmt) < 200000)) bad.push(`가격 조건에 맞지 않음 ${JSON.stringify(hit).slice(0, 120)}`); if (r.products.length < 1) bad.push("상품을 열지 않음"); }
  close(verdict({ end: r.end, bad, integrity, errors: r.errors }), { end: r.end, used: r.used, orders, errors: r.errors, keyboard: false, engineRunNo, lastUrl: r.lastUrl, ms: r.ms, mismatch: bad });
} catch (e) { const msg = scrub(String(e.message), personal).slice(0, 300); close({ cd: "ENVIRONMENT", note: `준비 또는 확인 중 오류: ${msg}` }, { end: "ENV_ERROR", engineRunNo }); process.exitCode = 1; }
