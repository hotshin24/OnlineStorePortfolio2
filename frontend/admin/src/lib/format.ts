// 관리자 화면 글자 모양 (관리자 02): 금액·일시·날짜. 서버 일시는 KST LocalDateTime 글자("2026-12-16T11:24:34.8"), 날짜는 "2026-12-21" (구현 IM-554 A).

export function won(n: unknown): string {
  return typeof n === "number" ? `${n.toLocaleString("ko-KR")}원` : "-";
}

/** 그래프 세로축 눈금용 짧은 금액: 1억 이상 "1.2억", 1만 이상 "350만" (관리자 30 IM-945) */
export function shortWon(n: number): string {
  if (Math.abs(n) >= 1e8) return `${(n / 1e8).toFixed(1)}억`;
  if (Math.abs(n) >= 1e4) return `${Math.round(n / 1e4)}만`;
  return num(n);
}

export function num(n: unknown): string {
  return typeof n === "number" ? n.toLocaleString("ko-KR") : "-";
}

/** "2026-12-16 11:24" */
export function dateTime(s: unknown): string {
  return typeof s === "string" && s.length >= 16 ? `${s.slice(0, 10)} ${s.slice(11, 16)}` : "-";
}

/** "12-16 11:24" (목록용) */
export function shortDateTime(s: unknown): string {
  return typeof s === "string" && s.length >= 16 ? `${s.slice(5, 10)} ${s.slice(11, 16)}` : "-";
}

export function date(s: unknown): string {
  return typeof s === "string" && s.length >= 10 ? s.slice(0, 10) : "-";
}

const KST = 9 * 3_600_000;
/** 한국 시각의 오늘 기준 n일 전 "yyyy-MM-dd". 브라우저의 시간대와 상관없이 서버의 날짜와 같다 */
export const daysAgo = (n: number): string => new Date(Date.now() + KST - n * 86_400_000).toISOString().slice(0, 10);
/** 이 화면이 받은 때(밀리초)를 한국 시각 "14:20:31"로 */
export const kstClock = (ms: number): string => new Date(ms + KST).toISOString().slice(11, 19);

/** 휴대폰 "01023456789" → "010-2345-6789" (모양이 다르면 그대로) */
export function phone(s: unknown): string {
  if (typeof s !== "string" || s === "") return "-";
  const d = s.replace(/\D/g, "");
  if (d.length === 11) return `${d.slice(0, 3)}-${d.slice(3, 7)}-${d.slice(7)}`;
  if (d.length === 10) return `${d.slice(0, 3)}-${d.slice(3, 6)}-${d.slice(6)}`;
  return s;
}

/** datetime-local 칸에 넣는 지금 (한국 시각). 16은 분까지, 19는 초까지 */
export const nowLocal = (length = 16) => new Date(Date.now() + 9 * 3_600_000).toISOString().slice(0, length);

/** 거래 통화의 금액. 원화면 "1,000원", 외화면 "USD 1,000.00" (동과 엔은 소수 없음). 통화 칸이 없는 응답은 원화다 */
/** 거래 통화로 적는 금액 칸의 모양. 원, 엔, 동은 소수점이 없고 나머지는 둘째 자리까지 */
export function isAmount(v: string, currency?: string | null): boolean {
  return (!currency || ["KRW", "JPY", "VND"].includes(currency) ? /^\d{1,14}$/ : /^\d{1,12}(\.\d{1,2})?$/).test(v.trim());
}
/** 단가. 외화 단가는 소수 4자리까지 있다 */
export const unitPrice = (n: unknown, currency?: string | null): string => (!currency || currency === "KRW" ? won(n) : typeof n === "number" ? `${currency} ${n.toLocaleString("ko-KR", { maximumFractionDigits: 4 })}` : "-");
export function money(n: unknown, currency?: string | null): string {
  if (!currency || currency === "KRW") return won(n);
  if (typeof n !== "number") return "-";
  const d = currency === "VND" || currency === "JPY" ? 0 : 2;
  return `${currency} ${n.toLocaleString("ko-KR", { minimumFractionDigits: d, maximumFractionDigits: d })}`;
}
