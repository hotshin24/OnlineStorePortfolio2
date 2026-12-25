/* 장면의 모양. 글은 content.js에만 둔다. steps = 화살표로 넘기는 단계의 수 */
(() => {
  const esc = (s) => String(s).replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[c]);
  /** 빈칸 [ ]이 남은 글은 화면에 내지 않는다 */
  const known = (s) => typeof s === "string" && s !== "" && !/\[\s*\]/.test(s);
  const t = (s) => (known(s) ? esc(s) : "");
  const tags = (s, deck) => {
    const run = s.run && (deck.runs[s.run] || s.run).split(" · ").filter(known).join(" · ");
    return `<p class="tags">${[s.state, run].filter(known).map((x) => `<span>${esc(x)}</span>`).join("")}</p>`;
  };

  window.SCENES = {
    opening: {
      steps: 2,
      html: (s) => `
        <div class="eyes">${["photo", "data", "net", "diff"].map((k, i) => `<div class="eye eye-${k}" style="--i:${i}"></div>`).join("")}</div>
        <p class="first">${t(s.first)}</p>
        <header class="strip"><h1>${t(s.headline)}</h1><p>${t(s.small)}</p></header>
        <ol class="plates">${s.eyes.map((e, i) => `<li class="plate plate-${i + 1}" style="--i:${i}"><b>${t(e.no)}</b><div><h2>${t(e.name)}</h2><p>${t(e.eye)}</p></div></li>`).join("")}</ol>`,
    },

    meeting: {
      steps: 3,
      html: (s, deck) => `
        <blockquote class="ask"><p>${t(s.question)}</p></blockquote>
        <div class="lead"><b>${t(s.lead)}</b><span class="split">${t(s.leadSplit)}</span><span class="gather">${t(s.leadGather)}</span></div>
        <ol class="helpers">${s.helpers.map((h, i) => `
          <li style="--i:${i};--s:${h.seconds}s"><i class="fill"></i>
            <h2>${t(h.name)}</h2>
            <ul>${h.looks.filter(known).map((l, k, a) => `<li style="--at:${((k + 0.75) / a.length).toFixed(3)}">${esc(l)}</li>`).join("")}</ul>
            <p class="state"><span class="on">${t(s.working)}</span><span class="off">${t(s.done)}</span></p>
          </li>`).join("")}</ol>
        <section class="sheet"><p class="count"><b>${t(s.reportNumber)}</b><span>${t(s.reportTitle)}</span></p>
          <ul>${s.report.filter(known).map((r) => `<li>${esc(r)}</li>`).join("")}</ul>
          <p class="closing">${t(s.closing)}</p></section>
        ${tags(s, deck)}`,
    },
  };
})();
