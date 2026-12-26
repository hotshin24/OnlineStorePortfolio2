// 실제 모델 자리의 화면 파일에만 넣는다(앱의 코드는 그대로). 맨 위의 띠에 남은 횟수를 보이고, 때의 이름과 시각만 곁다리에 보낸다.
// 말한 글, 고친 글, 답은 읽지 않는다: 여기서 보는 것은 data-voice의 상태 이름과 브라우저가 알리는 말소리의 시작과 끝뿐이다
(() => {
  const AT = "http://127.0.0.1:5197", put = (name) => void fetch(`${AT}/t`, { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ name, at: Date.now() }) }).catch(() => {});
  for (const k of ["SpeechRecognition", "webkitSpeechRecognition"]) if (window[k]) { const real = window[k];
    window[k] = new Proxy(real, { construct(t, a) { const r = new t(...a); r.addEventListener?.("speechend", () => put("말한 끝")); r.addEventListener?.("error", () => put("실패")); return r; }, get(t, p) { const v = Reflect.get(t, p); return typeof v === "function" && p !== "prototype" ? v.bind(t) : v; } }); }
  if (window.speechSynthesis) { const s = window.speechSynthesis, speak = s.speak.bind(s); s.speak = (u) => { u.addEventListener?.("start", () => put("소리 시작")); u.addEventListener?.("end", () => put("소리 끝")); speak(u); }; }
  let was = "", edited = false;
  const step = (to) => { if (to === was) return; const from = was; was = to;
    if (to === "listening") { edited = false; put("말하기 누름"); } else if (to === "confirm") put("글이 됨"); else if (to === "sending" || (to === "waiting" && from !== "sending")) put("보냄");
    else if (from === "waiting" || from === "sending") put(document.querySelector('input[name="waiting-request"]') ? "되물음" : "답 도착"); };
  const seen = () => { const v = document.querySelector("section[data-voice]")?.getAttribute("data-voice"); if (v) step(v); };
  addEventListener("DOMContentLoaded", () => {
    new MutationObserver(seen).observe(document.body, { subtree: true, childList: true, attributes: true, attributeFilter: ["data-voice"] });
    document.addEventListener("input", (e) => { if (was === "confirm" && !edited && e.target?.tagName === "TEXTAREA") { edited = true; put("글로 고침"); } }, true);
    const bar = document.getElementById("seat-bar"), tell = async () => { let t = "남은 횟수를 확인하지 못함"; try { const r = await fetch(`${AT}/left`), x = r.ok ? await r.json() : null; if (x) t = (x.closed ? "한도에 닿아 닫힘" : `남은 질문 ${x.left} / ${x.runs}번`) + ` · 쓴 금액 어림 $${x.usd} / $${x.max}` + (x.real ? "" : " · 연습"); } catch { /* 위의 말 그대로 */ } if (bar) bar.textContent = `${bar.dataset.kind} · ${t} · 자료는 시험용 DB`; };
    void tell(); setInterval(() => void tell(), 3000);
  });
})();
