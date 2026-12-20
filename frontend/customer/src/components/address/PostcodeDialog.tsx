"use client";

import { useEffect, useRef, useState } from "react";
import { embedPostcode, type PostcodeResult } from "@/lib/postcode";
import dialog from "@/components/ui/DemoDialog.module.css";
import styles from "./Address.module.css";

// 우편번호 찾기 창 (구현 IM-491 A, 체크아웃과 주소록이 함께 쓰는 공용, 구현 IM-955 A): 카카오(다음) 우편번호 서비스를 창 안에 그린다. 스크립트를 못 불러오면 안내만.
export function PostcodeDialog({ open, onClose, onPick }: { open: boolean; onClose: () => void; onPick: (r: PostcodeResult) => void }) {
  const ref = useRef<HTMLDialogElement>(null);
  const frame = useRef<HTMLDivElement>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    const d = ref.current;
    if (!d || !open) return;
    d.showModal();
    setFailed(false);
    if (frame.current) {
      frame.current.innerHTML = "";
      embedPostcode(frame.current, onPick).catch(() => setFailed(true));
    }
    return () => {
      if (d.open) d.close();
    };
    // onPick은 부모가 매번 새로 만들어도 창을 다시 그리지 않는다
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open]);

  if (!open) return null;
  return (
    <dialog ref={ref} className={`${dialog.dialog} ${styles.postcode}`} aria-labelledby="zip-title" onClose={onClose}>
      <div className={dialog.head}>
        <h2 id="zip-title">Find address</h2>
        <button type="button" className={styles.textLink} onClick={onClose}>
          Close
        </button>
      </div>
      {failed && (
        <p className={dialog.error} role="alert">
          The address search could not be loaded. Please check your connection and try again.
        </p>
      )}
      <div ref={frame} className={styles.postcodeFrame} />
    </dialog>
  );
}
