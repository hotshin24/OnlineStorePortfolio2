package com.shop.payment.mapper;

import com.shop.payment.domain.PgSettingRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** PG 설정 관리 (PAY_PG_SETTING, 결제 정책명세 PG 선택 조, 구현 IM-839 A·IM-878 A~IM-880 A) */
@Mapper
public interface PgSettingMapper {

    /** 조건: type 유형, pgCd, method 결제 수단, state = ACTIVE(지금 적용) | SCHEDULED(시작 전) | ENDED(끝남·사용 안 함), 없으면 전부. 삭제된 행은 빼고 */
    List<Map<String, Object>> findAll(@Param("type") String type, @Param("pgCd") String pgCd, @Param("method") String method,
                                      @Param("state") String state, @Param("now") LocalDateTime now);

    Map<String, Object> findOne(@Param("id") long id, @Param("now") LocalDateTime now);

    PgSettingRow lock(@Param("id") long id);

    int insert(PgSettingRow row);

    int update(PgSettingRow row);

    int delete(@Param("row") PgSettingRow row, @Param("actorType") String actorType, @Param("actor") String actor, @Param("at") LocalDateTime at);

    /** 같은 업무 키·우선순위로 기간이 겹치는 사용 중 라우팅 행 (PYC-105 A) */
    List<Long> findRoutingOverlaps(PgSettingRow row);

    /** 같은 카드사로 기간이 겹치는 계약 행 (1-7 C) */
    List<Long> findContractOverlaps(PgSettingRow row);

    /** 받는 방향 (PG, 그룹, PG 쪽 코드)이나 보내는 방향 (PG, 그룹, 표준 코드)이 겹치는 대응 행 (PYC-150 A) */
    List<Long> findMappingDuplicates(PgSettingRow row);

    /** 이 업무 키에 그 시각 유효한 라우팅 행 수 (except 행은 빼고) */
    int countRoutesAt(@Param("row") PgSettingRow row, @Param("at") LocalDateTime at, @Param("except") Long except);

    boolean existsPgVendor(@Param("pgCd") String pgCd);

    List<Map<String, Object>> findPgVendors();

    /** PG 설정 코드 칸 → 공통코드 그룹 */
    List<Map<String, Object>> findColumnGroups();

    // ---- 대응을 더한 뒤 밀린 결제 (PYC-185 A, 구현 IM-880 A)

    /** 이 PG·카드사 원래 코드로 남아 표준 코드가 OTHER인 결제 */
    List<Long> findUnmappedCardPayments(@Param("pgCd") String pgCd, @Param("rawVal") String rawVal);

    int resolveUnmapped(@Param("ids") List<Long> ids, @Param("adminId") long adminId, @Param("reason") String reason, @Param("at") LocalDateTime at,
                        @Param("row") PgSettingRow row);

    int fillCardCompany(@Param("ids") List<Long> ids, @Param("cardCompanyCd") String cardCompanyCd, @Param("row") PgSettingRow row);
}
