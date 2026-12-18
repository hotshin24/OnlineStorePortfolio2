import type { Metadata } from "next";
import Link from "next/link";
import { headers } from "next/headers";
import { Suspense } from "react";
import { getProducts } from "@/lib/catalog";
import { channelFromUserAgent } from "@/lib/channel";
import { ProductRail } from "@/components/product/ProductRail";
import { StatePage } from "@/components/ui/StatePage";
import state from "@/components/ui/StatePage.module.css";
import styles from "./not-found.module.css";

// 고객 12 404 쪽 (IM-749 B): 없는 주소·분류·품번(notFound()). 루트 레이아웃 안이라 헤더·푸터·장바구니 서랍은 그대로.
// 아래 New In 줄은 메인과 같은 공용 ProductRail, 상품을 읽지 못하면(0개) 줄을 그리지 않는다.
export const metadata: Metadata = { title: "Page not found" };

export default function NotFound() {
  return (
    <StatePage
      code="404"
      title="Page not found"
      text="The page you're looking for doesn't exist or has moved."
      actions={
        <>
          <Link className={state.primary} href="/">
            Back to Home
          </Link>
          <Link className={state.secondary} href="/category">
            Shop New In
          </Link>
        </>
      }
    >
      <Suspense fallback={null}>
        <NewIn />
      </Suspense>
    </StatePage>
  );
}

async function NewIn() {
  const channel = channelFromUserAgent((await headers()).get("user-agent"));
  const products = await getProducts(channel, { sort: "NEW", size: 4 });
  if (products.length === 0) return null;
  return (
    <section className={`container ${styles.rail}`} aria-labelledby="notfound-new-in">
      <h2 id="notfound-new-in" className={styles.title}>
        New In
      </h2>
      <ProductRail products={products} label="New In" />
    </section>
  );
}
