package com.shop.courier.service;

import com.shop.common.persistence.NamedLock;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.courier.domain.RemoteArea;
import com.shop.courier.mapper.CourierBasisMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 도서산간 우편번호 기준표 (배송 DC-253 B~DC-256 A, 확정설계_배송.md 14장). 근거가 택배사 계약이나 고지이고 다른 관리자가 확인한 행만 실제 업무에 쓴다.
 * 쓰기 시작한 행은 종료일만 앞당기고 새 값은 새 행으로 넣는다.
 */
@Service
public class RemoteAreaService {

    public record Input(String postalCode, String legalDongCd, String remoteAreaCd, String regionNm, LocalDate startDt, LocalDate endDt, Boolean deliveryAvailable, Boolean pickupAvailable,
                        String unavailableReasonCd, Integer deliveryAdditionalDays, Integer pickupAdditionalDays, Boolean guaranteedArrivalAvailable,
                        String basisSourceCd, String basisDocumentRef, String basisDesc, LocalDate basisVerifiedDt) {}
    public record Page(int page, int size, long totalCnt, List<RemoteArea> items) {}

    private final CourierBasisMapper mapper;
    private final NamedLock names;
    private final Clock clock;

    public RemoteAreaService(CourierBasisMapper mapper, NamedLock names, Clock clock) {
        this.mapper = mapper;
        this.names = names;
        this.clock = clock;
    }

    @Transactional
    public long create(Input in, long adminId) {
        RemoteArea a = new RemoteArea();
        CourierRateService.need(in.postalCode() != null && in.postalCode().matches("[0-9]{5}") && (in.legalDongCd() == null || in.legalDongCd().matches("[0-9]{10}")),
                "우편번호 5자리와 법정동 코드 10자리를 확인해 주세요.");
        a.postalCodeVal = in.postalCode();
        a.legalDongCd = in.legalDongCd();
        fill(a, in);
        a.registeredByAdminUserId = adminId;
        lock(a.postalCodeVal);
        overlap(a);
        mapper.insertArea(a);
        return a.remoteAreaPostcodeId;
    }

    /** 확인 전이거나 아직 시작하지 않은 행만. 고치면 확인이 풀린다 */
    @Transactional
    public void update(long id, Input in, long rowVersion, long adminId) {
        RemoteArea a = locked(id, rowVersion);
        if (inUse(a)) throw CourierRateService.conflict("쓰고 있는 기준입니다. 종료일을 앞당기고 새 행을 넣어 주세요.");
        CourierRateService.need(Objects.equals(in.postalCode(), a.postalCodeVal) && Objects.equals(in.legalDongCd(), a.legalDongCd), "우편번호와 법정동은 바꿀 수 없습니다.");
        fill(a, in);
        a.registeredByAdminUserId = adminId;
        a.verifiedByAdminUserId = null;
        a.verifiedAt = null;
        a.verifiedRowVer = null;
        overlap(a);
        write(a);
    }

    @Transactional
    public void verify(long id, long rowVersion, long adminId) {
        RemoteArea a = locked(id, rowVersion);
        if (a.verifiedAt != null) throw CourierRateService.conflict("이미 확인한 기준입니다.");
        if (a.basisSourceCd.equals("UNVERIFIED")) throw CourierRateService.conflict("택배사에 물어 조건과 근거를 채운 뒤 확인해 주세요.");
        other(a, adminId);
        verified(a, adminId);
        write(a);
    }

    @Transactional
    public void shorten(long id, LocalDate endDt, long rowVersion, long adminId) {
        RemoteArea a = locked(id, rowVersion);
        if (a.verifiedAt == null) throw CourierRateService.conflict("확인하지 않은 기준은 바로 고쳐 주세요.");
        other(a, adminId);
        if (endDt == null || endDt.isBefore(a.applyStartDt) || (a.applyEndDt != null && !endDt.isBefore(a.applyEndDt)) || (inUse(a) && endDt.isBefore(LocalDate.now(clock))))
            throw CourierRateService.invalid("종료일은 오늘부터, 지금보다 앞당기는 것만 됩니다.");
        a.applyEndDt = endDt;
        verified(a, adminId);
        write(a);
    }

    @Transactional
    public void delete(long id, long rowVersion) {
        RemoteArea a = locked(id, rowVersion);
        if (inUse(a) || mapper.countAreaReferences(id) > 0) throw CourierRateService.conflict("쓴 적이 있는 기준은 지울 수 없습니다.");
        RowVersions.requireUpdated(mapper.deleteArea(a), "DLV_REMOTE_AREA_POSTCODE", id);
    }

    @Transactional(readOnly = true)
    public Page list(String postalCode, String area, String source, LocalDate dt, boolean unverifiedOnly, Integer page, Integer size) {
        int p = page == null ? 1 : Math.max(1, page), n = size == null ? 50 : Math.min(200, Math.max(1, size));
        return new Page(p, n, mapper.countAreas(postalCode, area, source, dt, unverifiedOnly), mapper.listAreas(postalCode, area, source, dt, unverifiedOnly, n, (long) (p - 1) * n));
    }

    private static void fill(RemoteArea a, Input in) {
        CourierRateService.need(CourierRateService.text(in.regionNm(), 100), "지역 이름을 넣어 주세요.");
        CourierRateService.need(in.startDt() != null && (in.endDt() == null || !in.endDt().isBefore(in.startDt())), "적용 기간을 확인해 주세요.");
        CourierRateService.need(Set.of("COURIER_CONTRACT", "COURIER_NOTICE", "ASSUMPTION", "UNVERIFIED").contains(Objects.toString(in.basisSourceCd())) && in.basisVerifiedDt() != null, "근거의 출처와 확인한 날을 넣어 주세요.");
        CourierRateService.need((in.basisDocumentRef() == null || in.basisDocumentRef().length() <= 200) && (in.basisDesc() == null || in.basisDesc().length() <= 67), "근거 설명이 너무 깁니다.");
        CourierRateService.need(!in.basisSourceCd().startsWith("COURIER_") || CourierRateService.text(in.basisDocumentRef(), 200), "택배사 문서 번호를 넣어 주세요.");
        a.regionNm = in.regionNm().strip();
        a.applyStartDt = in.startDt();
        a.applyEndDt = in.endDt();
        a.basisSourceCd = in.basisSourceCd();
        a.basisDocumentRefVal = blank(in.basisDocumentRef());
        a.basisDesc = blank(in.basisDesc());
        a.basisVerifiedDt = in.basisVerifiedDt();
        if (in.basisSourceCd().equals("UNVERIFIED")) {
            CourierRateService.need(in.remoteAreaCd() == null && in.deliveryAvailable() == null && in.pickupAvailable() == null && in.unavailableReasonCd() == null
                    && in.deliveryAdditionalDays() == null && in.pickupAdditionalDays() == null && in.guaranteedArrivalAvailable() == null, "확인 필요 지역은 조건을 모두 비워 주세요.");
            a.remoteAreaCd = null;
            a.deliveryAvailableYn = null;
            a.pickupAvailableYn = null;
            a.unavailableReasonCd = null;
            a.deliveryAdditionalDayCnt = null;
            a.pickupAdditionalDayCnt = null;
            a.guaranteedArrivalAvailableYn = null;
            return;
        }
        CourierRateService.need(Set.of("NONE", "JEJU", "ISLAND_MOUNTAIN").contains(Objects.toString(in.remoteAreaCd())) && in.deliveryAvailable() != null && in.pickupAvailable() != null
                && in.guaranteedArrivalAvailable() != null && days(in.deliveryAdditionalDays()) && days(in.pickupAdditionalDays()), "지역 구분, 배송·회수 가능 여부, 추가 일수(0~30일)를 모두 넣어 주세요.");
        CourierRateService.need(!in.remoteAreaCd().equals("NONE") || a.legalDongCd != null, "우편번호 전체가 일반 지역이면 행을 넣지 않습니다. 일반 지역은 법정동을 적은 예외에만 씁니다.");
        CourierRateService.need((in.deliveryAvailable() && in.pickupAvailable()) == (in.unavailableReasonCd() == null)
                && (in.unavailableReasonCd() == null || Set.of("FERRY_ONLY", "COURIER_NOT_SERVED", "PICKUP_NOT_OFFERED", "OTHER").contains(in.unavailableReasonCd())), "할 수 없는 까닭을 골라 주세요.");
        CourierRateService.need((in.deliveryAvailable() || in.deliveryAdditionalDays() == 0) && (in.pickupAvailable() || in.pickupAdditionalDays() == 0), "할 수 없는 배송이나 회수에는 추가 일수를 넣지 않습니다.");
        CourierRateService.need(!in.guaranteedArrivalAvailable() || in.deliveryAvailable(), "배송할 수 없는 지역에는 도착 보장이 없습니다.");
        a.remoteAreaCd = in.remoteAreaCd();
        a.deliveryAvailableYn = yn(in.deliveryAvailable());
        a.pickupAvailableYn = yn(in.pickupAvailable());
        a.unavailableReasonCd = in.unavailableReasonCd();
        a.deliveryAdditionalDayCnt = in.deliveryAdditionalDays();
        a.pickupAdditionalDayCnt = in.pickupAdditionalDays();
        a.guaranteedArrivalAvailableYn = yn(in.guaranteedArrivalAvailable());
    }

    private boolean inUse(RemoteArea a) {
        return a.verifiedAt != null && !a.applyStartDt.isAfter(LocalDate.now(clock));
    }

    private void lock(String postalCode) {
        names.lock(List.of("REMOTE_AREA:" + postalCode));
    }

    private RemoteArea locked(long id, long rowVersion) {
        RemoteArea a = mapper.lockArea(id);
        if (a == null) throw new BusinessException(ErrorCode.COURIER_BASIS_NOT_FOUND, "도서산간 기준을 찾을 수 없습니다.");
        if (a.rowVer != rowVersion) throw new RowVersionConflictException("DLV_REMOTE_AREA_POSTCODE", id);
        lock(a.postalCodeVal);
        return a;
    }

    private void overlap(RemoteArea a) {
        if (mapper.countAreaOverlap(a) > 0) throw CourierRateService.conflict("같은 우편번호와 법정동에 기간이 겹치는 기준이 있습니다.");
    }

    private static void other(RemoteArea a, long adminId) {
        if (a.registeredByAdminUserId == adminId) throw new BusinessException(ErrorCode.COURIER_BASIS_SELF_VERIFY, "값을 넣은 사람은 확인할 수 없습니다. 다른 관리자가 확인해 주세요.");
    }

    private void verified(RemoteArea a, long adminId) {
        a.verifiedByAdminUserId = adminId;
        a.verifiedAt = LocalDateTime.now(clock);
        a.verifiedRowVer = a.rowVer + 1;
    }

    private void write(RemoteArea a) {
        RowVersions.requireUpdated(mapper.updateArea(a), "DLV_REMOTE_AREA_POSTCODE", a.remoteAreaPostcodeId);
    }

    private static boolean days(Integer v) { return v != null && v >= 0 && v <= 30; }
    private static String yn(boolean v) { return v ? "Y" : "N"; }
    private static String blank(String v) { return v == null || v.isBlank() ? null : v.strip(); }
}
