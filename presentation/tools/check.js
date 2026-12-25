/* check.sh가 화면에 끼워 넣는 점검. 저장소의 화면에는 들어가지 않는다 */
(async () => {
  const bad = [], note = {}, wait = (ms) => new Promise((r) => setTimeout(r, ms));
  const st = document.createElement("style");
  st.textContent = "*,*::before,*::after{transition:none!important;animation-duration:.001s!important;animation-delay:0s!important}";
  document.head.append(st);
  const key = (k, o = {}) => { document.dispatchEvent(new KeyboardEvent("keydown", { key: k, cancelable: true, ...o })); return location.hash; };
  const ok = (name, got, want) => { if (String(got) !== String(want)) bad.push(`${name}: ${got} (바라는 것 ${want})`); };
  const scene = () => document.querySelector(".scene");
  // 누르는 것
  key("Home"); ok("Home", location.hash, "#1.1"); ok("오른쪽", key("ArrowRight"), "#1.2"); ok("왼쪽", key("ArrowLeft"), "#1.1");
  key("4"); ok("4구역", DECK.scenes.find((s) => scene().className.includes(s.id)).section, 4);
  const here = location.hash;
  key("q"); key("1"); key("2"); key("Enter"); ok("질문 12", scene().querySelector("h2").textContent, DECK.questions[11].q);
  key("Escape"); ok("질문에서 돌아옴", location.hash + scene().className.includes("question"), here + "false");
  key("q"); key("9"); key("9"); key("Enter"); ok("없는 질문", scene().className.includes("question"), false);
  key("e"); key("2"); key("Enter"); ok("추가 시연 2", scene().querySelector("h2").textContent, DECK.extras[1].q); key("Escape");
  key("."); ok("검은 화면", document.documentElement.classList.contains("black"), true); key(".");
  // 대신할 것: 없는 파일이면 그 장을 그대로 두고, 있는 것이면 덮었다가 같은 자리로
  const on = (id) => DECK.plan.some((p) => p[0] === id && p[["30", "18", "8"].indexOf(location.search.slice(1) || DECK.version) + 1] > 0), room = on("meeting") ? "meeting" : "council";   // 켜 둔 회의 장
  const real = DECK.scenes.find((s) => s.id === room);
  while (!scene().className.includes(room)) key("ArrowRight");
  const at = location.hash;
  real.backup = [{ file: "없음.mp4", label: "" }]; key("b"); await wait(400); ok("없는 녹화", !!scene().querySelector(".over"), false);
  real.backup = [{ file: "없음.mp4", label: "녹화 · [ ]" }, { file: "eye_photo.jpg", label: "저장한 화면" }];
  key("b"); await wait(900); const o = scene().querySelector(".over");
  ok("사진으로 넘어감", o && !o.hidden && o.textContent, "저장한 화면"); key("ArrowRight"); ok("닫으면 같은 자리", location.hash + !!scene().querySelector(".over"), at + "false");
  // 새 결과가 오면 넘기지 않아도 점이 켜진다
  key("Home"); while (!scene().className.includes("race")) key("ArrowRight"); key("ArrowRight"); key("ArrowRight");
  delete window.RUN.race; const was = location.hash; await wait(1800); ok("새 결과를 읽음", !!scene().querySelector(".crowd .ok") && !!window.RUN.race, true); ok("읽은 뒤의 자리", location.hash, was);
  // 모든 장, 모든 단계
  key("Home"); let pages = 0, prev = "";
  while (location.hash !== prev) {
    prev = location.hash; pages++; await wait(80); document.getAnimations().forEach((a) => { try { a.finish(); } catch { a.cancel(); } });
    const f = document.getElementById("stage").getBoundingClientRect(), z = f.width / 1920;
    const w = document.createTreeWalker(scene(), NodeFilter.SHOW_TEXT);
    for (let n; (n = w.nextNode());) {
      if (!n.data.trim()) continue;
      const e = n.parentElement, c = getComputedStyle(e);
      let on = c.visibility !== "hidden", clip = null;
      for (let p = e; p && p !== scene(); p = p.parentElement) { const q = getComputedStyle(p); if (+q.opacity < .1 || q.display === "none") on = false; if (/inset\(0(px)? 50%|inset\(0(px)? 100%|100%/.test(q.clipPath)) on = false; if (q.overflow === "hidden") clip = clip || p; }
      if (!on) continue;
      const r = document.createRange(); r.selectNodeContents(n); const b = r.getBoundingClientRect();
      if (b.right < f.left || b.left > f.right || b.top > f.bottom || b.bottom < f.top) continue;   // 아직 들어오지 않은 것
      const op = scene().querySelector(".opener");
      if (op && scene().dataset.step === "0" && !op.contains(e)) continue;
      if (/\[\s*\]/.test(n.data)) bad.push(`${prev} 빈칸이 보임: ${n.data.trim()}`);
      if (parseFloat(c.fontSize) < 28) bad.push(`${prev} 작은 글자 ${c.fontSize}: ${n.data.trim()}`);
      if (b.left < f.left - 2 || b.right > f.right + 2 || b.top < f.top - 40 * z || b.bottom > f.bottom + 14 * z) bad.push(`${prev} 화면 밖: ${n.data.trim()} (${[b.left, b.top, b.right, b.bottom].map((x) => Math.round(x / z))})`);
      if (clip) { const k = clip.getBoundingClientRect(); if (b.right > k.right + 2) bad.push(`${prev} 칸에서 잘림: ${n.data.trim()}`); }
    }
    key("ArrowRight");
  }
  note.pages = pages; note.size = `${innerWidth}×${innerHeight}`;
  note.net = performance.getEntriesByType("resource").filter((r) => /^https?:/.test(r.name)).length;
  document.body.innerHTML = "";
  const p = document.createElement("pre"); p.id = "result"; p.textContent = JSON.stringify({ ...note, bad }, null, 1); document.body.append(p);
})();
