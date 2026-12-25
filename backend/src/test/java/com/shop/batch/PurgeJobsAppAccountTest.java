package com.shop.batch;

import com.shop.AppAccount;
import org.junit.jupiter.api.DisplayName;

/** 보관 정리: PurgeJobsTest를 운영과 같은 제한된 앱 계정으로 다시 돌린다 (STB-117) */
@AppAccount
@DisplayName("보관 정리 (제한된 앱 계정)")
class PurgeJobsAppAccountTest extends PurgeJobsTest {

    /** DB 이벤트는 소유 계정이 만들고 앱 계정은 만들 수 없다(AppAccountPrivilegeTest). 이벤트로 도는 T13은 소유 계정으로 PurgeJobsTest에서만 돌린다 */
    @Override
    void lockTimeoutInRealEvent() { }
}
