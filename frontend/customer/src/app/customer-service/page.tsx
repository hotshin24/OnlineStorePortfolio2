import type { Metadata } from "next";
import Link from "next/link";
import { site } from "@/config/site";
import { GUEST_INQUIRY_ENABLED, INQUIRY_ENABLED, PRIVACY_REQUESTS_ENABLED } from "@/config/inquiry";
import { contact } from "@/config/legal";
import { InfoShell } from "@/components/layout/InfoShell";
import { InfoSections } from "@/components/info/InfoSections";
import styles from "@/components/info/Info.module.css";

// 고객 10 문의 (시안 generalInformationContactUs.html, 고객센터 CL-103 A). 온라인 문의(3차, IM-1360 A)를 열어도 전화·이메일 안내는 그대로 둔다: 비회원과 개인정보·권리 요청이 이 길로 온다.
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
      {INQUIRY_ENABLED && (
        <>
          <section className={styles.section}>
            <h2>Ask us online</h2>
            <p>Send us a question and read our reply in My Account. Please don&apos;t send ID documents, bankbook photos or card numbers.</p>
            <Link href="/account/inquiries/new" className={styles.ask}>
              Ask a question
            </Link>
            <p>
              <Link href="/account/inquiries">My Inquiries</Link> · <Link href="/faq">Read the FAQ</Link>
            </p>
            {GUEST_INQUIRY_ENABLED && (
              <p>
                No account? <Link href="/inquiry">Ask without signing in</Link> or <Link href="/inquiry/check">check your inquiry</Link>.
              </p>
            )}
          </section>
          <section className={styles.section}>
            <h2>Privacy and rights requests</h2>
            {PRIVACY_REQUESTS_ENABLED && (
              <p>
                <Link href="/privacy-request">Make a request online</Link>, or call or email us.
              </p>
            )}
            <p>
              To see, correct or delete your personal data, or to report content that violates your rights, please call or email us. We&apos;ll explain what to do.
              Please don&apos;t email copies of ID documents.
            </p>
          </section>
        </>
      )}
      <section className={styles.section}>
        <h2>Your order</h2>
        <p>
          You can follow your order and its delivery in <Link href="/track-order">Track Your Order</Link>. Cancellations and returns are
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
