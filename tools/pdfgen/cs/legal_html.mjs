// 고객 앱 config/legal.ts의 약관과 처리방침을 법정 문서 첫 행의 HTML로 바꾼다. 사용: node --experimental-strip-types tools/pdfgen/cs/legal_html.mjs  → JSON
// 화면이 이 HTML을 그대로 그린다. 링크는 글 안의 [글자](주소)만 바꾸고 나머지 글자는 모두 이스케이프한다
import { privacySections, termsSections, effectiveDates } from "../../../frontend/customer/src/config/legal.ts";
const esc = (s) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
const txt = (s) => esc(s).replace(/\[([^\]]+)\]\(([^)\s]+)\)/g, (m, a, h) => (/^(\/|https:\/\/|mailto:|tel:|#)/.test(h) ? `<a href="${h}">${a}</a>` : m));
const block = (b) => {
  if (typeof b === "string") return `<p>${txt(b)}</p>`;
  if ("sub" in b) return `<h3>${txt(b.sub)}</h3>`;
  if ("label" in b) return `<p><strong>${txt(b.label)}</strong> ${txt(b.text)}</p>`;
  if ("list" in b) { const t = b.ordered ? "ol" : "ul"; return `<${t}>${b.list.map((x) => `<li>${txt(x)}</li>`).join("")}</${t}>`; }
  if ("table" in b) return `<table><caption>${txt(b.table.caption)}</caption><thead><tr>${b.table.head.map((x) => `<th scope="col">${txt(x)}</th>`).join("")}</tr></thead><tbody>${b.table.rows.map((r) => `<tr>${r.map((x) => `<td>${txt(x)}</td>`).join("")}</tr>`).join("")}</tbody></table>`;
  throw new Error("모르는 덩어리: " + JSON.stringify(b).slice(0, 80));
};
const doc = (ss) => ss.map((s) => `<section><h2>${txt(s.heading)}</h2>${s.blocks.map(block).join("")}</section>`).join("\n");
console.log(JSON.stringify({ terms: doc(termsSections), privacy: doc(privacySections), dates: effectiveDates }));
