/**
 * 적립금·예치금 조회의 스위치 (IM-1365 A). 빌드할 때 NEXT_PUBLIC_POINTS로 정한다.
 * off(처음 값): 서버에 조회 API가 없는 동안. / view: 잔액이나 내역이 있는 회원에게만 보임(주문에 쓰는 기능을 열기 전).
 * on: 모두에게 보임(쓰는 기능과 함께). 실제 잔액이 생길 수 있는 서버에서는 off로 두지 않는다 (사용자 12-25 11:11: 숨기지 말고 조회할 수 있게).
 */
export const POINTS: "off" | "view" | "on" = process.env.NEXT_PUBLIC_POINTS === "on" ? "on" : process.env.NEXT_PUBLIC_POINTS === "view" ? "view" : "off";
