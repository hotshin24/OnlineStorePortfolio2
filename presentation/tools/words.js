#!/usr/bin/env node
/* 발표 화면의 회의실과 회의 후보(council)의 글이 실제 관리자 화면의 글과 같은지 본다. node tools/words.js [가지나 커밋]
 * 실제 화면의 글은 frontend/admin/src/config/meetingText.ts 한곳에 있다. 다르면 고칠 곳을 알려 주고 1로 끝난다.
 * media/stage.json(시연 서버에서 받은 수 { rate, limit, rank, left })이 있으면 무대의 수도 견준다. */
const { execFileSync } = require("child_process"), fs = require("fs"), os = require("os"), path = require("path"), vm = require("vm");
const ref = process.argv[2] || "origin/s11-demo-ui", at = path.join(__dirname, "..");
(async () => {
  const f = path.join(fs.mkdtempSync(path.join(os.tmpdir(), "words-")), "meetingText.mts");
  fs.writeFileSync(f, execFileSync("git", ["-C", at, "show", `${ref}:frontend/admin/src/config/meetingText.ts`]));
  const { AGENT_FACE, TEXT } = await import(f);
  const box = { window: {} }; vm.runInNewContext(fs.readFileSync(path.join(at, "content.js"), "utf8") + "\nwindow.STAGE = STAGE;", box);
  const { DECK, STAGE } = box.window, s = DECK.scenes.find((x) => x.id === "meeting"), bad = [];
  const same = (what, mine, real) => { if (mine !== real) bad.push(`${what}: 발표 "${mine}" / 실제 화면 "${real}"`); };
  const faces = ["PRICE_REVIEW", "SALES_ANALYST", "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER"];
  same("총괄", s.lead, AGENT_FACE.OPERATIONS_MEETING.name);
  s.helpers.forEach((h, i) => same(`에이전트 ${i + 1}`, `${h.name} 에이전트`, AGENT_FACE[faces[i]].name));
  same("상태", s.working, TEXT.status.RUNNING); same("상태", s.done, TEXT.status.SUCCEEDED); same("배정", s.leadSplit, TEXT.assign); same("교차 분석", s.leadGather, TEXT.ruleLong);
  same("지표", s.found[0].t, TEXT.discount); same("지표", s.found[1].t, TEXT.rank("최근 7일간")); same("지표", s.found[2].t, TEXT.stock);
  // 실제 화면의 재고 문장은 옵션 이름이 앞에 붙는다("검정 FREE의 주문 가능 재고는 …"). 옵션과 "현재"를 뺀 나머지가 같은지 본다
  const unit = (s.found[2].n.match(/\D+$/) || [""])[0];
  same("결론", s.meaning.replace("현재 ", ""), `${TEXT.rankAndDiscount("최근 7일간", STAGE.rank, STAGE.rate)} ${TEXT.stockNow("", STAGE.left, unit).replace(/^의 /, "")}`);
  const c = DECK.scenes.find((x) => x.id === "council");
  if (c && TEXT.round) {
    same("회의 진행자", c.lead, AGENT_FACE.OPERATIONS_MEETING.name); c.round.forEach((x, i) => same("회차", x, TEXT.round(i + 1))); same("쉬는 에이전트", c.rest, TEXT.absent);
    same("대안", c.planHead, TEXT.compare); [TEXT.asRequested, TEXT.inLimit, TEXT.noDiscount].forEach((x, i) => same(`대안 ${i + 1}`, c.plans[i].name, x));
    same("대안의 값", c.priceLabel, TEXT.price); same("대안의 값", c.sumLabel, TEXT.sellOut); same("대안의 가정", c.sumNote, TEXT.sellOutNote);
    if (/토론|합의|반론/.test(JSON.stringify([c.pro, c.small, c.closing, c.busy]))) bad.push("하지 않는 일(토론, 합의, 반론)을 적음");
  }
  if (!s.small.includes(TEXT.dbValue) || !s.small.includes(TEXT.rule)) bad.push(`표지: "${TEXT.dbValue}", "${TEXT.rule}"가 없음`);
  if (!s.notes[2].includes(TEXT.authority)) bad.push(`대본: "${TEXT.authority}"가 없음`);
  if (/부족/.test(JSON.stringify(s))) bad.push('재고를 "부족"이라 씀');
  const real = path.join(at, "media/stage.json");
  if (fs.existsSync(real)) { const v = JSON.parse(fs.readFileSync(real, "utf8")); for (const k of ["rate", "limit", "rank", "left"]) same(`무대의 수 ${k}`, STAGE[k], v[k]); } else console.log("시연 서버의 수(media/stage.json)가 아직 없어 수는 견주지 않음");
  console.log(`실제 화면 ${ref} ${execFileSync("git", ["-C", at, "log", "-1", "--format=%h %ad", "--date=format:%m-%d %H:%M", ref]).toString().trim()}: 다른 말 ${bad.length}`); bad.forEach((x) => console.log("  " + x)); process.exit(bad.length ? 1 : 0);
})();
