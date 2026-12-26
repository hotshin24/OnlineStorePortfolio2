package com.shop.settlement;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.settlement.PgSettlementService.Page;
import com.shop.settlement.SettlementReconMapper.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.List;

@Service
public class SettlementReconService {
    private final SettlementReconMapper mapper;
    private final PgSettlementService pg;
    private final BankService bank;
    private final SettlementSource source;
    public SettlementReconService(SettlementReconMapper mapper, PgSettlementService pg, BankService bank, SettlementSource source) {
        this.mapper = mapper; this.pg = pg; this.bank = bank; this.source = source;
    }
    public record Options(List<Vendor> vendors, List<String> uploadFileTypeCds) {}
    @Transactional(readOnly = true)
    public Options options() { return new Options(mapper.vendors(), List.of("PG_SETTLEMENT", "BANK_STATEMENT")); }
    @Transactional(readOnly = true)
    public Page<FileRow> files(String type, String status, int page, int size) {
        int p = Math.max(1, page), s = Math.clamp(size, 1, 100);
        return new Page<>("DB", source.fakeVendorYn(), p, s, mapper.countFiles(clean(type), clean(status)), mapper.files(clean(type), clean(status), s, Math.multiplyExact(p - 1, s)));
    }
    @Transactional(readOnly = true)
    public Page<RunRow> runs(String kind, String status, LocalDate from, LocalDate to, int page, int size) {
        period(from, to);
        int p = Math.max(1, page), s = Math.clamp(size, 1, 100);
        return new Page<>("DB", source.fakeVendorYn(), p, s, mapper.countRuns(clean(kind), clean(status), from, to), mapper.runs(clean(kind), clean(status), from, to, s, Math.multiplyExact(p - 1, s)));
    }
    @Transactional(readOnly = true)
    public Page<BankRow> bank(String direction, String match, LocalDate from, LocalDate to, boolean unidentified, int page, int size) {
        period(from, to);
        LocalDate next = to == null ? null : to.plusDays(1);
        int p = Math.max(1, page), s = Math.clamp(size, 1, 100);
        return new Page<>("DB", source.fakeVendorYn("BANK_WITHDRAWAL"), p, s,
            mapper.countBank(clean(direction), clean(match), from, next, unidentified), mapper.bank(clean(direction), clean(match), from, next, unidentified, s, Math.multiplyExact(p - 1, s)));
    }
    public record FileInfo(String externalFileTypeCd, Long externalVendorId, LocalDate periodStartDt, LocalDate periodEndDt,
                           Long supplyAmt, Long vatAmt, String taxInvoiceApprovalNo, LocalDate taxInvoiceIssuedDt) {}
    public record Uploaded(long externalFileId, int lineCnt) {}
    // 기존 적재기의 저장·대사 트랜잭션 경계를 유지한다.
    public Uploaded upload(long adminId, FileInfo in, String name, byte[] bytes) {
        if (in == null || in.periodStartDt == null || in.periodEndDt == null) throw invalid("자료 기간을 지정하세요.");
        period(in.periodStartDt, in.periodEndDt);
        if (in.supplyAmt != null || in.vatAmt != null || in.taxInvoiceApprovalNo != null || in.taxInvoiceIssuedDt != null)
            throw invalid("청구서 업로드는 아직 지원하지 않습니다. 세금계산서 정보를 버릴 수 없습니다.");
        if ("PG_SETTLEMENT".equals(in.externalFileTypeCd) && in.externalVendorId != null && in.externalVendorId > 0) {
            long id = pg.upload(adminId, in.externalVendorId, in.periodStartDt, in.periodEndDt, name, bytes);
            return new Uploaded(id, pg.file(id).lineCnt);
        }
        if ("BANK_STATEMENT".equals(in.externalFileTypeCd) && in.externalVendorId == null) {
            var u = bank.upload(adminId, in.periodStartDt, in.periodEndDt, name, bytes);
            return new Uploaded(u.externalFileId(), Math.addExact(u.addedCnt(), u.skippedCnt()));
        }
        throw invalid("PG 정산은 업체가 필요하고 은행은 업체를 지정하지 않습니다. 그 밖의 파일 종류는 아직 지원하지 않습니다.");
    }
    private static String clean(String s) { return s == null || s.isBlank() ? null : s; }
    private static void period(LocalDate from, LocalDate to) {
        if (from != null && to != null && to.isBefore(from)) throw invalid("기간의 끝은 시작보다 빠를 수 없습니다.");
    }
    private static BusinessException invalid(String message) { return new BusinessException(ErrorCode.SETTLEMENT_INVALID, message); }
}
