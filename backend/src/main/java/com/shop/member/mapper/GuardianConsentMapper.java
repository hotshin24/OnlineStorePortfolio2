package com.shop.member.mapper;

import com.shop.common.persistence.Audited;
import com.shop.member.domain.GuardianConsentRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface GuardianConsentMapper {

    /** 잠근 회원 행에서 동의 판단에 쓰는 값 */
    class Minor {
        public long memberId;
        public String memberStatusCd;
        public LocalDate birthDt;
        public byte[] ciHash;
    }

    /** 회원 행을 배타로 잠근다. 주문 생성, 동의, 철회가 여기서 줄을 선다 */
    Minor lockMember(@Param("memberId") long memberId);

    LocalDate findBirthDt(@Param("memberId") long memberId);

    GuardianConsentRow findActive(@Param("memberId") long memberId);

    GuardianConsentRow findLatest(@Param("memberId") long memberId);

    int insert(GuardianConsentRow row);

    /** 유효한 동의를 끝낸다. 이미 끝났으면 0행 */
    int end(GuardianConsentRow row);

    /** 성년 도달과 탈퇴: 그 회원의 모든 동의 행에서 대리인 이름과 요청 IP를 지운다 (C-89, C-93) */
    int clearPersonal(@Param("memberId") long memberId, @Param("row") Audited row);

    /** 성년이 됐는데 유효한 동의나 대리인 이름이 남은 회원 */
    List<Long> findAdultMembers(@Param("today") LocalDate today, @Param("afterId") long afterId, @Param("limit") int limit);
}
