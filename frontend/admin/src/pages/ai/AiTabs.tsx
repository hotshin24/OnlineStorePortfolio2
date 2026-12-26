import { LinkTabs } from "../../components/ui/LinkTabs";

export const AiTabs = () => <LinkTabs label="품질 검증" tabs={[{ to: "/ai/test-runs", text: "가상 고객 시험" }, { to: "/ai/contests", text: "쇼핑 대회" }]} />;
