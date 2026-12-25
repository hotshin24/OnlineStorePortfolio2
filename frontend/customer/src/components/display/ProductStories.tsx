import Link from "next/link";
import type { Story } from "@/lib/displayTypes";
import { DisplayImage } from "./DisplayImage";
import styles from "./Display.module.css";

// 상품 상세의 "Styled in" (S4, IM-1568 A): 이 상품이 나온 이야기 최대 4개. 없으면 구역도 없다
export function ProductStories({ stories }: { stories: Pick<Story, "contentNo" | "title" | "imageUrl">[] }) {
  if (stories.length === 0) return null;
  return (
    <section className={styles.styledIn} aria-labelledby="looks-title">
      <h2 id="looks-title" className={styles.name}>
        Styled in
      </h2>
      <ul>
        {stories.slice(0, 4).map((s) => (
          <li key={s.contentNo}>
            <Link href={`/stories/${s.contentNo}`}>
              <span className={`${styles.media} ${styles.storyMedia}`}>{s.imageUrl && <DisplayImage image={{ pcImageUrl: null, mobileImageUrl: s.imageUrl }} />}</span>
              {s.title}
            </Link>
          </li>
        ))}
      </ul>
    </section>
  );
}
