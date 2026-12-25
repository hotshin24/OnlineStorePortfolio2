/** 고객센터(1:1 문의, 상품 Q&A, FAQ)의 스위치 (IM-1360~1362·1567 A). 빌드할 때 NEXT_PUBLIC_INQUIRY=on일 때만 보임 */
export const INQUIRY_ENABLED = process.env.NEXT_PUBLIC_INQUIRY === "on";

// 고객에게 보이는 문구. 어떤 유형을 고를 수 있는지는 서버의 options가 정하고, 여기에 없는 새 코드는 서버의 englishName을 쓴다.
export const TOPIC: Record<string, string> = {
  DELIVERY_STATUS: "Delivery status or delay",
  DELIVERY_ADDRESS_CHANGE: "Change of address",
  DELIVERY_SHORTAGE_DAMAGE: "Missing or damaged item",
  ORDER_CHANGE: "Change or cancel an order",
  PAYMENT_REFUND: "Payment or refund",
  RETURN: "Returns",
  PRODUCT_INFO: "Product details or size",
  AFTER_SERVICE: "Repair",
  ACCOUNT: "My details or closing my account",
  BENEFIT: "Member grade",
  OTHER_INQUIRY: "Something else",
};
/** 유형과 FAQ의 묶음. 순서 = 화면 순서 */
export const TOPIC_GROUP: Record<string, string> = {
  DELIVERY: "Delivery",
  ORDER_PAYMENT: "Orders & Payment",
  CLAIM: "Returns",
  PRODUCT: "Products",
  MEMBER: "Account",
  PRIVACY_RIGHTS: "Privacy & rights",
  ETC: "Other",
};
export const INQUIRY_STATUS: Record<string, string> = {
  RECEIVED: "Received",
  IN_PROGRESS: "In progress",
  WAITING_CUSTOMER: "We need your reply",
  ANSWERED: "Answered",
  CLOSED: "Closed",
  WITHDRAWN: "Withdrawn",
};
/** 시스템이 남긴 한 줄. 모르는 값은 그리지 않는다 */
export const INQUIRY_EVENT: Record<string, string> = {
  AUTO_CLOSED: "This inquiry was closed automatically.",
  UNPAID_ORDER_DELETED: "The unpaid order you chose was deleted.",
  SENSITIVE_FILE_DELETED: "We deleted a photo because it showed sensitive personal information.",
};
export const QUESTION_TYPES = [
  { value: "SIZE", label: "Size" },
  { value: "MATERIAL", label: "Material" },
  { value: "CARE", label: "Care" },
  { value: "DELIVERY", label: "Delivery" },
  { value: "RESTOCK", label: "Restock" },
  { value: "OTHER", label: "Other" },
];
export const questionType = (cd: string) => QUESTION_TYPES.find((t) => t.value === cd)?.label ?? "Question";
