import { open, stat } from "node:fs/promises";
import { pathToFileURL } from "node:url";
import { resolve } from "node:path";
export function required(name: string): string {
  const value = process.env[name]; if (!value) throw Error(`환경: ${name} 필요`); return value;
}
export function need(value: unknown, message: string): asserts value { if (!value) throw Error(message); }
/** 새 요청 직전 EOF를 고정한다. 과거 코드·다른 수신처·로그 회전을 거절한다. */
export async function freshNotification(channel: "EMAIL" | "SMS", recipient: string) {
  const path = required("C36_FAKE_LOG"), initial = await stat(path);
  need(recipient.length >= 4, "자료: 수신처 형식 오류");
  let offset = initial.size, pending = "";
  return async () => {
    const until = Date.now() + 10_000;
    while (Date.now() < until) {
      const file = await open(path, "r");
      try {
        const current = await file.stat();
        need(current.ino === initial.ino && current.size >= offset, "환경: 가짜 로그 교체/축소");
        const size = current.size - offset;
        need(size <= 1024 * 1024, "환경: 새 로그 범위 초과");
        if (size) {
          const bytes = Buffer.alloc(size), read = await file.read(bytes, 0, size, offset);
          offset += read.bytesRead; pending += bytes.subarray(0, read.bytesRead).toString("utf8");
          const lines = pending.split("\n"); pending = lines.pop() ?? "";
          need(pending.length < 16384, "환경: 로그 줄 범위 초과");
          for (const line of lines) {
            const m = line.match(/\[가짜 알림\] (EMAIL|SMS) \*{4}(\S+) (\d{6})\s*$/);
            if (m?.[1] === channel && m[2] === recipient.slice(-4)) return m[3];
          }
        }
      } finally { await file.close(); }
      await new Promise(r => setTimeout(r, 100));
    }
    throw Error("환경: 이번 요청의 가짜 인증 코드 미수신");
  };
}
type Transport = {
  request(role: "admin", method: string, url: string, body?: unknown, headers?: Record<string, string>): Promise<{ status: number; body: unknown }>;
  prepareAdvertisingSend?: (memberNo: string) => Promise<void>;
};
let transport: Promise<Transport> | undefined;
export function prepTransport(): Promise<Transport> {
  return transport ??= import(pathToFileURL(resolve(required("PREP_TRANSPORT"))).href);
}
export async function adminQuery<T>(method: string, path: string, body?: unknown): Promise<T> {
  try {
    const result = await (await prepTransport()).request("admin", method, `http://127.0.0.1:8402${path}`, body,
      { "X-Access-Reason": "CUSTOMER_INQUIRY" });
    need(result.status >= 200 && result.status < 300, "API: 관리자 요청 실패"); return result.body as T;
  } catch { throw Error("환경/API: 관리자 전송기 요청 실패 (본문 비기록)"); }
}
export async function unsubscribeLink(memberNo: string): Promise<string> {
  const transport = await prepTransport();
  if (transport.prepareAdvertisingSend) await transport.prepareAdvertisingSend(memberNo);
  const rows = await adminQuery<{ items: { MEMBER_NO: string; NOTIFICATION_SEND_ID: number }[] }>("GET",
    `/api/admin/notification-sends?memberNo=${encodeURIComponent(memberNo)}&typeCd=MBR_WISH_PRICE_DROP&channelCd=EMAIL&size=100`);
  for (const row of rows.items) {
    need(row.MEMBER_NO === memberNo, "자료: 광고 발송 회원 불일치");
    const detail = await adminQuery<{ attempts: { TEMPLATE_VARIABLE_JSON: string | Record<string, unknown> | null }[] }>("GET", `/api/admin/notification-sends/${row.NOTIFICATION_SEND_ID}`);
    for (const attempt of [...detail.attempts].reverse()) {
      const vars = typeof attempt.TEMPLATE_VARIABLE_JSON === "string" ? JSON.parse(attempt.TEMPLATE_VARIABLE_JSON) : attempt.TEMPLATE_VARIABLE_JSON;
      const link = vars?.["수신거부링크"]; if (typeof link !== "string") continue;
      const url = new URL(link);
      need(["http:", "https:"].includes(url.protocol) && url.pathname === "/unsubscribe" && /^#token=[^&]+$/.test(url.hash), "자료: 실제 링크 형식 오류");
      return url.pathname + url.hash; // 실제 발송 토큰 그대로, 옆자리 화면에서만 소비
    }
  }
  throw Error("자료: 새 회원 실제 광고 발송 없음 (prepareAdvertisingSend 필요)");
}
