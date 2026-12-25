/** 취향 My Style (C-404 조건부 B, IM-1572 A). 빌드할 때 NEXT_PUBLIC_TASTE=on일 때만. 회원마다의 처음 값은 꺼짐이고 서버가 갖는다 */
export const TASTE_ENABLED = process.env.NEXT_PUBLIC_TASTE === "on";
export const TASTE_MAX_CATEGORIES = 5;
export const TASTE_SIZES = [["TOP", "Tops size"], ["BOTTOM", "Bottoms size"], ["WAIST", "Waist"], ["SHOES", "Shoe size"]] as const;
