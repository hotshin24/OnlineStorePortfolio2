import { LinkTabs } from "../../components/ui/LinkTabs";

/** "입고 원가" 메뉴의 탭 (4차, 30번, 태그 트리 관리자화면_4차확장/06) */
export const ImportCostTabs = () => <LinkTabs label="입고 원가" tabs={[{ to: "/receipt-costs", text: "입고 원가" }, { to: "/cargo-loss-claims", text: "운송 손실 청구" }]} />;
