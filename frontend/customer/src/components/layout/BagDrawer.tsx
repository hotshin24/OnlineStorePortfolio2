"use client";

import Link from "next/link";
import { useEffect, useRef } from "react";
import { useShell } from "./ShellProvider";
import { useBagCount } from "./bag";
import styles from "./BagDrawer.module.css";

// 시안 panelMyCart 자리 (IM-339 A). 담긴 상품 목록은 장바구니 쪽 차례에 채운다.
export function BagDrawer() {
  const { bagOpen, setBagOpen } = useShell();
  const count = useBagCount();
  const ref = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    const d = ref.current;
    if (!d) return;
    if (bagOpen && !d.open) d.showModal();
    if (!bagOpen && d.open) d.close();
  }, [bagOpen]);

  return (
    <dialog
      ref={ref}
      className={styles.drawer}
      aria-labelledby="bag-title"
      onClose={() => setBagOpen(false)}
    >
      <div className={styles.head}>
        <h2 id="bag-title">Your Bag ({count})</h2>
        <button
          type="button"
          className={styles.close}
          onClick={() => setBagOpen(false)}
        >
          Close
        </button>
      </div>
      {count === 0 ? (
        <p className={styles.empty}>Your bag is empty.</p>
      ) : (
        <p className={styles.empty}>{count} item(s) in your bag.</p>
      )}
      <Link
        href="/bag"
        className={styles.cta}
        onClick={() => setBagOpen(false)}
      >
        View Bag
      </Link>
    </dialog>
  );
}
