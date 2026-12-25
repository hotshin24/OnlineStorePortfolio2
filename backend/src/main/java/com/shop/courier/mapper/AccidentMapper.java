package com.shop.courier.mapper;

import com.shop.courier.domain.AccidentRow;
import com.shop.courier.domain.AccidentKind;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

/** 배송 사고. kind에 따라 출고나 회수의 표를 쓴다 */
@Mapper
public interface AccidentMapper {
    /** 박스를 잠근다. 같은 박스의 사고 처리는 모두 이 줄에서 차례를 기다린다 */
    AccidentRow.Box lockBox(@Param("k") AccidentKind kind, @Param("id") long waybillId);
    AccidentRow.Box findBox(@Param("k") AccidentKind kind, @Param("id") long waybillId);
    Long findWaybillId(@Param("k") AccidentKind kind, @Param("id") long accidentId);
    List<AccidentRow> lockByBox(@Param("k") AccidentKind kind, @Param("id") long waybillId);
    List<AccidentRow> findByBox(@Param("k") AccidentKind kind, @Param("id") long waybillId);
    int insert(@Param("k") AccidentKind kind, @Param("r") AccidentRow r);
    int update(@Param("k") AccidentKind kind, @Param("r") AccidentRow r);

    List<AccidentRow.BoxLine> findLines(@Param("k") AccidentKind kind, @Param("id") long waybillId);
    int linkLine(@Param("k") AccidentKind kind, @Param("r") AccidentRow.BoxLine line, @Param("loss") boolean loss, @Param("accidentId") long accidentId);

    List<Map<String, Object>> list(@Param("k") AccidentKind kind, @Param("f") Map<String, Object> filter);
    long count(@Param("k") AccidentKind kind, @Param("f") Map<String, Object> filter);
    List<Map<String, Object>> history(@Param("table") String table, @Param("id") long accidentId);
    List<Map<String, Object>> activeAdmins();
    String adminName(long id);
    /** 회수 박스에 상품이 든 회수 요청 */
    java.util.List<Long> findPickupRequestIds(long waybillId);
    int countActiveAdmin(long adminUserId);
}
