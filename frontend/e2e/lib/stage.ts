import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { test, type Page } from "@playwright/test";

// 발표 시연 측정 (11번, 가짜 모델). 무대 화면 1920×1080에서 무엇이 언제 보이는지, 글자가 얼마나 큰지, 굴려야 하는지를 잰다.
// 1920×1080 화면에서 브라우저를 150%로 키운 것과 같다 (사진은 1920×1080으로 나온다)
export const STAGE = { width: 1280, height: 720 };
const SCRIPT = process.env.SHOP_AI_FAKE_SCRIPT ?? "";
let original: string | undefined;
export function scripts(...lines: object[]) {
  original ??= readFileSync(SCRIPT, "utf8");
  writeFileSync(SCRIPT, JSON.stringify([...lines, ...JSON.parse(original)]));
}
export const restore = () => { if (original !== undefined) writeFileSync(SCRIPT, original); };

export class Stage {
  private t0 = 0;
  private last = "";
  readonly log: string[] = [];
  constructor(private page: Page, private name: string) { mkdirSync(test.info().outputDir, { recursive: true }); }
  start() { this.t0 = Date.now(); }
  sec() { return ((Date.now() - this.t0) / 1000).toFixed(2); }
  note(text: string) { this.log.push(`${this.sec()}s ${text}`); console.log(`STAGE|${this.name}|${this.sec()}s|${text}`); }
  async shot(label: string, page = this.page, fullPage = false) { await page.screenshot({ path: test.info().outputPath(`${this.name}_${label}.png`), fullPage }); }
  /** 보이는 글이 바뀔 때마다 적고 사진을 남긴다. done이 참이면 끝 */
  async watch(read: () => Promise<string>, done: () => Promise<boolean>, max = 120_000) {
    let n = 0;
    while (Date.now() - this.t0 < max) {
      const now = await read();
      if (now !== this.last) { this.last = now; this.note(now); if (n < 14) await this.shot(`변화${String(++n).padStart(2, "0")}`); }
      if (await done()) return this.note("끝이 화면에 보임");
      await this.page.waitForTimeout(250);
    }
    this.note("시간이 다 됨");
  }
  /** 화면 안 글자의 크기와, 한 화면을 넘는 높이 */
  async size(label: string, page = this.page, within = "main") {
    const r = await page.evaluate((sel) => {
      const root = document.querySelector(sel) ?? document.body, by: Record<string, number> = {};
      const w = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
      for (let x = w.nextNode(); x; x = w.nextNode()) {
        const t = (x.textContent ?? "").trim(), e = x.parentElement!;
        if (!t || e.closest("details:not([open]) > :not(summary)") || e.getClientRects().length === 0) continue;
        const s = getComputedStyle(e).fontSize;
        by[s] = (by[s] ?? 0) + t.length;
      }
      return { by, height: document.documentElement.scrollHeight, view: innerHeight };
    }, within);
    this.note(`[크기] ${label}: 글자 ${JSON.stringify(r.by)}, 문서 높이 ${r.height}/${r.view}`);
  }
  /** 발표용 사진: "가짜 모델" 표지가 화면에 보이고 가릴 글이 없을 때만 남긴다 */
  async media(name: string, page = this.page) {
    const ok = await page.evaluate(() => {
      const seen = (re: RegExp) => { const w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT); for (let x = w.nextNode(); x; x = w.nextNode()) if (re.test(x.textContent ?? "")) { const r = x.parentElement!.getBoundingClientRect(); if (r.width && r.top >= 0 && r.bottom <= innerHeight) return true; } return false; };
      return { fake: seen(/가짜 모델|not a real AI/), name: seen(/admin\.root|김하늘|박서준|최고관리자|@[\w-]+\.\w/) };
    });
    this.note(`[발표용] ${name}: 가짜 표지 ${ok.fake}, 가릴 글 ${ok.name}`);
    if (ok.fake && !ok.name) await page.screenshot({ path: test.info().outputPath(`MEDIA_${name}.png`) });
  }
  save() { writeFileSync(join(test.info().outputDir, `${this.name}.txt`), this.log.join("\n")); }
}

/** 발표용 사진과 영상에 관리자 이름, 아이디, 이메일이 비치지 않게 화면에서만 가린다 */
export const hideNames = (cx: import("@playwright/test").BrowserContext) => cx.addInitScript(() => {
  const swap = (n: Node) => {
    const w = document.createTreeWalker(n, NodeFilter.SHOW_TEXT);
    for (let x: Node | null = n.nodeType === 3 ? n : w.nextNode(); x; x = n.nodeType === 3 ? null : w.nextNode()) {
      const t = x.nodeValue ?? "", r = t.replace(/admin\.root|md\.kim/g, "admin").replace(/김하늘|박서준|최고관리자/g, "관리자").replace(/[\w.+-]+@[\w.-]+\.\w+/g, "(가림)");
      if (r !== t) x.nodeValue = r;
    }
  };
  document.addEventListener("DOMContentLoaded", () => { swap(document.body); new MutationObserver((l) => l.forEach((m) => { m.addedNodes.forEach(swap); if (m.type === "characterData") swap(m.target); })).observe(document.body, { childList: true, subtree: true, characterData: true }); });
});
