package com.shop.inventory;

import com.shop.AppAccount;
import org.junit.jupiter.api.DisplayName;

/** 세트 풀기와 되묶기: SetConversionTest를 운영과 같은 제한된 앱 계정으로 다시 돌린다 (STB-117) */
@AppAccount
@DisplayName("세트 풀기와 되묶기 (제한된 앱 계정)")
class SetConversionAppAccountTest extends SetConversionTest {
}
