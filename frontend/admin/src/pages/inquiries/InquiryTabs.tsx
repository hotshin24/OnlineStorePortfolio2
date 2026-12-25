import { LinkTabs } from "../../components/ui/LinkTabs";
import { READY } from "../../config/ready";
import { useInquiryCounts } from "../../lib/inquiries";
import { can, useMe } from "../../lib/session";

/** 고객센터 탭 (IM-1411 A, 만족도는 IM-1419 B). 권한이 있는 것만, 문의에는 답변 목표가 지난 수 */
export function InquiryTabs() {
  const { data: me } = useMe();
  const counts = useInquiryCounts();
  return (
    <LinkTabs label="고객센터 화면" tabs={[
      ...(can(me, "CLM_INQUIRY") ? [{ to: "/inquiries", text: "문의", count: counts?.overdue }, ...(READY.satisfaction ? [{ to: "/inquiry-satisfaction", text: "상담 만족도" }] : [])] : []),
      ...(can(me, "CLM_PRODUCT_QNA") ? [{ to: "/product-questions", text: "상품 Q&A" }] : []),
      ...(can(me, "CLM_FAQ") ? [{ to: "/faqs", text: "자주 묻는 질문" }] : []),
    ]} />
  );
}
