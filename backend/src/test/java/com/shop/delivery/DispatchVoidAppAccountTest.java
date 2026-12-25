package com.shop.delivery;

import com.shop.AppAccount;
import org.junit.jupiter.api.DisplayName;

/** 출고 확정 무효: DispatchVoidTest를 운영과 같은 제한된 앱 계정으로 다시 돌린다 (STB-117) */
@AppAccount
@DisplayName("출고 확정 무효 (제한된 앱 계정)")
class DispatchVoidAppAccountTest extends DispatchVoidTest {
}
