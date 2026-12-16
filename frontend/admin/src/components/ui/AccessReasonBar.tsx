import { ACCESS_REASON } from "../../config/codes";
import { setAccessReason, useAccessReason } from "../../lib/accessReason";
import styles from "./AccessReasonBar.module.css";

// 열람 사유 칸 (새 공용, 관리자 02, IM-553 A): 개인정보를 보는 쪽의 제목 줄 오른쪽에 둔다(검색 조건과 떨어뜨림, IM-559 A).
// 검색 조건이 아니라 개인정보 접속 기록에 남길 사유: 고른 값은 이 탭에서 유지되고 조회·가림 해제 때 머리글로 간다. 목록 결과에는 영향이 없다.
export function AccessReasonBar() {
  const r = useAccessReason();
  const code = r?.code ?? "";
  const desc = r?.desc ?? "";
  return (
    <div className={styles.bar}>
      <label className={styles.label} htmlFor="access-reason">
        열람 사유 <span>(개인정보 접속 기록용)</span>
      </label>
      <select id="access-reason" className={styles.select} value={code} onChange={(e) => setAccessReason(e.target.value ? { code: e.target.value, desc } : null)}>
        <option value="">고르세요</option>
        {ACCESS_REASON.map(([c, n]) => (
          <option key={c} value={c}>
            {n}
          </option>
        ))}
      </select>
      {code === "OTHER" && (
        <input
          className={styles.desc}
          aria-label="기타 사유 설명"
          placeholder="사유를 적어 주세요 (500자까지)"
          maxLength={500}
          value={desc}
          onChange={(e) => setAccessReason({ code, desc: e.target.value })}
        />
      )}
      <span className={styles.hint}>
        {code ? "목록 결과에는 영향이 없습니다. 조회·가림 해제 때 이 사유가 접속 기록에 남습니다." : "열람 사유를 고르면 조회할 수 있습니다. 목록 결과에는 영향이 없습니다."}
      </span>
    </div>
  );
}
