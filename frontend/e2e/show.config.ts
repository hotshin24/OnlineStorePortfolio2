import base from "./playwright.config";
// 실제 마이크 자리(scripts/show-hacds.sh)의 준비에만 쓴다: 앱은 이미 떠 있으므로 아무것도 띄우지 않는다
export default { ...base, webServer: undefined };
