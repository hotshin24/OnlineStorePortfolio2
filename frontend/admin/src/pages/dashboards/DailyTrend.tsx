import { CompareChart } from "../../components/ui/CompareChart";
import { num } from "../../lib/format";
import type { Row } from "../../lib/dashboards";
import d from "./Dashboards.module.css";

export function DailyTrend({ title, rows, today, fields, format = (v) => `${num(v)}건`, tick = num }: {
  title: string; rows: Row[]; today: string; fields: { key: string; name: string }[];
  format?: (v: number) => string; tick?: (v: number) => string;
}) {
  const past = rows.filter(r => String(r.dt) < today), current = rows.find(r => String(r.dt) === today);
  return <div className={d.stack}>
    <p className={d.cellSub}>어제까지는 선으로, 오늘은 별도 점으로 표시합니다. 오늘 값은 과거 그래프의 눈금에 포함하지 않습니다.</p>
    <div className={fields.length === 1 ? d.stack : d.two}>{fields.map(f => <div key={f.key}>
      <h3>{f.name} · 어제까지</h3>
      <CompareChart height={220} title={`${title} · ${f.name} · 어제까지`} name={f.name} format={format} tick={tick}
        points={past.map(r => ({ label: String(r.dt).slice(5), name: String(r.dt), value: typeof r[f.key] === "number" ? r[f.key] as number : null }))} />
    </div>)}</div>
    <div role="group" aria-label="오늘 (진행 중)" className={d.runningValues}>
      <strong>○ 오늘 (진행 중)</strong>
      {fields.map(f => <span key={f.key}>{f.name} <b>{typeof current?.[f.key] === "number" ? format(current[f.key] as number) : "집계 없음"}</b></span>)}
    </div>
  </div>;
}
