import { LineChart } from "../../components/ui/LineChart";
import { CompareChart } from "../../components/ui/CompareChart";
import type { Row } from "../../lib/dashboards";

// 누락은 0으로 바꾸지 않고 오늘은 끝난 날의 선과 분리한다.
export function HistoryTrend({ title, rows, today, dateKey = "dt", fields, format, tick, separate = false, height = 260 }: {
  title: string; rows: Row[]; today: string; dateKey?: string;
  fields: [string, string][]; format: (v: number) => string; tick?: (v: number) => string; separate?: boolean; height?: number;
}) {
  const past = rows.filter(r => String(r[dateKey]) < today);
  const current = rows.find(r => String(r[dateKey]) === today);
  const value = (r: Row, key: string) => typeof r[key] === "number" ? r[key] as number : null;
  const range = past.length ? `${String(past[0][dateKey]).slice(5)}~${String(past.at(-1)![dateKey]).slice(5)}` : "";
  const zero = (key: string) => past.length > 0 && past.every(r => value(r, key) === 0);
  const active = fields.filter(([key]) => !zero(key));
  return <div>
    {fields.filter(([key]) => zero(key)).map(([key, name]) => <p key={key}>{range} {name} {format(0)}</p>)}
    {past.length === 0 && <p>어제까지의 집계 자료가 없습니다.</p>}
    {active.length > 0 && past.length > 0 && (separate ? active.map(([key, name]) => <CompareChart key={key} title={`${title} · ${name}`} name={name} height={height} format={format} tick={tick ?? format}
      points={past.map(r => ({ label: String(r[dateKey]).slice(5), value: value(r, key) }))}
      open={current && value(current, key) !== null ? { label: "오늘", value: value(current, key)!, note: "진행 중" } : undefined} />)
      : <LineChart title={title} height={height} labels={past.map(r => String(r[dateKey]).slice(5))} format={format} tick={tick}
        series={active.map(([key, name]) => ({ name, values: past.map(r => value(r, key)) }))} />)}
    <p>○ 오늘 (진행 중) · {fields.map(([key, name]) => `${name} ${current && value(current, key) !== null ? format(value(current, key)!) : "미집계"}`).join(" · ")}</p>
  </div>;
}
