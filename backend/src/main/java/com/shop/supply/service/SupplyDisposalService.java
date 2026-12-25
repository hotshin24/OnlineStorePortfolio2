package com.shop.supply.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.service.Signers;
import com.shop.payable.domain.DisposalWorkRow;
import com.shop.payable.mapper.PayableRowMapper;
import com.shop.payable.mapper.VendorReturnMapper;
import com.shop.sourcing.service.SourcingFiles;
import com.shop.supply.domain.SupplyLedgerRow;
import com.shop.supply.domain.SupplyStockRow;
import com.shop.supply.mapper.SupplyMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/**
 * 운영자재 폐기 (재고 7-4 A, 창고 WC-180 A, WC-181 A). 수량과 상관없이 요청한 사람과 승인한 사람이 다르고 폐기 확인서(PDF)가 있어야 한다.
 * 승인 관리자가 요청 관리자를 지정해 한 번에 넣는다: 처분 작업(완료), 원장 1행, 현재고 감소가 한 트랜잭션이다.
 * 운영자재는 로트와 선반을 따로 관리하지 않는 창고에서만 폐기한다. 그래서 처분 작업 줄(로트 × 선반마다 1행)은 만들지 않고 품목과 수량은 원장이 가진다.
 * 선반 재고를 켠 창고는 선반 재고도 함께 줄여야 하므로 그 기능이 생길 때까지 막는다 (WC-448 A와 같은 까닭).
 */
@Service
public class SupplyDisposalService {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** seenQty는 화면에서 본 장부 수량. 다르면 거절하므로 같은 요청이 두 번 와도 한 번만 줄어든다 */
    public record Disposal(int seenQty, int qty, String reason, Long requestedByAdminUserId) {}

    public record Disposed(String disposalNo, long supplyLedgerId, int leftQty) {}

    private final SupplyMapper mapper;
    private final SupplyStockService stocks;
    private final PayableRowMapper works;
    private final VendorReturnMapper numbers;
    private final SourcingFiles files;
    private final NamedLock names;
    private final StatusHistory statusHistory;
    private final Clock clock;

    public SupplyDisposalService(SupplyMapper mapper, SupplyStockService stocks, PayableRowMapper works, VendorReturnMapper numbers, SourcingFiles files, NamedLock names,
                                 StatusHistory statusHistory, Clock clock) {
        this.mapper = mapper;
        this.stocks = stocks;
        this.works = works;
        this.numbers = numbers;
        this.files = files;
        this.names = names;
        this.statusHistory = statusHistory;
        this.clock = clock;
    }

    @Transactional
    public Disposed dispose(long supplyStockId, Disposal f, byte[] evidencePdf) {
        var actor = ActorContext.current();
        if (actor.type() != ActorType.ADMIN) throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "운영자재 폐기는 관리자만 합니다.");
        Signers who = Signers.resolve(Long.parseLong(actor.id()), f.requestedByAdminUserId(), true, ErrorCode.STOCK_APPROVAL_REQUIRED, "운영자재 폐기");
        if (f.qty() < 1) throw SupplyItemService.invalid("폐기 수량은 1 이상입니다.");
        String reason = SupplyStockService.note(f.reason());
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        String prefix = "DP" + now.format(DateTimeFormatter.ofPattern("yyMMdd")) + "-";
        names.lock(List.of("disposal-no:" + prefix));   // 업체 반품 반출과 같은 번호를 쓴다
        SupplyStockRow s = mapper.lockStock(supplyStockId);
        if (s == null) throw SupplyItemService.notFound(supplyStockId);
        if (mapper.usesShelf(supplyStockId, supplyStockId)) throw new BusinessException(ErrorCode.SUPPLY_STATE_CONFLICT, "선반 재고를 쓰는 창고의 운영자재 폐기는 아직 할 수 없습니다.");
        if (s.normalQty != f.seenQty()) throw new BusinessException(ErrorCode.SUPPLY_STATE_CONFLICT, "그 사이 장부가 " + s.normalQty + "로 바뀌었습니다. 다시 보고 넣어 주세요.", Map.of("normalQty", s.normalQty));
        if (f.qty() > s.normalQty) throw new BusinessException(ErrorCode.SUPPLY_STATE_CONFLICT, "재고 " + s.normalQty + "개보다 많이 폐기할 수 없습니다.");

        DisposalWorkRow w = new DisposalWorkRow();
        w.disposalNo = prefix + number(numbers.maxDisposalNo(prefix), prefix);
        w.warehouseId = s.warehouseId;
        w.disposalTypeCd = "DISPOSAL";
        w.disposalStatusCd = "COMPLETED";
        w.disposalReasonCn = reason;
        w.requestedByAdminUserId = who.requester();
        w.approvedByAdminUserId = who.approver();
        w.approvedAt = w.carriedOutAt = w.startedAt = w.completedAt = now;
        w.evidenceJson = JSON.writeValueAsString(List.of(Map.of("kind", "DISPOSAL_CERTIFICATE", "path", files.putPdf("disposal-evidence", evidencePdf).path())));
        w.workPriorityCd = "NORMAL";
        w.rowVer = 0L;
        works.insertDisposalWork(w);
        statusHistory.record("SCM_DISPOSAL_WORK", w.disposalWorkId, "DISPOSAL_STATUS_CD", null, "COMPLETED", null, now);

        SupplyLedgerRow l = SupplyStockService.ledger(supplyStockId, "DISPOSAL", "DISPOSAL:" + w.disposalWorkId + ":" + supplyStockId, now.toLocalDate(), -f.qty());
        l.disposalWorkId = w.disposalWorkId;
        l.reasonNoteCn = reason;
        stocks.post(s, l, null, null);
        return new Disposed(w.disposalNo, l.supplyLedgerId, s.normalQty - f.qty());
    }

    private static String number(String max, String prefix) {
        int n = max == null ? 1 : Integer.parseInt(max.substring(prefix.length())) + 1;
        if (n > 9999) throw new BusinessException(ErrorCode.SUPPLY_STATE_CONFLICT, "오늘 쓸 수 있는 처분 번호가 없습니다.");
        return String.format("%04d", n);
    }
}
