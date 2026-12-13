import Link from "next/link";
import { Suspense } from "react";
import { site } from "@/config/site";
import { getCategories } from "@/lib/catalog";
import { categoryHref, visibleTree } from "@/lib/category";
import styles from "./SiteFooter.module.css";

// 공통 레이아웃 푸터 (시안 footer, IM-336 A). 뉴스레터는 두지 않고 사업자 정보를 시안 안내문 자리에 표시한다 (IM-349 A). 색·글자 크기는 시안 global.css 값
async function ShopLinks() {
  const tree = visibleTree(await getCategories("PC"));
  return (
    <ul>
      {tree.map((n) => (
        <li key={n.pathKey}>
          <Link href={categoryHref(n.pathKey!)}>{n.name}</Link>
        </li>
      ))}
    </ul>
  );
}

export function SiteFooter() {
  return (
    <footer className={styles.footer}>
      <div className="container">
        <div className={styles.top}>
          <div className={styles.brand}>
            <Link href="/" className={styles.logo}>
              {site.name}
            </Link>
            <small>{site.copyright}</small>
          </div>
          <section>
            <h2>Shop</h2>
            <Suspense fallback={null}>
              <ShopLinks />
            </Suspense>
          </section>
          <section>
            <h2>Customer Service</h2>
            <ul>
              {site.customerService.map((l) => (
                <li key={l.href}>
                  <Link href={l.href}>{l.label}</Link>
                </li>
              ))}
            </ul>
          </section>
          <section>
            <h2>Legal</h2>
            <ul>
              {site.legal.map((l) => (
                <li key={l.href}>
                  <Link href={l.href}>{l.label}</Link>
                </li>
              ))}
            </ul>
          </section>
          <section>
            <h2>Follow us on</h2>
            <ul>
              {site.follow.map((l) => (
                <li key={l.href}>
                  <a href={l.href} target="_blank" rel="noopener noreferrer">
                    {l.label}
                    <span className={styles.srOnly}> (opens in a new tab)</span>
                  </a>
                </li>
              ))}
            </ul>
          </section>
        </div>
        <dl className={styles.business}>
          {site.business.map((b) => (
            <div key={b.label}>
              <dt>{b.label}</dt>
              <dd>{b.value}</dd>
            </div>
          ))}
        </dl>
        <div className={styles.notice}>
          {site.notice.map((t) => (
            <p key={t}>{t}</p>
          ))}
        </div>
      </div>
    </footer>
  );
}
