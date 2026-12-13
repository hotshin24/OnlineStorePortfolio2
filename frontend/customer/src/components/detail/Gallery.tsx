"use client";

import Image from "next/image";
import { useRef, useState } from "react";
import { mediaSrc } from "@/config/site";
import type { DetailMedia } from "@/lib/product";
import styles from "./Gallery.module.css";

// 상품 사진 (시안 detailSlider + thumbPager, 구현 IM-411 A): 큰 사진 한 장씩 가로로 밀고(scroll-snap), 아래 썸네일 줄로 옮긴다.
// 영상은 소리 없이 자동 재생 (화면 ①). 컬러가 바뀌면 부모가 key를 바꿔 처음 사진부터.
export function Gallery({ media, name }: { media: DetailMedia[]; name: string }) {
  const ref = useRef<HTMLUListElement>(null);
  const [active, setActive] = useState(0);

  function go(i: number) {
    const el = ref.current;
    if (!el) return;
    el.scrollTo({ left: el.clientWidth * i, behavior: "smooth" });
    setActive(i);
  }

  if (media.length === 0) return <div className={styles.gallery} aria-hidden="true" />;

  return (
    <section className={styles.gallery} aria-label="Product images" aria-roledescription="carousel">
      <ul
        ref={ref}
        className={styles.slides}
        onScroll={(e) => {
          const el = e.currentTarget;
          if (el.clientWidth > 0) setActive(Math.round(el.scrollLeft / el.clientWidth));
        }}
      >
        {media.map((m, i) => (
          <li key={m.styleMediaId} aria-roledescription="slide" aria-label={`${i + 1} of ${media.length}`}>
            {m.mediaKindCd === "VIDEO" ? (
              <video src={mediaSrc(m.mediaUrl)!} poster={mediaSrc(m.videoThumbnailUrl) ?? undefined} autoPlay muted loop playsInline />
            ) : (
              <Image
                src={mediaSrc(m.mediaUrl)!}
                alt={m.alternativeTextCn ?? name}
                fill
                sizes="(min-width: 1024px) 55vw, 100vw"
                priority={i === 0}
                unoptimized
              />
            )}
          </li>
        ))}
      </ul>
      {media.length > 1 && (
        <ol className={styles.thumbs} aria-label="Choose image">
          {media.map((m, i) => (
            <li key={m.styleMediaId}>
              <button type="button" aria-current={i === active ? "true" : undefined} onClick={() => go(i)}>
                <Image src={mediaSrc(m.videoThumbnailUrl ?? m.mediaUrl)!} alt={`Image ${i + 1}`} fill sizes="80px" unoptimized />
              </button>
            </li>
          ))}
        </ol>
      )}
    </section>
  );
}
