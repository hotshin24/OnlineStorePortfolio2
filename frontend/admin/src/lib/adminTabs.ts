/** 다른 탭에는 변경 사실만 보낸다. 관리자 이름·번호·인증정보는 넣지 않는다. */
export const ADMIN_SESSION_SIGNAL = "adminSessionChanged";
export function notifyAdminSessionChanged(): void {
  try { localStorage.setItem(ADMIN_SESSION_SIGNAL, crypto.randomUUID()); }
  catch { /* 저장소를 못 쓰는 탭도 다시 보일 때 서버에서 확인한다. */ }
}
