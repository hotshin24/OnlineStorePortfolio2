// 회원 비밀번호 작성 규칙 (회원 C-294 A, 구현 IM-374 A): 8자 이상, 영문·숫자·특수문자 중 2종류, 공백 없음, 이메일과 다름.
// 화면은 미리 알려 주기만 하고 최종 판정은 서버(PASSWORD_RULE_VIOLATION). 가입·내 정보·비밀번호 재설정이 함께 쓴다.

export const PASSWORD_HINT =
  "8+ characters with at least 2 of letters, numbers and symbols. It can't be the same as your email.";

/** 규칙에 맞지 않으면 이유 문구, 맞으면 null. email이 없으면(재설정 쪽) 이메일 비교는 서버가 한다 */
export function passwordProblem(pw: string, email = ""): string | null {
  if (pw.length < 8) return "Use at least 8 characters.";
  const kinds = [/[A-Za-z]/, /[0-9]/, /[^A-Za-z0-9\s]/].filter((r) =>
    r.test(pw),
  ).length;
  if (kinds < 2) return "Use at least 2 of letters, numbers and symbols.";
  if (/\s/.test(pw)) return "Spaces can't be used.";
  if (email && pw.toLowerCase() === email.trim().toLowerCase())
    return "Your password can't be the same as your email.";
  return null;
}
