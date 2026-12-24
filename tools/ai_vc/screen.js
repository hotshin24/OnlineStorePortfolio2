// 화면 요약 (브라우저 안에서 도는 함수). 구현 명세 4장 #11-A "화면을 고르는 규칙" ①~⑦. 모델을 부르지 않는다.
// 돌려주는 것: { text, actions:[{id,kind,label}], els:[요소], omitted, full }. 요소에 표시를 남기지 않는다(앱 화면을 바꾸지 않으려고).
export const summarize = (opt) => {
  const { keyboard = false, chrome = false, page = 0, maxActions = 60, clip = 120 } = opt;
  const vis = (e) => { const r = e.getBoundingClientRect(), s = getComputedStyle(e); return r.right > 0 && r.left < innerWidth && r.width > 0 && r.height > 0 && s.visibility !== "hidden" && s.display !== "none" && !e.closest("[aria-hidden=true],[inert]"); };
  const cut = (t) => { t = (t || "").replace(/\s+/g, " ").trim(); return t.length > clip ? t.slice(0, clip) + "…" : t; };
  const byIds = (ids) => (ids || "").split(/\s+/).map((i) => document.getElementById(i)?.textContent || "").join(" ");
  const name = (e) => cut(byIds(e.getAttribute("aria-labelledby")) || e.getAttribute("aria-label") || (e.labels?.length ? [...e.labels].map((l) => l.textContent).join(" ") : "") || e.innerText || e.querySelector?.("img")?.alt || e.placeholder || e.title);
  const open = [...document.querySelectorAll("dialog[open],[role=dialog]")].filter(vis);
  const root = open.at(-1) || document.body;                                                                 // ① 창이 열려 있으면 그 안만
  const menuOpen = !!document.querySelector('header [aria-expanded="true"]');                                 // 펼친 메뉴는 머리말이어도 보여 준다. 본문은 다음에
  const inChrome = (e) => root === document.body && !!e.closest("header,footer");
  const alerts = [...document.querySelectorAll("[role=alert],[role=status],[aria-live]")].filter(vis).map((e) => cut(e.innerText)).filter(Boolean);   // ② 언제나
  const SEL = "a[href],button,input:not([type=hidden]),textarea,select,[role=combobox],[role=option],[role=tab],[role=checkbox],[role=radio],summary";
  const lines = [], acts = [], els = []; let omitted = 0, total = 0;
  const all = [...root.querySelectorAll(`h1,h2,h3,p,dt,dd,th,td,li,${SEL}`)].filter(vis);
  const start = keyboard ? Math.max(0, all.indexOf(document.activeElement)) : 0; let kbd = 0;
  for (const [i, e] of all.entries()) {
    if (menuOpen && root === document.body && !e.closest("header")) { omitted++; continue; }
    if (inChrome(e) && !chrome && !(menuOpen && e.closest("header"))) { omitted++; continue; }                                                     // ⑥
    const act = e.matches(SEL);
    // ④ 한 번에 단추·링크 60개까지(상품 약 12개). [더 보기]는 그다음 60개. 상품 수와 단추 수를 따로 세면 경계의 상품이 사라진다
    const skip = keyboard ? false : act && total++ < page * maxActions || !act && total <= page * maxActions && page > 0; if (skip) continue;
    if (!act) {
      if (e.querySelector(SEL) || (e.matches("li") && e.querySelector("p,h2,h3,dt,li"))) continue;           // 누를 것은 따로 적음
      const t = cut(e.innerText); if (t && lines.at(-1) !== t) lines.push(/^H/.test(e.tagName) ? `# ${t}` : t); continue;
    }
    if (e.matches("[role=option]") && !e.closest("[role=listbox]")) continue;
    const role = e.getAttribute("role") || { A: "link", BUTTON: "button", SELECT: "select", TEXTAREA: "textbox", SUMMARY: "button" }[e.tagName] || (/checkbox|radio/.test(e.type) ? e.type : "textbox");
    const st = []; if (e.disabled || e.getAttribute("aria-disabled") === "true") st.push("disabled"); if (e.checked || e.getAttribute("aria-checked") === "true") st.push("checked");
    if (e.getAttribute("aria-selected") === "true" || e.getAttribute("aria-pressed") === "true") st.push("selected"); if (e.getAttribute("aria-expanded") === "true") st.push("open"); if (e.getAttribute("aria-invalid") === "true") st.push("invalid");
    if (role === "textbox" && e.value) st.push(e.type === "password" ? "filled" : `value=${cut(e.value)}`); if (document.activeElement === e) st.push("FOCUS");
    const label = `${role} "${name(e) || "(no name)"}"${st.length ? ` [${st.join(", ")}]` : ""}`;
    if (keyboard) { if (i < start || kbd >= 16) { omitted++; continue; } kbd++; lines.push(label); continue; }    // 키보드 전용: 지금 초점과 그다음 15개
    if (acts.length >= maxActions) { omitted++; continue; }
    const id = `a${acts.length + 1}`; lines.push(`${id} ${label}`); els.push(e);
    acts.push({ id, kind: role === "textbox" && !e.readOnly ? "type" : role === "select" ? "select" : "click", label, disabled: st.includes("disabled") });
  }
  const f = document.activeElement;
  const text = [`URL ${location.pathname}${location.search}`, root === document.body ? "" : "(a dialog is open)", ...alerts.map((a) => `! ${a}`), ...(keyboard ? [`focus: ${f && f !== document.body ? name(f) || f.tagName : "page start"}`] : []), ...lines, omitted ? `(${omitted} more items not shown)` : ""].filter(Boolean).join("\n");  // ⑦
  return { text, actions: acts, els, omitted, full: document.body.innerText };
};
