package com.shop.courier.service;

import com.shop.common.persistence.NamedLock;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.persistence.RowVersions;
import com.shop.common.vendor.ExternalVendors;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.courier.domain.CourierRate;
import com.shop.courier.mapper.CourierBasisMapper;
import com.shop.delivery.DeliveryProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 택배사 운임표 (배송 DC-252 A, 확정설계_배송.md 13장). 등록한 사람이 아닌 관리자가 확인한 행만 쓴다.
 * 한 번이라도 쓴 단가는 고치지 못하고, 틀렸으면 "입력 정정" 행을 새로 넣는다. 같은 조건에서 기간과 무게가 함께 겹치는 두 행은 저장하지 않는다.
 */
@Service
public class CourierRateService {

    public record Input(String contractNo, String shipPickupTypeCd, String serviceTypeCd, String boxSizeCd, String remoteAreaCd, int minWeightGram, Integer maxWeightGram,
                        long baseFreightAmt, long surchargeFreightAmt, Long returnFreightAmt, boolean vatIncluded, LocalDate startDt, LocalDate endDt,
                        Long previousRateId, String reasonCd, String reasonDesc, String documentRef) {}
    public record Page(int page, int size, long totalCnt, List<CourierRate> items) {}
    /** 무게 구간 사이의 빈 곳. 이 무게의 박스는 운임이 비고 정산이 차이로 본다 */
    public record Gap(String shipPickupTypeCd, String serviceTypeCd, String boxSizeCd, String remoteAreaCd, int overGram, Integer upToGram) {}
    /** 운송장에 복사할 금액 */
    public record Applied(long courierRateId, long baseFreightAmt, long surchargeFreightAmt) {}

    private static final long MAX_AMT = 10_000_000;

    private final CourierBasisMapper mapper;
    private final NamedLock names;
    private final ExternalVendors vendors;
    private final DeliveryProperties props;
    private final Clock clock;

    public CourierRateService(CourierBasisMapper mapper, NamedLock names, ExternalVendors vendors, DeliveryProperties props, Clock clock) {
        this.mapper = mapper;
        this.names = names;
        this.vendors = vendors;
        this.props = props;
        this.clock = clock;
    }

    @Transactional
    public long create(Input in, long adminId) {
        CourierRate r = new CourierRate();
        r.externalVendorId = vendors.id(props.carrierVendorCd());
        fill(r, in);
        r.previousCourierRateId = in.previousRateId();
        r.rateChangeReasonCd = in.reasonCd();
        r.registeredByAdminUserId = adminId;
        lock(r.externalVendorId);
        previous(r);
        overlap(r);
        mapper.insertRate(r);
        return r.courierRateId;
    }

    /** 아직 쓰지 않은 행만. 고치면 확인이 풀려 다른 관리자가 다시 확인해야 한다 */
    @Transactional
    public void update(long id, Input in, long rowVersion, long adminId) {
        CourierRate r = locked(id, rowVersion);
        if (r.firstAppliedAt != null) throw conflict("이미 쓴 단가입니다. 틀렸으면 입력 정정으로 새 행을 넣어 주세요.");
        if (!Objects.equals(in.reasonCd(), r.rateChangeReasonCd) || !Objects.equals(in.previousRateId(), r.previousCourierRateId)) throw invalid("변경 사유의 종류와 이전 단가는 만들 때만 정합니다.");
        fill(r, in);
        r.registeredByAdminUserId = adminId;   // 마지막으로 값을 넣은 사람이 확인하지 못하게
        unverify(r);
        previous(r);
        overlap(r);
        write(r);
    }

    @Transactional
    public void verify(long id, long rowVersion, long adminId) {
        CourierRate r = locked(id, rowVersion);
        if (r.verifiedAt != null) throw conflict("이미 확인한 단가입니다.");
        other(r, adminId);
        overlap(r);
        verified(r, adminId);
        write(r);
    }

    /** 쓰고 있는 단가의 종료일을 앞당긴다. 등록한 사람이 아닌 관리자가 하고, 이 저장이 곧 다시 확인한 것이다 */
    @Transactional
    public void shorten(long id, LocalDate endDt, long rowVersion, long adminId) {
        CourierRate r = locked(id, rowVersion);
        if (r.verifiedAt == null) throw conflict("확인하지 않은 단가는 바로 고쳐 주세요.");
        other(r, adminId);
        LocalDate today = LocalDate.now(clock);
        if (endDt == null || endDt.isBefore(r.applyStartDt) || (r.applyEndDt != null && !endDt.isBefore(r.applyEndDt))) throw invalid("종료일은 지금보다 앞당기는 것만 됩니다.");
        if (r.firstAppliedAt != null && endDt.isBefore(today)) throw invalid("이미 쓴 단가는 오늘보다 앞으로 끝낼 수 없습니다.");
        r.applyEndDt = endDt;
        verified(r, adminId);
        write(r);
    }

    @Transactional
    public void delete(long id, long rowVersion) {
        CourierRate r = locked(id, rowVersion);
        if (r.firstAppliedAt != null || mapper.countRateReferences(id) > 0) throw conflict("쓴 적이 있거나 다른 단가가 가리키는 행은 지울 수 없습니다.");
        if (r.rateChangeReasonCd.equals("INPUT_CORRECTION")) throw conflict("입력 정정 행은 지우지 않고 고쳐 주세요.");
        RowVersions.requireUpdated(mapper.deleteRate(r), "DLV_COURIER_RATE", id);
    }

    @Transactional(readOnly = true)
    public Page list(String type, String box, String area, LocalDate dt, boolean unverifiedOnly, Integer page, Integer size) {
        int p = page == null ? 1 : Math.max(1, page), n = size == null ? 50 : Math.min(200, Math.max(1, size));
        return new Page(p, n, mapper.countRates(type, box, area, dt, unverifiedOnly), mapper.listRates(type, box, area, dt, unverifiedOnly, n, (long) (p - 1) * n));
    }

    /** 그날 쓸 수 있는 단가의 무게 빈 곳. 단가가 하나도 없는 조건은 나오지 않는다 */
    @Transactional(readOnly = true)
    public List<Gap> gaps(LocalDate dt) {
        Map<List<String>, List<CourierRate>> groups = new LinkedHashMap<>();
        for (CourierRate r : mapper.listRates(null, null, null, dt == null ? LocalDate.now(clock) : dt, false, 5000, 0))
            if (r.verifiedAt != null && r.correctedByCourierRateId == null) groups.computeIfAbsent(List.of(r.shipPickupTypeCd, r.deliveryServiceTypeCd, r.boxSizeCd, r.remoteAreaCd), k -> new ArrayList<>()).add(r);
        List<Gap> out = new ArrayList<>();
        groups.forEach((k, v) -> {
            v.sort((a, b) -> Integer.compare(a.minWeightGramVal, b.minWeightGramVal));
            Integer upTo = 0;
            for (CourierRate r : v) {
                if (upTo != null && r.minWeightGramVal > upTo) out.add(new Gap(k.get(0), k.get(1), k.get(2), k.get(3), upTo, r.minWeightGramVal));
                upTo = r.maxWeightGramVal;
            }
            if (upTo != null) out.add(new Gap(k.get(0), k.get(1), k.get(2), k.get(3), upTo, null));
        });
        return out;
    }

    /**
     * 박스에 맞는 단가를 골라 처음 쓴 때를 적는다. 맞는 행이 없으면 빈 값이고, 출고나 회수를 막지 않는다.
     *
     * @param weightGram 아직 재지 않았으면 null. 이때는 무게와 상관없이 하나로 정해질 때만 고른다
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Applied> apply(String type, String serviceTypeCd, String boxSizeCd, String remoteAreaCd, Integer weightGram, LocalDate dt) {
        long vendorId = vendors.id(props.carrierVendorCd());
        CourierRate seen = pick(mapper.findUsableRates(vendorId, type, serviceTypeCd, boxSizeCd, remoteAreaCd, dt, null), weightGram);
        if (seen == null) return Optional.empty();
        // 처음 쓰는 단가면 바로 쓰기 잠금을 건다. 여럿이 읽기 잠금을 건 채 처음 쓴 때를 적으려 하면 서로를 막는다
        CourierRate r = pick(mapper.findUsableRates(vendorId, type, serviceTypeCd, boxSizeCd, remoteAreaCd, dt, seen.firstAppliedAt == null ? "UPDATE" : "SHARE"), weightGram);
        if (r == null) return Optional.empty();
        if (r.firstAppliedAt == null) mapper.markRateApplied(r.courierRateId, LocalDateTime.now(clock));
        return Optional.of(new Applied(r.courierRateId, r.baseFreightAmt, r.surchargeFreightAmt));
    }

    private static CourierRate pick(List<CourierRate> usable, Integer weightGram) {
        return usable.stream().filter(x -> weightGram == null ? x.minWeightGramVal == 0 && x.maxWeightGramVal == null
                : weightGram > x.minWeightGramVal && (x.maxWeightGramVal == null || weightGram <= x.maxWeightGramVal)).findFirst().orElse(null);
    }

    // ---------------------------------------------------------------- 검사

    private void lock(long vendorId) {
        names.lock(List.of("COURIER_RATE:" + vendorId));
    }

    private CourierRate locked(long id, long rowVersion) {
        lock(vendors.id(props.carrierVendorCd()));
        CourierRate r = mapper.lockRate(id);
        if (r == null) throw new BusinessException(ErrorCode.COURIER_BASIS_NOT_FOUND, "운임표를 찾을 수 없습니다.");
        if (r.rowVer != rowVersion) throw new RowVersionConflictException("DLV_COURIER_RATE", id);
        return r;
    }

    private static void fill(CourierRate r, Input in) {
        need(text(in.contractNo(), 50), "계약 번호를 넣어 주세요.");
        need(Set.of("SHIP", "PICKUP").contains(Objects.toString(in.shipPickupTypeCd())) && Set.of("STANDARD", "GUARANTEED_ARRIVAL").contains(Objects.toString(in.serviceTypeCd()))
                && Set.of("SMALL", "MEDIUM", "LARGE", "EXTRA_LARGE").contains(Objects.toString(in.boxSizeCd()))
                && Set.of("NONE", "JEJU", "ISLAND_MOUNTAIN").contains(Objects.toString(in.remoteAreaCd())), "조건을 골라 주세요.");
        need(in.minWeightGram() >= 0 && (in.maxWeightGram() == null || in.maxWeightGram() > in.minWeightGram()), "무게 구간을 확인해 주세요.");
        need(amount(in.baseFreightAmt()) && amount(in.surchargeFreightAmt()) && (in.returnFreightAmt() == null || amount(in.returnFreightAmt())), "금액을 확인해 주세요.");
        need(!in.remoteAreaCd().equals("NONE") || in.surchargeFreightAmt() == 0, "일반 지역에는 할증이 없습니다.");
        need(in.shipPickupTypeCd().equals("SHIP") == (in.returnFreightAmt() != null), "반송 운임은 출고 단가에만 넣습니다.");
        need(in.startDt() != null && (in.endDt() == null || !in.endDt().isBefore(in.startDt())), "적용 기간을 확인해 주세요.");
        need(Set.of("INITIAL", "RENEWAL", "RATE_ADJUSTMENT", "INPUT_CORRECTION").contains(Objects.toString(in.reasonCd())), "변경 사유를 골라 주세요.");
        need(in.reasonDesc() == null || in.reasonDesc().length() <= 334, "변경 사유는 334자까지입니다.");
        need(!in.reasonCd().equals("INPUT_CORRECTION") || text(in.reasonDesc(), 334), "무엇을 잘못 넣었는지 적어 주세요.");
        need(in.documentRef() == null || in.documentRef().length() <= 200, "계약 문서 번호는 200자까지입니다.");
        r.courierContractNo = in.contractNo().strip();
        r.shipPickupTypeCd = in.shipPickupTypeCd();
        r.deliveryServiceTypeCd = in.serviceTypeCd();
        r.boxSizeCd = in.boxSizeCd();
        r.remoteAreaCd = in.remoteAreaCd();
        r.minWeightGramVal = in.minWeightGram();
        r.maxWeightGramVal = in.maxWeightGram();
        r.baseFreightAmt = in.baseFreightAmt();
        r.surchargeFreightAmt = in.surchargeFreightAmt();
        r.courierReturnFreightAmt = in.returnFreightAmt();
        r.vatIncludedYn = in.vatIncluded() ? "Y" : "N";
        r.applyStartDt = in.startDt();
        r.applyEndDt = in.endDt();
        r.rateChangeReasonCn = in.reasonDesc() == null || in.reasonDesc().isBlank() ? null : in.reasonDesc().strip();
        r.contractDocumentRefVal = in.documentRef() == null || in.documentRef().isBlank() ? null : in.documentRef().strip();
    }

    private void previous(CourierRate r) {
        if (r.rateChangeReasonCd.equals("INITIAL")) {
            need(r.previousCourierRateId == null, "처음 등록에는 이전 단가가 없습니다.");
            return;
        }
        need(r.previousCourierRateId != null, "이전 단가를 골라 주세요.");
        CourierRate p = mapper.lockRate(r.previousCourierRateId);
        need(p != null && p.externalVendorId == r.externalVendorId && p.shipPickupTypeCd.equals(r.shipPickupTypeCd) && p.deliveryServiceTypeCd.equals(r.deliveryServiceTypeCd)
                && p.boxSizeCd.equals(r.boxSizeCd) && p.remoteAreaCd.equals(r.remoteAreaCd), "이전 단가와 조건이 같아야 합니다.");
        if (!r.rateChangeReasonCd.equals("INPUT_CORRECTION")) return;
        need(p.minWeightGramVal == r.minWeightGramVal && Objects.equals(p.maxWeightGramVal, r.maxWeightGramVal) && p.applyStartDt.equals(r.applyStartDt)
                && Objects.equals(p.applyEndDt, r.applyEndDt), "입력 정정은 무게 구간과 기간이 이전 단가와 같아야 합니다.");
        if (p.firstAppliedAt == null) throw conflict("아직 쓰지 않은 단가는 바로 고쳐 주세요.");
        if (p.correctedByCourierRateId != null && !p.correctedByCourierRateId.equals(r.courierRateId)) throw conflict("이미 정정한 단가입니다. 정정한 행을 골라 주세요.");
    }

    private void overlap(CourierRate r) {
        if (mapper.countRateOverlap(r) > 0) throw conflict("같은 조건에서 기간과 무게가 겹치는 단가가 있습니다.");
    }

    private static void other(CourierRate r, long adminId) {
        if (r.registeredByAdminUserId == adminId) throw new BusinessException(ErrorCode.COURIER_BASIS_SELF_VERIFY, "값을 넣은 사람은 확인할 수 없습니다. 다른 관리자가 확인해 주세요.");
    }

    private void verified(CourierRate r, long adminId) {
        r.verifiedByAdminUserId = adminId;
        r.verifiedAt = LocalDateTime.now(clock);
        r.verifiedRowVer = r.rowVer + 1;   // 이 저장으로 올라갈 행 버전
    }

    private static void unverify(CourierRate r) {
        r.verifiedByAdminUserId = null;
        r.verifiedAt = null;
        r.verifiedRowVer = null;
    }

    private void write(CourierRate r) {
        RowVersions.requireUpdated(mapper.updateRate(r), "DLV_COURIER_RATE", r.courierRateId);
    }

    private static boolean amount(long v) { return v >= 0 && v <= MAX_AMT; }
    static boolean text(String v, int max) { return v != null && !v.isBlank() && v.strip().length() <= max; }
    static void need(boolean ok, String why) { if (!ok) throw invalid(why); }
    static BusinessException invalid(String why) { return new BusinessException(ErrorCode.COURIER_BASIS_INVALID, why); }
    static BusinessException conflict(String why) { return new BusinessException(ErrorCode.COURIER_BASIS_CONFLICT, why); }
}
