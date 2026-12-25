// 검색 로봇·외부 AI에 보이는 범위 한 곳 (AI-93 A). robots.txt·sitemap.xml·X-Robots-Tag(next.config.ts)가 같이 쓴다.
// 접근을 막는 장치가 아니다: 로그인과 권한은 백엔드가 검사하고, 여기는 "색인하지 말라"는 부탁일 뿐이다. 비공개 주소를 새로 만들어도 robots.txt에 적어 숨기려 하지 않는다.

import { EXHIBITIONS_ENABLED, NOTICES_ENABLED } from "./display";
import { INQUIRY_ENABLED } from "./inquiry";
import { STORIES_ENABLED } from "./stories";

/** 사이트 주소. next.config.ts가 빌드할 때 검사해 넣은 값이라 실행할 때 환경 변수가 달라도 바뀌지 않는다 (siteUrl.ts) */
export const siteUrl = process.env.CHECKED_SITE_URL ?? "http://localhost:3001";

/** 개인 화면: 로그인·가입, 내 계정, 장바구니, 주문, 주문 조회. 하위 주소도 함께 */
export const PRIVATE_PATHS = ["/account", "/bag", "/checkout", "/login", "/join", "/find-account", "/reset-password", "/auth", "/track-order", "/recent", "/inquiry", "/search", "/unsubscribe"];

/** 상품·분류 말고 색인할 고객 쪽 */
export const PUBLIC_PAGES = ["/", "/category", "/shipping-returns", "/customer-service", "/terms", "/privacy", ...(INQUIRY_ENABLED ? ["/faq"] : []), ...(EXHIBITIONS_ENABLED ? ["/exhibition"] : []), ...(STORIES_ENABLED ? ["/stories"] : []), ...(NOTICES_ENABLED ? ["/notices"] : [])];
