/** 시험 관리자에게 속한 열람 사유를 다음 문서 로드 전에 준비한다. */
export async function seedAccessReason(page, adminUserId, code, desc = "") {
  if (!Number.isSafeInteger(adminUserId) || adminUserId <= 0) throw new Error("열람 사유를 설정할 관리자 번호가 올바르지 않습니다");
  await page.addInitScript(({ adminUserId, code, desc }) => {
    localStorage.setItem("adminAccessReasonOwner", String(adminUserId));
    sessionStorage.setItem("adminAccessReason", JSON.stringify({ code, desc, adminUserId }));
  }, { adminUserId, code, desc });
}
