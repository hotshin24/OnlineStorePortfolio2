#!/bin/sh
# 검토용 글(docs/presentation_korean_review.md)이 실제로 그려진 발표 화면의 글과 한 글자도 다르지 않은지 본다. sh tools/review_screen.sh
# 꺼 둔 장도 모두 켜서 그리고, 장마다 모든 단계의 글을 모은다. 띄어쓰기는 줄바꿈과 섞여 content.js 쪽에서 본다 (review.js check)
D=$(cd "$(dirname "$0")/.." && pwd); T=$(mktemp -d)
cp "$D"/*.html "$D"/*.js "$D"/*.css "$T"; ln -s "$D/fonts" "$T/fonts"; ln -s "$(cd "$D/media" && pwd -P)" "$T/media"
cat > "$T/all.js" <<'J'
DECK.plan.forEach((p) => { for (const i of [1, 2, 3]) p[i] = p[i] || 10; });
J
cat > "$T/read.js" <<'J'
(async () => {
  const wait = (ms) => new Promise((r) => setTimeout(r, ms)), key = (k) => document.dispatchEvent(new KeyboardEvent("keydown", { key: k, cancelable: true })), out = {};
  const seen = (name) => { const w = document.createTreeWalker(document.querySelector(".scene"), NodeFilter.SHOW_TEXT), a = (out[name] = out[name] || { nodes: [], whole: [] }); let all = "";
    for (let n; (n = w.nextNode());) { if (/^(SCRIPT|STYLE)$/.test(n.parentElement.tagName) || !n.data.trim()) continue; a.nodes.push(n.data.trim()); all += n.data; } a.whole.push(all); };
  key("Home"); let prev = "";
  while (location.hash !== prev) { prev = location.hash; await wait(700); seen(DECK.plan[+prev.slice(1).split(".")[0] - 1][0]); key("ArrowRight"); }
  for (const [k, l] of [["q", DECK.questions], ["e", DECK.extras]]) for (let i = 1; i <= l.length; i++) { key(k); for (const c of String(i)) key(c); key("Enter"); await wait(150); seen(k + i); key("Escape"); }
  const p = document.createElement("pre"); p.id = "texts"; p.textContent = JSON.stringify(out); document.body.append(p);
})();
J
sed -e 's#<script src="deck.js"#<script src="all.js"></script><script src="deck.js"#' -e 's#</body>#<script src="read.js"></script></body>#' "$D/index.html" > "$T/index.html"
"/Applications/Google Chrome.app/Contents/MacOS/Google Chrome" --headless=new --disable-gpu --user-data-dir="$T/p" --window-size=1920,1080 --virtual-time-budget=400000 --dump-dom "file://$T/index.html?30" 2>/dev/null > "$T/dom.html"
node - "$T/dom.html" "${1:-$D/../docs/presentation_korean_review.md}" <<'J'
const fs = require("fs"), [, , dom, md] = process.argv, m = fs.readFileSync(dom, "utf8").match(/<pre id="texts">([\s\S]*?)<\/pre>/);
if (!m) { console.log("화면의 글을 읽지 못함"); process.exit(2); }
const un = (t) => t.replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&nbsp;/g, " ").replace(/&amp;/g, "&"), got = JSON.parse(un(m[1])), flat = (t) => t.replace(/\s+/g, "");
const lines = fs.readFileSync(md, "utf8").split("\n").map((l) => l.match(/^- (?:\*\*([^*]+)\*\* )?(?:\[바뀜\] )?(.*)$/)).filter(Boolean).map((x) => ({ no: x[1] || "", text: x[2] })), all = fs.readFileSync(md, "utf8"), book = lines.map((l) => flat(l.text)).join("\n") + flat(all.match(/^표지.*$/gm).join("\n"));
const ko = (t) => /[가-힣]/.test(t); let bad = 0; const say = (t) => { bad++; console.log("  " + t); };
// 1. 화면에 있는 글이 검토 글에 모두 있는가
const nodes = [...new Set(Object.values(got).flatMap((g) => g.nodes))].filter(ko);
console.log(`화면의 글 ${nodes.length}개 (장 ${Object.keys(got).length})`); const calc = [];   // 계산하거나 읽어 온 수가 낀 글: 수를 뺀 우리말 조각마다 본다
nodes.filter((n) => !book.includes(flat(n))).forEach((n) => { const w = n.split(/[\d,.:%\-]+(?:원|초|번째|배|%p|p)?|[·()]/).map(flat).filter((x) => /[가-힣]{2}/.test(x)); (/\d/.test(n) || /[·(]/.test(n)) && w.every((x) => book.includes(x)) ? calc.push(n) : say("검토 글에 없음: " + n); });
console.log(`그 가운데 수가 끼거나 두 글을 이은 것 ${calc.length}개: ${calc.join(" | ")}`);
// 2. 검토 글의 화면 문구가 그 장의 화면에 있는가
const shown = lines.filter((l) => /\.(화면|작은글)\./.test(l.no) && ko(l.text)); console.log(`검토 글의 화면 문구 ${shown.length}줄`);
const blank = shown.filter((l) => /\[\s*\]/.test(l.text)); console.log(`그 가운데 값을 아직 안 넣어 화면에 안 나오는 것 ${blank.length}줄: ${blank.map((l) => l.no).join(", ")}`);
const later = { "judged완료": "판정이 끝나면 나옴", "council총괄에이전트": "아직인 장. 그림에 쓰지 않는 글" }, wait = (l) => later[l.no.split(".")[0] + flat(l.text)];
shown.filter(wait).forEach((l) => { if (!got[l.no.split(".")[0]].whole.some((w) => flat(w).includes(flat(l.text)))) console.log(`  (알고 있음) ${l.no} ${l.text}: ${wait(l)}`); });
shown.filter((l) => !blank.includes(l) && !wait(l)).forEach((l) => { const g = got[l.no.split(".")[0]]; if (!g) return say(`${l.no}: 장을 그리지 못함`); if (!g.whole.some((w) => flat(w).includes(flat(l.text)))) say(`${l.no} 화면에 없음: ${l.text}`); });
console.log(bad ? `다른 것 ${bad}개` : "다른 것 0개"); process.exit(bad ? 1 : 0);
J
R=$?; rm -rf "$T"; exit $R
