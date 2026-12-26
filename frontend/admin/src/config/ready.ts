/**
 * 서버가 같은 판에 있어야 여는 화면 (22번). 서버가 아직 없으면 false로 두면 메뉴와 탭과 구역만 사라지고 나머지는 그대로다.
 * 서버가 들어온 판에서 true로 바꾸고, 모두 true가 되면 이 파일을 지운다. 문의의 악성 표시는 서버의 actions에 없으면 스스로 숨는다.
 */
export const READY: Record<"contents" | "home" | "lostClaims" | "relations" | "satisfaction", boolean> = {
  contents: true,       // 매거진·룩북 (18번 s18-content2)
  home: true,           // 메인 화면 편성과 고객 메뉴 (18번 s18-home)
  lostClaims: true,     // 오지 않은 반품 상품의 심사 (16번 s16-next)
  relations: true,      // 상품 상세의 어울리는 상품 (18번 s18-home)
  satisfaction: true,   // 상담 만족도 (18번 s18-support2)
};
