#!/usr/bin/env node
/* 뒤표(회의실과 관제의 문구)의 "앞"과 "뒤"가 지금의 관리자 화면 코드에 있는지 본다. 읽기만 한다.
 * node tools/review_tail.js [가지]    (기본 origin/s11-demo-ui)
 * n과 숫자, 코드의 ${…}는 같은 빈칸으로 보고, 띄어쓰기는 보지 않는다. 빗금, 가운뎃점, 마침표로 나눈 글은 하나씩 본다 */
const { execFileSync } = require("child_process"), fs = require("fs"), path = require("path");
const root = path.join(__dirname, "../.."), ref = process.argv[2] || "origin/s11-demo-ui", git = (...a) => execFileSync("git", ["-C", root, ...a], { encoding: "utf8", maxBuffer: 1 << 28 });
const files = git("ls-tree", "-r", "--name-only", ref, "frontend/admin/src").split("\n").filter((f) => /\.(ts|tsx)$/.test(f));
const flat = (t) => t.replace(/\s+|[·….()]/g, "").replace(/§+/g, "§");
const raw = files.map((f) => git("show", `${ref}:${f}`)).join("\n").replace(/\/\*[\s\S]*?\*\/|(^|\s)\/\/.*$/gm, "");
// 값이 끼는 문장은 화면의 함수를 실제로 불러 만든 글로 본다
const made = () => {
  const f = path.join(fs.mkdtempSync(path.join(require("os").tmpdir(), "t")), "t.ts"); fs.writeFileSync(f, git("show", `${ref}:frontend/admin/src/config/meetingText.ts`));
  const { TEXT: t } = require(f);
  return [t.phase(false, 4, false), t.phase(true, 2, false), t.phase(false, 0, false), t.phase(false, 4, true), t.phaseDone(false, 4), t.progress(4, 4, [], 1, true), t.rank("최근 7일간"), t.stockOf("Black Leather"), t.rankSub("24", "개", "12월 19일~25일"), t.rankAndDiscount("최근 7일간", "1", "60"), t.stockNow("Black Leather", "3", "개"), t.violated(1), t.unverified(1), t.runFailed(1)].join("\n");
};
const one = (t) => flat(t.replace(/\$\{[^{}]*\}/g, "§").replace(/\{[^{}"'`가-힣]*\}/g, "§").replace(/\d+/g, "§")), code = one(raw) + one(raw.replace(/<[^<>]*>/g, "")) + one(made());   // 태그의 속성에 적힌 글과, 태그로 나뉜 글을 모두 본다
const has = (t) => { const x = flat(t.replace(/\([^)]*\)/g, "").replace(/(^|[^a-z])n(?![a-z])/g, "$1§").replace(/\d[\d.]*/g, "§")); return !x || x.split("§").filter((p) => /[가-힣]/.test(p)).every((p) => code.includes(p)); };
let part = "", bad = 0;
for (const l of fs.readFileSync(path.join(root, "docs/presentation_korean_review_뒤표.md"), "utf8").split("\n")) {
  if (l.startsWith("### ")) { part = l; console.log(l); }
  const c = l.split("|").map((x) => x.trim()); if (!/^\d+$/.test(c[1] || "")) continue;
  const miss = (t) => t.split(/\s+[/·›]\s+|[.:]\s+/).filter((x) => !/^\((없음|잘라)/.test(x) && !has(x.replace(/…$/, "")));
  const want = part.startsWith("### 1") ? miss(c[3]) : miss(c[2]);
  if (want.length) { bad++; console.log(`  ${c[1]}. ${part.startsWith("### 1") ? "뒤" : "앞"}의 글이 화면에 없음: ${want.join(" / ")}`); }
}
console.log(`맞지 않는 줄 ${bad}개 (${ref} ${git("log", "-1", "--format=%h", ref).trim()})`); process.exit(bad ? 1 : 0);
