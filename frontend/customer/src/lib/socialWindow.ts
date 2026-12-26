/** 소셜 로그인의 작은 창 이름 (구현 IM-931 A) */
export const SOCIAL_WINDOW = "monowave-social";

/** 지금 창이 그 작은 창인지. 돌아온 값을 원래 창에 넘기고 곧 닫힌다 */
export const inSocialWindow = (): boolean => !!window.opener && window.name === SOCIAL_WINDOW;
