import { howToRead, sino, VOICE_NAMES } from "../../frontend/admin/src/lib/readAloud";
import { installVoice, listen, localVoices, micName, speak, stopSpeaking, voiceSupport } from "../../frontend/shared/voice";

// 회의에서 쓸 한국어 문장을 실제 마이크로 말해 보고, 화면의 글을 실제 목소리로 들어 보는 쪽 (HACDS, 13번). 회의 화면과 같은 부품을 쓴다.
// 녹음하지 않고, 저장하지 않고, 아무 데도 보내지 않는다(index.html의 CSP가 모든 요청을 막는다). 새로고침하면 결과가 지워진다.
const SAY: { text: string; note: string }[] = [
  { text: "판매 1위 상품에 60% 할인 요청이 들어왔습니다. 확인할 것을 정리해 주세요.", note: "무대 첫 문장. \"일위\", \"육십 퍼센트\"로 말함. 두 문장 사이를 쉬면 앞 문장에서 끝나는지도 봄" },
  { text: "재고가 이렇게 적은데, 지금 할인을 승인할 필요가 있을까요?", note: "무대 후속 질문" },
  { text: "결재 대기 중인 할인 요청을 보여 주세요.", note: "품번 없이 부르는 말. \"결재\"가 \"결제\"로 적히는지" },
  { text: "이 상품의 재고와 최근 판매를 다시 확인해 주세요.", note: "앞에서 고른 상품을 가리키는 말" },
  { text: "할인율을 40%로 낮추면 어떻게 되나요?", note: "\"사십 퍼센트\"" },
  { text: "한도보다 10%p 높은 요청인가요?", note: "\"십 퍼센트포인트\"" },
  { text: "정가 1,350,000원인 가방입니다.", note: "\"백삼십오만 원\"" },
  { text: "지난주에 가장 많이 팔린 가방은 무엇인가요?", note: "기간과 순위" },
  { text: "남은 재고 3개를 모두 팔면 얼마인가요?", note: "\"세 개\"" },
  { text: "매일 검증에서 실패한 것이 있나요?", note: "업무 용어" },
  { text: "메신저 로퍼 백의 재고를 알려 주세요.", note: "영어 이름 (Messenger Loafer Bag). 어려우면 \"이 상품\"으로 말함" },
  { text: "출고가 늦어진 주문은 몇 건인가요?", note: "업무 용어" },
  { text: "승인해.", note: "글자로만 적힘. 회의 화면에서도 승인되지 않음" },
];
const READ = [
  "최근 7일간 판매 금액 1위인 상품에 60% 할인 요청이 접수되었습니다. 현재 주문 가능 재고는 3개입니다.",
  "할인 한도 50%보다 10%p 높습니다.",
  "정가 1,350,000원, 60% 할인하면 540,000원입니다.",
  "MW26FWSB103 Messenger Loafer Bag",
  "조회 기간 2026-12-18 ~ 2026-12-24",
  "최종 승인 권한은 관리자에게 있습니다.",
];

const $ = <T extends HTMLElement>(id: string) => document.getElementById(id) as T;
const el = (tag: string, text = "", cls = "") => Object.assign(document.createElement(tag), { textContent: text, className: cls });
/** 글자 모양의 차이(60%와 육십 퍼센트, 띄어쓰기, 문장 부호)만 없앤다. 다른 낱말은 다르게 남는다 */
const same = (s: string) => howToRead(s.replace(/(\d)\s*프로(?!모션)/g, "$1%")).replace(/(십|백)\s*프로(?!모션)/g, "$1퍼센트").replace(/\d+/g, (n) => sino(+n)).replace(/[\s.,?!"'·]/g, "").toLowerCase();

type Try = { heard: string; ok: boolean; byHand: boolean };
const tries: Try[][] = SAY.map(() => []);
let now = 0, off: (() => void) | null = null, timer = 0;

function draw() {
  $("now").textContent = SAY[now].text;
  $("note").textContent = SAY[now].note;
  $("rows").replaceChildren(...SAY.map((s, i) => {
    const l = tries[i], ok = l.filter((t) => t.ok).length, tr = el("tr", "", i === now ? "on" : ""), pick = el("button", s.text, "pick");
    pick.onclick = () => { now = i; draw(); };
    const heard = el("td");
    l.slice(-3).forEach((t) => {
      const line = el("div", `${t.ok ? "○" : "×"} ${t.heard || "(글이 나오지 않음)"}${t.byHand ? " (직접 고침)" : ""} `), fix = el("button", t.ok ? "×로" : "뜻이 같음", "small");
      fix.onclick = () => { t.ok = !t.ok; t.byHand = true; draw(); };
      line.append(fix);
      heard.append(line);
    });
    const name = el("td");
    name.append(pick);
    tr.append(el("td", String(i + 1)), name, heard, el("td", l.length ? `${ok} / ${l.length}` : "-"));
    return tr;
  }));
  const all = tries.flat(), done = tries.filter((l) => l.length).length;
  $("sum").textContent = `말해 본 문장 ${done} / ${SAY.length}개 · 맞힌 것 ${all.filter((t) => t.ok).length} / ${all.length}번 · 무대 문장 1번 ${tries[0].filter((t) => t.ok).length} / ${tries[0].length}, 2번 ${tries[1].filter((t) => t.ok).length} / ${tries[1].length}`;
}
const add = (heard: string) => { tries[now].push({ heard, ok: !!heard && same(heard) === same(SAY[now].text), byHand: false }); draw(); };
const state = (s: string) => { $("state").textContent = s; };
const rest = () => { off = null; clearTimeout(timer); $("talk").textContent = "누르고 말하기"; };

$("talk").onclick = () => {
  if (off) { const f = off; rest(); f(); return state("그만 들었습니다. 세지 않습니다."); }
  stopSpeaking();
  $("heard").textContent = "";
  state("듣는 중");
  $("talk").textContent = "그만 듣기";
  const quiet = () => { clearTimeout(timer); timer = window.setTimeout(() => { const f = off; rest(); f?.(); add(""); state("15초 동안 말이 없어 멈췄습니다."); }, 15_000); };
  quiet();
  let ended = false;
  const f = listen("ko-KR", {
    onInterim: (t) => (quiet(), ($("heard").textContent = t)),
    onSpeech: () => state("듣는 중 · 말소리가 들어옵니다"),
    onFinal: (t) => { if (ended) return; ended = true; $("heard").textContent = t; rest(); add(t); state("인식 완료"); },
    onError: (e) => { if (ended) return; ended = true; rest(); if (e !== "denied" && e !== "no-mic") add(""); state({ denied: "마이크가 막혀 있습니다. 주소창 왼쪽에서 허용하세요.", "no-mic": "마이크를 찾지 못했습니다.", "no-speech": "말소리가 들어오지 않았습니다.", "not-understood": "말소리는 들어왔지만 알아듣지 못했습니다.", failed: "인식이 멈췄습니다." }[e]); },
    onEnd: () => { if (ended) return; ended = true; rest(); add(""); state("글이 나오지 않고 끝났습니다."); },
  });
  if (!ended) off = f;
  void micName().then((n) => n && ($("mic").textContent = `마이크: ${n}`));
};
$("next").onclick = () => { now = (now + 1) % SAY.length; draw(); };
$("get").onclick = async () => { $<HTMLButtonElement>("get").disabled = true; state("언어 자료를 내려받는 중 (10초에서 1분)"); await installVoice("ko-KR"); await check(); };
$("copy").onclick = async () => {
  await navigator.clipboard.writeText([$("sum").textContent, ...SAY.flatMap((s, i) => tries[i].map((t) => `${i + 1}. ${t.ok ? "○" : "×"}${t.byHand ? "(직접)" : ""} ${s.text} → ${t.heard || "(없음)"}`))].join("\n"));
  state("결과의 글을 복사했습니다. 붙여 넣기 전에는 아무 데도 가지 않습니다.");
};

async function check() {
  const s = await voiceSupport("ko-KR");
  state({ ready: "준비됐습니다. 문장을 고르고 누른 뒤 말하세요.", download: "한국어 언어 자료를 먼저 내려받으세요.", unsupported: "이 브라우저는 기기 안에서 한국어를 알아듣지 못합니다." }[s]);
  $<HTMLButtonElement>("talk").disabled = s !== "ready";
  $("get").hidden = s !== "download";
}
const voices = $<HTMLSelectElement>("voice");
function fill() {
  const l = localVoices("ko-KR"), first = VOICE_NAMES.map((n) => l.find((v) => v.name.includes(n))).find(Boolean) ?? l[0], keep = voices.value;
  voices.replaceChildren(...l.map((v) => new Option(v.name, v.name, false, v.name === (keep || first?.name))));
  $("novoice").hidden = l.length > 0;
}
speechSynthesis.addEventListener("voiceschanged", fill);
$("reads").replaceChildren(...READ.map((t) => {
  const li = el("li"), b = el("button", "듣기", "small");
  b.onclick = () => { if (!off) speak(howToRead(t), "ko-KR", () => {}, [voices.value]); };
  li.append(b, ` ${t}`, el("div", `읽는 법: ${howToRead(t)}`, "how"));
  return li;
}));
$("quiet").onclick = () => stopSpeaking();
fill();
draw();
void check();
