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
// 첫 구역이 큰 배너(HERO)가 아니면 헤더가 겹치지 않게 data-plain-home을 둔다 (SiteHeader.module.css가 읽는다).
export async function HomeDisplay({ fixed }: { fixed: ReactNode }) {
  const home = await getHome(channelFromUserAgent((await headers()).get("user-agent")));
  if (!home) return fixed; // 편성이 없거나 읽지 못함: 고객에게 오류를 보이지 않는다
  const top = home.sections[0];
  const hero = top.kind === "BANNER" && top.layout === "HERO" ? top.banners[0] : undefined;
  return (
    <>
      {hero ? <Hero b={hero} /> : <h1 className={form.srOnly} data-plain-home="">{site.name}</h1>}
      {home.sections.map((s, i) => (
        <Section key={i} s={hero && i === 0 ? { ...s, banners: (s as Banners).banners.slice(1) } as Banners : s} id={`home-${i}`} />
      ))}
    </>
  );
}
type Banners = Extract<HomeSection, { kind: "BANNER" }>;
export const HomeSkeleton = () => <div className={page.hero} aria-hidden="true" />;

/** 이 사이트 안의 주소와 https 주소만. 나머지("//다른곳", "javascript:")는 링크로 만들지 않는다 */
const safe = (href?: string) => (href && (/^\/(?![/\\])/.test(href) || /^https:\/\//.test(href)) ? href : null);

function Hero({ b }: { b: HomeBanner }) {
  const href = safe(b.href);
  return (
    <section className={`${page.hero} ${page.heroDisplay}`} aria-label={b.title ? undefined : site.name} aria-labelledby={b.title ? "hero-title" : undefined}>
      <DisplayImage image={b} alt={b.alt ?? ""} eager />
      <h1 id="hero-title" className={b.title ? page.heroTitle : form.srOnly}>
        {b.title ?? site.name}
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
  const href = safe(b.href);
  return (
    <figure className={`${styles.banner} ${left ? styles.imageLeft : ""}`}>
      <figcaption className={styles.bannerText}>
        {b.title && <h2 className={styles.bannerTitle}>{b.title}</h2>}
        {b.text && <p className={styles.bannerBody}>{b.text}</p>}
        {href && (
          <Link className={styles.btn} href={href}>
            {b.ctaLabel ?? "Shop now"}
          </Link>
        )}
      </figcaption>
      <div className={styles.bannerImage}>
        <DisplayImage image={b} alt={b.alt ?? ""} />
      </div>
    </figure>
  );
}

function Tile({ b }: { b: HomeBanner }) {
  const href = safe(b.href);
  // 이름이 글로 있으면 사진은 꾸밈이다. 없으면 사진의 설명이 링크의 이름이 된다
  const inner = (
    <>
      <span className={styles.tileImage}>
        <DisplayImage image={b} alt={b.title ? "" : (b.alt ?? "")} />
      </span>
      {b.title && <span className={styles.tileName}>{b.title}</span>}
    </>
  );
  return href ? (
    <Link href={href} className={styles.tile}>
      {inner}
    </Link>
  ) : (
    <div className={styles.tile}>{inner}</div>
  );
}

function Section({ s, id }: { s: HomeSection; id: string }) {
  if (s.kind === "BANNER" && s.layout !== "TILE") return s.banners.map((b, i) => <Banner key={i} b={b} left={s.layout === "IMAGE_LEFT"} />);
  const more = safe(s.moreHref);
  return (
    <section className={`container ${styles.section}`} aria-labelledby={s.title ? id : undefined}>
      {s.title && (
        <h2 id={id} className={styles.title}>
          {s.title}
        </h2>
      )}
      {s.text && <p className={`${styles.lead} ${s.kind === "TEXT" ? styles.plainText : ""}`}>{s.text}</p>}
      {(s.kind === "PRODUCTS" || s.kind === "NEW_IN") && <ProductRail products={s.products} label={s.title ?? "Products"} />}
      {s.kind === "BANNER" && (
        <ul className={`${styles.tiles} ${styles.displayTiles}`}>
          {s.banners.map((b, i) => (
            <li key={i}>
              <Tile b={b} />
            </li>
          ))}
        </ul>
      )}
      {s.kind === "EXHIBITIONS" && (
        <ul className={display.exhibitions}>
          {s.exhibitions.map((e) => (
            <li key={e.exhibitionNo}>
              <ExhibitionRow e={e} level={3} />
            </li>
          ))}
        </ul>
      )}
      {more && (
        <p className={styles.more}>
          <Link href={more}>
            View all{s.title && <span className={form.srOnly}>: {s.title}</span>}
          </Link>
        </p>
      )}
    </section>
  );
}
