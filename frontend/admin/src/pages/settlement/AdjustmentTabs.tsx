import { LinkTabs } from "../../components/ui/LinkTabs";

export const AdjustmentTabs = () => <LinkTabs label="손실·조정" tabs={[{ to: "/settlement-adjustments", text: "요청", end: true }, { to: "/settlement-adjustments/ledger", text: "원장" }]} />;
