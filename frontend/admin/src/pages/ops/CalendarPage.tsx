import { useState } from "react";
import { useSearchParams } from "react-router";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions } from "../../components/ui/DialogParts";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { DAY_KINDS, dayEditable, fetchCalendar, updateCalendarDay, type CalendarDay } from "../../lib/opsSettings";
import { HOLIDAY_TYPE, label } from "../../config/codes";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import c from "./Calendar.module.css";
import { Loading } from "../../components/ui/Loading";

// 관리자 13 영업일 달력 (설계 시스템 화면 ③ 10·11, SY-21 A·SY-32 A, 구현 IM-700 A·IM-701 A). 월은 ?month=YYYY-MM
const WEEK = ["일", "월", "화", "수", "목", "금", "토"];
const FLAGS = [
  ["businessDayYn", "법정"], ["shippingWorkYn", "출고"], ["carrierPickupYn", "집화"],
] as const;

function iso(d: Date): string {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

function shift(month: string, n: number): string {
  const [y, m] = month.split("-").map(Number);
  const d = new Date(y, m - 1 + n, 1);
  return iso(d).slice(0, 7);
}

export function CalendarPage() {
  const [sp, setSp] = useSearchParams();
  const [today] = useState(() => iso(new Date()));
  const month = /^\d{4}-\d{2}$/.test(sp.get("month") ?? "") ? String(sp.get("month")) : today.slice(0, 7);
  const { data: me } = useMe();
  const write = can(me, "SYS_BUSINESS_CALENDAR", "WRITE");
  const [open, setOpen] = useState<CalendarDay | null>(null);
  const [notice, setNotice] = useState("");
  const q = useQuery({ queryKey: ["calendar", month], queryFn: () => fetchCalendar(month) });
  const days = q.data ?? [];
  const lead = days.length ? new Date(`${days[0].calendarDt}T00:00:00`).getDay() : 0;
  const go = (m: string) => setSp({ month: m });

  return (
    <>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>영업일 달력</h1>
      </div>
      <p className={form.small}>
        법정 영업일은 법정 기한(공급 조치·환불), 출고 작업일은 내부 출고 목표일, 택배 집화일은 도착 예정일 계산에 씁니다 (SY-21 A).
        화면에서는 내일 이후의 임시 공휴일·회사 휴무·택배 휴무만 지정하고, 이미 계산해 저장한 기한은 바뀌지 않습니다. 다음 해 행은 Flyway로 만듭니다.
      </p>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      <div className={styles.filters}>
        <div className={styles.filterRow}>
          <div className={styles.buttons}>
            <button type="button" className={styles.toolSmall} onClick={() => go(shift(month, -1))} aria-label="이전 달">‹</button>
            <b aria-live="polite">{month.replace("-", "년 ")}월</b>
            <button type="button" className={styles.toolSmall} onClick={() => go(shift(month, 1))} aria-label="다음 달">›</button>
            <button type="button" className={styles.toolSmall} onClick={() => go(today.slice(0, 7))}>이번 달</button>
          </div>
          <div className={c.legend}>
            <span>칸 아래 표시 = 쉬는 구분 (법정 영업일·출고 작업·택배 집화)</span>
            {write && <span>누를 수 있는 칸 = 내일 이후 평일·지정한 휴무</span>}
          </div>
        </div>
      </div>
      {q.isError && <p className={form.alert} role="alert">{errorText(q.error)}</p>}
      {q.isPending && <Loading />}
      {!q.isPending && days.length === 0 && !q.isError && <p className={styles.muted}>이 달은 달력 행이 없습니다 (다음 해 행은 Flyway로 만듭니다).</p>}
      {days.length > 0 && (
        <div className={c.month} role="grid" aria-label={`${month} 영업일 달력`}>
          {WEEK.map((w) => <div key={w} className={c.weekday} role="columnheader">{w}</div>)}
          {Array.from({ length: lead }, (_, i) => <div key={`b${i}`} className={`${c.day} ${c.blank}`} />)}
          {days.map((d) => {
            const off = FLAGS.filter(([k]) => d[k] === "N");
            const editable = write && dayEditable(d, today);
            const body = (
              <>
                <span className={`${c.num} ${d.businessDayYn === "N" ? c.closed : ""}`}>{Number(d.calendarDt.slice(8))}</span>
                {d.holidayNm && <span className={c.holidayName}>{d.holidayNm}</span>}
                {off.length > 0 && off.length < 3 && (
                  <span className={c.flags}>{off.map(([k, n]) => <span key={k} className={table.badge}>{n} 쉼</span>)}</span>
                )}
                {off.length === 3 && d.holidayTypeCd !== "WEEKEND" && <span className={table.badge}>{label(HOLIDAY_TYPE, d.holidayTypeCd)}</span>}
              </>
            );
            const cls = `${c.day} ${d.calendarDt <= today ? c.past : ""}`;
            const title = `${d.calendarDt} ${d.holidayNm ?? "평일"} · 법정 ${d.businessDayYn} · 출고 ${d.shippingWorkYn} · 집화 ${d.carrierPickupYn}`;
            return editable
              ? <button key={d.calendarDt} type="button" className={cls} title={title} onClick={() => setOpen(d)}>{body}</button>
              : <div key={d.calendarDt} className={cls} title={title} role="gridcell">{body}</div>;
          })}
        </div>
      )}
      {open && <DayDialog d={open} onClose={() => setOpen(null)} onDone={(t) => { setOpen(null); setNotice(t); }} />}
    </>
  );
}

const FORM = "calendar-day-form";

/** 날짜 수정 창 (IM-701 A): 종류를 고르면 세 구분이 정해짐, 이름은 휴무일 때 필수 30자 */
function DayDialog({ d, onClose, onDone }: { d: CalendarDay; onClose: () => void; onDone: (t: string) => void }) {
  const qc = useQueryClient();
  const now = DAY_KINDS.find((k) => k.cd === (d.holidayTypeCd ?? "")) ?? DAY_KINDS[3];
  const [kind, setKind] = useState<string>(now.cd);
  const [nm, setNm] = useState(d.holidayNm ?? "");
  const k = DAY_KINDS.find((x) => x.cd === kind) ?? DAY_KINDS[3];
  const open = k.cd === "";
  const m = useMutation({
    mutationFn: () => updateCalendarDay(d, {
      businessDayYn: k.b, shippingWorkYn: k.s, carrierPickupYn: k.c, holidayTypeCd: open ? null : k.cd, holidayNm: open ? null : nm.trim(),
    }),
    onSettled: () => qc.invalidateQueries({ queryKey: ["calendar"] }),
    onSuccess: () => onDone(open ? `${d.calendarDt}을 평일로 되돌렸습니다.` : `${d.calendarDt}을 ${k.name}(으)로 저장했습니다.`),
  });
  const changed = kind !== now.cd || (!open && nm.trim() !== (d.holidayNm ?? ""));
  return (
    <Dialog title={`${d.calendarDt} (${WEEK[new Date(`${d.calendarDt}T00:00:00`).getDay()]})`} open onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok={changed && (open || (nm.trim() !== "" && nm.trim().length <= 30))} okText="저장" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>지금: {d.holidayNm ?? "평일"} · 법정 {d.businessDayYn} · 출고 {d.shippingWorkYn} · 집화 {d.carrierPickupYn}</p>
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>종류</legend>
          {DAY_KINDS.map((x) => (
            <label key={x.name} className={form.check}>
              <input type="radio" name="kind" checked={kind === x.cd} onChange={() => setKind(x.cd)} />
              {x.name} <span className={styles.muted}>— {x.hint}</span>
            </label>
          ))}
        </fieldset>
        {!open && (
          <label className={form.field}>
            <span>휴일 이름 (30자)</span>
            <input className={form.control} value={nm} maxLength={30} required onChange={(e) => setNm(e.target.value)} placeholder="예: 시무식" />
          </label>
        )}
        <p className={form.small}>저장하면 관리자 작업 로그에 바뀐 항목이 남습니다. 이미 계산해 저장한 기한은 다시 계산하지 않습니다 (SY-21 A).</p>
        {m.isError && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}
