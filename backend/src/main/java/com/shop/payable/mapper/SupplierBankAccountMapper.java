package com.shop.payable.mapper;

import com.shop.payable.domain.SupplierBankAccountRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 협력사 지급 계좌. 잠금 순서: 협력사, 계좌(번호 순), 그 뒤에 발주와 매입 원장과 지급 건 */
@Mapper
public interface SupplierBankAccountMapper {

    int insert(SupplierBankAccountRow row);

    /** 상태, 확인과 승인 기록, 적용 기간, 파기만 고친다. 계좌를 정하는 값은 이 문장에 없다 */
    int update(SupplierBankAccountRow row);

    /** 파기: 상태 이력에 복사된 사유도 덮는다. 누가 언제 어떤 상태로 바꿨는지는 남는다 */
    int purgeHistoryReasons(SupplierBankAccountRow row);

    /** 같은 협력사, 같은 순번의 모든 버전. 번호 순으로 잠근다 */
    List<SupplierBankAccountRow> lockVersions(@Param("supplierId") long supplierId, @Param("accountSn") int accountSn);

    /** 지급 요청, 승인, 송금 시작이 계좌를 바꾸는 일과 엇갈리지 않게 */
    SupplierBankAccountRow share(@Param("id") long id);

    /** 잠그지 않고 찾는다 */
    SupplierBankAccountRow find(@Param("id") long id);

    /** 이 통화로 승인된 계좌 */
    List<Long> findApprovedIds(@Param("supplierId") long supplierId, @Param("currencyCd") String currencyCd);

    /** 확인 값의 줄 (WC-457 A). 적힌 순서대로 */
    List<String> findProofs(@Param("table") String table, @Param("id") long id);

    /** 같은 계좌의 더 높은 버전 가운데 승인된 적이 있거나 지급에 쓰인 것. 심사 중이거나 반려된 버전은 세지 않는다 */
    int countLaterApproved(SupplierBankAccountRow row);

    List<Long> findAllApprovedIds();

    List<Long> findOpenPaymentIds();

    int nextSn(@Param("supplierId") long supplierId);

    /** 협력사 이름, 담당자 연락처(암호문), 협력사 정보가 마지막으로 바뀐 때 */
    Map<String, Object> findSupplier(@Param("supplierId") long supplierId);

    /** 이 버전에서 번호를 틀린 횟수 (관리자 작업 로그) */
    int countMismatches(@Param("id") long id);

    /** 화면용. 번호를 확인하기 전(등록)에는 가린 번호도 주지 않는다. 다른 협력사가 같은 번호를 쓰면 SHARED_YN = Y */
    List<Map<String, Object>> findAccounts(@Param("supplierId") Long supplierId, @Param("statusCd") String statusCd, @Param("id") Long id);

    /** 파기할 때가 됐고, 그 계좌로 나갈 지급이 남지 않은 것 */
    List<Long> findPurgeIds(@Param("today") LocalDate today, @Param("paidBefore") LocalDateTime paidBefore, @Param("limit") int limit);
}
