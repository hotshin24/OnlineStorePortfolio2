package com.shop.settlement;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.time.LocalDate;
import java.util.*;

/** 화면 공통 대사 목록. 저장 구조나 원업무 상태를 바꾸지 않는다. */
@Mapper
public interface SettlementReconMapper {
    class FileRow extends PgSettlementMapper.ExternalFile {
        public Long supplyAmt, vatAmt;
        public String taxInvoiceApprovalNo, uploadedByAdminNm, loadErrorCn;
        public LocalDate taxInvoiceIssuedDt;
    }
    class RunRow extends ReconciliationMapper.Run {
        public String vendorNm, executedByAdminNm;
        public boolean superseded;
    }
    class BankRow extends BankMapper.BankTx {
        public String companyAccountNm, matchedText, supplierPaymentNo;
        public boolean unidentified;
        // 원업무 되돌림 결정 전에는 화면에 변경 동작을 열지 않는다.
        public Map<String, String> actions = Map.of();
    }
    class Vendor {
        public long externalVendorId;
        public String vendorNm;
        public List<String> fileTypeCds = List.of("PG_SETTLEMENT");
    }
    List<Vendor> vendors();
    long countFiles(@Param("type") String type, @Param("status") String status);
    List<FileRow> files(@Param("type") String type, @Param("status") String status, @Param("size") int size, @Param("offset") int offset);
    long countRuns(@Param("kind") String kind, @Param("status") String status, @Param("from") LocalDate from, @Param("to") LocalDate to);
    List<RunRow> runs(@Param("kind") String kind, @Param("status") String status, @Param("from") LocalDate from, @Param("to") LocalDate to, @Param("size") int size, @Param("offset") int offset);
    long countBank(@Param("direction") String direction, @Param("match") String match, @Param("from") LocalDate from, @Param("next") LocalDate next, @Param("unidentified") boolean unidentified);
    List<BankRow> bank(@Param("direction") String direction, @Param("match") String match, @Param("from") LocalDate from, @Param("next") LocalDate next, @Param("unidentified") boolean unidentified, @Param("size") int size, @Param("offset") int offset);
}
