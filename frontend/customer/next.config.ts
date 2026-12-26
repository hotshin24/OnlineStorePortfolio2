import type { NextConfig } from "next";
import { PHASE_PRODUCTION_BUILD } from "next/constants";
import { PRIVATE_PATHS } from "./src/config/crawl";
import { resolveSiteUrl } from "./src/config/siteUrl";

// 백엔드 주소: 개발은 bootRun 8089 (구현 IM-343 A). 브라우저는 같은 출처 /api/**만 부르고 Next가 백엔드로 넘긴다.
// CORS를 열지 않고 회원 리프레시 쿠키 SHOP_RT(경로 /api/members/token)를 그대로 쓴다.
const backendUrl = process.env.BACKEND_URL ?? "http://localhost:8089";

const nextConfig = (phase: string): NextConfig => ({
  // 빌드할 때 코드에 박아 넣는다. 운영 빌드에 SITE_URL이 없거나 localhost면 여기서 멈춘다 (이 빌드 결과를 띄울 때는 다시 묻지 않는다)
  ...(phase === "phase-production-server" ? {} : {
    env: {
      CHECKED_SITE_URL: resolveSiteUrl(process.env, phase === PHASE_PRODUCTION_BUILD),
      // 값이 없을 때도 "off"를 박아 넣는다. 비워 두면 서버는 띄울 때의 값, 브라우저는 빌드할 때의 값으로 그려 화면이 어긋난다 (React 오류 418)
      NEXT_PUBLIC_AI_ASSISTANT: process.env.NEXT_PUBLIC_AI_ASSISTANT || "off",
      NEXT_PUBLIC_AI_VOICE: process.env.NEXT_PUBLIC_AI_VOICE || "off",
      NEXT_PUBLIC_AI_STUDIO: process.env.NEXT_PUBLIC_AI_STUDIO || "off",
      NEXT_PUBLIC_AI_SIZE: process.env.NEXT_PUBLIC_AI_SIZE || "off",
      // 상품평 스위치 (21번): 위와 같은 까닭으로 언제나 박는다
      NEXT_PUBLIC_REVIEWS: process.env.NEXT_PUBLIC_REVIEWS || "off",
      NEXT_PUBLIC_PAYMENT_DISCOUNT: process.env.NEXT_PUBLIC_PAYMENT_DISCOUNT || "off", // 결제 수단 할인 (IM-1367 A)
      NEXT_PUBLIC_COUPONS: process.env.NEXT_PUBLIC_COUPONS || "off", // 고객 쿠폰함 (IM-1358 A)
      NEXT_PUBLIC_TRACKING: process.env.NEXT_PUBLIC_TRACKING || "off", // 배송 추적과 택배 회수 (IM-1356 A)
      NEXT_PUBLIC_POINTS: process.env.NEXT_PUBLIC_POINTS || "off", // 적립금과 예치금: off, view, on (IM-1365 A)
      NEXT_PUBLIC_MEMBER_CART: process.env.NEXT_PUBLIC_MEMBER_CART || "off", // 회원 서버 장바구니 (장바구니-화면 A)
    },
  }),
  // 화면 테스트(frontend/e2e)는 다른 폴더에 빌드한다: 같은 앱 폴더의 개발 서버(.next)와 겹치지 않게 (구현 IM-840 A)
  distDir: process.env.NEXT_DIST_DIR ?? ".next",
  cacheComponents: true,
  partialPrefetching: true,
  // 개인 화면은 색인하지 않는다 (AI-93 A). robots.txt를 읽지 않고 온 로봇에게도 응답 머리글로 알린다
  async headers() {
    return [
      ...PRIVATE_PATHS.map((p) => ({ source: `${p}/:path*`, headers: [{ key: "X-Robots-Tag", value: "noindex" }] })),
      // 글꼴 파일 이름에 내용의 해시가 있어 오래 두어도 된다
      { source: "/fonts/:path*", headers: [{ key: "Cache-Control", value: "public, max-age=31536000, immutable" }] },
    ];
  },
  async rewrites() {
    return [
      { source: "/api/:path*", destination: `${backendUrl}/api/:path*` },
      // 상품 이미지: MEDIA_URL(저장소 상대 경로)을 /media/로 부른다 (로컬 저장소, IM-337 A)
      { source: "/media/:path*", destination: `${backendUrl}/media/:path*` },
    ];
  },
});

export default nextConfig;
