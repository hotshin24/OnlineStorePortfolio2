import "server-only";
import { connection } from "next/server";
import { BackendError } from "./catalog";

/** 자주 묻는 질문. 비활성화한 글이 새 조회에 남지 않게 요청마다 읽는다. 고정한 글이 먼저다 */
export type Faq = { faqId: number; group: string; question: string; answer: string; top: boolean };

export async function getFaqs(): Promise<Faq[]> {
  await connection();
  const res = await fetch(`${process.env.BACKEND_URL ?? "http://localhost:8089"}/api/faqs`, { cache: "no-store", headers: { "X-Sales-Channel": "PC" } });
  if (!res.ok) throw new BackendError(`faqs ${res.status}`);
  return (await res.json()) as Faq[];
}
