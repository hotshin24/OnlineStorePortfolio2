import { LinkTabs } from "../../components/ui/LinkTabs";

export const AiTabs = () => <LinkTabs label="AI LAB" tabs={[{ to: "/ai/test-runs", text: "가상 고객 시험단" }, { to: "/ai/contests", text: "AI 쇼핑 대회" }]} />;
