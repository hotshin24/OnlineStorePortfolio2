import { NOTICES_ENABLED } from "./display";
import { INQUIRY_ENABLED, PRIVACY_REQUESTS_ENABLED } from "./inquiry";

// 고객 10 정적 쪽 내용 한 곳 (고객센터 CL-103~CL-106, 회원 C-299~C-300, 구현 결정은 결정 기록 고객 10).
// 본문 문안은 설계 대조표(개인정보처리방침_화면.pdf, 배송반품안내_화면.pdf)의 항목 순서대로 영문으로 쓴 데모 문안이다(법률 문안 아님).
// 업체 이름·담당자·이메일은 포트폴리오 데모 값이다(CL-106 A). 글 안의 [글자](주소)는 링크로 그린다(components/info/InfoSections).

/** 본문 덩어리: 문단, 굵은 이름 + 문단, 기울임 소제목, 목록(ordered면 번호), 표 */
export type InfoBlock =
  | string
  | { label: string; text: string }
  | { sub: string }
  | { list: string[]; ordered?: boolean }
  | { table: { caption: string; head: string[]; rows: string[][] } };
export type InfoSection = { heading: string; blocks: InfoBlock[] };

// 시행일 버전 (C-299 A, CL-103 A): 백엔드 설정값 shop.member.terms-versions의 TERMS_OF_SERVICE·PRIVACY_NOTICE와 같은 값.
// 문서 본문을 바꾸면 두 곳을 함께 고친다. 옛 버전 목록은 2차 법정 문서 행이 생길 때 (구현 결정 고객 10 질문 3 A)
export const effectiveDates = { terms: "2026-12-25", privacy: "2026-12-25" } as const;

// 문의 연락처 (CL-103 A): 전화·운영 시간은 site.business의 Customer Service와 같은 값
export const contact = {
  phone: "1588-0000",
  hours: "Weekdays 10:00–17:00 (KST), closed on weekends and Korean public holidays",
  email: "help@monowave.test",
} as const;

// 정적 쪽 왼쪽 메뉴 하나 (구현 결정 고객 10 질문 1 A)
export const infoMenu = [
  ...(INQUIRY_ENABLED ? [{ href: "/faq", label: "FAQ" }] : []),
  { href: "/shipping-returns", label: "Shipping & Returns" },
  { href: "/track-order", label: "Track Your Order" },
  ...(NOTICES_ENABLED ? [{ href: "/notices", label: "Notices" }] : []),
  { href: "/customer-service", label: "Contact Us" },
  { href: "/terms", label: "Terms & Conditions" },
  { href: "/privacy", label: "Privacy & Cookies Policy" },
] as const;

/**
 * 개인정보 처리방침: 시안 generalInformationPrivacyAndCookiesPolicy.html의 순서와 문체를 따르고, 내용은 설계 대조표 11항목(CL-105 A)과 실제 구현에 맞춘다.
 * 시안에서 뺀 것: 이 몰에 없는 매장·공개 게시판·해외 판매(Global-e)·유럽과 캘리포니아 법.
 */
export const privacySections: InfoSection[] = [
  {
    heading: "Introduction",
    blocks: [
      "This is the privacy and cookies policy for MONOWAVE, being the e-commerce website of MONOWAVE Co., Ltd. (we, us and our) for the sale and purchase of our products (Site). For the purposes of the Personal Information Protection Act of Korea and other applicable data protection laws (together, Data Protection Law), we are the controller of personal data processed in accordance with this Privacy & Cookies Policy.",
      "We are committed to protecting your privacy on-line when visiting the Site or communicating electronically with us. We appreciate that you do not want the personal information you provide to us distributed indiscriminately, and here we explain how and why we collect and process personal data, what we do with it and what controls you have.",
      "Some of our work is carried out by companies that provide services to us, such as payment, delivery and messaging. Information that you provide via the Site may be handled by them only for that work. They are listed in the section on information sharing.",
      "Cookies and browser storage operate on our website. For a full explanation of why and how we use this technology, please read the cookie sections below.",
      "We will treat all your personal information as confidential (although we may disclose this information in the circumstances set out below). We will keep it on secure servers (as further detailed below) and we will fully comply with all applicable Data Protection Law and consumer legislation.",
      "We do not sell customer information and do not share your information with any third parties for the purposes of marketing their goods and services to you.",
    ],
  },
  {
    heading: "Whose personal data do we process?",
    blocks: [
      "You provide us with your information directly when you interact with us through:",
      { ordered: true, list: [
        "Visiting our website",
        "Creating an account with your email address",
        "Creating an account or signing in with Kakao, Naver, Google or Apple",
        "Making a purchase online",
        "Contacting us via phone or email",
        "Cookies and browser storage on our website. To find out more about our use of cookies see below.",
      ] },
      "If you sign in with Kakao, Naver, Google or Apple, the information you give to that company will be handled in accordance with its own privacy policy, which can be found by visiting its website.",
      "We also process the name, mobile number and address of the person who receives an order, when you give us someone else’s details for delivery. Please make sure that person is happy for you to do so.",
    ],
  },
  {
    heading: "Information we may collect from you",
    blocks: [
      "When you make a purchase online, we will collect the necessary information about you to ensure we can fulfil your order or chosen service.",
      "The types of personal information that we collect depend on how you choose to interact with us and can include the following:",
      { list: [
        "When you create an account (required): your email address, password (stored only as a one-way hash), name, date of birth, gender, mobile number, the result of your identity verification (a hashed connecting information value that shows whether the same person has already joined) and whether you are a Korean national.",
        "When you use Kakao, Naver, Google or Apple to sign in: the account identifier that company gives us and, if you choose to share it, your email address. We never receive your password for that account.",
        "When you place an order: the recipient’s name, mobile number and delivery address, how to enter the building if there is a shared entrance, any delivery request you write, and the products you order. We pass the delivery details, including how to enter and your request, to the courier.",
        "When you pay: the payment method, the masked card number and the approval details. Your full card details are collected by the payment provider, not by us.",
        "When you ask for a return or a refund: the reason, the dates and the items concerned.",
        "Information provided to us when you communicate with us, for example by email or phone. This includes communications you send to us to report a problem or to submit queries, concerns or comments regarding the Site or its content.",
        "Information collected automatically: your IP address, the type of device, operating system and browser you use, and records of your sign-ins.",
        "When you create an account, the website or campaign that brought you to us, if there was one.",
        "Your choices about optional consents, and the history of those choices.",
      ] },
      "You are under no obligation to provide any such information. However, if you should choose to withhold requested information (e.g. your address or payment details), we may not be able to provide you with certain services. Refusing an optional consent does not stop you from creating an account or placing an order.",
    ],
  },
  {
    heading: "Uses made of your information",
    blocks: [
      "We will use the information you provide only for the following purposes:",
      { sub: "Information you give to us" },
      { list: [
        "To create and manage your account, to verify your identity and to check your age;",
        "To carry out our obligations arising from any contracts entered into between you and us and to provide you with the information, products and services that you request from us;",
        "To verify and carry out financial transactions in relation to payments and refunds;",
        "To deliver your order and to tell you about its progress;",
        "To answer your enquiries and to resolve complaints;",
        "To notify you about changes to our service provided by the Site, to these policies or to your account;",
        "To provide you with information about products or services we feel may interest you, if you have given your consent to receiving marketing messages from us.",
      ] },
      { sub: "Information we collect about you" },
      { list: [
        "To administer our Site and your account, including troubleshooting and testing;",
        "To keep our Site safe and secure, and to detect and prevent fraud and misuse, such as repeated failed sign-ins or payments;",
        "To recognise the device you sign in with, so that you can stay signed in;",
        "To understand how our customers find us and which campaigns work;",
        "To improve our Site to ensure that content is presented in the most effective manner for you and for your device;",
        "To produce statistics about sales and membership. Statistics are stored only as totals that cannot identify you;",
        "To keep the records that the law requires us to keep.",
      ] },
      "We do not make decisions about you by automated means alone that have a significant effect on you. If a payment is refused or an order is put on hold because of an automatic check, you can contact us and a member of our staff will review it.",
    ],
  },
  {
    heading: "Managing marketing communications we send to you",
    blocks: [
      "We send marketing messages only to members who have given their consent. You can choose text messages, email and app notifications separately, and you can also choose whether we may contact you at night (between 9pm and 8am).",
      "You can tell us not to contact you with information regarding our products and services, either when you create your account (by leaving the relevant box unticked) or at any later time under Communication Preferences in [My Account](/account).",
      "Your change applies as soon as you save it. We then send you a notice confirming what you agreed to, refused or withdrew, and the date. This notice is required by law and is not a marketing message.",
      "Even if you refuse marketing messages, we will still send you messages about your orders, payments, refunds and account, because they are needed to provide our services.",
    ],
  },
  {
    heading: "Legal grounds for our processing of your personal data",
    blocks: [
      "The basis on which we process your personal data is as follows:",
      { list: [
        "Where it is necessary to obtain your prior consent to the processing concerned in order for us to be allowed to do it, we will obtain and rely on your consent in relation to the processing concerned. An example is marketing messages.",
        "Otherwise, we will process your personal data only where the processing is necessary:",
        "For the performance of a contract to which you are a party, or in order to take steps at your request prior to entering into such a contract, such as taking payment and delivering your order;",
        "To comply with a legal obligation, such as keeping records of orders, payments and complaints; or",
        "For the purposes of our legitimate interests, such as keeping the Site secure and preventing fraud, provided that this will only be in circumstances in which those legitimate interests clearly take priority over your rights and are closely related to the processing.",
      ] },
    ],
  },
  {
    heading: "Information sharing",
    blocks: [
      "We do not provide your personal data to third parties for their own use.",
      "We share your data with the following companies as an essential part of being able to provide our services to you. They carry out part of our work on our behalf:",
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
          ],
        },
      },
      "When you search for a delivery address, the search window comes from Kakao Corp. in Korea. Your browser connects to Kakao directly, so Kakao receives your IP address and what you type in that window, under its own privacy policy. We receive only the address you choose. The window opens only when you select the address field.",
      "These companies will only use your information to the extent necessary to perform their functions, and always subject to appropriate security and contractual safeguards. When we change a company, we publish a new version of this policy.",
      "We may disclose aggregate information about visitors to the Site, customers and sales in order to describe our services to prospective partners and other reputable third parties and for other lawful purposes, but these statistics will include no personally identifiable information.",
      "In the event that our business is re-organised or sold to a third party, any personal information we hold about you may be transferred to that third party. We will tell you in advance, and you may ask us to delete your information if you do not want it to be transferred.",
      "You should be aware that we may be under a duty to disclose or share your personal information in order to comply with a legal obligation, for example when a court or an investigating authority asks for it by a lawful procedure.",
      "If you would like to know more about the companies we work with, or how they will use your data, please contact us at the details in this Privacy & Cookies Policy.",
    ],
  },
  {
    heading: "Child safety",
    blocks: [
      "Protecting the safety of children when they use the Internet is very important to us. Children under 14 cannot create an account on the Site. We check your date of birth through identity verification when you join, so that we do not collect personal information from children by mistake.",
      "In the event that we learn that we have collected personal information from anyone under the age of 14, we will delete it.",
      "Members must be at least 19 years old to place an order.",
    ],
  },
  {
    heading: "External links",
    blocks: [
      "The site may, from time to time, contain links to external sites, such as courier tracking pages. If you follow a link to any of these websites, please note that these websites have their own privacy policies and processes and that we do not accept any responsibility or liability for these policies and processes. Please check these policies before you submit any personal data to these websites.",
    ],
  },
  {
    heading: "Payment processing",
    blocks: [
      "Payments made on the Site are made through our payment providers. You will be providing credit or debit card information directly to such payment provider, which operates a secure server to process payment details, encrypts your card information and authorises the payment.",
      "We receive only the result of the payment: the payment method, the masked card number, the approval number and the amount. We use this to confirm your order, to give refunds and to keep the records the law requires.",
      "Information which you supply to a payment provider is subject to its own privacy policy and terms and conditions. For more information please contact us.",
    ],
  },
  {
    heading: "Security",
    blocks: [
      "We place great importance on the security of all personally identifiable information associated with our users. We use appropriate security measures to protect it against any loss, destruction or unauthorised use:",
      { list: [
        "Mobile numbers, email addresses and detailed addresses are encrypted before they are stored.",
        "Passwords are stored only as one-way hashes, so that nobody, including our staff, can read them.",
        "Our databases are encrypted at rest.",
        "Access by our staff is limited by role, requires two-step sign-in and ends automatically after a period without activity.",
        "Personal information is partly hidden on staff screens. Staff must give a reason to view it.",
        "Every access to personal data by staff is logged. We keep the logs for 3 years and review them regularly.",
      ] },
      "Our security and privacy policies are periodically reviewed and enhanced as necessary, and only authorised personnel have access to personal information. Whilst we cannot ensure or guarantee that loss, misuse or alteration of information will never occur, we use all reasonable efforts to prevent it.",
      "You should bear in mind that submission of information over the internet is never entirely secure. Once we have received your information, we will use strict procedures and security features to try to prevent unauthorised access.",
      "If personal information is ever leaked, we will notify the people affected without delay, as the law requires, and tell them what was leaked, when, and what they can do.",
      "It is advisable to sign out and close your browser when you have finished your user session, to help ensure others do not access your personal information if you use a shared computer or a computer in a public place.",
    ],
  },
  {
    heading: "Data retention",
    blocks: [
      "We process personal data only for so long as it is necessary for the purpose(s) for which it was originally collected, after which it will be deleted, except to the extent that it is necessary for us to continue to keep it for the purpose of compliance with legal obligations to which we are subject.",
      "We keep your data for the following periods:",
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
      "Where a law requires us to keep a record after you have deleted your account, we keep it separately from the data of active members, and use it only for the purpose set by that law.",
    ],
  },
  {
    heading: "How we delete your data",
    blocks: [
      "A daily job finds data whose retention period has ended and deletes it. We either delete the whole record or clear the personal data in it, so that what remains can no longer identify you. Files are deleted so that they cannot be restored.",
      "When you delete your account, your personal data is deleted after a 7-day grace period, except for the records listed above.",
      "Encrypted database change logs are deleted after 30 days.",
    ],
  },
  {
    heading: "Transfer of your information outside Korea",
    blocks: [
      "Your personal information is stored in Korea.",
      "We do not send information about how you use the Site to an analytics company outside Korea, and we do not ask for your consent to such a transfer. If you gave us that consent when you joined, nothing has been sent on the basis of it, and you can withdraw it in [My Account](/account).",
      "If we start to use such a service, we will first publish a new version of this policy and tell you what is sent, to whom, why and for how long it is kept.",
    ],
  },
  {
    heading: "Your rights",
    blocks: [
      "You have the following rights in relation to personal data relating to you that we process:",
      { list: [
        "You may request access to the personal data concerned (please see the section on how to exercise your right of access, below).",
        "You may request that any incorrect personal data about you that we are processing be corrected.",
        "You may request that we erase the personal data concerned, except where the law requires us to keep it.",
        "You may request that we stop processing your personal data.",
        "Where we are processing personal data relating to you on the basis of your prior consent to that processing, you may withdraw your consent at any time, after which we shall stop the processing concerned.",
        "If you have a complaint about any processing of your personal data being conducted by us, you can contact us or ask the authorities listed at the end of this policy for help.",
      ] },
      ...(PRIVACY_REQUESTS_ENABLED ? ["You can [make a request online](/privacy-request), with or without an account."] : []),
      { sub: "What you can do yourself" },
      "You can do most of this in [My Account](/account) without contacting us:",
      { list: [
        "View your profile and order history;",
        "Change your nickname, email address and password, and update your name and mobile number by verifying your identity again;",
        "Connect or disconnect Kakao, Naver, Google and Apple sign-in;",
        "Change your optional consents;",
        "Delete your account.",
      ] },
      { sub: "Requests through a representative" },
      "A legal representative, or a person you have authorised, can make these requests on your behalf. We may ask for proof of authority, such as a signed letter of authorisation, and may ask you to verify your identity before processing the request.",
      "We do not charge for these requests. If we cannot do what you ask, for example because the law requires us to keep a record, we will tell you the reason.",
    ],
  },
  {
    heading: "What are cookies?",
    blocks: [
      "Most websites you visit will use cookies to improve your user experience by enabling that website to remember you, either for the duration of your visit (using a ‘session cookie’) or for future visits (using a ‘persistent cookie’).",
      "A cookie is a simple text file that is stored on your device when you visit a website. Each cookie is unique to your browser. It contains some information such as a unique identifier, the website name and some digits and numbers. It allows a website to remember things like the fact that you are signed in.",
      "We also use browser storage. It works in a similar way to a cookie, but the information stays in your browser and is not sent to us automatically each time you open a page.",
      "Cookies are not programs and therefore cannot contain viruses or other malicious software. We never store passwords or card information in cookies or browser storage.",
    ],
  },
  {
    heading: "How we use cookies",
    blocks: [
      "You can find a summary of the cookies and browser storage we use below. We use the following categories on our Site.",
      { label: "Category 1: Strictly necessary", text: "These are essential in order to enable you to move around the Site and use its features. A sign-in cookie keeps you signed in; it is renewed while you use the Site, ends after 14 days without a visit and is deleted when you sign out. Short-lived cookies, lasting 30 minutes or less, carry you through identity verification, joining, resetting your password and signing in with Kakao, Naver, Google or Apple. Scripts on the page cannot read these cookies." },
      { label: "Category 2: Functionality", text: "These remember the choices you make. The items in your bag (product, quantity and the time you added them) are stored in your browser, not on our servers, and are cleared when you sign out. A random device identifier is also stored in your browser, so that we can recognise the device you sign in with and let you stay signed in on it." },
      { label: "Category 3: How you found us", text: "If you arrive from another website or an advertising campaign, the name of that website or campaign is kept in your browser: up to 90 days for your first visit, and until you close the tab for the current visit. It is sent to us only if you create an account, and the first-visit record is then removed from your browser." },
      { label: "Category 4: Analytics", text: "We do not use these." },
      "We do not use targeting or advertising cookies, and we do not use social media cookies that follow you to other websites.",
      "Kakao's address search window sets its own cookies when you open it, and it also connects to Kakao's own statistics and advertising servers. We do not set, read or control these cookies.",
    ],
  },
  {
    heading: "Controlling or deleting cookies",
    blocks: [
      "Most web and mobile device browsers automatically accept cookies but, if you prefer, you can change your browser to prevent that or to notify you each time a cookie is set.",
      "If you want to delete any cookies or browser storage already on your device, please refer to the help and support area of your internet browser for instructions on how to do so.",
      "Please note that by deleting or restricting cookies you may not be able to access certain areas or features of our Site. You will be signed out, your bag will be emptied, and you will not be able to sign in or place an order while cookies are blocked.",
    ],
  },
  {
    heading: "How to withdraw your consent to processing",
    blocks: [
      "You can withdraw your consent to any optional processing of personal data:",
      { list: [
        "Under Communication Preferences in [My Account](/account)",
        "By emailing us at [privacy@monowave.test](mailto:privacy@monowave.test)",
        "By writing to us at the address below",
      ] },
      "If you withdraw a consent that is required for membership, we can no longer provide you with an account, and you will need to delete it.",
    ],
  },
  {
    heading: "How to exercise your right of access to your personal data",
    blocks: [
      "You can see your profile, contact details and orders at any time in [My Account](/account). To ask for any other personal data we hold about you:",
      { list: [
        "Email us at [privacy@monowave.test](mailto:privacy@monowave.test), or",
        "Call Customer Service on 1588-0000.",
      ] },
      "Please note that we may be required to ask you for further information in order to confirm your identity before we provide the information requested. We will reply within 10 days of your request. If we need more time, we will tell you why.",
    ],
  },
  {
    heading: "Contacting us",
    blocks: [
      "Please submit any questions, concerns or comments you have about this privacy policy, or any requests concerning your personal data, to our privacy officer:",
      {
        table: {
          caption: "Privacy officer",
          head: ["Role", "Name", "Contact"],
          rows: [
            ["Chief Privacy Officer", "Minji Park, Privacy Team", "privacy@monowave.test · 1588-0000"],
          ],
        },
      },
      "You can also call Customer Service on 1588-0000, weekdays 10:00–17:00 (KST), closed on weekends and Korean public holidays, or write to us at MONOWAVE Co., Ltd., 123 Teheran-ro, Gangnam-gu, Seoul, Korea.",
      { label: "Authorities that can help you", text: "If you are not satisfied with our answer, the Personal Information Infringement Report Center in Korea (call 118 without an area code) can provide further information about your rights and help with any complaint about our processing of your personal data." },
      { label: "Changes to this policy", text: "Any changes we make to our privacy policy in the future will be posted on this page with a new effective date and, where appropriate, notified to you. Please check back frequently to see any updates or changes to our Privacy & Cookies Policy." },
      { label: "Date of this policy", text: "The date from which this Privacy & Cookies Policy applies is shown at the top of this page." },
    ],
  },
];

/**
 * 이용약관: 시안 generalInformationTermsAndConditions.html의 순서와 문체를 따르고, 주문·배송·반품 내용은 설계 대조표 1차 8항목(회원 C-300 A)과 실제 구현에 맞춘다.
 * 시안에서 뺀 것: 판매 대행사(Global-e), 사업자 고객 조항, 영국 법, 계정 정지(직권 해지는 2차).
 */
export const termsSections: InfoSection[] = [
  {
    heading: "Introduction",
    blocks: [
      "These terms and conditions (together with the information on the “Customer Service” pages of the website and any other documents referred to in these terms and conditions) (Terms and Conditions) set out the legal terms that apply to your use of the MONOWAVE online store (Website or Site) and to any purchase you make on it.",
      "Please read them carefully before you create an account or place an order.",
    ],
  },
  {
    heading: "Who we are",
    blocks: [
      "The Site is operated by MONOWAVE Co., Ltd., whose registered office is at 123 Teheran-ro, Gangnam-gu, Seoul, Korea (MONOWAVE, we, us and our). Our business registration number and mail-order registration number are shown at the bottom of every page.",
      "By using our Site, you confirm that you accept these terms of use and that you agree to comply with them.",
      "If you do not agree to these terms, you must not use our Site.",
      "You should print or save a copy of these terms and conditions for future reference.",
    ],
  },
  {
    heading: "There are other terms that may apply to you",
    blocks: [
      "These Terms and Conditions refer to the following additional pages, which also apply to your use of our Site:",
      { list: [
        "Our [Privacy & Cookies Policy](/privacy), which explains how we handle your personal data and how we use cookies.",
        "Our [Shipping & Returns](/shipping-returns) page, which sets out delivery fees, cancellations and returns.",
      ] },
      "If you purchase goods from our Site, the sections on orders, payment, delivery, cancellation and purchase confirmation below will also apply to the sale.",
    ],
  },
  {
    heading: "We may make changes to these terms and conditions",
    blocks: [
      "Each version of these terms and conditions has an effective date, shown at the top of this page. We reserve the right to change these terms and conditions from time to time by changing them on the Site, although no such change will affect any order you have already placed with us.",
      "We announce changes on the Site before they take effect. When you create an account or place an order, we record the version of the terms that you agreed to.",
    ],
  },
  {
    heading: "Access to the site",
    blocks: [
      "It is your responsibility to ensure your equipment (computer, laptop, tablet or other mobile device) meets the necessary technical specifications to enable you to access and use the Site and is compatible with the Site.",
      "Some features of the Site, such as placing an order and viewing your order history, are available only to users who have registered with us. You can browse the Site and fill your bag without an account.",
      "We may, from time to time, restrict access to certain features, parts or content of the Site, or the entire Site, for example for maintenance.",
    ],
  },
  {
    heading: "Your account",
    blocks: [
      "To create an account you verify your identity with your mobile phone. Children under 14 cannot create an account. Each person may have one account.",
      "You sign in with your email address and password, or with a Kakao, Naver, Google or Apple account that you have connected. You can connect or disconnect these sign-in methods in [My Account](/account), but at least one must remain.",
      "You must ensure that any registration details you provide are accurate, and keep them up to date. You must treat your password as confidential and must not reveal it to anyone else. Your password must have at least 8 characters and include at least two of letters, numbers and symbols.",
      "After 5 failed sign-in attempts in a row your account is locked to protect you. You can unlock it, or set a new password, by verifying your identity on the [Find account](/find-account#unlock) page.",
      "You are responsible for activities that occur under your account, unless they result from our fault, and must notify us immediately of any unauthorised use or other security breach of which you become aware.",
    ],
  },
  {
    heading: "Deleting your account",
    blocks: [
      "You can ask us to delete your account at any time in [My Account](/account). We first confirm that the request comes from you, by asking for your password or by checking your connected sign-in account.",
      "Deletion is completed after a 7-day grace period. During that period you can sign in and cancel the request, but you cannot place orders.",
      "If an order or a refund is still in progress, deletion is completed only after it ends. We then delete your personal data, except for records that the law requires us to keep, as explained in our [Privacy & Cookies Policy](/privacy).",
      "If you rejoin within 6 months of deleting your account, welcome benefits are not given again.",
    ],
  },
  {
    heading: "We may transfer this agreement to someone else",
    blocks: [
      "We may transfer our rights and obligations under these Terms and Conditions to another organisation, for example if our business is merged or sold. We will always tell you in advance if this happens and will ensure that the transfer will not affect your rights under the contract.",
    ],
  },
  {
    heading: "Operation of the website, services and products",
    blocks: [
      "The Website is owned and operated by MONOWAVE. We sell our own products directly to you, and MONOWAVE is the seller for every order placed on the Site.",
      "We use other companies to help us provide our services. These include payment processing, identity verification, delivery, and sending order and delivery notices. They act on our behalf, and we remain responsible to you for your order. The companies we use and the work they do are listed in our [Privacy & Cookies Policy](/privacy).",
    ],
  },
  {
    heading: "Products",
    blocks: [
      "The products on the Website are owned and sold by MONOWAVE. We attempt to be as accurate as possible in the description of the products, including their materials, measurements, care instructions and country of manufacture.",
      "The images of the products on the Website are for illustrative purposes. Although we attempt to display the colours accurately, we cannot guarantee that your device’s display of the colours accurately reflects the colour of the products. Measurements may differ slightly depending on how they are taken.",
      "If the product you receive is different from its description or from how it was advertised, you can return it as explained in the section on cancellation, withdrawal and returns.",
      "Stock is limited. An item in your bag is not reserved for you until you place an order, and some products have a limit on the number each customer can buy.",
    ],
  },
  {
    heading: "Orders",
    blocks: [
      "You must be at least 19 years old to place an order on the Site.",
      "Before you place an order we show you the items, the price, any discount, the delivery fee and the total amount you will pay. Please check them, and your delivery address, before you continue. If the price or the delivery fee has changed since you opened the page, we show you the new amount and ask you to confirm it before we take your order.",
      "When you place an order, we reserve the items for you for 30 minutes while you pay. If payment is not completed within that time, the order expires and the items are released.",
      "After payment we send you a confirmation that we have received your order, and a notice containing the details of the contract.",
      "We may put an order on hold, for example where the quantity suggests that the goods are intended for resale or where the delivery details need to be checked. We contact you if we need more information.",
    ],
  },
  {
    heading: "Prices and payment",
    blocks: [
      "Prices on the Site are in Korean won and include value added tax. The price that applies is the one shown when you place your order. Later price changes do not affect an order you have already placed.",
      "Where we show a struck-through price, it is the lowest price at which we sold that item during the 20 days before the current price began.",
      "You can pay by card or with an easy-payment service. The minimum payment is ₩1,000. Card details are entered directly with our payment provider; we do not receive or store your full card number.",
      "If a payment fails, you can try again while the order is still waiting for payment. To protect customers from fraud, we may temporarily refuse further attempts after repeated failures.",
    ],
  },
  {
    heading: "Delivery",
    blocks: [
      "We dispatch your order within 3 business days of payment. Saturdays, Sundays and public holidays are not business days.",
      "Delivery fees and the conditions for free delivery are shown on the [Shipping & Returns](/shipping-returns) page, in your bag and at checkout. We deliver only within Korea, and we cannot deliver to remote islands and mountain areas at the moment. Delivery to some other islands may also be difficult: if we cannot deliver your order, we contact you and refund it in full.",
      "When your order leaves our warehouse we send you a notice with the tracking number, and you can follow your order in [My Account](/account/orders). An order may be sent in more than one parcel.",
      "If you need to change the delivery address, please contact [Customer Service](/customer-service) as soon as possible. We can change it until the warehouse starts preparing your order.",
      "If we cannot dispatch your order on time, we tell you. If an item turns out to be out of stock after you have paid, we let you know and refund the amount you paid for it within 3 business days of your payment.",
      "If something is missing from your parcel, please contact [Customer Service](/customer-service). We check it and send the missing item.",
    ],
  },
  {
    heading: "Cancellation, withdrawal and returns",
    blocks: [
      "You have the following rights after placing an order:",
      { list: [
        "Before dispatch: you can cancel the whole order yourself in [My Account](/account/orders) until the warehouse starts preparing it. The payment is cancelled automatically.",
        "Change of mind: you can withdraw from a purchase within 7 days of delivery by requesting a return in your [order details](/account/orders) or by contacting [Customer Service](/customer-service). You pay the cost of sending the item back.",
        "Faulty or wrong items: if a product is faulty, or different from its description or from what you ordered, you can request a return within 7 days of delivery in your order details and we pay the cost of sending it back. After that, contact [Customer Service](/customer-service) within 3 months of delivery.",
      ] },
      "We refund within 3 business days after we receive the returned item, to the card or easy-payment account you used. We let you know when the refund is complete.",
      "If you return only part of an order that had free delivery, and the items you keep no longer reach the amount for free delivery, the delivery fee is deducted from your refund once. We do not deduct it when you return an item because it is faulty, wrong or not as described. If you return the whole order for one of those reasons, we also refund the delivery fee you paid.",
      "Items that have lost value because you used or damaged them cannot be returned because of a change of mind. Opening the packaging to check the product does not affect your right to return it. Any product with its own restrictions shows them on the product page before you buy.",
    ],
  },
  {
    heading: "Purchase confirmation",
    blocks: [
      "After delivery you can confirm your purchase in [My Account](/account/orders). If you do not, it is confirmed automatically 7 days after delivery, or 48 hours after we receive the delivery update if that is later. Items with an open return are not confirmed automatically. If you still have a problem with an item at that time, please contact [Customer Service](/customer-service).",
      "Confirming your purchase early does not take away your right to withdraw within 7 days of delivery, or your rights if a product is faulty.",
    ],
  },
  {
    heading: "What you are allowed to do",
    blocks: [
      "You may only use the Site for non-commercial use and only in accordance with these terms and conditions. You may retrieve and display content from the Site on a screen, print and copy individual pages and, subject to the next section, store such pages in electronic form.",
      "Additional terms may also apply to certain features, parts or content of the Site and, where they apply, will be displayed on-screen or accessible via a link.",
    ],
  },
  {
    heading: "What you are not allowed to do",
    blocks: [
      "Except to the extent expressly set out in these terms and conditions, you are not allowed to:",
      { list: [
        "“Scrape” content or store content of the Site on a server or other storage device connected to a network, or create an electronic database by systematically downloading and storing the content of the Site;",
        "Remove or change any content of the Site, or attempt to circumvent security or interfere with the proper working of the Site or the servers on which it is hosted;",
        "Use another person’s name, account, mobile phone or payment method, or provide false information when you register or place an order;",
        "Buy products in order to resell them; or",
        "Create links to the Site from another website in a way that is misleading, that implies that we endorse you, your website or any products or services you offer, or from a website that contains unlawful, threatening, abusive, defamatory or obscene content or content that infringes the rights of any third party.",
      ] },
      "You must only use the Site and anything available from the Site for lawful purposes (complying with all applicable laws and regulations), in a responsible manner, and not in a way that might damage our name or reputation.",
      "If you breach these terms and conditions, we may ask you to stop and may refuse or cancel an order connected with the breach. We explain the reason when we do so.",
    ],
  },
  {
    heading: "Intellectual property rights",
    blocks: [
      "All intellectual property rights in any content of the Site (including text, graphics, software, photographs and other images, videos, sound, trade marks and logos) are owned by MONOWAVE, or our licensors. Except as expressly set out here, nothing in these terms and conditions gives you any rights in respect of any intellectual property owned by us or our licensors, and you do not acquire any ownership rights by downloading content from the Site.",
      "If you print off, copy or store pages from the Site (only as permitted by these terms and conditions), you must ensure that any copyright, trade mark or other intellectual property right notices contained in the original content are reproduced.",
      "You must not modify the paper or digital copies of any materials you have printed off or downloaded in any way, and you must not use any illustrations, photographs, video or audio sequences or any graphics separately from any accompanying text.",
      "Our status (and that of any identified contributors) as the authors of content on our Site must always be acknowledged.",
      "You must not use any part of the content on our Site for commercial purposes without obtaining a licence to do so from us or our licensors.",
      "If you print off, copy or download any part of our Site in breach of these terms of use, you must, at our request, return or destroy any copies of the materials you have made.",
    ],
  },
  {
    heading: "Content",
    blocks: [
      "We may change the format and content of the Site from time to time. We try to keep the Site available at all times, but we cannot promise that it will never be interrupted, for example during maintenance.",
      "Whilst we try to make sure that all information contained on the Site is correct, general content such as styling suggestions and size guides is provided to help you and may not suit every situation. You should check with us if you need to rely on a particular detail before you buy. This does not affect our responsibility for the product information we are required by law to give you.",
      "We take reasonable steps to keep the Site secure, but we cannot guarantee that it will be free from viruses or other harmful code at all times. We recommend that you use up-to-date security software on your own device.",
      "If you notice a mistake on the Site, please let us know so that we can correct it.",
    ],
  },
  {
    heading: "External links",
    blocks: [
      "The Site may, from time to time, include links to external sites, such as courier tracking pages. We include these to provide you with access to information or services that you may find useful.",
      "We are not responsible for the content of these sites or for anything provided by them and do not guarantee that they will be continuously available. The fact that we include links to such external sites does not imply any endorsement of or association with their operators.",
    ],
  },
  {
    heading: "Our liability",
    blocks: [
      "Nothing in these terms and conditions shall limit or exclude our liability to you:",
      { list: [
        "For death or personal injury caused by our negligence;",
        "For loss caused by our intent or gross negligence;",
        "For faulty products, or for a breach of the consumer protection laws of Korea; or",
        "For any other liability that, by law, may not be limited or excluded.",
      ] },
      "We are not responsible for loss caused by events beyond our reasonable control, such as natural disasters, or for loss that results from your own fault, such as sharing your password with someone else.",
    ],
  },
  {
    heading: "Personal use only",
    blocks: [
      "Please note that we only provide our Site for domestic and private use. You agree not to use our Site for any commercial or business purposes, and, to the extent permitted by law, we have no liability to you for any loss of profit, loss of business, business interruption, or loss of business opportunity.",
    ],
  },
  {
    heading: "Which country’s laws apply to any disputes?",
    blocks: [
      "These terms of use, their subject matter and their formation are governed by the laws of the Republic of Korea.",
      "If you have a complaint, please contact [Customer Service](/customer-service) first. We will do our best to resolve it fairly and quickly. If we cannot agree, you may also ask a consumer dispute resolution body in Korea for help.",
      "Any court case about a purchase on the Site is heard by the court for the area where you live.",
    ],
  },
  {
    heading: "Contacting us",
    blocks: [
      "If you have any questions about these terms and conditions, please contact us by telephone on 1588-0000, weekdays 10:00–17:00 (KST), closed on weekends and Korean public holidays, or by email at [help@monowave.test](mailto:help@monowave.test).",
      "You can also write to us at MONOWAVE Co., Ltd., 123 Teheran-ro, Gangnam-gu, Seoul, Korea.",
    ],
  },
];
