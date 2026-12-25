package com.shop.batch;

import com.shop.AppAccount;
import org.junit.jupiter.api.DisplayName;

/** 보관 정리: PurgeJobsTest를 운영과 같은 제한된 앱 계정으로 다시 돌린다 (STB-117) */
@AppAccount
@DisplayName("보관 정리 (제한된 앱 계정)")
class PurgeJobsAppAccountTest extends PurgeJobsTest {
}
