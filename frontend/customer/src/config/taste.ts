/** 취향 My Style (C-404 조건부 B, IM-1572 A). 빌드할 때 NEXT_PUBLIC_TASTE=on일 때만. 회원마다의 처음 값은 꺼짐이고 서버가 갖는다 */
export const TASTE_ENABLED = process.env.NEXT_PUBLIC_TASTE === "on";
export const TASTE_MAX_CATEGORIES = 5;
/** 컬러 계열 (공통코드 COLOR_FAMILY). 멀티와 컬러 없음은 고를 수 없다. 사이즈는 취향으로 두지 않기로 했다 (취향_확정표 18행) */
export const TASTE_COLORS = [["BLACK", "Black"], ["WHITE", "White"], ["GRAY", "Gray"], ["BEIGE", "Beige"], ["BROWN", "Brown"], ["NAVY", "Navy"], ["BLUE", "Blue"], ["GREEN", "Green"], ["KHAKI", "Khaki"], ["RED", "Red"], ["PINK", "Pink"], ["PURPLE", "Purple"], ["YELLOW", "Yellow"], ["ORANGE", "Orange"]] as const;

/**
 * 켜기 창의 글 (개인화글-1·2 A, docs/AI서비스검토/17_개인화_동의글_초안.md 1장). 글자를 바꾸면 버전도 바꾸고 다시 동의를 받는다.
 * 버전은 글이 화면에 올라가는 날이고 서버의 shop.member.terms-versions와 같아야 켤 수 있다. 지금은 비어 있어 아무도 켤 수 없다. "익명"이라는 말은 쓰지 않는다.
 */
export const TASTE_TERMS_VERSION = process.env.NEXT_PUBLIC_TASTE_TERMS || null;
export const TASTE_TERMS = {
  intro: "We'd like to use what you've bought to show items you may like first. This is off until you turn it on.",
  points: [
    ["What we look at:", "the categories and colors of items in your orders from the past 12 months, and any interests you choose yourself. We don't use what you view, search for, save, or say to our AI services."],
    ["What it changes:", "the order of items in AI Product Finder and AI Stylist. It never changes prices, discounts or delivery fees."],
    ["What we don't share:", "your purchase history and your interest results are not sent to our AI provider. Items we pick to match your interests are sent to them, but we don't tell them who the items were picked for."],
    ["How long we keep it:", "we work out the results again every night, and delete them as soon as you turn this off or your account is deleted. We keep a record that you turned it on or off for 5 years after your account is deleted."],
    ["Your choice:", "you can say no. You can still shop, order and get the same prices and member benefits."],
  ],
  outro: "You can turn this off or start over any time in My Account.",
} as const;
