import type { Metadata } from "next";
import Link from "next/link";
import { notFound } from "next/navigation";
import { Suspense } from "react";
import { INQUIRY_ENABLED, TOPIC_GROUP } from "@/config/inquiry";
import { getFaqs } from "@/lib/faqs";
import { FaqItem } from "@/components/inquiry/FaqItem";
import { InfoShell } from "@/components/layout/InfoShell";
import { Loading } from "@/components/ui/Loading";
import info from "@/components/info/Info.module.css";
import styles from "@/components/inquiry/Inquiry.module.css";

export const metadata: Metadata = { title: "FAQ", alternates: { canonical: "/faq" } };

type Props = { searchParams: Promise<{ topic?: string | string[] }> };

// 자주 묻는 질문 (S2). 서버가 그려 검색 로봇도 읽는다. ?topic= 묶음 하나만
export default function Page(props: Props) {
  if (!INQUIRY_ENABLED) notFound();
  return (
    <InfoShell active="/faq" title="FAQ">
      <Suspense fallback={<Loading />}>
        <List {...props} />
      </Suspense>
    </InfoShell>
  );
}

async function List({ searchParams }: Props) {
  const { topic } = await searchParams;
  const faqs = await getFaqs();
  const groups = Object.keys(TOPIC_GROUP).filter((g) => faqs.some((f) => f.group === g));
  const picked = groups.find((g) => g === topic);
  return (
    <>
      {groups.length > 0 && (
        <nav aria-label="FAQ topics">
          <ul className={styles.topics}>
            {[undefined, ...groups].map((g) => (
              <li key={g ?? ""}>
                <Link href={g ? `/faq?topic=${g}` : "/faq"} aria-current={g === picked ? "page" : undefined} scroll={false}>
                  {g ? TOPIC_GROUP[g] : "All"}
                </Link>
              </li>
            ))}
          </ul>
        </nav>
      )}
      {(picked ? [picked] : groups).map((g) => (
        <section key={g} className={info.section}>
          <h2>{TOPIC_GROUP[g]}</h2>
          {faqs.filter((f) => f.group === g).map((f) => (
            <FaqItem key={f.faqId} faqId={f.faqId} question={f.question} answer={f.answer} />
          ))}
        </section>
      ))}
      <section className={info.section}>
        {groups.length === 0 && <p>There are no questions here yet.</p>}
        <p>
          Can&apos;t find an answer? <Link href="/account/inquiries/new">Ask a question</Link>
        </p>
      </section>
    </>
  );
}
