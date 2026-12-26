#!/usr/bin/env node
/* 세 판의 대본을 소리 내어 읽는 속도로 셈한다. node tools/timing.js [초당 음절, 처음 값 4.5]
 * 말: 음절 ÷ 속도 + 문장마다 0.4초 쉼. 숫자는 읽는 소리로 푼다(5,767 → 오천칠백육십칠). 괄호 안은 읽지 않는다.
 * 손: 누르고 기다리는 시간의 어림(ACT). 잰 값이 아니므로 리허설(L)로 잰 뒤 고친다.
 * 조건이 붙은 말("테스트 모델이면", "잘못 읽으면")은 합에서 빼고 "더할 수 있는 말"로 따로 적는다. */
const fs = require("fs"), path = require("path"), vm = require("vm");
const box = { window: {} }; vm.runInNewContext(fs.readFileSync(path.join(__dirname, "../content.js"), "utf8"), box);
const D = box.window.DECK, SPEED = +process.argv[2] || 4.5, PICK = ["30", "18", "8"];
const ACT = { opening: [6, 6, 5], design: [8, 8, 0], order: [110, 95, 45], leave: [15, 0, 0], privacy: [30, 0, 0], stats: [35, 0, 0], race: [30, 25, 25], twice: [20, 0, 0], returned: [45, 30, 0], silent: [8, 0, 0], deadlock: [10, 8, 0], rules: [15, 8, 0], inside: [4, 4, 0], photo: [18, 18, 12], price: [18, 0, 0], meeting: [55, 50, 50], hacds: [6, 6, 4], council: [100, 95, 95], trace: [25, 15, 12], down: [95, 30, 0], lies: [6, 5, 0], lapse: [12, 10, 0], makers: [4, 0, 0], judged: [10, 10, 10], journey: [10, 10, 6], closing: [10, 10, 10] };
const read = (n) => { const d = "영일이삼사오육칠팔구", u = ["", "십", "백", "천"]; if (!+n) return "영"; let out = "", s = String(+n), big = ["", "만", "억"]; for (let g = 0; s.length; g++) { const p = s.slice(-4); s = s.slice(0, -4); let t = ""; [...p].forEach((c, i) => { const k = p.length - 1 - i; if (+c) t += (c === "1" && k ? "" : d[c]) + u[k]; }); if (t) out = t + big[g] + out; } return out; };
const syl = (t) => (t.replace(/(\d[\d,]*)/g, (x) => read(x.replace(/,/g, ""))).replace(/AI/g, "에이아이").replace(/DB/g, "디비").replace(/five/gi, "파이브").match(/[가-힣]/g) || []).length;
const IF = /\((?=[^)]*(?:이면|으면|아니면|않으면|있으면|기다리면|했으면)\))[^)]*\)/;
const cut = (note, v, on) => {   // 이 판에서 실제로 하는 말과, 조건이 붙은 말
  let say = [], maybe = [];
  for (let seg of note.split(" / ").flatMap((x) => { const m = x.match(IF); return m && m.index > 0 ? [x.slice(0, m.index), x.slice(m.index)] : [x]; })) {
    if (new RegExp(`\\([^)]*${v}분판은 (뺌|말없이|이 화면을)[^)]*\\)`).test(seg)) continue;
    const last = new RegExp(`${v}분판은 마지막 문장을 뺌`).test(seg), stop = new RegExp(`${v}분판은 여기서 다음으로`).test(seg), cond = (seg.match(IF) || [])[0];
    let t = seg.replace(/\([^)]*\)/g, "").replace(/[[\]]/g, "").trim(); if (last) t = t.replace(/[^.?!]*[.?!]$/, "");
    const photo = cond && /사진 장을 했으면/.test(cond), noPhoto = cond && /사진 장을 뺐으면/.test(cond);
    if (t) ((!cond || (photo && on("photo")) || (noPhoto && !on("photo"))) ? say : maybe).push(t);
    if (stop) break;
  }
  return [say.join(" "), maybe.join(" ")];
};
const sec = (t) => (t ? syl(t) / SPEED + (t.match(/[.?!]/g) || []).length * 0.4 : 0), r = Math.round, mm = (s) => `${Math.floor(s / 60)}:${String(r(s % 60)).padStart(2, "0")}`;
const out = [`# 발표 시간표 (읽는 속도로 셈한 값)`, "", `초당 ${SPEED}음절, 문장마다 0.4초 쉼. "손"은 누르고 기다리는 시간의 어림이며 잰 값이 아닙니다. 남음이 음수면 넘치는 장입니다.`];
PICK.forEach((v, k) => {
  const on = (id) => (D.plan.find((p) => p[0] === id) || [])[k + 1] > 0; let a = 0, b = 0, c = 0, extra = 0;
  out.push("", `## ${v}분판`, "", "| 장 | 배정 | 말 | 손(어림) | 남음 | 더할 수 있는 말 |", "|---|---:|---:|---:|---:|---:|");
  D.plan.filter((p) => p[k + 1]).forEach((p) => {
    const s = D.scenes.find((x) => x.id === p[0]), notes = [...(s.bridge && s.bridge[v] ? [s.bridge[v]] : []), ...s.notes, ...(s.cancel ? [s.cancel.note] : [])].map((n) => cut(n, v, on));
    const talk = notes.reduce((x, n) => x + sec(n[0]), 0), more = notes.reduce((x, n) => x + sec(n[1]), 0), act = (ACT[p[0]] || [5, 5, 5])[k], left = p[k + 1] - talk - act;
    a += p[k + 1]; b += talk; c += act; extra += more; out.push(`| ${p[0]} | ${p[k + 1]} | ${r(talk)} | ${act} | ${left < 0 ? `**${r(left)}**` : r(left)} | ${more ? r(more) : ""} |`);
  });
  out.push(`| **모두** | **${mm(a)}** | ${mm(b)} | ${mm(c)} | ${r(a - b - c)}초 | ${r(extra)} |`);
});
console.log(out.join("\n"));
