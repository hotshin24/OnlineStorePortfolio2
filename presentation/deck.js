/* 넘기기, 시간, 발표자 창, PDF. 장면의 모양은 scenes.js, 글은 content.js */
(() => {
  const deck = window.DECK, stage = document.getElementById("stage"), bar = document.getElementById("bar"), clock = document.getElementById("clock");
  const total = deck.sections.reduce((a, s) => a + s.minutes, 0) * 60;
  const steps = (i) => SCENES[deck.scenes[i].id].steps;
  const make = (i, step) => {
    const s = deck.scenes[i], el = document.createElement("section");
    el.className = `scene ${s.id}`;
    el.innerHTML = SCENES[s.id].html(s, deck);
    show(el, step);
    return el;
  };
  const show = (el, step) => { for (let k = 0; k < 9; k++) el.classList.toggle(`s${k}`, k <= step); el.dataset.step = step; };

  // 배포용(?share): 사용 권한을 확인하지 못한 옷 사진과 거기서 뽑은 그림을 우리 원단 이미지에서 뽑은 것으로 바꾼다
  if (new URLSearchParams(location.search).has("share")) document.documentElement.classList.add("share");

  // PDF: index.html?print 를 열어 인쇄하면 장마다 단계별로 한 쪽씩 나온다
  if (new URLSearchParams(location.search).has("print")) {
    document.documentElement.classList.add("print");
    deck.scenes.forEach((_, i) => { for (let k = 0; k < steps(i); k++) stage.append(make(i, k)); });
    return;
  }

  let at = 0, step = 0, started = 0, talk = null, el;
  const read = () => {
    const m = location.hash.match(/^#(\d+)(?:\.(\d+))?$/);
    at = m ? Math.min(deck.scenes.length, Math.max(1, +m[1])) - 1 : 0;
    step = m && m[2] ? Math.min(steps(at), +m[2]) - 1 : 0;
  };
  const draw = (fresh) => {
    if (fresh) { el = make(at, 0); stage.replaceChildren(el); el.getBoundingClientRect(); }
    show(el, step);
    history.replaceState(null, "", `#${at + 1}.${step + 1}`);
    tell();
  };
  const go = (i, k) => { const fresh = i !== at; at = i; step = k; draw(fresh); };
  const next = () => { if (!started) started = Date.now(); if (step + 1 < steps(at)) go(at, step + 1); else if (at + 1 < deck.scenes.length) go(at + 1, 0); };
  const back = () => { if (step > 0) go(at, step - 1); else if (at > 0) go(at - 1, steps(at - 1) - 1); };
  const section = (n) => { const i = deck.scenes.findIndex((s) => s.section === n); if (i >= 0) { at = -1; go(i, 0); } };
  const left = () => total - (started ? Math.floor((Date.now() - started) / 1000) : 0);
  const mmss = (s) => `${s < 0 ? "-" : ""}${Math.floor(Math.abs(s) / 60)}:${String(Math.abs(s) % 60).padStart(2, "0")}`;

  // 발표자 창: 글은 textContent로만 넣는다
  const tell = () => {
    if (!talk || talk.closed) return;
    const s = deck.scenes[at], d = talk.document;
    d.getElementById("t").textContent = mmss(left());
    d.getElementById("w").textContent = `${deck.sections[s.section - 1].name}  ·  ${at + 1}장 ${step + 1}/${steps(at)}`;
    d.getElementById("n").textContent = (s.notes || [])[step] || "";
    d.getElementById("x").textContent = (s.notes || [])[step + 1] ? `다음: ${s.notes[step + 1]}` : "";
  };
  const speaker = () => {
    talk = window.open("", "talk", "width=900,height=700");
    if (!talk) return;
    talk.document.body.innerHTML = '<p id="t" style="font:700 72px sans-serif;margin:0"></p><p id="w" style="font:18px sans-serif;color:#666"></p><p id="n" style="font:30px/1.6 sans-serif"></p><p id="x" style="font:20px/1.6 sans-serif;color:#777"></p>';
    talk.document.title = "발표자 글";
    talk.document.onkeydown = keys;
    tell();
  };
  // 녹화: 장의 video에 파일 이름이 있으면 V로 틀고 다시 V로 닫는다. 실행 표지는 녹화 위에도 보인다
  const video = () => {
    const on = el.querySelector("video"), file = deck.scenes[at].video;
    if (on) return on.remove();
    if (!file) return;
    const v = document.createElement("video");
    Object.assign(v, { src: `media/${file}`, muted: true, controls: false, onended: () => v.remove(), onerror: () => v.remove() });
    el.insertBefore(v, el.querySelector(".tags"));
    v.play();
  };
  const full = () => (document.fullscreenElement ? document.exitFullscreen() : document.documentElement.requestFullscreen());
  function keys(e) {
    if (e.metaKey || e.ctrlKey || e.altKey) return;
    const f = { ArrowRight: next, " ": next, PageDown: next, Enter: next, ArrowLeft: back, PageUp: back, Home: () => { at = -1; go(0, 0); }, End: () => { at = -1; go(deck.scenes.length - 1, steps(deck.scenes.length - 1) - 1); },
      f: full, F: full, n: speaker, N: speaker, v: video, V: video, t: () => { clock.hidden = !clock.hidden; }, r: () => { started = Date.now(); tick(); } }[e.key] || (/^[1-6]$/.test(e.key) ? () => section(+e.key) : null);
    if (f) { e.preventDefault(); f(); }
  }
  document.addEventListener("keydown", keys);
  stage.addEventListener("click", next);
  window.addEventListener("hashchange", () => { read(); draw(true); });

  bar.innerHTML = deck.sections.map((s) => `<i style="flex:${s.minutes}"><b></b></i>`).join("");
  const tick = () => {
    let gone = total - left();
    deck.sections.forEach((s, i) => { const m = s.minutes * 60; bar.children[i].firstChild.style.width = `${Math.max(0, Math.min(1, gone / m)) * 100}%`; gone -= m; });
    clock.textContent = mmss(left());
    tell();
  };
  setInterval(tick, 1000);
  const fit = () => document.documentElement.style.setProperty("--fit", Math.min(innerWidth / 1920, innerHeight / 1080));
  addEventListener("resize", fit);
  fit(); read(); draw(true); tick();
})();
