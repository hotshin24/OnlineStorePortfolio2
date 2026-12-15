package com.shop.member.mapper;

import com.shop.member.domain.LoginAccountRow;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface LoginAccountMapper {

    int insert(LoginAccountRow row);

    /** 이메일 로그인 행을 잠그고 읽는다(실패 횟수를 동시 요청이 함께 세도록). */
    LoginAccountRow findEmailAccountForUpdate(long memberId);

    /** 잠그지 않고 읽는다 (내 정보의 비밀번호 변경 안내, 구현 IM-513 A) */
    java.time.LocalDate findPasswordChangeNextNoticeDt(long memberId);

    int recordFailure(LoginAccountRow row);

    int recordSuccess(LoginAccountRow row);
}
