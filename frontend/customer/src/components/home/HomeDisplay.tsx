import Link from "next/link";
import { headers } from "next/headers";
import type { ReactNode } from "react";
import { channelFromUserAgent } from "@/lib/channel";
import { getHome } from "@/lib/display";
import type { HomeBanner, HomeSection } from "@/lib/displayTypes";
import { site } from "@/config/site";
import { DisplayImage } from "@/components/display/DisplayImage";
import { ExhibitionRow } from "@/components/display/DisplayList";
import display from "@/components/display/Display.module.css";
import { ProductRail } from "@/components/product/ProductRail";
import form from "@/components/ui/Form.module.css";
import page from "@/app/page.module.css";
import styles from "./HomeSections.module.css";

// 담당자가 짠 메인 (M1, PM-199 A). 구역은 다섯 가지이고 모양은 고정 메인의 것 그대로다.
// 첫 구역이 배너가 아니면 헤더가 겹치지 않게 data-plain-home을 둔다 (SiteHeader.module.css가 읽는다).
export async function HomeDisplay({ fixed }: { fixed: ReactNode }) {
  const sections = await getHome(channelFromUserAgent((await headers()).get("user-agent")));
  if (!sections) return fixed; // 편성이 없거나 읽지 못함: 고객에게 오류를 보이지 않는다
  const [first, ...rest] = sections;
  const hero = first.kind === "BANNER" ? first : null;
  return (
    <>
      {hero ? <Hero b={hero} /> : <h1 className={form.srOnly} data-plain-home="">{site.name}</h1>}
      {(hero ? rest : sections).map((s, i) => (s.kind === "BANNER" ? <Banner key={i} b={s} left={i % 2 === 1} /> : <Section key={i} s={s} id={`home-${i}`} />))}
    </>
  );
}
export const HomeSkeleton = () => <div className={page.hero} aria-hidden="true" />;

/** 이 사이트 안의 주소만 ("//다른곳"과 "javascript:"는 링크로 만들지 않는다) */
const inside = (b: HomeBanner) => (b.href && /^\/(?![/\\])/.test(b.href) ? b.href : null);

function Hero({ b }: { b: HomeBanner }) {
  const href = inside(b);
  return (
    <section className={`${page.hero} ${page.heroDisplay}`} aria-labelledby="hero-title">
      <DisplayImage image={b} alt={b.alt} eager />
      <h1 id="hero-title" className={page.heroTitle}>
        {b.title}
      </h1>
      {b.text && <p className={page.heroText}>{b.text}</p>}
      {href && (
        <Link className={page.heroBtn} href={href}>
          {b.ctaLabel ?? "Shop now"}
        </Link>
      )}
    </section>
  );
}

function Banner({ b, left }: { b: HomeBanner; left: boolean }) {
  const href = inside(b);
  return (
    <figure className={`${styles.banner} ${left ? styles.imageLeft : ""}`}>
      <figcaption className={styles.bannerText}>
        <h2 className={styles.bannerTitle}>{b.title}</h2>
        {b.text && <p className={styles.bannerBody}>{b.text}</p>}
        {href && (
          <Link className={styles.btn} href={href}>
            {b.ctaLabel ?? "Shop now"}
          </Link>
        )}
      </figcaption>
      <div className={styles.bannerImage}>
        <DisplayImage image={b} alt={b.alt} />
      </div>
    </figure>
  );
}

function Section({ s, id }: { s: Exclude<HomeSection, HomeBanner>; id: string }) {
  return (
    <section className={`container ${styles.section}`} aria-labelledby={id}>
      <h2 id={id} className={styles.title}>
        {s.title}
      </h2>
      {s.text && <p className={`${styles.lead} ${s.kind === "TEXT" ? styles.plainText : ""}`}>{s.text}</p>}
      {(s.kind === "PRODUCTS" || s.kind === "NEW_IN") && <ProductRail products={s.items} label={s.title} />}
      {s.kind === "EXHIBITIONS" && (
        <ul className={display.exhibitions}>
          {s.items.slice(0, 4).map((e) => (
            <li key={e.exhibitionNo}>
              <ExhibitionRow e={e} level={3} />
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
