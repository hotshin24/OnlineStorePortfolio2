import type { Metadata } from "next";
import Link from "next/link";
import { site } from "@/config/site";
import { contact } from "@/config/legal";
import { InfoShell } from "@/components/layout/InfoShell";
import { InfoSections } from "@/components/info/InfoSections";
import styles from "@/components/info/Info.module.css";

// 고객 10 문의 (시안 generalInformationContactUs.html, 고객센터 CL-103 A). 1:1 문의·FAQ는 고객센터가 3차라 전화·이메일 안내만 둔다.
// 사업자 정보는 푸터와 같은 site.business (구현 IM-349 A)
export const metadata: Metadata = { title: "Contact Us" };

export default function Page() {
  const business = site.business.filter((b) => b.label !== "Customer Service");
  return (
    <InfoShell active="/customer-service" title="Contact Us">
      <section className={styles.section}>
        <h2>Customer Service</h2>
        <p>
          For help with an order, a return or your account, call <a href={`tel:${contact.phone}`}>{contact.phone}</a> or email{" "}
          <a href={`mailto:${contact.email}`}>{contact.email}</a>. We will reply as soon as we can.
        </p>
        <b className={styles.label}>Opening hours</b>
        <p>{contact.hours}</p>
      </section>
      <section className={styles.section}>
        <h2>Your order</h2>
        <p>
          You can follow your order and its delivery in <Link href="/account/orders">Track Your Order</Link>. Cancellations and returns are
          explained on the <Link href="/shipping-returns">Shipping &amp; Returns</Link> page.
        </p>
      </section>
      <InfoSections
        sections={[
          {
            heading: "Company information",
            blocks: [{ table: { caption: "Company information", head: ["Item", "Details"], rows: business.map((b) => [b.label, b.value]) } }],
          },
        ]}
      />
    </InfoShell>
  );
}
