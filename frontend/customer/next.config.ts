import type { NextConfig } from "next";

// 백엔드 주소: 개발은 bootRun 8089 (구현 IM-343 A). 브라우저는 같은 출처 /api/**만 부르고 Next가 백엔드로 넘긴다.
// CORS를 열지 않고 회원 리프레시 쿠키 SHOP_RT(경로 /api/members/token)를 그대로 쓴다.
const backendUrl = process.env.BACKEND_URL ?? "http://localhost:8089";

const nextConfig: NextConfig = {
  cacheComponents: true,
  partialPrefetching: true,
  async rewrites() {
    return [
      { source: "/api/:path*", destination: `${backendUrl}/api/:path*` },
      // 상품 이미지: MEDIA_URL(저장소 상대 경로)을 /media/로 부른다 (로컬 저장소, IM-337 A)
      { source: "/media/:path*", destination: `${backendUrl}/media/:path*` },
    ];
  },
};

export default nextConfig;
