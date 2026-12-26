package com.shop.member.tag;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** 관리자가 다루는 태그와 손으로 붙인 태그 */
@Mapper
public interface TagAdminMapper {

    class TagRow extends Audited {
        public long tagId;
        public String tagCd;
        public String tagNm;
        public String tagTypeCd;
        public String tagDesc;
        public String tagAssignmentMethodCd;
        public String assignmentRuleJson;
        public int assignmentRuleVer;
        public Integer defaultValidDayCnt;
        public Long responsibleAdminUserId;
        public String responsibleAdminUserNm;
        public String useYn;
        public String stopReasonCn;
        public long rowVer;
        public int openMemberCnt;
    }

    class AssignmentRow {
        public long memberTagId;
        public long tagId;
        public String tagCd;
        public String tagNm;
        public String tagTypeCd;
        public String tagAssignmentMethodCd;
        public LocalDateTime assignedAt;
        public String assignedByAdminUserNm;
        public String assignmentReasonCn;
        public Integer assignmentRuleVer;
        public String assignmentBasisJson;
        public LocalDateTime validUntilAt;
        public LocalDateTime releasedAt;
        public String tagReleaseReasonCd;
        public String releasedByAdminUserNm;
    }

    class ManualTag extends Audited {
        public long memberId;
        public long tagId;
        public LocalDateTime assignedAt;
        public long adminUserId;
        public String assignmentReasonCn;
        public LocalDateTime validUntilAt;
        public Long memberTagId;
    }

    List<TagRow> findTags(@Param("tagId") Long tagId);
    TagRow lockTag(@Param("tagId") long tagId);
    TagRow lockTagShared(@Param("tagId") long tagId);
    int insertTag(TagRow t);
    int updateTag(TagRow t);
    boolean isActiveAdmin(@Param("adminUserId") long adminUserId);
    boolean categoryExists(@Param("path") String path);
    boolean brandExists(@Param("cd") String cd);
    boolean seasonExists(@Param("cd") String cd);

    Long findMemberId(@Param("memberNo") String memberNo);
    /** 정상 회원인지. 회원 행을 잠근 뒤에 본다 */
    boolean isActiveMember(@Param("memberId") long memberId);
    List<AssignmentRow> findAssignments(@Param("memberId") long memberId);
    boolean hasOpen(@Param("memberId") long memberId, @Param("tagId") long tagId);
    int insertManual(ManualTag t);
    AssignmentRow lockAssignment(@Param("memberId") long memberId, @Param("memberTagId") long memberTagId);
    int releaseByAdmin(@Param("id") long id, @Param("adminUserId") long adminUserId, @Param("at") LocalDateTime at, @Param("w") Audited w);
}
