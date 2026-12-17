import styles from "./TextPreview.module.css";

// 문구 미리보기 (새 공용, 관리자 14 알림 템플릿, IM-720 A). allowed가 있으면 그 밖의 #{변수}는 붉게(서버가 400으로 거절함)
export function TextPreview({ title, body, allowed }: { title?: string | null; body: string; allowed?: string[] }) {
  const parts = body.split(/(#\{[^}]+\})/g);
  return (
    <div className={styles.box}>
      {title && <span className={styles.title}>{title}</span>}
      {parts.map((p, i) => {
        const m = p.match(/^#\{([^}]+)\}$/);
        if (!m) return <span key={i}>{p}</span>;
        const bad = allowed !== undefined && !allowed.includes(m[1]);
        return <span key={i} className={`${styles.var} ${bad ? styles.unknown : ""}`} title={bad ? "이 알림 종류에서 쓸 수 없는 변수" : undefined}>{p}</span>;
      })}
    </div>
  );
}
