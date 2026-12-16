import { useEffect, useRef, useState } from "react";
import { embedPostcode, type PostcodeResult } from "../../lib/postcode";
import { Dialog } from "./Dialog";
import form from "./Form.module.css";
import styles from "./PostcodeDialog.module.css";

// 우편번호 찾기 창 (관리자 02 배송지 변경): 카카오(다음) 우편번호 서비스를 창 안에 그린다(구현 IM-491 A와 같음). 못 불러오면 안내만.
export function PostcodeDialog({ open, onClose, onPick }: { open: boolean; onClose: () => void; onPick: (r: PostcodeResult) => void }) {
  const frame = useRef<HTMLDivElement>(null);
  const [failed, setFailed] = useState(false);
  const pick = useRef(onPick);
  useEffect(() => {
    pick.current = onPick;
  }, [onPick]);

  useEffect(() => {
    if (!open || !frame.current) return;
    const el = frame.current;
    el.innerHTML = "";
    let alive = true;
    embedPostcode(el, (r) => pick.current(r)).catch(() => alive && setFailed(true));
    return () => {
      alive = false;
    };
  }, [open]);

  return (
    <Dialog title="우편번호 찾기" open={open} onClose={onClose} wide>
      {failed && (
        <p className={form.alert} role="alert">
          주소 검색을 불러오지 못했습니다. 연결을 확인하고 다시 여세요.
        </p>
      )}
      <div ref={frame} className={styles.frame} />
    </Dialog>
  );
}
