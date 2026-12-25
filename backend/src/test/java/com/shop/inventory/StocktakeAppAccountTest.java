package com.shop.inventory;

import com.shop.AppAccount;
import org.junit.jupiter.api.DisplayName;

/** 실사 조정과 관리자 정정: StocktakeTest를 운영과 같은 제한된 앱 계정으로 다시 돌린다 (STB-117) */
@AppAccount
@DisplayName("실사 조정과 관리자 정정 (제한된 앱 계정)")
class StocktakeAppAccountTest extends StocktakeTest {
}
