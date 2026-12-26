import { LinkTabs } from "../../components/ui/LinkTabs";

/** "입고 원가" 메뉴의 탭 (4차, 30번, 태그 트리 관리자화면_4차확장/02와 06. 메뉴 코드가 같아 한 메뉴의 탭으로 둔다) */
export const ImportCostTabs = () => <LinkTabs label="입고 원가" tabs={[{ to: "/receipt-costs", text: "입고 원가" }, { to: "/cargo-shipments", text: "선적·통관" }, { to: "/landed-cost-charges", text: "부대비 청구" }, { to: "/exchange-rates", text: "환율" }, { to: "/cargo-loss-claims", text: "운송 손실 청구" }]} />;
