/* offline.sh가 끼워 넣는 점검: 미디어도 시연 주소도 없는 채로 처음부터 끝까지. 글자 크기와 명암도 함께 잰다 */
(async () => {
  const bad = [], small = {}, wait = (ms) => new Promise((r) => setTimeout(r, ms));
  addEventListener("error", (e) => { if (e.message) bad.push(`오류: ${e.message}`); }); addEventListener("unhandledrejection", (e) => bad.push(`오류: ${e.reason}`));
  const st = document.createElement("style"); st.textContent = "*,*::before,*::after{transition:none!important;animation-duration:.001s!important;animation-delay:0s!important}"; document.head.append(st);
  const press = (code, key, o = {}) => document.dispatchEvent(new KeyboardEvent("keydown", { code, key, cancelable: true, ...o })), scene = () => document.querySelector(".scene");
  const rgb = (c) => { const m = c.match(/[\d.]+/g).map(Number); return m.length > 3 ? m : [...m, 1]; }, lum = ([r, g, b]) => [r, g, b].map((v) => { v /= 255; return v <= .03928 ? v / 12.92 : ((v + .055) / 1.055) ** 2.4; }).reduce((a, v, i) => a + v * [.2126, .7152, .0722][i], 0);
  press("Home", "Home"); const first = location.hash; let pages = 0, prev = "";
  press("KeyD", "ㅇ"); press("KeyB", "ㅠ");   // 한글 입력 상태의 글쇠
  press("Period", "."); if (!document.documentElement.classList.contains("black")) bad.push("검은 화면이 안 됨"); press("Period", ".");
  press("KeyQ", "ㅂ"); press("Digit3", "3"); press("Enter", "Enter"); if (!scene().className.includes("question")) bad.push("한글 입력 상태에서 Q가 안 됨"); press("Escape", "Escape");
  if (location.hash !== first) bad.push("처음 자리로 돌아오지 않음");
  while (location.hash !== prev) {
    prev = location.hash; pages++; await wait(60);
    press("KeyB", "ㅠ"); await wait(120); if (scene().querySelector(".over:not([hidden])")) bad.push(`${prev} 없는 녹화가 덮음`); if (location.hash !== prev) bad.push(`${prev} B를 누르자 ${location.hash}로 감`);
    document.getAnimations().forEach((a) => { try { a.finish(); } catch { a.cancel(); } });
    if (!scene().innerText.trim()) bad.push(`${prev} 글이 하나도 없음`);
    const w = document.createTreeWalker(scene(), NodeFilter.SHOW_TEXT), id = scene().className.split(" ")[1];
    for (let n; (n = w.nextNode());) {
      if (!n.data.trim()) continue; const e = n.parentElement, c = getComputedStyle(e); let on = c.visibility !== "hidden", back = null, op = 1;
      for (let p = e; p; p = p.parentElement) { const q = getComputedStyle(p); op *= +q.opacity; if (q.display === "none" || /100%/.test(q.clipPath)) on = false; if (!back) { const b = rgb(q.backgroundColor); if (b[3] > .9) back = b; else if (q.backgroundImage !== "none") back = "그림"; } }
      if (!on || op < .1) continue; const px = parseFloat(c.fontSize), f = rgb(c.color); let k = null;
      if (back && back !== "그림") { const m = f.slice(0, 3).map((v, i) => v * op * f[3] + back[i] * (1 - op * f[3])), a = lum(m), b = lum(back); k = (Math.max(a, b) + .05) / (Math.min(a, b) + .05); }
      const need = px >= 32 ? 3 : 4.5;
      if (k && k < need) bad.push(`${prev} ${id} 명암 ${k.toFixed(1)}:1 (${px}px) ${n.data.trim().slice(0, 30)}`);
      if (px < 40) (small[px] = small[px] || new Set()).add(`${id}: ${n.data.trim().slice(0, 40)}`);
    }
    press("ArrowRight", "ArrowRight");
  }
  const out = { pages, bad: [...new Set(bad)], small: Object.fromEntries(Object.entries(small).map(([k, v]) => [k, [...v]])) };
  document.body.innerHTML = ""; const p = document.createElement("pre"); p.id = "result"; p.textContent = JSON.stringify(out, null, 1); document.body.append(p);
})();
