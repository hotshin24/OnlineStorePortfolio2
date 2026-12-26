import type { Metadata } from "next";
import { headers } from "next/headers";
import Link from "next/link";
import { notFound } from "next/navigation";
import { Suspense } from "react";
import { NOTICE_TYPE, NOTICES_ENABLED } from "@/config/display";
import { channelFromUserAgent } from "@/lib/channel";
import { day } from "@/lib/day";
import { getNotice } from "@/lib/display";
import { InfoShell } from "@/components/layout/InfoShell";
import { Loading } from "@/components/ui/Loading";
import form from "@/components/ui/Form.module.css";
import styles from "@/components/display/Display.module.css";

type Props = { params: Promise<{ noticeId: string }> };

async function find(params: Props["params"]) {
  const { noticeId } = await params;
  const channel = channelFromUserAgent((await headers()).get("user-agent"));
  return NOTICES_ENABLED && /^[1-9][0-9]{0,17}$/.test(noticeId) ? getNotice(channel, noticeId) : null;
}

export async function generateMetadata({ params }: Props): Promise<Metadata> {
  const n = await find(params).catch(() => undefined);
  if (!n) return n === null ? { title: "Page not found" } : {};
  return { title: n.title, alternates: { canonical: `/notices/${n.noticeId}` } };
}

// 공지 한 건 (N2). 본문은 글자로만 그린다. 태그도 주소도 링크가 되지 않는다
export default function Page(props: Props) {
  return (
    <Suspense fallback={<Loading />}>
      <View {...props} />
    </Suspense>
  );
}

async function View({ params }: Props) {
  const n = await find(params);
  if (!n) notFound();
  return (
    <InfoShell active="/notices" title={n.title} parent={{ label: "Notices", href: "/notices" }}>
      <p className={styles.sub}>
        {NOTICE_TYPE[n.type] ?? "Notice"} · Posted on {day(n.postedAt)}
        {n.version > 1 && n.updatedAt && ` · Updated on ${day(n.updatedAt)}`}
      </p>
      <div className={styles.body}>{n.body}</div>
      <Link href="/notices" className={form.textLink}>
        Back to notices
      </Link>
    </InfoShell>
  );
}
