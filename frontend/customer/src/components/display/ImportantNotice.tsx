import { headers } from "next/headers";
import Link from "next/link";
import { NOTICES_ENABLED } from "@/config/display";
import { channelFromUserAgent } from "@/lib/channel";
import { getImportantNotices } from "@/lib/display";
import styles from "./Display.module.css";

// 개인정보 유출 공지 띠 (N3, IM-1566 A). 승인되어 게시 중인 유출 공지를 서버가 줄 때만 보이고 닫을 수 없다.
// 누구의 정보인지는 적지 않는다. 한 사람씩 문자·이메일로 알리는 통지를 대신하지 않는다: 연락이 닿지 않은 고객이 알게 하는 자리다.
export async function ImportantNotice() {
  if (!NOTICES_ENABLED) return null;
  const notices = await getImportantNotices(channelFromUserAgent((await headers()).get("user-agent")));
  if (notices.length === 0) return null;
  return (
    <div className={styles.band} role="region" aria-label="Important notice">
      {notices.map((n) => (
        <p key={n.noticeId}>
          Important:{" "}
          <Link className={styles.bandLink} href={`/notices/${n.noticeId}`}>
            {n.title}
          </Link>
        </p>
      ))}
    </div>
  );
}
