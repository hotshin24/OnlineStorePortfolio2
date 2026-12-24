/**
 * 사이트 주소를 정하고, 잘못된 값이면 빌드를 멈춘다 (AI-93 A 보완). 이 주소가 사이트맵·구조화 데이터·canonical·공유 사진에 들어간다.
 * - 개발 서버(next dev): 없으면 http://localhost:3001
 * - 운영 빌드(next build): https 도메인이 꼭 있어야 한다
 * - 로컬·시험용 빌드: SITE_ENV=test를 함께 주면 localhost를 받는다. 배포 설정에는 넣지 않는다
 */
export function resolveSiteUrl(env: Record<string, string | undefined>, production: boolean): string {
  const raw = env.SITE_URL?.trim();
  if (!production || env.SITE_ENV === "test") return new URL(raw || "http://localhost:3001").origin;
  const help = "예: SITE_URL=https://www.example.com npm run build. 로컬·시험용 빌드면 SITE_ENV=test를 함께 주세요.";
  if (!raw) throw new Error(`SITE_URL이 없어 운영 빌드를 멈췄습니다. ${help}`);
  const u = URL.canParse(raw) ? new URL(raw) : null;
  if (!u || u.protocol !== "https:" || !u.hostname.includes(".") || /^[\d.]+$/.test(u.hostname) || u.hostname.endsWith(".local") || u.pathname !== "/" || u.search || u.username)
    throw new Error(`SITE_URL "${raw}"은(는) 운영 주소가 아닙니다. https로 시작하는 도메인만 적습니다. ${help}`);
  return u.origin;
}
