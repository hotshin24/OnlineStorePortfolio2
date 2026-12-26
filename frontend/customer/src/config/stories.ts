/** 룩북·매거진·코디 (전시 콘텐츠, IM-1568 A·1569 A). 빌드할 때 NEXT_PUBLIC_STORIES=on일 때만 보임 */
export const STORIES_ENABLED = process.env.NEXT_PUBLIC_STORIES === "on";

export const STORY_TYPE: Record<string, { one: string; many: string }> = {
  LOOK: { one: "Look", many: "Looks" },
  LOOKBOOK: { one: "Lookbook", many: "Lookbooks" },
  MAGAZINE: { one: "Magazine", many: "Magazine" },
};
