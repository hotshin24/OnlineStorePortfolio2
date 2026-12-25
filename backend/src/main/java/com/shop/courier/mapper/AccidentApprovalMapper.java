package com.shop.courier.mapper;

import com.shop.courier.domain.AccidentApprovalRow;
import com.shop.courier.domain.AccidentKind;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

@Mapper
public interface AccidentApprovalMapper {
    AccidentApprovalRow find(long id);
    AccidentApprovalRow lock(long id);
    AccidentApprovalRow findByKey(String key);
    /** 이 사고의 대기 중인 요청. 하나뿐이다 */
    AccidentApprovalRow findPending(@Param("k") AccidentKind kind, @Param("accidentId") long accidentId);
    /** 지금까지 돌려주기로 승인한 배상금의 합계 */
    long sumRepaid(@Param("k") AccidentKind kind, @Param("accidentId") long accidentId);
    int insert(AccidentApprovalRow r);
    /** 상태와 결정 칸만 바꾼다 */
    int decide(AccidentApprovalRow r);

    List<Map<String, Object>> list(@Param("f") Map<String, Object> filter);
    long count(@Param("f") Map<String, Object> filter);
}
