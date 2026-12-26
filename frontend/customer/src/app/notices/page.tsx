import type { Metadata } from "next";
import { headers } from "next/headers";
import { notFound } from "next/navigation";
import { Suspense } from "react";
import { NOTICES_ENABLED } from "@/config/display";
import { channelFromUserAgent } from "@/lib/channel";
import { getNotices } from "@/lib/display";
import { DisplayList } from "@/components/display/DisplayList";
import { InfoShell } from "@/components/layout/InfoShell";
import { Loading } from "@/components/ui/Loading";
import styles from "@/components/display/Display.module.css";

export const metadata: Metadata = { title: "Notices", alternates: { canonical: "/notices" } };

// 공지 목록 (N1)
export default function Page() {
  if (!NOTICES_ENABLED) notFound();
  return (
    <InfoShell active="/notices" title="Notices">
      <Suspense fallback={<Loading />}>
        <List />
      </Suspense>
    </InfoShell>
  );
}

async function List() {
  const first = await getNotices(channelFromUserAgent((await headers()).get("user-agent")));
  return first.items.length ? <DisplayList kind="notice" first={first} /> : <p className={styles.lead}>There are no notices.</p>;
}
