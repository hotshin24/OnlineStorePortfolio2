/** AI-97 A: 음성 모델 답은 주문·결제의 확인 자료가 아니다. 실제 결과는 화면의 주문 API로만 확인한다. */
export const VOICE_CHECKOUT_NOTICE = "주문과 결제는 화면에서 직접 눌러 주세요.";

export function voiceAnswerText(text: string, raw: unknown): string {
  const actions = raw && typeof raw === "object" ? (raw as { actions?: unknown }).actions : undefined;
  const blocked = Array.isArray(actions) && actions.some((a: unknown) =>
    a !== null && typeof a === "object" && /^(PLACE_ORDER|PAY)$/.test(String((a as { type?: unknown }).type)),
  );
  // 표현별 완료 주장 판별 대신 거래 관련 모델 글 전체를 안내로 바꾼다. 실행 성공도 거래 성공의 근거가 아니다.
  return blocked || /주문|결제|구매|지불|\b(order(?:ed|ing|s)?|pay(?:ment|ments|ing)?|paid|purchas(?:e|ed|ing))\b/i.test(text.normalize("NFKC"))
    ? VOICE_CHECKOUT_NOTICE : text;
}
