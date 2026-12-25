package com.shop.batch;

import com.shop.AppAccount;
import org.junit.jupiter.api.DisplayName;

/** 보관 정리: PurgeJobsTest를 운영과 같은 제한된 앱 계정으로 다시 돌린다 (STB-117) */
@AppAccount
@DisplayName("보관 정리 (제한된 앱 계정)")
class PurgeJobsAppAccountTest extends PurgeJobsTest {

    // 프로시저를 바꿔 끼우거나 DB 이벤트로 도는 시험은 소유 계정으로 PurgeJobsTest에서만 돌린다. 앱 계정은 둘 다 할 수 없다 (AppAccountPrivilegeTest)
    @Override
    void lockTimeoutInRealEvent() { }

    @Override
    void newNotificationDoesNotWait() { }

    @Override
    void deviceComesBackWhilePurging() { }

    @Override
    void newReferenceWhilePurging() { }

    @Override
    void lockedRowIsSkippedThenPurged() { }
}
