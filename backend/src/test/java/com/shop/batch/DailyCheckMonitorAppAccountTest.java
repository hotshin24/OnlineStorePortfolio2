package com.shop.batch;

import com.shop.AppAccount;
import org.junit.jupiter.api.DisplayName;

/** 매일 검증과 재고 대사: DailyCheckMonitorTest를 운영과 같은 제한된 앱 계정으로 다시 돌린다. 재고 원장을 이어 읽으며 재고 예외를 고치는 문장이 여기에 있다 (STB-117) */
@AppAccount
@DisplayName("매일 검증과 재고 대사 (제한된 앱 계정)")
class DailyCheckMonitorAppAccountTest extends DailyCheckMonitorTest {
}
