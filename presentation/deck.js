/* 넘기기, 시간, 시연 창, 대신할 녹화, 발표자 창, 예상 질문, PDF. 장면의 모양은 scenes.js, 글은 content.js */
(() => {
  const deck = window.DECK, local = window.LOCAL || { urls: {} }, stage = document.getElementById("stage"), bar = document.getElementById("bar"), clock = document.getElementById("clock");
  const arg = new URLSearchParams(location.search), root = document.documentElement;
  const kind = ["30", "18", "8"], pick = kind.find((v) => arg.has(v)) || deck.version;
  const row = Object.fromEntries(deck.plan.map(([id, ...t]) => [id, t[kind.indexOf(pick)] || 0]));
  const secs = (s) => row[s.id], look = (s) => s.look || s.id;
  const scenes = deck.plan.filter(([id]) => row[id] > 0).map(([id]) => { const s = deck.scenes.find((x) => x.id === id); if (!s) throw new Error(`차례표의 장이 없음: ${id}`); return s; }), total = scenes.reduce((a, s) => a + secs(s), 0);
  const asks = deck.questions.map((q, i) => ({ ...q, id: "question", no: i + 1 }));
  const extras = (deck.extras || []).map((q, i) => ({ ...q, id: "extra", no: i + 1 }));
  const steps = (s) => { const n = SCENES[look(s)].steps; return typeof n === "function" ? n(s) : n; };
  const show = (el, step) => { for (let k = 0; k < 9; k++) el.classList.toggle(`s${k}`, k <= step); el.dataset.step = step; };
  const make = (s, step) => {
    const el = document.createElement("section");
    el.className = `scene ${look(s)}`;
    el.innerHTML = SCENES[look(s)].html(s, deck);
    show(el, step);
    return el;
  };

  // 배포용(?share): 사용 권한을 확인하지 못한 옷 사진과 거기서 뽑은 그림을 우리 원단 이미지에서 뽑은 것으로 바꾼다
  if (arg.has("share")) root.classList.add("share");

  // PDF: index.html?print 를 열어 인쇄하면 장마다 단계별로 한 쪽씩, 끝에 예상 질문이 나온다 (?noqa면 질문을 뺀다)
  if (arg.has("print")) {
    root.classList.add("print");
    scenes.forEach((s) => { for (let k = 0; k < steps(s); k++) stage.append(make(s, k)); });
    if (!arg.has("noqa")) asks.forEach((s) => stage.append(make(s, 0)));
    // 움직임이 덜 끝난 순간이 찍히지 않게 모두 끝낸다
    const settle = () => document.getAnimations().forEach((a) => a.finish());
    settle(); addEventListener("load", settle); addEventListener("beforeprint", settle);
    return;
  }

  let at = 0, step = 0, ask = null, started = +sessionStorage.getItem("started") || 0, entered = 0, talk = null, typed = null, from = null, el;   // from: 시연 창을 열며 앞서간 장. B를 누르면 그 장의 녹화부터 보인다
  const spent = scenes.map(() => 0);
  const now = () => ask || scenes[at];
  const read = () => {
    const m = location.hash.match(/^#(\d+)(?:\.(\d+))?$/);
    at = m ? Math.min(scenes.length, Math.max(1, +m[1])) - 1 : 0;
    step = m && m[2] ? Math.min(steps(scenes[at]), +m[2]) - 1 : 0;
  };
  const draw = (fresh) => {
    if (fresh) { el = make(now(), 0); stage.replaceChildren(el); el.getBoundingClientRect(); }
    show(el, ask ? 0 : step);
    if (!ask) history.replaceState(null, "", `#${at + 1}.${step + 1}`);
    tell();
  };
  const leave = () => { if (started && entered && !ask) spent[at] += Date.now() - entered; entered = Date.now(); };
  const go = (i, k) => { const fresh = i !== at || ask; if (i !== at) leave(); ask = null; at = i; step = k; draw(fresh); };
  const closeOver = () => { const o = el.querySelector(".over"); if (o) o.remove(); return !!o; };
  // 새로 고쳐도 시간이 이어지게 이 탭에만 적어 둔다
  const begin = () => { started = entered = Date.now(); sessionStorage.setItem("started", started); };
  const next = () => {
    if (closeOver() || ask) return ask ? esc() : undefined;
    if (!started) begin();
    from = null;
    if (step + 1 < steps(scenes[at])) go(at, step + 1); else if (at + 1 < scenes.length) go(at + 1, 0);
  };
  const back = () => { if (closeOver()) return; if (ask) return esc(); if (step > 0) go(at, step - 1); else if (at > 0) go(at - 1, steps(scenes[at - 1]) - 1); };
  const section = (n) => { const i = scenes.findIndex((s) => s.section === n); if (i >= 0) { go(i, 0); draw(true); } };
  const esc = () => { root.classList.remove("black"); if (closeOver()) return; if (ask) { ask = null; draw(true); } };
  const jump = (list, n) => { if (list[n - 1]) { leave(); ask = list[n - 1]; draw(true); } };

  // 시연 창: 주소는 저장소 밖의 media/local.js에 둔다. 창을 바꾸거나 닫으면 이 화면이 같은 장, 같은 단계로 있다
  const demo = (k) => {
    const name = (now().demo || [])[k], url = name && local.urls[name];
    if (!url) return backup();
    window.open(url, `demo-${name}`);
    const to = scenes.findIndex((s) => s.id === now().thenGo);
    if (to > at) { from = [at, step]; go(to, 0); }
  };
  // 대신할 것: 녹화가 없으면 사진으로, 둘 다 없으면 그 장의 그림을 그대로 둔다. 무엇인지 늘 글자로 보인다
  const backup = (nth = 0) => {
    if (closeOver()) return;
    const b = (now().backup || [])[nth];
    if (!b) return;
    const o = document.createElement("div"), m = document.createElement(/\.(mp4|webm|mov)$/.test(b.file) ? "video" : "img"), p = document.createElement("p");
    o.className = "over"; o.hidden = true;
    p.textContent = b.label.split(" · ").filter((x) => !/\[\s*\]/.test(x)).join(" · ");
    m.onerror = () => { o.remove(); backup(nth + 1); };
    m.onloadeddata = m.onload = () => { o.hidden = false; };
    m.muted = !b.sound; m.src = `media/${b.file}${b.marks ? `#t=${b.marks[0]}` : ""}`;   // 표지와 기다림을 건너뛰고 첫 회차부터
    o.marks = b.marks; if (b.marks) o.classList.add("room");
    o.append(m, p); el.append(o);
    if (m.play) m.play().catch(() => { m.muted = true; m.play().catch(() => {}); });   // 소리를 막으면 소리 없이
  };

  // 시간
  const gone = () => (started ? Math.floor((Date.now() - started) / 1000) : 0);
  const mmss = (s) => `${s < 0 ? "-" : ""}${Math.floor(Math.abs(s) / 60)}:${String(Math.floor(Math.abs(s) % 60)).padStart(2, "0")}`;
  const due = (i) => scenes.slice(0, i).reduce((a, s) => a + secs(s), 0);

  // 발표자 창: 글은 textContent로만 넣는다
  const put = (id, text) => { talk.document.getElementById(id).textContent = text; };
  const tell = () => {
    if (!talk || talk.closed) return;
    const s = now(), notes = [...(s.notes || []), ...(s.cancel ? [s.cancel.note] : [])];
    put("t", mmss(total - gone()));
    put("w", (total === pick * 60 ? "" : `★ 차례표의 합이 ${mmss(total)} (바라는 것 ${pick}:00)  ·  `) + (ask ? `${ask.id === "extra" ? "추가 시연" : "예상 질문"} ${ask.no}` : `${deck.sections[s.section - 1]}  ·  ${at + 1}/${scenes.length}장 ${step + 1}/${steps(s)}  ·  이 장은 ${mmss(due(at))} ~ ${mmss(due(at) + secs(s))}, 지금 ${mmss(gone())}`));
    put("n", ask ? `${ask.a ? `${ask.a}. ` : ""}${notes[0] || ""}` : `${step === 0 && s.bridge && s.bridge[pick] ? `${s.bridge[pick]} / ` : ""}${notes[step] || ""}`);
    put("x", !ask && notes[step + 1] ? `다음: ${notes[step + 1]}` : "");
    put("d", [s.demo && `D 시연 창: ${s.demo.map((d, i) => `${i ? "⇧" : ""}D ${d}${local.urls[d] ? "" : " (주소 없음)"}`).join(", ")}`, s.ifStuck && `막히면: ${s.ifStuck}`, from && `B: 앞 장(${scenes[from[0]].id})의 녹화부터. 닫고 → 를 누르면 이 장으로`].filter(Boolean).join("\n"));
  };
  const popup = (name, html, title) => {
    const w = window.open("", name, "width=960,height=760");
    if (!w) return null;
    w.document.body.innerHTML = html;
    w.document.body.style.cssText = "font-family:sans-serif;margin:28px;line-height:1.55";
    w.document.title = title;
    w.document.onkeydown = keys;
    return w;
  };
  const speaker = () => {
    const list = asks.map(() => "<li></li>").join("");
    talk = popup("talk", `<p id="t" style="font:700 72px sans-serif;margin:0"></p><p id="w" style="color:#666"></p><p id="n" style="font-size:28px"></p><p id="x" style="font-size:19px;color:#777"></p><p id="d" style="white-space:pre-line;background:#ffff99;padding:0 12px;font-size:18px"></p><details><summary>추가 시연 (E, 번호, 엔터)</summary><ol>${extras.map(() => "<li></li>").join("")}</ol></details><details><summary>예상 질문 (Q, 번호, 엔터)</summary><ol>${list}</ol></details>`, "발표자 글");
    if (talk) { talk.document.querySelectorAll("li").forEach((li, i) => { li.textContent = [...extras, ...asks][i].q; }); tell(); }
  };
  // 리허설: 장마다 쓴 시간과 계획
  const log = () => {
    leave();
    const w = popup("log", "<table cellpadding='8'></table>", "리허설 시간");
    if (!w) return;
    const rows = [["장", "계획", "쓴 시간", "차이"], ...scenes.map((s, i) => { const u = Math.round(spent[i] / 1000); return [`${i + 1}. ${s.id}`, mmss(secs(s)), mmss(u), u ? mmss(u - secs(s)) : ""]; }), ["모두", mmss(total), mmss(gone()), mmss(gone() - total)]];
    rows.forEach((r) => { const tr = w.document.createElement("tr"); r.forEach((c) => { const td = w.document.createElement("td"); td.textContent = c; tr.append(td); }); w.document.querySelector("table").append(tr); });
  };
  const full = () => (document.fullscreenElement ? document.exitFullscreen() : root.requestFullscreen());

  function keys(e) {
    if (e.metaKey || e.ctrlKey || e.altKey) return;
    // 한글 입력 상태에서도 되게 글자가 아니라 자판의 자리로 읽는다 (B가 "ㅠ"로 들어온다)
    const k = /^Key[A-Z]$/.test(e.code) ? e.code[3].toLowerCase() : /^(Digit|Numpad)\d$/.test(e.code) ? e.code.slice(-1) : e.code === "Period" ? "." : e.code === "NumpadEnter" ? "Enter" : e.key.length === 1 ? e.key.toLowerCase() : e.key;
    let f;
    const film = el.querySelector(".over"), mark = film && film.marks && film.marks[k - 1];
    if (mark !== undefined && mark !== false && mark !== null) f = () => { film.firstChild.currentTime = mark; };   // 녹화 안에서 회차로
    else if (typed) {   // Q나 E 다음의 번호
      if (/^\d$/.test(k)) { typed.n += k; f = () => {}; } else { const { list, n } = typed; typed = null; f = k === "Enter" ? () => jump(list, +n) : () => {}; }
    } else f = { ArrowRight: next, " ": next, PageDown: next, Enter: next, ArrowLeft: back, PageUp: back, Escape: esc,
      Home: () => go(0, 0), End: () => go(scenes.length - 1, steps(scenes[scenes.length - 1]) - 1),
      f: full, n: speaker, b: () => { if (from) { const [i, n] = from; from = null; go(i, n); } backup(); }, d: () => demo(e.shiftKey ? 1 : 0), l: log, q: () => { typed = { list: asks, n: "" }; }, e: () => { typed = { list: extras, n: "" }; }, ".": () => root.classList.toggle("black"),
      t: () => { clock.hidden = !clock.hidden; }, r: () => { begin(); spent.fill(0); tick(); } }[k] || (/^[1-6]$/.test(k) ? () => section(+k) : null);
    if (f) { e.preventDefault(); f(); }
  }
  document.addEventListener("keydown", keys);
  stage.addEventListener("click", next);
  window.addEventListener("hashchange", () => { read(); draw(true); });

  const widths = deck.sections.map((_, i) => scenes.filter((s) => s.section === i + 1).reduce((a, s) => a + secs(s), 0));
  bar.innerHTML = widths.map((w) => `<i style="flex:${w}"><b></b></i>`).join("");
  const tick = () => {
    let g = gone();
    widths.forEach((w, i) => { bar.children[i].firstChild.style.width = `${w ? Math.max(0, Math.min(1, g / w)) * 100 : 0}%`; g -= w; });
    clock.textContent = mmss(total - gone());
    tell();
  };
  setInterval(tick, 1000);
  // 결과로 그리는 장이 떠 있는 동안 새 결과가 왔는지 1초마다 본다. 왔으면 그 단계를 새 결과로 다시 그린다
  setInterval(() => {
    const name = now().live, was = name && (window.RUN || {})[name];
    if (!name) return;
    const x = document.createElement("script");
    x.src = `media/run/${name}.js?${Date.now()}`;
    x.onload = () => { x.remove(); const r = window.RUN[name]; if ((!was || r.at !== was.at) && now().live === name) draw(true); };
    x.onerror = () => x.remove();
    document.head.append(x);
  }, 1000);
  const fit = () => root.style.setProperty("--fit", Math.min(innerWidth / 1920, innerHeight / 1080));
  addEventListener("resize", fit);
  fit(); read(); draw(true); tick();
})();
