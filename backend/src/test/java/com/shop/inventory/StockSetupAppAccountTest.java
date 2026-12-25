package com.shop.inventory;

import com.shop.AppAccount;
import org.junit.jupiter.api.DisplayName;

/** 기초 재고 입력과 정정: StockSetupTest를 운영과 같은 제한된 앱 계정으로 다시 돌린다 (STB-117) */
@AppAccount
@DisplayName("기초 재고 입력과 정정 (제한된 앱 계정)")
class StockSetupAppAccountTest extends StockSetupTest {
}
