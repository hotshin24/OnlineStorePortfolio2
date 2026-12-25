import type { Page } from "@playwright/test";

/** 브라우저가 우리 서버 밖으로 보낸 요청의 주소(호스트)를 모은다. data:·blob:은 브라우저 안의 것이라 뺀다 */
export function outside(page: Page, baseURL: string): Set<string> {
  const own = new URL(baseURL).host, seen = new Set<string>();
  page.on("request", (r) => {
    const u = new URL(r.url());
    if (/^(https?|wss?):$/.test(u.protocol) && u.host !== own) seen.add(u.host);
  });
  return seen;
}
