import type { ReactNode } from "react";
import { ChartTable } from "./ChartTable";
export function BiDataTable({ label, heads, rows }: { label: string; heads: string[]; rows: ReactNode[][] }) {
 return <ChartTable label={label}><thead><tr>{heads.map(h => <th key={h} scope="col">{h}</th>)}</tr></thead><tbody>{rows.map((r,i)=><tr key={i}>{r.map((v,j)=><td key={j}>{v ?? "자료 없음"}</td>)}</tr>)}</tbody></ChartTable>;
}
