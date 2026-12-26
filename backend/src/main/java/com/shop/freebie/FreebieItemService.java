package com.shop.freebie;

import com.shop.common.history.DataChangeLog;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.freebie.FreebieRows.Item;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** V87, WC-104·WC-123·WC-274: 준비 중 등록, KC 확인 뒤 사용 시작. */
@Service
public class FreebieItemService {
    public record NewItem(String freebieItemNm, String barcodeVal, String displayNm, String displayDesc, String imageUrl,
                          Long freebieValueAmt, String kcCertificationTargetCd, String kcCertificationNo) {}
    public record Stopped(Item item, List<Long> activePolicyIds) {}
    private final FreebieMapper mapper;
    private final NamedLock names;
    private final DataChangeLog changes;
    private final Clock clock;
    public FreebieItemService(FreebieMapper mapper, NamedLock names, DataChangeLog changes, Clock clock) {
        this.mapper = mapper; this.names = names; this.changes = changes; this.clock = clock;
    }
    @Transactional public Item register(NewItem f, long adminId) {
        Item r = new Item();
        r.freebieItemNm = text(f.freebieItemNm(), 34, true);
        r.displayNm = text(f.displayNm(), 34, true);
        r.displayDesc = text(f.displayDesc(), 167, false);
        r.imageUrl = text(f.imageUrl(), 500, false);
        r.barcodeVal = text(f.barcodeVal(), 20, false);
        if (f.freebieValueAmt() == null || f.freebieValueAmt() < 0 || f.freebieValueAmt() > 999_999_999_999_999L) throw invalid("사은품 가액을 확인하세요.");
        r.freebieValueAmt = f.freebieValueAmt();
        r.kcCertificationTargetCd = f.kcCertificationTargetCd() == null ? "UNVERIFIED" : f.kcCertificationTargetCd();
        if (!Set.of("UNVERIFIED", "TARGET", "NOT_TARGET").contains(r.kcCertificationTargetCd)) throw invalid("KC 대상 판단을 확인하세요.");
        r.kcCertificationNo = text(f.kcCertificationNo(), 30, false);
        if (!"UNVERIFIED".equals(r.kcCertificationTargetCd)) { r.kcTargetVerifiedByAdminUserId = adminId; r.kcTargetVerifiedAt = now(); }
        r.useYn = "N"; r.itemStopReasonCd = "PREPARING"; r.useStatusChangedAt = now();
        names.lock(List.of("FREEBIE_ITEM_CD"));
        String max = mapper.maxItemCd();
        int n = max == null ? 1 : Integer.parseInt(max.substring(2)) + 1;
        if (n > 9999) throw invalid("사은품 코드를 모두 썼습니다.");
        r.freebieItemCd = "FG%04d".formatted(n);
        mapper.insertItem(r);
        return mapper.findItem(r.freebieItemId);
    }
    @Transactional public Item start(long id, long rowVer) {
        Item r = lock(id, rowVer);
        if ("UNVERIFIED".equals(r.kcCertificationTargetCd) || "TARGET".equals(r.kcCertificationTargetCd) && (r.kcCertificationNo == null || r.kcCertificationNo.isBlank()))
            throw invalid("KC 대상 확인과 대상 품목의 인증번호가 필요합니다.");
        change(r, "Y", null, null);
        return mapper.findItem(id);
    }
    @Transactional public Stopped stop(long id, long rowVer, String reasonCd, String reason) {
        Item r = lock(id, rowVer);
        if (reasonCd == null || !Set.of("OPERATION_ENDED", "REPLACED", "OTHER").contains(reasonCd)) throw invalid("중지 사유를 확인하세요.");
        String note = text(reason, 334, "OTHER".equals(reasonCd));
        change(r, "N", reasonCd, note);
        return new Stopped(mapper.findItem(id), mapper.activePolicies(id, now()));
    }
    @Transactional(readOnly = true) public List<Item> list() { return mapper.findItems(); }
    @Transactional(readOnly = true) public Item item(long id) { Item r = mapper.findItem(id); if (r == null) throw invalid("사은품 품목이 없습니다."); return r; }
    private Item lock(long id, long version) {
        Item r = mapper.lockItem(id);
        if (r == null) throw invalid("사은품 품목이 없습니다.");
        if (r.rowVer != version) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다시 불러온 뒤 저장하세요.");
        return r;
    }
    private void change(Item r, String use, String reason, String note) {
        if (use.equals(r.useYn)) throw invalid("이미 같은 사용 상태입니다.");
        String old = r.useYn;
        var changed = new java.util.LinkedHashMap<String, Object[]>();
        changed.put("USE_YN", new Object[]{old, use});
        if (!java.util.Objects.equals(r.itemStopReasonCd, reason)) changed.put("ITEM_STOP_REASON_CD", new Object[]{r.itemStopReasonCd, reason});
        if (!java.util.Objects.equals(r.itemStopReasonCn, note)) changed.put("ITEM_STOP_REASON_CN", new Object[]{r.itemStopReasonCn, note});
        r.useYn = use; r.itemStopReasonCd = reason; r.itemStopReasonCn = note; r.useStatusChangedAt = now();
        if (mapper.updateItem(r) != 1) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다시 불러온 뒤 저장하세요.");
        changes.record("SCM_FREEBIE_ITEM", r.freebieItemId, changed, "SCREEN", null, note, now());
    }
    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
    static String text(String s, int max, boolean required) {
        String v = s == null || s.isBlank() ? null : s.strip();
        if (required && v == null || v != null && v.codePointCount(0, v.length()) > max) throw invalid("문자열 길이를 확인하세요: 최대 " + max + "자");
        return v;
    }
    static BusinessException invalid(String message) { return new BusinessException(ErrorCode.INVALID_REQUEST, message); }
}
