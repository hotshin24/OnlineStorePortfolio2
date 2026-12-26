import type { ReactNode } from "react";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { Loading } from "../../components/ui/Loading";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { canOps } from "../../lib/opsCenter";
import { useMe } from "../../lib/session";
import { Forbidden } from "../MenuPage";
import form from "../../components/ui/Form.module.css";
import page from "../../components/ui/Page.module.css";
import styles from "./OpsCenter.module.css";

/** 최고 관리자가 아니면 권한 없음 쪽 (주소를 직접 열었을 때) */
export function OpsOnly({ children }: { children: ReactNode }) {
  const { data: me } = useMe();
  return canOps(me) ? <>{children}</> : <Forbidden />;
}

const denied = (e: unknown) => isApiError(e) && (e.status === 401 || e.status === 403);
/** 다시 물을 간격. 멈춤을 눌렀거나 권한이 없으면 묻지 않는다. 가려진 탭에서는 react-query가 멈춘다 */
export const every = (seconds: number, paused: boolean) => (q: { state: { error: unknown } }) => (paused || denied(q.state.error) ? false : seconds * 1000);

/**
 * 갱신 줄. 물은 때(화면)와 값을 잰 때를 나눠 적는다. 끊긴 때와 돌아온 때만 읽어 준다(status).
 * @param stale 서버가 새로 읽지 못해 옛 값을 준 것. error는 서버에 닿지 못한 것
 */
export function RefreshLine({ seconds, asked, measured, stale, error, note, paused, onPause }: {
  seconds: number; asked?: string; measured: string; stale: boolean; error: boolean; note: string; paused: boolean; onPause: () => void;
}) {
  return (
    <div className={styles.refresh}>
      <span>{paused ? "자동 갱신 일시 정지" : `${seconds}초 간격 자동 갱신`}{asked && ` · 서버 응답 ${asked}`}</span>
      <span>{measured}</span>
      <span>{note}</span>
      <button type="button" className={page.toolSmall} onClick={onPause}>{paused ? "갱신 재개" : "일시 정지"}</button>
      <span role="status" className={styles.stale}>{error ? "연결이 끊겨 마지막으로 수신한 값을 표시하고 있습니다." : stale ? "서버가 최신 값을 읽지 못해 이전 값을 표시하고 있습니다." : ""}</span>
    </div>
  );
}

/** @param ai AI 실행 관제. AI Control Center의 화면이라 관제센터의 탭을 두지 않는다 (센터-3 A) */
export function OpsFrame({ q, ai, children }: { q: { data?: unknown; error: unknown; isFetching?: boolean; refetch: () => unknown }; ai?: boolean; children: ReactNode }) {
  if (q.error && denied(q.error)) return <Forbidden />;
  return (
    <>
      <h1 className={page.title}>{ai ? "AI 실행 관제" : "관제센터"}</h1>
      {!ai && <LinkTabs label="관제센터" tabs={[{ to: "/ops-center/system", text: "시스템" }, { to: "/ops-center/integrity", text: "무결성" }, { to: "/ops-center/storage", text: "저장 공간" }, { to: "/ops-center/tests", text: "장애 시험" }]} />}
      {q.error && <p className={form.alert} role="alert">{errorText(q.error)} <button type="button" className={page.toolSmall} disabled={q.isFetching} onClick={() => { void q.refetch(); }}>다시 불러오기</button></p>}
      {q.data ? <div className={styles.layout}>{children}</div> : q.error ? null : <Loading />}
    </>
  );
}

/** 읽지 못한 구역. 0건이나 0으로 보이지 않게 */
export const Unread = () => <p className={form.alert} role="note">지금 읽을 수 없습니다. 0건이라는 뜻이 아닙니다.</p>;
