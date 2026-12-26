import "server-only";
import { cacheLife } from "next/cache";
import { BackendError } from "./catalog";

/** 자주 묻는 질문. 로그인 없이 모두에게 같은 답이라 서버가 읽어 몇 분 함께 쓴다. 고정한 글이 먼저다 */
export type Faq = { faqId: number; group: string; question: string; answer: string; top: boolean };

export async function getFaqs(): Promise<Faq[]> {
  "use cache";
  cacheLife("minutes");
  const res = await fetch(`${process.env.BACKEND_URL ?? "http://localhost:8089"}/api/faqs`, { headers: { "X-Sales-Channel": "PC" } });
  if (!res.ok) throw new BackendError(`faqs ${res.status}`);
  return (await res.json()) as Faq[];
}
