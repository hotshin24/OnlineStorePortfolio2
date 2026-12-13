import Link from "next/link";
import { Suspense } from "react";
import { site } from "@/config/site";
import { BagButton, MenuToggle } from "./HeaderActions";
import { HeaderFrame } from "./HeaderFrame";
import { PrimaryNav } from "./PrimaryNav";
import styles from "./SiteHeader.module.css";

// 공통 레이아웃 헤더 (시안 header, IM-336 A). 검색은 1차에 두지 않는다 (IM-348 A).
export function SiteHeader() {
  return (
    <HeaderFrame>
      <div className={`container ${styles.utilityBar}`}>
        <nav className={styles.utilityLeft} aria-label="Help">
          <Link href="/customer-service">Customer Service</Link>
        </nav>
        <nav className={styles.utilityRight} aria-label="Account">
          <Link href="/account">Account</Link>
          <BagButton />
        </nav>
      </div>
      <div className={`container ${styles.brandRow}`}>
        <MenuToggle />
        <Link href="/" className={styles.logo}>
          {site.name}
        </Link>
      </div>
      <Suspense fallback={<div className={styles.navPlaceholder} />}>
        <PrimaryNav />
      </Suspense>
    </HeaderFrame>
  );
}
