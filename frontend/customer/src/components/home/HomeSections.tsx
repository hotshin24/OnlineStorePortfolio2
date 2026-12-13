import Image from "next/image";
import Link from "next/link";
import { headers } from "next/headers";
import { mediaSrc, navTiles } from "@/config/site";
import type { Banner, Rail } from "@/config/home";
import { getCategories, getProducts } from "@/lib/catalog";
import { categoryHref, visibleTree } from "@/lib/category";
import { channelFromUserAgent } from "@/lib/channel";
import { ProductRail } from "@/components/product/ProductRail";
import styles from "./HomeSections.module.css";

// 메인 블록 (고객 02 메인, IM-353 B). 상품 줄은 요청 채널로 목록 API를 부르므로 Suspense 안에서 그린다.

async function channel() {
  return channelFromUserAgent((await headers()).get("user-agent"));
}

export async function NewInRail({ rail }: { rail: Rail }) {
  const products = await getProducts(await channel(), { gender: rail.gender, sort: "NEW", size: 8 });
  if (products.length === 0) return null;
  const id = `rail-${rail.gender.toLowerCase()}`;
  return (
    <section className={`container ${styles.section}`} aria-labelledby={id}>
      <div className={styles.railHead}>
        <div>
          <h2 id={id} className={styles.title}>
            {rail.title}
          </h2>
          <p className={styles.text}>{rail.text}</p>
        </div>
        <Link className={styles.more} href={`/category?gender=${rail.gender}&sort=NEW`}>
          View all
        </Link>
      </div>
      <ProductRail products={products} label={rail.title} />
    </section>
  );
}

export function RailSkeleton() {
  return <div className={`container ${styles.section} ${styles.skeleton}`} aria-hidden="true" />;
}

export function EditorialBanner({ banner }: { banner: Banner }) {
  return (
    <figure className={`container ${styles.section} ${styles.banner} ${banner.imageSide === "right" ? styles.imageRight : ""}`}>
      <div className={styles.bannerImage}>
        <Image src={mediaSrc(banner.image)!} alt="" fill sizes="(min-width: 1024px) 60vw, 100vw" unoptimized />
      </div>
      <figcaption className={styles.bannerText}>
        <h2 className={styles.title}>{banner.title}</h2>
        <p className={styles.text}>{banner.text}</p>
        <Link className={styles.btn} href={banner.cta.href}>
          {banner.cta.label}
        </Link>
      </figcaption>
    </figure>
  );
}

export async function ShopByCategory() {
  const tree = visibleTree(await getCategories(await channel()));
  if (tree.length === 0) return null;
  return (
    <section className={`container ${styles.section}`} aria-labelledby="shop-by-category">
      <h2 id="shop-by-category" className={`${styles.title} ${styles.center}`}>
        Shop by Category
      </h2>
      <ul className={styles.tiles}>
        {tree.map((n) => {
          const img = navTiles[n.pathKey ?? ""]?.[0];
          return (
            <li key={n.pathKey}>
              <Link href={categoryHref(n.pathKey!)} className={styles.tile}>
                <span className={styles.tileImage}>
                  {img && <Image src={mediaSrc(img)!} alt="" fill sizes="(min-width: 1024px) 18vw, 45vw" unoptimized />}
                </span>
                <span className={styles.tileName}>{n.name}</span>
              </Link>
            </li>
          );
        })}
      </ul>
    </section>
  );
}
