package com.shop.inquiry.mapper;

import com.shop.inquiry.domain.Evaluation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 문의 평가. 고치기 전에 부르는 쪽이 문의 행을 잠근다 */
@Mapper
public interface EvaluationMapper {

    Evaluation find(@Param("inquiryId") long inquiryId);

    /** 만족도를 물을 마지막 때를 적는다. 악성 표시 때문에 이미 행이 있으면 그 행에 */
    int ask(Evaluation e);

    /** 아직 남기지 않았고 기한 전일 때만 */
    int submit(@Param("e") Evaluation e, @Param("now") LocalDateTime now);

    int mark(Evaluation e);

    /** 표시 5칸을 비운다 */
    int unmark(Evaluation e);

    /** 탈퇴: 사람이 쓴 글만 비운다. 점수와 까닭 코드는 남는다 */
    int archive(Evaluation e);

    int delete(@Param("inquiryId") long inquiryId);

    List<Map<String, Object>> monthly(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
}
