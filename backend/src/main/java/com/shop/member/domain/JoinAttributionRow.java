package com.shop.member.domain;

import com.shop.common.persistence.Audited;

/**
 * 가입 유입 경로 MBR_JOIN_ATTRIBUTION (회원과 1:1, C-20·C-21). 1차는 구현 IM-214 A(회원 C-288 A)로 가입 트랜잭션이 채널·로그인 수단·가입 당시 연령대만 넣는다.
 * UTM·유입 도메인·OS는 고객 앱이 가입 요청 본문으로 보낸 값을 다듬어 넣는다 (구현 IM-758 A~IM-760 A, {@code JoinAttributions}). 탈퇴 뒤에도 통계용으로 남긴다 (28-1).
 */
public class JoinAttributionRow extends Audited {
    public Long memberId;
    public String joinChannelCd;
    public String joinLoginTypeCd;
    public String joinAgeGroupCd;
    public String joinOsCd;
    public String joinUtmSourceVal;
    public String joinUtmMediumVal;
    public String joinUtmCampaignVal;
    public String firstVisitUtmSourceVal;
    public String firstVisitUtmMediumVal;
    public String firstVisitUtmCampaignVal;
    public String referrerDomainVal;

    /** 가입 당시 만 나이 → 5년 단위 연령대 코드 (C-81, 공통코드 AGE_GROUP). 만 14세 미만은 가입 전에 막힌다 */
    public static String ageGroup(int age) {
        if (age >= 65) return "AGE_65_OVER";
        if (age < 20) return "AGE_14_19";
        int lo = age / 5 * 5;
        return "AGE_" + lo + "_" + (lo + 4);
    }
}
