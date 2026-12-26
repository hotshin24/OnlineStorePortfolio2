"use client";

import { PayoutPanel } from "./PayoutPanel";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useState } from "react";
import { POINTS } from "@/config/points";
import { day } from "@/lib/day";
import { formatPrice } from "@/lib/format";
import { creditText, getCreditHistory, getPointHistory, pointText, type Entry, type Group } from "@/lib/points";
import { useAccount } from "@/components/account/AccountShell";
import { CursorList, useList } from "@/components/account/CursorList";
import { ListboxSelect } from "@/components/ui/ListboxSelect";
import { Loading } from "@/components/ui/Loading";
import { TabPanel, Tabs } from "@/components/ui/Tabs";
import account from "@/components/account/Account.module.css";
import form from "@/components/ui/Form.module.css";
import styles from "./Points.module.css";

const GROUPS: { value: Group; label: string }[] = [
  { value: "ALL", label: "All" },
  { value: "EARNED", label: "Earned" },
  { value: "USED", label: "Used" },
  { value: "EXPIRED", label: "Expired" },
];

export function PointsPage() {
  const router = useRouter();
  const tab = useSearchParams().get("tab") === "credit" ? "credit" : "points";
  const [creditVersion, setCreditVersion] = useState(0);
  const [group, setGroup] = useState<Group>("ALL");
  return (
    <>
      <h1 className={account.title}>
        <strong>Points &amp; Credit</strong>
      </h1>
      {POINTS === "view" && <p className={styles.lead}>Points and store credit can&apos;t be used at checkout yet.</p>}
      <Tabs
        label="Points and store credit"
        idPrefix="pt"
        value={tab}
        onChange={(t) => router.replace(t === "credit" ? "/account/points?tab=credit" : "/account/points", { scroll: false })}
        tabs={[
          { id: "points", label: "Points" },
          { id: "credit", label: "Store credit" },
        ]}
      />
      <TabPanel id="points" idPrefix="pt" active={tab === "points"}>
        <BalanceBox of="points" />
        <div className={styles.filter}>
          <ListboxSelect label="Show" options={GROUPS} value={group} onChange={(v) => setGroup(v as Group)} />
        </div>
        <PointHistory key={group} group={group} />
      </TabPanel>
      <TabPanel id="credit" idPrefix="pt" active={tab === "credit"}>
        <BalanceBox of="credit" />
        <PayoutPanel onChanged={() => setCreditVersion(v => v + 1)} />
        <CreditHistory key={creditVersion} />
        <p className={styles.sub}>
          Store credit comes from refunds you chose to keep with us. Withdraw the available cash portion using the form above.
        </p>
      </TabPanel>
    </>
  );
}

/** 잔액은 서버의 셈만. 읽기 전에는 0원을 보이지 않는다 */
function BalanceBox({ of }: { of: "points" | "credit" }) {
  const { balance, reloadBalance } = useAccount();
  const points = of === "points" && balance && balance !== "error" ? balance.points : null;
  const credit = of === "credit" && balance && balance !== "error" ? balance.storeCredit : null;
  if (balance && !points && !credit)
    return (
      <p className={form.alert} role="alert">
        {of === "points" ? "Your points" : "Your store credit"} couldn&apos;t be loaded.{" "}
        <button type="button" className={form.textLink} onClick={reloadBalance}>
          Try again
        </button>
      </p>
    );
  if (!balance) return <Loading />;
  return (
    <dl className={styles.balance}>
      <dt>Available</dt>
      <dd className={styles.main}>{formatPrice(points?.balanceAmt ?? credit?.balanceAmt ?? 0)}</dd>
      {points && (
        <>
          <dt>On the way</dt>
          <dd>{formatPrice(points.scheduledAmt)}</dd>
          {points.expiringAmt > 0 && points.firstExpiresDt && (
            <>
              <dt>Expiring soon</dt>
              <dd>
                {formatPrice(points.expiringAmt)} within 30 days, from {day(points.firstExpiresDt)}
              </dd>
            </>
          )}
        </>
      )}
    </dl>
  );
}

function PointHistory({ group }: { group: Group }) {
  const list = useList<Entry>((c) => getPointHistory(group, c), (e) => String(e.ledgerId));
  return (
    <CursorList list={list} className={styles.list} failed="Your points history couldn't be loaded." empty={group === "ALL" ? "You don't have any points yet." : "Nothing to show here."}>
      {list.page?.items.map((e) => (
        <Row key={e.ledgerId} e={e} text={pointText(e)} />
      ))}
    </CursorList>
  );
}

function CreditHistory() {
  const list = useList<Entry>(getCreditHistory, (e) => String(e.ledgerId));
  return (
    <CursorList list={list} className={styles.list} failed="Your store credit history couldn't be loaded." empty="You don't have any store credit.">
      {list.page?.items.map((e) => (
        <Row key={e.ledgerId} e={e} text={creditText(e)} />
      ))}
    </CursorList>
  );
}

function Row({ e, text }: { e: Entry; text: string }) {
  const canceled = e.statusCd === "CANCELED";
  return (
    <li>
      <p className={styles.what}>{text}</p>
      <p className={styles.amt}>
        {canceled ? <s>{signed(e.amt)}</s> : signed(e.amt)}
      </p>
      <p className={styles.sub}>
        {day(e.occurredAt)}
        {canceled ? " · Canceled" : e.statusCd === "SCHEDULED" ? (e.amt > 0 ? " · On the way" : " · Waiting for payment") : e.expiresDt && e.amt > 0 ? ` · Expires ${day(e.expiresDt)}` : ""}
        {e.orderNo && (
          <>
            {" · "}
            <Link href={`/account/orders/${encodeURIComponent(e.orderNo)}`}>Order {e.orderNo}</Link>
          </>
        )}
      </p>
    </li>
  );
}

/** 부호를 글자로도 보인다 */
const signed = (n: number) => `${n < 0 ? "−" : "+"}${formatPrice(Math.abs(n))}`;
