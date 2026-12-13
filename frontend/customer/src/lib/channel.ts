// 판매 채널 (IM-36 A): 고객 앱은 PC 또는 모바일 웹. 앱(APP)은 이 웹이 보내지 않는다.
export type SalesChannel = "PC" | "MOBILE_WEB";

export function channelFromUserAgent(ua: string | null): SalesChannel {
  return ua && /Mobile|Android|iPhone|iPad/i.test(ua) ? "MOBILE_WEB" : "PC";
}
