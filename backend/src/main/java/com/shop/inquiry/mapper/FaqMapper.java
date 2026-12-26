package com.shop.inquiry.mapper;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface FaqMapper {

    class Faq extends Audited {
        public Long faqId;
        public String inquiryTypeGroupCd;
        public String faqQuestionCn;
        public String faqAnswerCn;
        public String useYn;
        public int sortSn;
        public String topFixedYn;
        public Long writtenByAdminUserId;
        public Long lastEditedByAdminUserId;
        public int rowVer;
    }

    List<Map<String, Object>> findPublic();
    List<Map<String, Object>> findAll();
    int insert(Faq f);
    int update(Faq f);
    int delete(@Param("faqId") long faqId, @Param("rowVer") int rowVer, @Param("adminUserId") long adminUserId, @Param("now") LocalDateTime now);
    /** column은 코드의 상수만 */
    int increase(@Param("faqId") long faqId, @Param("column") String column);
}
