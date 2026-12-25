package com.shop.scenario;

import com.shop.AppAccount;
import org.junit.jupiter.api.DisplayName;

/** 주문, 출고, 취소, 결품, 철회 반품과 매일 검증: Phase1ScenarioTest를 운영과 같은 제한된 앱 계정으로 다시 돌린다 (STB-117) */
@AppAccount
@DisplayName("주문, 출고, 취소, 결품, 철회 반품과 매일 검증 (제한된 앱 계정)")
class Phase1ScenarioAppAccountTest extends Phase1ScenarioTest {
}
