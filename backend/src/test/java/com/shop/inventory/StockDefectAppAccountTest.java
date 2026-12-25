package com.shop.inventory;

import com.shop.AppAccount;
import org.junit.jupiter.api.DisplayName;

/** 불량 전환과 해제: StockDefectTest를 운영과 같은 제한된 앱 계정으로 다시 돌린다 (STB-117) */
@AppAccount
@DisplayName("불량 전환과 해제 (제한된 앱 계정)")
class StockDefectAppAccountTest extends StockDefectTest {
}
