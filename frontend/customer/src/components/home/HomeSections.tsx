import Image from "next/image";
import Link from "next/link";
import { headers } from "next/headers";
import { mediaSrc, navTiles } from "@/config/site";
import { categoryTiles, type Banner, type Rail } from "@/config/home";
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
      <h2 id={id} className={styles.title}>
        {rail.title}
      </h2>
      <p className={styles.lead}>{rail.text}</p>
      <ProductRail products={products} label={rail.title} />
    </section>
  );
}

export function RailSkeleton() {
  return <div className={`container ${styles.section} ${styles.skeleton}`} aria-hidden="true" />;
}

export function EditorialBanner({ banner }: { banner: Banner }) {
  return (
    <figure className={`${styles.banner} ${banner.imageSide === "left" ? styles.imageLeft : ""}`}>
      <figcaption className={styles.bannerText}>
        <h2 className={styles.bannerTitle}>{banner.title}</h2>
        <p className={styles.bannerBody}>{banner.text}</p>
        <Link className={styles.btn} href={banner.cta.href}>
          {banner.cta.label}
        </Link>
      </figcaption>
      <div className={styles.bannerImage}>
        <Image src={mediaSrc(banner.image)!} alt="" width={1165} height={655} sizes="(min-width: 1024px) 65vw, 100vw" unoptimized />
      </div>
    </figure>
  );
}

export async function ShopByCategory() {
  const tree = visibleTree(await getCategories(await channel()));
  if (tree.length === 0) return null;
  return (
    <section className={`container ${styles.section}`} aria-labelledby="shop-by-category">
      <h2 id="shop-by-category" className={styles.title}>
        Shop by Category
      </h2>
      <p className={styles.lead}>From outerwear to accessories, find every piece of the season in one place.</p>
      <ul className={styles.tiles}>
        {tree.map((n) => {
          const tile = categoryTiles[n.pathKey ?? ""];
          const img = tile?.image ?? navTiles[n.pathKey ?? ""]?.[0];
          return (
            <li key={n.pathKey}>
              <Link href={categoryHref(n.pathKey!)} className={styles.tile}>
                <span className={styles.tileImage}>
                  {img && (
                    <Image
                      src={mediaSrc(img)!}
                      alt=""
                      fill
                      sizes="(min-width: 1024px) 18vw, 45vw"
                      unoptimized
                      style={tile?.position ? { objectPosition: tile.position } : undefined}
                    />
                  )}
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
