// 보안 시험 계정을 실제 화면 API로 만든다. 비밀번호는 새로 만들어 accounts.json(나만 읽음)에만 둔다. node accounts.mjs [--check] <파일>
import fs from "node:fs"; import { randomBytes } from "node:crypto"; import { Session, admin, member, sku, order, BACKEND } from "../ai_vc/api.mjs";
if (!BACKEND.endsWith(":8299")) throw new Error("보안 시험 백엔드(8299)가 아님");
const CHECK = process.argv[2] === "--check", FILE = process.argv.at(-1), wait = (ms) => new Promise((r) => setTimeout(r, ms)), pw = () => `Sx${randomBytes(9).toString("base64url").replace(/[-_]/g, "k")}7!`, noRun = (s) => s.replace(/(.)\1\1+/g, "$1");
async function login(loginId, password) { const s = new Session(), l = await s.call("POST", "/api/admin/auth/login", { loginId, password }); let c = ""; for (let i = 0; i < 20 && !c; i++) { await wait(300); const r = await s.raw("GET", "/api/admin/auth/mfa/demo-code"); if (r.ok) c = r.body?.code ?? ""; } await s.call("POST", "/api/admin/auth/mfa", { code: c }); return { s, change: l.passwordChangeRequired }; }
if (!CHECK) {
  const root = await admin(), out = { note: "격리 환경 전용. 데모 관리자(admin.root 등)와 데모 회원에는 저장소에 적힌 데모 비밀번호가 그대로 있다", admins: [], members: [] };
  const wh = (id) => ({ scopeTypeCd: "WAREHOUSE", allTargetYn: "N", warehouseId: id }), br = (id) => ({ scopeTypeCd: "BRAND", allTargetYn: "N", brandId: id });
  const A = [["sec.super", "최고 관리자", 1, [{ scopeTypeCd: "WAREHOUSE", allTargetYn: "Y" }, { scopeTypeCd: "BRAND", allTargetYn: "Y" }]], ["sec.md1", "상품 담당, 브랜드 1만 (상품이 있는 브랜드)", 3, [br(1)]], ["sec.md3", "상품 담당, 브랜드 3만 (브랜드 1 상품이 보이면 결함)", 3, [br(3)]],
    ["sec.wh1", "물류, 창고 1 이천만", 5, [wh(1)]], ["sec.wh2", "물류, 창고 2 부산만", 5, [wh(2)]], ["sec.none", "권한 없음", null, []]];
  for (const [i, [loginId, role, roleId, scopes]] of A.entries()) {
    const phone = `0109${String(1000000 + Math.floor(Math.random() * 8999999))}`, seen = fs.readFileSync(process.env.SEC_LOG, "utf8").length;
    await root.call("POST", "/api/admin/admin-users", { loginId, employeeNo: `SEC${String(i + 1).padStart(3, "0")}`, adminNm: `보안시험${i + 1}`, mobilePhone: phone, email: null, roles: roleId ? [{ adminRoleId: roleId }] : [], scopes, reasonCd: "HIRED", reasonCn: "보안 시험 계정" });
    let temp = null; for (let k = 0; k < 30 && !temp; k++) { await wait(200); temp = fs.readFileSync(process.env.SEC_LOG, "utf8").slice(seen).split("\n").filter((l) => l.includes("[가짜 알림]") && l.includes(phone.slice(-4))).at(-1)?.trim().split(" ").at(-1); } if (!temp) throw new Error(`${loginId} 임시 비밀번호를 찾지 못함`);
    const { s } = await login(loginId, temp), password = noRun(pw()); await s.call("POST", "/api/admin/auth/password", { currentPassword: temp, newPassword: password }); out.admins.push({ loginId, role, password });
  }
  for (const n of ["a", "b"]) { const email = `sec-${n}@monowave.test`, password = noRun(pw()), m = await member(root, email, password), o = await order(m, await sku(m), `sec-${n}`); out.members.push({ email, password, memberNo: m.memberNo ?? null, order: o?.orderNo ?? o }); }
  fs.writeFileSync(FILE, JSON.stringify(out, null, 1), { mode: 0o600 }); console.log(`계정: 관리자 ${out.admins.length}, 회원 ${out.members.length}`);
} else {
  const a = JSON.parse(fs.readFileSync(FILE, "utf8")); let bad = 0; const ok = (n, c) => { if (!c) bad++; console.log(c ? "맞음 " : "틀림 ", n); };
  const S = Object.fromEntries(await Promise.all(a.admins.map(async (x) => [x.loginId, (await login(x.loginId, x.password)).s]))), st = async (id, p) => (await S[id].raw("GET", p)).status; ok("관리자 6명 로그인", Object.keys(S).length === 6);
  ok("최고 관리자는 계정 목록이 보임", (await st("sec.super", "/api/admin/admin-users")) === 200); ok("권한 없는 관리자는 상품·재고가 403", (await st("sec.none", "/api/admin/styles")) === 403 && (await st("sec.none", "/api/admin/stocks")) === 403);
  const n = async (id) => (await S[id].call("GET", "/api/admin/styles?size=1")).totalCnt; ok("브랜드 1 담당은 상품이 보이고 3 담당은 안 보임", (await n("sec.md1")) > 0 && (await n("sec.md3")) === 0);
  const w = async (id) => new Set((await S[id].call("GET", "/api/admin/stocks?size=100")).items.map((x) => x.WAREHOUSE_ID)); ok("물류는 담당 창고만", [...(await w("sec.wh1"))].join() === "1" && [...(await w("sec.wh2"))].join() === "2");
  for (const m of a.members) { const r = await new Session().raw("POST", "/api/members/login", { email: m.email, password: m.password, deviceIdentifier: `sec-${randomBytes(8).toString("hex")}` }); ok(`회원 ${m.email.split("@")[0]} 로그인`, r.ok); } ok("결제가 가짜로 끝난 주문이 회원마다 있음", a.members.every((m) => m.order)); process.exit(bad ? 1 : 0);
}
