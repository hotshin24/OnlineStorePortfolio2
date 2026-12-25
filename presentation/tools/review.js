#!/usr/bin/env node
/* 발표의 글을 content.js에서 뽑아 한국어 검토용 글로 만들고, 검토받은 표를 다시 content.js에 옮긴다.
 * 뽑기:  node tools/review.js out ../docs/presentation_korean_review.md
 * 빠진 글: node tools/review.js check <뽑은 파일>    (content.js, scenes.js, index.html의 우리말이 모두 들어 있는지)
 * 옮기기: node tools/review.js apply <검토받은 표가 든 파일>    ("| 번호 | 앞 | 뒤 |" 모양의 줄을 읽는다. 숫자가 달라진 줄은 옮기지 않고 알려 준다)
 */
const fs = require("fs"), path = require("path"), vm = require("vm");
const file = path.join(__dirname, "../content.js"), src = fs.readFileSync(file, "utf8");
const load = (code) => { const box = { window: {} }; vm.runInNewContext(code, box); return box.window.DECK; };
const deck = load(src);
// 화면에 글로 나오지 않거나, 바꾸면 안 되는 칸
const skip = new Set(["id", "look", "section", "state", "run", "live", "shot", "demo", "backup", "at", "seconds", "called", "thenGo", "pic", "total", "failed", "ask", "limit", "no", "cap"]);
const texts = (o, at = []) => (typeof o === "string" ? (o && !/^\[\s*\]$/.test(o) && /[가-힣A-Za-z]/.test(o) ? [{ at, text: o }] : []) : o && typeof o === "object" ? Object.entries(o).flatMap(([k, v]) => (skip.has(k) && !(k === "ask" && typeof v === "string") ? [] : texts(v, [...at, k]))) : []);
/** 코드에 적힌 우리말: 주석과 도움말을 빼고 따옴표와 태그 사이의 글만 */
const inCode = (f) => { const c = fs.readFileSync(path.join(__dirname, "..", f), "utf8").replace(/\/\*[\s\S]*?\*\//g, "").replace(/(^|\s)\/\/.*$/gm, "$1").replace(/<!--[\s\S]*?-->/g, ""); return [...new Set((c.match(/[^"'`<>{}$\n]*[가-힣][^"'`<>{}$\n]*/g) || []).map((x) => x.replace(/[?:;,()&|=]+$/g, "").trim()).filter(Boolean))]; };
const fixed = [...deck.sections, deck.title, ...Object.values(deck.runs), ...deck.scenes.flatMap((x) => (x.backup || []).map((b) => b.label)), ...inCode("scenes.js"), ...inCode("index.html"), "초"].filter((x, i, a) => a.indexOf(x) === i);
const kinds = [["30", 1], ["18", 2], ["8", 3]];
const list = [];   // { no, text, group }
const add = (no, group, o, only) => texts(o).filter((x) => only(x.at[0])).forEach((x, i) => list.push({ no: `${no}.${group}.${i + 1}`, group, text: x.text }));
const pages = deck.plan.map(([id], i) => {
  const s = deck.scenes.find((x) => x.id === id), no = String(i + 1).padStart(2, "0"), from = list.length;
  add(id, "화면", s, (k) => !["notes", "ifStuck", "bridge", "pro"].includes(k)); add(id, "작은글", s, (k) => k === "pro"); add(id, "대본", s, (k) => k === "notes"); add(id, "잇는말", s, (k) => k === "bridge"); add(id, "막힘", s, (k) => k === "ifStuck");
  return { s, no, row: deck.plan[i], items: list.slice(from) };
});
const more = [["추가", "추가 시연", deck.extras || []], ["질문", "예상 질문과 답", deck.questions]].map(([m, name, a]) => { const from = list.length; let n = 0; a.forEach((q) => texts(q).forEach((x) => list.push({ no: `${m}.${++n}`, text: x.text }))); return { name, items: list.slice(from) }; });

if (process.argv[2] === "out") {
  const label = { 화면: "화면 문구", 작은글: "작은 글 (아는 사람을 위한 한 줄)", 대본: "대본 (괄호 안은 동작이나 메모, / 는 화면이 바뀌는 자리)", 잇는말: "잇는 말 (앞 장이 빠지는 판에서 먼저 함)", 막힘: "막혔을 때 (발표자만 봄)" };
  const more2 = path.join(__dirname, "../../docs/presentation_korean_review_뒤표.md"), tail = fs.existsSync(more2) ? fs.readFileSync(more2, "utf8").trim() : "## 회의실과 관제 화면의 문구\n\n(11번의 표가 오면 여기에 붙습니다: 앞, 뒤, 적용 위치)";
  const ask = fs.readFileSync(path.join(__dirname, "../../docs/presentation_korean_review_부탁글.md"), "utf8").trim();
  const lines = (items) => items.map((x) => `- **${x.no}** ${x.text.replace(/\n/g, " ")}`).join("\n");
  const out = `${ask}

---

<!-- 아래는 presentation/content.js에서 자동으로 뽑은 것. 여기를 고쳐도 화면은 바뀌지 않음 (node presentation/tools/review.js) -->

${pages.map(({ s, no, row, items }) => { const on = kinds.filter(([, i]) => row[i] > 0).map(([k, i]) => `${k}분판 ${Math.floor(row[i] / 60)}:${String(row[i] % 60).padStart(2, "0")}`); const g = {}; items.forEach((x) => { (g[x.group] = g[x.group] || []).push(x); }); const run = deck.runs[s.run] || s.run; return `## ${no}. ${s.headline || s.q || (s.opener && s.opener.name) || (src.match(new RegExp(`\\["${s.id}",[^\\]]*\\],?\\s*// *(.*)`)) || [])[1] || s.id}\n\n테마: ${deck.sections[s.section - 1]}\n드는 판: ${on.length ? on.join(" · ") : "지금은 어느 판에도 들지 않음"}${s.state || run ? `\n표지(바꾸지 않음): ${[s.state, run].filter(Boolean).join(", ")}` : ""}\n\n${Object.entries(g).map(([k, a]) => `**${label[k]}**\n${lines(a)}`).join("\n\n")}`; }).join("\n\n")}

## 여러 장에 함께 쓰는 글

번호 없이 적은 것입니다. 표지와 실행 표시는 바꾸지 말고, 어색한 말이 있으면 알려 주세요.

${fixed.map((x) => `- ${x}`).join("\n")}

${more.map((m) => `## ${m.name}\n\n${lines(m.items)}`).join("\n\n")}

---

${tail}
`;
  if (/\b\d{1,3}(\.\d{1,3}){3}\b|localhost|https?:|@[\w-]+\.\w/.test(out)) { console.error("주소나 계정으로 보이는 글이 있어 만들지 않음"); process.exit(1); }
  fs.writeFileSync(process.argv[3], out); console.log(`${list.length}줄, 장 ${pages.length}`);
} else if (process.argv[2] === "check") {
  const md = fs.readFileSync(process.argv[3], "utf8"), all = (o) => (typeof o === "string" ? [o] : o && typeof o === "object" ? Object.values(o).flatMap(all) : []);
  const want = [...new Set([...all(deck), ...inCode("scenes.js"), ...inCode("index.html")])].filter((x) => /[가-힣]/.test(x)), miss = want.filter((x) => !md.includes(x.replace(/\n/g, " ")));
  const css = fs.readFileSync(path.join(__dirname, "../deck.css"), "utf8").match(/content:[^;]*[가-힣][^;]*/g) || [];
  console.log(`우리말 ${want.length}개 가운데 빠진 것 ${miss.length}개. CSS에 적힌 글: ${css.join(" ") || "없음"}`); miss.forEach((x) => console.log("  " + x)); process.exit(miss.length ? 1 : 0);
} else if (process.argv[2] === "apply") {
  const by = new Map(list.map((x) => [x.no, x.text])), nums = (t) => (t.match(/\d[\d.,]*/g) || []).sort().join(" "), blanks = (t) => (t.match(/\[[^\]]*\]/g) || []).join(" ");
  let code = src, done = 0; const no = [];
  for (const line of fs.readFileSync(process.argv[3], "utf8").split("\n")) {
    const c = line.split("|").map((x) => x.trim().replace(/^(\*\*|`)|(\*\*|`)$/g, "")); if (c.length < 5 || !/^[a-z가-힣]+(\.[가-힣]+)?\.\d+$/.test(c[1])) continue;
    // 뽑은 뒤에 글이 늘어 번호가 밀렸으면, 앞의 글이 똑같은 줄을 찾아 옮긴다
    const flat = (t) => t.replace(/\s+/g, " ").trim(), hit = list.filter((x) => flat(x.text) === flat(c[2])), old = by.has(c[1]) && flat(by.get(c[1])) === flat(c[2]) ? by.get(c[1]) : hit.length === 1 ? hit[0].text : by.get(c[1]), to = c[3], lit = JSON.stringify(old || ""), n = old ? code.split(lit).length - 1 : 0;
    const why = !old ? "번호가 없음" : flat(old) !== flat(c[2]) ? "앞의 글이 지금과 다름" : nums(old) !== nums(to) ? "숫자가 달라짐" : blanks(old) !== blanks(to) ? "빈칸이 달라짐" : n === 0 ? "무대의 수(STAGE)가 든 글이라 손으로 옮겨야 함" : n > 1 ? `같은 글이 ${n}곳` : "";
    if (why) { no.push(`${c[1]}: ${why}`); continue; }
    code = code.replace(lit, () => JSON.stringify(to)); done++;
  }
  load(code); fs.writeFileSync(file, code); console.log(`옮김 ${done}, 옮기지 않음 ${no.length}`); no.forEach((x) => console.log("  " + x));
} else { console.error("out <파일> 또는 apply <파일>"); process.exit(1); }
