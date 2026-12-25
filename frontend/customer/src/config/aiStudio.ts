// AI Studio에 보이는 서비스와 열림 (사용자 2026-12-25: 이름 AI STUDIO, PC는 분류 줄 끝, 휴대폰은 오른쪽 위).
// 여는 값은 빌드할 때의 NEXT_PUBLIC_AI_STUDIO 하나다. 예: "find=demo,style=open". 적지 않았거나 모르는 이름·값이면 닫힌 것으로 본다.
// 여기서 열어도 로그인한 회원에게는 서버의 도우미 목록에도 있어야 단추가 나온다 (lib/ai.ts useAgentList).
// "open"은 실제 AI 시험과 독립 확인을 통과한 뒤에만 쓴다. 가짜 모델로 답하는 시연은 "demo".
export type AiServiceId = "find" | "size" | "style" | "photo" | "voice";
export type AiServiceMode = "open" | "demo";

const IDS: AiServiceId[] = ["find", "size", "style", "photo", "voice"];

export function parseAiStudio(value: string | undefined): Partial<Record<AiServiceId, AiServiceMode>> {
  const out: Partial<Record<AiServiceId, AiServiceMode>> = {};
  for (const part of (value ?? "").split(",")) {
    const [id, mode, more] = part.trim().split("=");
    if (more === undefined && IDS.includes(id as AiServiceId) && (mode === "open" || mode === "demo")) out[id as AiServiceId] = mode;
  }
  return out;
}

export const aiServiceModes = process.env.NEXT_PUBLIC_AI_ASSISTANT === "on" ? parseAiStudio(process.env.NEXT_PUBLIC_AI_STUDIO) : {};
/** 열린 서비스가 하나도 없으면 메뉴도 쪽도 없다 */
export const AI_STUDIO_ON = Object.keys(aiServiceModes).length > 0;

export type AiService = { id: AiServiceId; name: string; text: string; steps: string[]; action: string };
/** 설명은 실제 동작과 같아야 한다 (12번 대조 2026-12-25). 사이즈를 권한다거나, 같은 상품을 찾는다고 쓰지 않는다 */
export const aiServices: AiService[] = [
  { id: "find", name: "AI Product Finder", text: "Tell us what you need. Get items you can buy today.", steps: ["Describe it in English or Korean", "Adjust color, budget or size", "Pick one and add it to your bag"], action: "Find products" },
  { id: "size", name: "AI Size Advisor", text: "Compare your measurements with the item. Your numbers aren’t sent to AI.", steps: ["Open a product", "Enter clothes or body size", "Compare the difference in cm"], action: "Choose a product" },
  { id: "style", name: "AI Stylist", text: "Build an outfit around one piece.", steps: ["Choose an item or an occasion", "See matching pieces", "Swap, then add what you like"], action: "Style an outfit" },
  { id: "photo", name: "AI Visual Search", text: "Find similar items from a photo.", steps: ["Choose and crop a photo", "Agree to send the cropped part", "See similar products"], action: "Search with a photo" },
  { id: "voice", name: "AI Voice Shopping", text: "Shop by speaking in Korean, or type instead.", steps: ["Allow your microphone", "Say what you want in Korean", "Check your bag. Only you can order"], action: "Start talking" },
];
