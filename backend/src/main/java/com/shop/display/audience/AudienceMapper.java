package com.shop.display.audience;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** 전시 노출 대상 PRM_DISPLAY_TARGET과 보는 회원의 지금 상태 */
@Mapper
public interface AudienceMapper {

    class TargetRow extends Audited {
        public long exhibitionId;
        public String inclusionTypeCd;
        public String audienceTypeCd;
        public Long gradeId;
        public String gradeNm;
        public Long tagId;
        public String tagNm;
        public Integer newMemberDayCnt;
        public LocalDateTime applyStartAt;
        public LocalDateTime applyEndAt;
        public String targetReasonCn;
        public long registeredByAdminUserId;
    }

    class ViewerRow {
        public Long gradeId;
        public LocalDateTime joinedAt;
        public boolean employee;
    }

    List<TargetRow> findTargets(@Param("exhibitionId") long exhibitionId);
    int deleteTargets(@Param("exhibitionId") long exhibitionId);
    int insertTarget(TargetRow t);

    /** 사용 중인 등급인지 */
    boolean gradeUsable(@Param("gradeId") long gradeId);
    /** 전시에 쓸 수 있는 태그인지: 사용 중이고 응대 태그가 아님 */
    boolean tagUsable(@Param("tagId") long tagId);
    /** 이 기획전에 걸린, 지금 쓰거나 앞으로 쓸 할인 정책. 기획전 행을 잠근 뒤에 센다 */
    int countDiscounts(@Param("exhibitionId") long exhibitionId, @Param("now") LocalDateTime now);

    /** 정상 회원만. 아니면 null */
    ViewerRow findViewer(@Param("memberId") long memberId);
    /** 맞춤 기획전에 지금 동의한 회원의, 떼지 않고 기한이 남고 사용 중인 태그. 응대 태그는 빼고 읽는다 */
    List<Long> findUsableTagIds(@Param("memberId") long memberId, @Param("now") LocalDateTime now);
}
