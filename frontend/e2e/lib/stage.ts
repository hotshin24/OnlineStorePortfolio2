import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { test, type Page } from "@playwright/test";

// 발표 시연 측정 (11번, 가짜 모델). 무대 화면 1920×1080에서 무엇이 언제 보이는지, 글자가 얼마나 큰지, 굴려야 하는지를 잰다.
export const STAGE = { width: 1920, height: 1080 };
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
  save() { writeFileSync(join(test.info().outputDir, `${this.name}.txt`), this.log.join("\n")); }
}
