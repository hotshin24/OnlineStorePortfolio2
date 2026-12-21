package com.shop.member.service;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.persistence.IdRow;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.MemberPolicy;
import com.shop.member.domain.DeliveryAddressRow;
import com.shop.member.mapper.DeliveryAddressMapper;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * 회원 배송지 주소록 (회원결정 21, C-47, C-57~C-64, 1차는 C-311 A, 구현 IM-955 A~IM-957 A).
 * 쓰기는 모두 회원 상세 행을 먼저 잠근다: 개수 한도(C-64)와 기본 배송지(회원 상세 DEFAULT_DELIVERY_ADDRESS_ID, C-47)가 같은 회원 안에서 줄을 선다.
 * 주문 생성은 회원 행 → 회원 상세 행 → 배송지 순으로 잡아(OC-268 A의 회원 행이 먼저) 이 API와 교착하지 않는다.
 * 첫 배송지는 자동으로 기본이 되고(C-47), 기본을 지우면 남은 것 중 최근 사용이 가장 늦은 것을 먼저 기본으로 바꾼 뒤 지운다(C-58 A).
 */
@Service
public class MemberAddressService {

    private final DeliveryAddressMapper mapper;
    private final FieldCipher cipher;
    private final Hasher hasher;
    private final MemberPolicy policy;
    private final MemberLockSupport memberLocks;

    public MemberAddressService(DeliveryAddressMapper mapper, FieldCipher cipher, Hasher hasher, MemberPolicy policy, MemberLockSupport memberLocks) {
        this.memberLocks = memberLocks;
        this.mapper = mapper;
        this.cipher = cipher;
        this.hasher = hasher;
        this.policy = policy;
    }

    /** 배송지 칸 (체크아웃 배송지 칸과 같은 규칙, 주문 OrderCreateRequest.Address와 같음) */
    public record Input(
            @Size(max = 20) String aliasNm,
            @NotBlank @Size(max = 50) String recipientNm,
            @NotBlank @Pattern(regexp = "[0-9-]{9,20}") String recipientPhone,
            @NotBlank @Pattern(regexp = "[0-9]{5}") String postalCode,
            @NotBlank @Size(max = 100) String roadAddr,
            @Size(max = 100) String lotNumberAddr,
            @NotBlank @Size(max = 200) String detailAddress,
            @NotBlank @Pattern(regexp = "[0-9]{10}") String legalDongCd,
            @NotBlank @Pattern(regexp = "DOOR|SECURITY_OFFICE|PARCEL_LOCKER|IN_PERSON|OTHER") String deliveryPlaceCd,
            @Pattern(regexp = "PASSWORD|CALL_SECURITY|FREE_ACCESS|OTHER") String entranceAccessMethodCd,
            @Size(max = 100) String entranceAccess,
            @Size(max = 300) String deliveryRequest,
            Boolean makeDefault) {
    }

    /** 목록 한 줄: 휴대폰은 가림, 상세 주소는 본인 화면이라 그대로 (주문 상세와 같음) */
    public record Item(long deliveryAddressId, String aliasNm, boolean defaultYn, String recipientNm, String maskedPhone,
                       String postalCode, String roadAddr, String detailAddress, String deliveryPlaceCd,
                       String entranceAccessMethodCd, LocalDateTime lastUsedAt) {
    }

    public record Book(int maxCount, Long defaultAddressId, List<Item> items) {
    }

    /** 수정 창·주문서 채우기용 원문 (본인만, 한 건씩) */
    public record Detail(long deliveryAddressId, String aliasNm, boolean defaultYn, String recipientNm, String recipientPhone,
                         String postalCode, String roadAddr, String lotNumberAddr, String detailAddress, String legalDongCd,
                         String deliveryPlaceCd, String entranceAccessMethodCd, String entranceAccess, String deliveryRequest) {
    }

    @Transactional(readOnly = true)
    public Book list(long memberId) {
        Long def = mapper.findDefaultId(memberId);
        List<Item> items = mapper.findByMember(memberId).stream().map(r -> new Item(r.deliveryAddressId, r.addressAliasNm,
                Objects.equals(r.deliveryAddressId, def), r.recipientNm,
                MemberQueryService.maskPhone(cipher.decryptToString(r.recipientMobilePhoneNumberEnc)), r.postalCodeVal, r.roadAddr,
                dec(r.detailAddressEnc), r.deliveryPlaceCd, r.entranceAccessMethodCd, r.lastUsedAt)).toList();
        return new Book(policy.deliveryAddressMaxCount(), def, items);
    }

    @Transactional(readOnly = true)
    public Detail get(long memberId, long id) {
        DeliveryAddressRow r = mapper.findOne(memberId, id);
        if (r == null) throw notFound();
        return new Detail(r.deliveryAddressId, r.addressAliasNm, Objects.equals(r.deliveryAddressId, mapper.findDefaultId(memberId)),
                r.recipientNm, cipher.decryptToString(r.recipientMobilePhoneNumberEnc), r.postalCodeVal, r.roadAddr, r.lotNumberAddr,
                dec(r.detailAddressEnc), r.legalDongCd, r.deliveryPlaceCd, r.entranceAccessMethodCd, dec(r.entranceAccessEnc), dec(r.deliveryRequestEnc));
    }

    @Transactional
    public long create(long memberId, Input in) {
        return ActorContext.callAs(Actor.member(memberId), () -> {
            // 회원 행 → 회원 상세 순서: 주문 생성(회원 행 배타 → 저장 배송지 사용 때 회원 상세)과 같게. 배송지 INSERT의 회원 FK 확인이 회원 행을 잡으므로
            // 회원 상세를 먼저 잡으면 같은 회원의 주문 생성과 교착한다 (구현 IM-972 A)
            memberLocks.lockShared(memberId);
            long def = lockDetail(memberId);
            if (mapper.countByMember(memberId) >= policy.deliveryAddressMaxCount())
                throw new BusinessException(ErrorCode.DELIVERY_ADDRESS_LIMIT_EXCEEDED,
                        "배송지는 " + policy.deliveryAddressMaxCount() + "개까지 저장할 수 있습니다.");
            DeliveryAddressRow r = fill(new DeliveryAddressRow(), memberId, in);
            mapper.insert(r);
            if (def == 0 || Boolean.TRUE.equals(in.makeDefault())) mapper.setDefault(new IdRow(memberId), memberId, r.deliveryAddressId);
            return r.deliveryAddressId;
        });
    }

    @Transactional
    public void update(long memberId, long id, Input in) {
        ActorContext.runAs(Actor.member(memberId), () -> {
            lockDetail(memberId);
            DeliveryAddressRow r = fill(new DeliveryAddressRow(), memberId, in);
            r.deliveryAddressId = id;
            if (mapper.update(r) == 0) throw notFound();
            if (Boolean.TRUE.equals(in.makeDefault())) mapper.setDefault(new IdRow(memberId), memberId, id);
        });
    }

    @Transactional
    public void delete(long memberId, long id) {
        ActorContext.runAs(Actor.member(memberId), () -> {
            long def = lockDetail(memberId);
            if (mapper.findOne(memberId, id) == null) throw notFound();
            if (def == id) mapper.setDefault(new IdRow(memberId), memberId, mapper.findNextDefault(memberId, id));
            mapper.delete(memberId, id);
        });
    }

    @Transactional
    public void makeDefault(long memberId, long id) {
        ActorContext.runAs(Actor.member(memberId), () -> {
            lockDetail(memberId);
            if (mapper.findOne(memberId, id) == null) throw notFound();
            mapper.setDefault(new IdRow(memberId), memberId, id);
        });
    }

    // ---------------------------------------------------------------- 주문 생성에서 (구현 IM-956 A)

    /**
     * 주문 생성 트랜잭션(회원 행을 이미 잠금)에서 부른다. 고른 배송지면 최근 사용 일시를 고치고(C-57 A),
     * 주소록에 저장을 켰으면 새 배송지로 더한다(한도에 닿았으면 주문은 그대로 두고 저장만 건너뜀). 다른 회원의 배송지 ID는 무시한다.
     * @return 새로 저장한 배송지 ID, 없으면 null
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Long useForOrder(long memberId, Long chosenId, boolean save, Input in, LocalDateTime at) {
        long def = lockDetail(memberId);
        if (chosenId != null) mapper.touch(new IdRow(chosenId), memberId, chosenId, at);
        if (!save || chosenId != null) return null;
        if (mapper.countByMember(memberId) >= policy.deliveryAddressMaxCount()) return null;
        DeliveryAddressRow r = fill(new DeliveryAddressRow(), memberId, in);
        r.lastUsedAt = at;
        mapper.insert(r);
        if (def == 0 || Boolean.TRUE.equals(in.makeDefault())) mapper.setDefault(new IdRow(memberId), memberId, r.deliveryAddressId);
        return r.deliveryAddressId;
    }

    /** 탈퇴 확정: 회원 상세 행을 지운 뒤 부른다 (28-4, C-189 B) */
    @Transactional(propagation = Propagation.MANDATORY)
    public int deleteAllForWithdrawal(long memberId) {
        return mapper.deleteAll(memberId);
    }

    // ----------------------------------------------------------------

    private long lockDetail(long memberId) {
        Long def = mapper.lockDetail(memberId);
        if (def == null) throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "배송지를 저장할 수 없는 회원 상태입니다.");
        return def;
    }

    private DeliveryAddressRow fill(DeliveryAddressRow r, long memberId, Input in) {
        String ver = hasher.currentVersion();
        String phone = Normalize.phone(in.recipientPhone());
        r.memberId = memberId;
        r.addressAliasNm = blankToNull(in.aliasNm());
        r.recipientNm = Normalize.name(in.recipientNm());
        r.recipientMobilePhoneNumberEnc = enc(phone, 20);
        r.recipientMobilePhoneNumberHash = hasher.hmac(ver, phone);
        r.hashKeyVer = ver;
        r.postalCodeVal = in.postalCode();
        r.roadAddr = in.roadAddr().strip();
        r.lotNumberAddr = blankToNull(in.lotNumberAddr());
        r.detailAddressEnc = enc(in.detailAddress().strip(), 200);
        r.legalDongCd = in.legalDongCd();
        r.deliveryPlaceCd = in.deliveryPlaceCd();
        String request = blankToNull(in.deliveryRequest());
        if ("OTHER".equals(in.deliveryPlaceCd()) && request == null)
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "수령 장소가 기타이면 배송 요청 사항을 적어 주세요.");
        r.deliveryRequestEnc = request == null ? null : enc(request, 300);
        String method = blankToNull(in.entranceAccessMethodCd());
        String entrance = blankToNull(in.entranceAccess());
        boolean secret = "PASSWORD".equals(method) || "OTHER".equals(method);
        if (secret != (entrance != null))
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "공동현관 출입 정보는 출입 방법이 비밀번호·기타일 때만, 그때는 꼭 적습니다.");
        r.entranceAccessMethodCd = method;
        r.entranceAccessEnc = entrance == null ? null : enc(entrance, 100);
        return r;
    }

    private byte[] enc(String plain, int maxBytes) {
        if (plain.getBytes(StandardCharsets.UTF_8).length > maxBytes)
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "입력이 너무 깁니다.");
        return cipher.encrypt(plain);
    }

    private String dec(byte[] b) {
        return b == null ? null : cipher.decryptToString(b);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.DELIVERY_ADDRESS_NOT_FOUND, "배송지를 찾을 수 없습니다.");
    }
}
