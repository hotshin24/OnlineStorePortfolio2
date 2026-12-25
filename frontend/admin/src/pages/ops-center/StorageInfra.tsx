import { label } from "../../config/codes";
import { num, shortDateTime } from "../../lib/format";
import { bytes, CONNECT_FAILURE, DISK, VIRTUAL, type OpsStorage, type StorageView } from "../../lib/opsCenter";
import form from "../../components/ui/Form.module.css";
import page from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 저장 공간 탭의 장비 구역 (인프라-1 A): 홈서버 연결, 가상 디스크, 세션 작업 폴더. 읽기만 한다.
// 홈서버의 주소, 계정, 접속 방식은 서버가 내보내지 않고 화면에도 적지 않는다.

/** 홈서버와 끊긴 때의 설명 한 줄 */
export function disconnected(v: StorageView): string {
  const c = v.connection;
  return `홈서버 연결 끊김${c?.failedSince ? ` (${shortDateTime(c.failedSince)}부터)` : ""}${c?.failure ? `: ${label(CONNECT_FAILURE, c.failure)}` : ""}. 지금 값을 모릅니다. 마지막으로 잰 때 ${v.collectedAt ? shortDateTime(v.collectedAt) : "없음"}.`;
}

/** "수집 상태" 표의 홈서버 줄 */
export function ConnectionRow({ d }: { d: OpsStorage }) {
  const h = d.home, c = h.connection;
  const state = { OFF: "– 꺼짐", MISSING: "✕ 파일이 없음", BROKEN: "✕ 읽을 수 없음", OUTDATED: "✕ 멈춤", DISCONNECTED: "✕ 연결 끊김", OK: "✓ 성공" }[h.state];
  return (
    <tr><th scope="row">홈서버의 디스크, Docker, 백업 (가져온 때)</th><td className={table.nowrap}>{state}</td><td className={table.nowrap}>{shortDateTime(h.collectedAt)}</td>
      <td>{h.state === "OFF" || h.state === "MISSING" || h.state === "BROKEN" ? "모두" : h.state === "DISCONNECTED" ? `${label(CONNECT_FAILURE, c?.failure)}${c?.failedSince ? `, ${shortDateTime(c.failedSince)}부터` : ""}` : h.state === "OUTDATED" ? "모두 (가져오기가 멈춤)" : [!h.disks && "디스크", !h.docker && "Docker", !h.virtualDisks && "가상 디스크", !h.places && "백업"].filter(Boolean).join(", ") || "없음"}</td></tr>
  );
}

export function VirtualDisks({ d }: { d: OpsStorage }) {
  const rows = ([["맥북", d.outside], ["홈서버", d.home]] as [string, StorageView][]).flatMap(([device, v]) => (v.virtualDisks ?? []).map((x) => ({ device, ...x })));
  return (
    <section className={page.block} aria-labelledby="st-virtual">
      <h2 id="st-virtual">가상 디스크</h2>
      {rows.length === 0 ? <p>가상 디스크를 재지 못했습니다. 없다는 뜻이 아닙니다.</p> : (
        <div className={table.wrap} role="group" aria-label="가상 디스크" tabIndex={0}>
          <table className={table.table}>
            <thead><tr><th scope="col">장비</th><th scope="col">무엇</th><th scope="col">들어 있는 디스크</th><th scope="col" className={table.num}>크기</th><th scope="col">무엇을 잰 값</th></tr></thead>
            <tbody>{rows.map((x) => (
              <tr key={x.device + x.code}><td>{x.device}</td><th scope="row">{label(VIRTUAL, x.code)}</th><td>{label(DISK, x.disk)}</td>
                {x.available ? <><td className={table.num}>{bytes(x.fileBytes ?? x.usedBytes)}</td><td>{x.fileBytes !== null ? "파일의 크기" : "안에서 쓴 양"}</td></> : <td colSpan={2}>모름 (꺼져 있거나 재지 못함)</td>}</tr>
            ))}</tbody>
          </table>
        </div>
      )}
      <p className={form.small}>디스크의 쓴 양에 이미 들어 있는 값이라 더하지 않습니다. 안에서 지워도 파일은 저절로 작아지지 않습니다. 파일의 크기와 안에서 쓴 양은 다른 값이라 서로 견주지 않습니다.</p>
    </section>
  );
}

/** 세션 작업 폴더의 기준(GB): 화면과 시험을 맡은 세션은 2, 나머지는 1 (저장소 재설계 2026-12-25) */
const WIDE = [6, 12, 13, 14, 21, 22, 29, 30];
const quota = (s: number) => (WIDE.includes(s) ? 2e9 : 1e9);

export function Sessions({ d }: { d: OpsStorage }) {
  const s = d.outside.sessions;
  return (
    <section className={page.block} aria-labelledby="st-session">
      <h2 id="st-session">세션 작업 폴더</h2>
      {!s?.items ? <p>세션 폴더의 크기를 재지 못했거나 재지 않고 있습니다.{s && ` 마지막으로 잰 때 ${shortDateTime(s.measuredAt)}.`}</p> : (
        <>
          <p>잰 때 {shortDateTime(s.measuredAt)} (8시간마다)</p>
          <div className={table.wrap} role="group" aria-label="세션 작업 폴더" tabIndex={0}>
            <table className={table.table}>
              <thead><tr><th scope="col">세션</th><th scope="col" className={table.num}>크기</th><th scope="col" className={table.num}>기준</th><th scope="col">상태</th></tr></thead>
              <tbody>{[...s.items].sort((a, b) => (b.bytes ?? -1) - (a.bytes ?? -1)).map((x) => (
                <tr key={x.session}><th scope="row">{num(x.session)}번</th><td className={table.num}>{x.bytes === null ? "모름" : bytes(x.bytes)}</td><td className={table.num}>{bytes(quota(x.session))}</td><td>{x.bytes === null ? "○ 재지 못함" : x.bytes > quota(x.session) ? "▲ 기준을 넘음" : "✓ 기준 안"}</td></tr>
              ))}</tbody>
            </table>
          </div>
        </>
      )}
      <p className={form.small}>맥의 복제 파일은 여러 폴더가 같은 자리를 나눠 써도 폴더마다 세므로, 합이 디스크에서 실제로 쓴 양보다 클 수 있습니다.</p>
    </section>
  );
}
