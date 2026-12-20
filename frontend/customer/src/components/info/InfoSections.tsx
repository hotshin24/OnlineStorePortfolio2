import Link from "next/link";
import { Fragment, type ReactNode } from "react";
import type { InfoBlock, InfoSection } from "@/config/legal";
import table from "@/components/ui/Table.module.css";
import styles from "./Info.module.css";

// 고객 10 정적 쪽 본문: config/legal.ts의 절 목록을 시안 article div(h4 + b + p)로 그린다. 글 안의 [글자](주소)는 링크.

/** "[My Account](/account)" → 링크. 사이트 안 주소는 Link, 그 밖은 a */
function inline(text: string): ReactNode {
  const parts = text.split(/(\[[^\]]+\]\([^)]+\))/);
  return parts.map((p, i) => {
    const m = /^\[([^\]]+)\]\(([^)]+)\)$/.exec(p);
    if (!m) return <Fragment key={i}>{p}</Fragment>;
    return m[2].startsWith("/") ? (
      <Link key={i} href={m[2]}>
        {m[1]}
      </Link>
    ) : (
      <a key={i} href={m[2]}>
        {m[1]}
      </a>
    );
  });
}

function Block({ block }: { block: InfoBlock }) {
  if (typeof block === "string") return <p>{inline(block)}</p>;
  if ("label" in block)
    return (
      <>
        <b className={styles.label}>{block.label}</b>
        <p>{inline(block.text)}</p>
      </>
    );
  if ("sub" in block) return <h3 className={styles.sub}>{block.sub}</h3>;
  if ("list" in block) {
    const List = block.ordered ? "ol" : "ul";
    return (
      <List className={styles.list}>
        {block.list.map((t) => (
          <li key={t}>{inline(t)}</li>
        ))}
      </List>
    );
  }
  const t = block.table;
  return (
    <div className={`${table.wrap} ${styles.tableBox}`}>
      <table className={table.table}>
        <caption className={styles.srOnly}>{t.caption}</caption>
        <thead>
          <tr>
            {t.head.map((h) => (
              <th scope="col" key={h}>
                {h}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {t.rows.map((r) => (
            <tr key={r.join("|")}>
              {r.map((c, i) =>
                i === 0 ? (
                  <th scope="row" key={i}>
                    {c}
                  </th>
                ) : (
                  <td key={i}>{c}</td>
                ),
              )}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

export function InfoSections({ sections }: { sections: InfoSection[] }) {
  return (
    <>
      {sections.map((s) => (
        <section key={s.heading} className={styles.section}>
          <h2>{s.heading}</h2>
          {s.blocks.map((b, i) => (
            <Block key={i} block={b} />
          ))}
        </section>
      ))}
    </>
  );
}
