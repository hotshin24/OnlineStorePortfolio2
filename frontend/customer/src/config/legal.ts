// 고객 10 정적 쪽 내용 한 곳 (고객센터 CL-103~CL-106, 회원 C-299~C-300, 구현 결정은 결정 기록 고객 10).
// 본문 문안은 설계 대조표(개인정보처리방침_화면.pdf, 배송반품안내_화면.pdf)의 항목 순서대로 영문으로 쓴 데모 문안이다(법률 문안 아님).
// 업체 이름·담당자·이메일은 포트폴리오 데모 값이다(CL-106 A). 글 안의 [글자](주소)는 링크로 그린다(components/info/InfoSections).

/** 본문 덩어리: 문단, 굵은 이름 + 문단, 목록, 표 */
export type InfoBlock =
  | string
  | { label: string; text: string }
  | { list: string[] }
  | { table: { caption: string; head: string[]; rows: string[][] } };
export type InfoSection = { heading: string; blocks: InfoBlock[] };

// 시행일 버전 (C-299 A, CL-103 A): 백엔드 설정값 shop.member.terms-versions의 TERMS_OF_SERVICE·PRIVACY_NOTICE와 같은 값.
// 문서 본문을 바꾸면 두 곳을 함께 고친다. 옛 버전 목록은 2차 법정 문서 행이 생길 때 (구현 결정 고객 10 질문 3 A)
export const effectiveDates = { terms: "2026-12-01", privacy: "2026-12-01" } as const;

// 문의 연락처 (CL-103 A): 전화·운영 시간은 site.business의 Customer Service와 같은 값
export const contact = {
  phone: "1588-0000",
  hours: "Weekdays 10:00–17:00 (KST), closed on weekends and Korean public holidays",
  email: "help@monowave.test",
} as const;

// 정적 쪽 왼쪽 메뉴 하나 (구현 결정 고객 10 질문 1 A)
export const infoMenu = [
  { href: "/shipping-returns", label: "Shipping & Returns" },
  { href: "/account/orders", label: "Track Your Order" },
  { href: "/customer-service", label: "Contact Us" },
  { href: "/terms", label: "Terms & Conditions" },
  { href: "/privacy", label: "Privacy Policy" },
] as const;

/** 개인정보 처리방침 11절 (개인정보 보호법 30조 1항, 시행령 31조 1항, CL-105 A 대조표 순서) */
export const privacySections: InfoSection[] = [
  {
    heading: "1. Why we process your personal data",
    blocks: [
      "We process personal data to create and manage your account, verify your identity, take and deliver your orders, take payment and give refunds, answer your enquiries and keep the records the law requires.",
      "We also produce service statistics. Statistics are stored only as totals that cannot identify you.",
      "Marketing messages, personalised advertising and behaviour analysis are used only for members who gave optional consent. You can withdraw that consent at any time in My Account.",
    ],
  },
  {
    heading: "2. What we collect",
    blocks: [
      { label: "When you join (required)", text: "Email address, password (stored only as a one-way hash), name, date of birth, gender, mobile number, identity verification result (a hashed connecting information value) and whether you are a Korean national." },
      { label: "When you order", text: "Recipient name, mobile number and delivery address." },
      { label: "When you pay", text: "Masked card number and approval details. Your full card details are collected by the payment provider, not by us." },
      { label: "Automatically", text: "IP address, device and browser information, and sign-in records." },
    ],
  },
  {
    heading: "3. How long we keep it",
    blocks: [
      "We keep your data only for the period below and delete it when that period ends. Where a law requires us to keep a record, we keep it separately for the period the law sets.",
      {
        table: {
          caption: "Retention periods",
          head: ["Data", "Kept for", "Basis"],
          rows: [
            ["Account information", "Until you delete your account (after a 7-day grace period)", "Membership"],
            ["Orderer and recipient details", "5 years from the order date", "E-Commerce Act (records of contracts and withdrawals)"],
            ["Records of payment", "5 years from the payment", "E-Commerce Act (records of payment)"],
            ["Order amounts and items", "10 years from the order date", "Commercial and tax records"],
            ["Customer service enquiries", "3 years", "E-Commerce Act (records of complaints)"],
            ["History of consents", "5 years from account deletion", "Proof of consent"],
            ["Staff access logs for personal data", "3 years", "Personal Information Protection Act"],
            ["Identity verification and sign-in integration logs", "12 months", "Security"],
            ["Rejoining check (hashed value only)", "6 months from account deletion", "Prevention of welcome-benefit abuse"],
          ],
        },
      },
    ],
  },
  {
    heading: "4. Sharing with third parties",
    blocks: ["We do not provide your personal data to third parties."],
  },
  {
    heading: "5. Service providers we use",
    blocks: [
      "We ask the following companies to carry out part of our work. They may use your data only for that work.",
      {
        table: {
          caption: "Processors",
          head: ["Company", "Work"],
          rows: [
            ["Demo Payments Co., Ltd.", "Card payment and refunds"],
            ["Demo Easy Pay Co., Ltd.", "Easy payment and refunds"],
            ["Demo Verify Co., Ltd.", "Mobile identity verification"],
            ["Demo Courier Co., Ltd.", "Delivery of orders"],
            ["Demo Messaging Co., Ltd.", "Order and delivery notices (KakaoTalk, text, email)"],
            ["Demo Receipt Co., Ltd.", "Cash receipt issuing"],
            ["Demo Captcha Inc.", "Automated sign-up prevention"],
          ],
        },
      },
      "When we change a provider, we publish a new version of this policy.",
    ],
  },
  {
    heading: "6. Transfer outside Korea",
    blocks: [
      "Only if you give optional consent, we send a random analytics identifier and your on-site usage (pages viewed, clicks) to Demo Analytics Inc. in the United States over an encrypted connection when you use the site. It is used to improve the site. When you withdraw the consent or delete your account, we stop sending it and ask Demo Analytics Inc. to delete it.",
      "You can refuse or withdraw this consent in My Account. Refusing does not stop you from using any service.",
    ],
  },
  {
    heading: "7. How we delete your data",
    blocks: [
      "A daily job deletes data whose retention period has ended, either by deleting the record or by clearing the personal data in it. Files are deleted so that they cannot be restored.",
      "If you do not sign in for 12 months, your account becomes dormant and its personal data is kept separately from active accounts.",
    ],
  },
  {
    heading: "8. Your rights",
    blocks: [
      "You can view, correct and delete your data, ask us to stop processing it and withdraw your consents. Most of this can be done in [My Account](/account): edit your information, change your consents or delete your account.",
      "For anything else, contact Customer Service. A legal representative can make these requests on your behalf with proof of authority. Children under 14 cannot join.",
    ],
  },
  {
    heading: "9. Privacy officer",
    blocks: [
      {
        table: {
          caption: "Privacy officer",
          head: ["Role", "Name", "Contact"],
          rows: [["Chief Privacy Officer", "Minji Park, Privacy Team", "privacy@monowave.test · 1588-0000"]],
        },
      },
    ],
  },
  {
    heading: "10. Cookies and browser storage",
    blocks: [
      { list: [
        "Sign-in cookie: keeps you signed in on the web. It cannot be read by page scripts.",
        "Bag: the items in your bag (product, quantity and time added) are stored in your browser, not on our servers.",
        "Analytics: used only if you consented to the transfer described in section 6.",
      ] },
      "You can delete cookies and browser storage in your browser settings, and withdraw consent in My Account.",
    ],
  },
  {
    heading: "11. How we protect your data",
    blocks: [
      "Mobile numbers, email addresses and detailed addresses are encrypted. Passwords are stored only as one-way hashes. Our databases are encrypted at rest.",
      "Staff access is limited by role and requires two-step sign-in. Every access to personal data by staff is logged, kept for 3 years and reviewed regularly.",
    ],
  },
];

/** 이용약관 1차 8항목 (회원 C-300 A 대조표, 직권 해지는 2차라 뺌) */
export const termsSections: InfoSection[] = [
  {
    heading: "1. Membership and your account",
    blocks: [
      "You join after verifying your identity with your mobile phone. Children under 14 cannot join. You sign in with your email address.",
      "Your password must have at least 8 characters and at least two of letters, numbers and symbols. After 5 failed sign-in attempts your account is locked; you can unlock it by verifying your identity on the [Find account](/find-account#unlock) page.",
    ],
  },
  {
    heading: "2. Deleting your account",
    blocks: [
      "You can ask to delete your account in My Account; we confirm your password first. Deletion is completed after a 7-day grace period, during which you can cancel the request.",
      "If an order or a refund is still in progress, deletion is completed only after it ends. Welcome benefits are not given again if you rejoin within 6 months.",
    ],
  },
  {
    heading: "3. Orders and payment",
    blocks: [
      "Pay by card or an easy-payment service. An order must be paid within 30 minutes; after that it expires and the items are released. The minimum payment is ₩1,000.",
    ],
  },
  {
    heading: "4. Delivery",
    blocks: [
      "We ship within 3 business days of payment. Delivery fees and free-delivery conditions are shown on the [Shipping & Returns](/shipping-returns) page. We cannot deliver to remote islands and mountain areas at the moment.",
    ],
  },
  {
    heading: "5. Cancellation, withdrawal and returns",
    blocks: [
      "You can cancel a whole order before the warehouse starts packing. You can withdraw from a purchase within 7 days of delivery by contacting Customer Service; return shipping for a change of mind is paid by you. We refund within 3 business days of receiving the item. Some items cannot be returned once used or worn, as shown on the product page.",
    ],
  },
  {
    heading: "6. Purchase confirmation",
    blocks: [
      "You can confirm your purchase in My Account after delivery. Otherwise it is confirmed automatically 7 days after delivery. After confirmation, faulty items are handled as a defect claim instead of a withdrawal.",
    ],
  },
  {
    heading: "7. Personal data",
    blocks: ["How we handle your personal data is set out in our [Privacy Policy](/privacy)."],
  },
  {
    heading: "8. Changes to these terms",
    blocks: [
      "Each version of these terms has an effective date, shown at the top of this page. When you join, we record the version you agreed to. We announce changes on this site before they take effect.",
    ],
  },
];
