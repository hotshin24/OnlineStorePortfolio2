import type { ReactNode } from "react";
import table from "./Table.module.css";

/** 이름·값 두 칸 목록 (새 공용, 22번). 모양은 Table.module.css의 dl */
export const InfoList = ({ rows }: { rows: [string, ReactNode][] }) => (
  <dl className={table.dl}>
    {rows.map(([k, v]) => (
      <div key={k} style={{ display: "contents" }}>
        <dt>{k}</dt>
        <dd>{v}</dd>
      </div>
    ))}
  </dl>
);
