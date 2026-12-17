// 개인정보 다운로드 공용 규칙 (구현 IM-690~IM-696, 화면 IM-705~IM-708). 창은 components/ui/PiiDownloadDialog.

export const PII_DOWNLOAD_MAX_ROWS = 10_000;   // 서버 IM-695 A와 같음

/** 서버 requirePassword와 같은 규칙: 10~64자, 영문·숫자·특수문자만(공백·한글 없음), 대문자·소문자·숫자·특수문자 중 3종류 이상 */
export function filePasswordProblem(p: string): string | null {
  if (p.length < 10 || p.length > 64) return "10~64자로 넣어 주세요.";
  if (/[^\x21-\x7E]/.test(p)) return "영문·숫자·특수문자만 넣을 수 있습니다 (공백·한글 안 됨).";
  const kinds = [/[A-Z]/, /[a-z]/, /[0-9]/, /[^A-Za-z0-9]/].filter((r) => r.test(p)).length;
  if (kinds < 3) return "대문자·소문자·숫자·특수문자 중 3종류 이상 섞어 주세요.";
  return null;
}

export type PiiDownloadResult = { fileName: string; rows: number; marketing: boolean };

