// 서버의 한국 시각 글자(2026-12-20T14:05:00)를 날짜로 보인다. 기기의 시간대에 밀리지 않게 글자의 날짜만 쓴다.
const DAY = new Intl.DateTimeFormat("en-US", { year: "numeric", month: "short", day: "numeric", timeZone: "UTC" });
const KST = new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Seoul" });
const utc = (at: string) => Date.parse(`${at.slice(0, 10)}T00:00:00Z`);

/** Dec 20, 2026 */
export const day = (at: string) => DAY.format(utc(at));

/** 한국의 오늘부터 그날까지 남은 날. 오늘이면 0 */
export const daysLeft = (at: string, now = new Date()) => Math.round((utc(at) - utc(KST.format(now))) / 86_400_000);
