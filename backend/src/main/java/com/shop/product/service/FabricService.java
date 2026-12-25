package com.shop.product.service;

import com.shop.admin.web.AdminWorkLog;
import com.shop.common.code.CodeCache;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.domain.FabricRows.*;
import com.shop.product.mapper.FabricMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Pattern;

/**
 * 원단 마스터 (PC-401 A, PC-407 A, 원단 확정표 3장). 혼용률을 고치면 버전이 오르고 확인이 비며,
 * 그 원단을 시험한 기능성 표시는 같은 트랜잭션에서 내려간다. 상품의 소재 글은 상품에서 다시 확인할 때까지 그대로다.
 * 잠금은 원단 → 상품의 사이즈 → 상품 순서다.
 */
@Service
public class FabricService {

    static final String TABLE = "PRD_FABRIC", MENU = "PRD_MASTER";
    private static final Pattern CODE = Pattern.compile("[A-Z0-9-]{2,20}");
    private static final Set<String> STRUCTURES = Set.of("WOVEN", "KNIT", "LEATHER", "FUR", "FILLING", "OTHER"), STOPS = Set.of("PREPARING", "DISCONTINUED", "QUALITY_ISSUE", "REPLACED", "OTHER");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record FabricInput(Integer rowVersion, String code, String name, String structure, List<Compositions.Part> composition, Integer weight, String thickness, String stretch, String sheerness,
                              List<String> careSymbols, String description, Long responsibleAdminUserId, Long successorId) {}
    public record CompositionInput(Integer rowVersion, List<Compositions.Part> composition, String reason) {}
    public record StopInput(Integer rowVersion, String reason, String detail) {}
    public record Page(List<Map<String, Object>> items, int totalCnt, int page, int size) {}

    private final FabricMapper mapper;
    private final FunctionalClaimService claims;
    private final EvidenceFiles files;
    private final CodeCache codes;
    private final AdminWorkLog workLog;
    private final Clock clock;

    public FabricService(FabricMapper mapper, FunctionalClaimService claims, EvidenceFiles files, CodeCache codes, AdminWorkLog workLog, Clock clock) {
        this.mapper = mapper;
        this.claims = claims;
        this.files = files;
        this.codes = codes;
        this.workLog = workLog;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 조회

    @Transactional(readOnly = true)
    public Page search(String keyword, Boolean used, boolean unverified, Integer page, Integer size) {
        int p = page == null ? 1 : Math.max(1, page), n = size == null ? 50 : Math.clamp(size, 1, 100);
        String k = keyword == null || keyword.isBlank() ? null : keyword.strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_"), u = used == null ? null : used ? "Y" : "N";
        return new Page(mapper.search(k, u, unverified, Math.multiplyExact(p - 1, n), n).stream().map(FabricService::view).toList(), mapper.countSearch(k, u, unverified), p, n);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detail(long id) {
        Fabric f = mapper.find(id);
        if (f == null) throw none();
        Map<String, Object> x = view(f);
        x.put("weight", f.fabricWeightGramPerSquareMeterVal);
        x.put("thickness", f.thicknessCd);
        x.put("stretch", f.stretchCd);
        x.put("sheerness", f.sheernessCd);
        x.put("careSymbols", f.recommendedCareSymbolJson == null ? List.of() : JSON.readValue(f.recommendedCareSymbolJson, List.class));
        x.put("description", f.fabricDesc);
        x.put("responsibleAdminUserId", f.responsibleAdminUserId);
        x.put("stopReason", f.fabricStopReasonCd);
        x.put("stopDetail", f.fabricStopReasonCn);
        x.put("successorId", f.successorFabricId);
        x.put("successorCode", f.successorFabricCd);
        // 혼용률을 고치면 바로 내려갈 표시(이 원단을 시험한 것)와 다시 봐야 할 표시(이 원단을 쓰는 상품의 완제품 시험)
        List<Claim> posted = mapper.findPostedByFabric(id);
        x.put("claimsToStop", posted.stream().filter(c -> c.fabricId != null).map(FabricService::claim).toList());
        x.put("claimsToReview", posted.stream().filter(c -> c.fabricId == null).map(FabricService::claim).toList());
        x.put("styles", mapper.findStylesOf(id).stream().map(FabricService::ref).toList());
        return x;
    }

    /** 다시 볼 상품: 옛 버전을 확인한 채 남은 것 */
    @Transactional(readOnly = true)
    public Page outdated(Integer page, Integer size) {
        int p = page == null ? 1 : Math.max(1, page), n = size == null ? 50 : Math.clamp(size, 1, 100);
        return new Page(mapper.findOutdated(Math.multiplyExact(p - 1, n), n).stream().map(FabricService::ref).toList(), mapper.countOutdated(), p, n);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> options() {
        Map<String, Object> x = new LinkedHashMap<>();
        for (String g : List.of("FIBER", "FABRIC_STRUCTURE", "FABRIC_STOP_REASON", "FABRIC_PART", "FUNCTIONAL_CLAIM", "CARE_SYMBOL"))
            x.put(g, codes.values(g).values().stream().map(v -> Map.of("code", v.codeCd, "name", v.codeNm)).toList());
        x.put("admins", mapper.findAdmins());
        return x;
    }

    public byte[] evidence(long id) {
        Fabric f = mapper.find(id);
        if (f == null || f.compositionEvidenceFileUrl == null) throw none();
        return files.read(f.compositionEvidenceFileUrl);
    }

    private static Map<String, Object> view(Fabric f) {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("fabricId", f.fabricId);
        x.put("rowVersion", f.rowVer);
        x.put("code", f.fabricCd);
        x.put("name", f.fabricNm);
        x.put("structure", f.fabricStructureCd);
        x.put("composition", Compositions.read(f.compositionJson));
        x.put("version", f.compositionVer);
        x.put("changedAt", f.compositionChangedAt);
        x.put("changedByAdminUserId", f.compositionChangedByAdminUserId);
        x.put("changedByName", f.changedByNm);
        x.put("hasEvidence", f.compositionEvidenceFileUrl != null);
        x.put("verifiedAt", f.compositionVerifiedAt);
        x.put("verifiedByName", f.verifiedByNm);
        x.put("responsibleAdminName", f.responsibleNm);
        x.put("used", "Y".equals(f.useYn));
        x.put("outdatedStyleCnt", f.outdatedStyleCnt);
        return x;
    }

    private static Map<String, Object> claim(Claim c) {
        Map<String, Object> y = new LinkedHashMap<>();
        y.put("claimId", c.styleFunctionalClaimId);
        y.put("styleId", c.styleId);
        y.put("styleNo", c.styleNo);
        y.put("type", c.functionalClaimCd);
        y.put("text", c.claimTextCn);
        return y;
    }

    private static Map<String, Object> ref(StyleRef r) {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("styleId", r.styleId);
        x.put("styleNo", r.styleNo);
        x.put("styleName", r.styleNm);
        x.put("fabricId", r.fabricId);
        x.put("fabricCode", r.fabricCd);
        x.put("verifiedVersion", r.verifiedVer);
        x.put("currentVersion", r.currentVer);
        x.put("changedAt", r.changedAt);
        return x;
    }

    // ---------------------------------------------------------------- 바꾸기

    @Transactional
    public long create(FabricInput in, long adminUserId) {
        if (in.code() == null || !CODE.matcher(in.code()).matches()) throw bad("원단 코드는 영문 대문자, 숫자, -로 2~20자입니다.");
        if (mapper.countCode(in.code()) > 0) throw new BusinessException(ErrorCode.STYLE_STATE_CONFLICT, "이미 있는 원단 코드입니다.");
        Fabric f = new Fabric();
        f.fabricCd = in.code();
        fill(f, in);
        f.compositionJson = Compositions.write(in.composition(), codes.values("FIBER").keySet());
        f.compositionVer = 1;
        f.compositionChangedAt = f.useStatusChangedAt = now();
        f.compositionChangedByAdminUserId = adminUserId;
        f.useYn = "Y";
        mapper.insertFabric(f);
        log(adminUserId, f, "원단 등록", null, Map.of("혼용률", f.compositionJson));
        return f.fabricId;
    }

    /** 혼용률과 사용 여부는 여기서 바꾸지 않는다 */
    @Transactional
    public void update(long id, FabricInput in, long adminUserId) {
        Fabric f = lock(id, in.rowVersion());
        fill(f, in);
        save(f);
        log(adminUserId, f, "원단 고치기", null, Map.of());
    }

    /** 혼용률을 고친다. 앞의 혼용률과 성적서는 작업 로그에 남긴다 */
    @Transactional
    public void changeComposition(long id, CompositionInput in, long adminUserId) {
        String reason = text(in.reason(), 167, "고치는 까닭");
        Fabric f = lock(id, in.rowVersion());
        String next = Compositions.write(in.composition(), codes.values("FIBER").keySet());
        if (Compositions.same(f.compositionJson, next)) throw bad("혼용률이 지금과 같습니다.");
        Map<String, Object> more = new LinkedHashMap<>();
        more.put("앞 버전", f.compositionVer);
        more.put("앞 혼용률", f.compositionJson);
        more.put("앞 성적서", f.compositionEvidenceFileUrl);
        more.put("앞 확인 관리자", f.compositionVerifiedByAdminUserId);
        more.put("혼용률", next);
        f.compositionJson = next;
        f.compositionVer++;
        f.compositionChangedAt = now();
        f.compositionChangedByAdminUserId = adminUserId;
        f.compositionEvidenceFileUrl = null;   // 옛 성적서는 새 혼용률의 근거가 아니다
        unverify(f);
        save(f);
        more.put("내린 기능성 표시", claims.stopByFabricChange(id, adminUserId));
        log(adminUserId, f, "원단 혼용률 바꾸기", reason, more);
    }

    /** 성적서를 올리거나 바꾼다. 확인했던 것도 다시 봐야 한다 */
    @Transactional
    public void attachEvidence(long id, Integer rowVersion, String path, long adminUserId) {
        Fabric f = lock(id, rowVersion);
        Map<String, Object> more = new LinkedHashMap<>();
        more.put("앞 성적서", f.compositionEvidenceFileUrl);
        more.put("성적서", path);
        f.compositionEvidenceFileUrl = EvidenceFiles.require(EvidenceFiles.fabric(id), path);
        unverify(f);
        save(f);
        log(adminUserId, f, "원단 시험성적서 올리기", null, more);
    }

    /** 파일은 트랜잭션 밖에서 먼저 저장한다 */
    public String upload(long id, MultipartFile file) {
        if (mapper.find(id) == null) throw none();
        return files.save(EvidenceFiles.fabric(id), file);
    }

    /** 성적서와 혼용률이 맞는지 다른 관리자가 확인한다 */
    @Transactional
    public void verify(long id, Integer rowVersion, long adminUserId) {
        Fabric f = lock(id, rowVersion);
        if (f.compositionVerifiedAt != null) throw new BusinessException(ErrorCode.STYLE_STATE_CONFLICT, "이미 확인한 혼용률입니다.");
        if (f.compositionEvidenceFileUrl == null) throw new BusinessException(ErrorCode.STYLE_STATE_CONFLICT, "시험성적서를 먼저 올려 주세요.");
        if (f.compositionChangedByAdminUserId == adminUserId) throw new BusinessException(ErrorCode.STYLE_SELF_APPROVAL, "혼용률을 적은 사람은 확인할 수 없습니다.");
        f.compositionVerifiedByAdminUserId = adminUserId;
        f.compositionVerifiedAt = now();
        save(f);
        log(adminUserId, f, "원단 혼용률 확인", null, Map.of("버전", f.compositionVer));
    }

    @Transactional
    public void stop(long id, StopInput in, long adminUserId) {
        if (in.reason() == null || !STOPS.contains(in.reason())) throw bad("중지하는 까닭을 골라 주세요.");
        Fabric f = lock(id, in.rowVersion());
        if ("N".equals(f.useYn)) throw new BusinessException(ErrorCode.STYLE_STATE_CONFLICT, "이미 중지한 원단입니다.");
        f.fabricStopReasonCn = in.detail() == null || in.detail().isBlank() ? null : text(in.detail(), 167, "상세 까닭");
        if ("OTHER".equals(in.reason()) && f.fabricStopReasonCn == null) throw bad("기타는 까닭을 적어 주세요.");
        f.useYn = "N";
        f.fabricStopReasonCd = in.reason();
        f.useStatusChangedAt = now();
        save(f);
        log(adminUserId, f, "원단 사용 중지", f.fabricStopReasonCn, Map.of("사유", in.reason()));
    }

    @Transactional
    public void resume(long id, Integer rowVersion, long adminUserId) {
        Fabric f = lock(id, rowVersion);
        if ("Y".equals(f.useYn)) throw new BusinessException(ErrorCode.STYLE_STATE_CONFLICT, "사용 중인 원단입니다.");
        f.useYn = "Y";
        f.fabricStopReasonCd = f.fabricStopReasonCn = null;
        f.useStatusChangedAt = now();
        save(f);
        log(adminUserId, f, "원단 다시 사용", null, Map.of());
    }

    // ----------------------------------------------------------------

    private void fill(Fabric f, FabricInput in) {
        f.fabricNm = text(in.name(), 67, "원단 이름");
        if (in.structure() == null || !STRUCTURES.contains(in.structure())) throw bad("원단 조직을 골라 주세요.");
        f.fabricStructureCd = in.structure();
        if (in.weight() != null && (in.weight() < 1 || in.weight() > 5000)) throw bad("중량은 1부터 5,000g/㎡까지입니다.");
        f.fabricWeightGramPerSquareMeterVal = in.weight();
        f.thicknessCd = pick(in.thickness(), Set.of("THIN", "MEDIUM", "THICK"), "두께감");
        f.stretchCd = pick(in.stretch(), Set.of("NONE", "LOW", "HIGH"), "신축성");
        f.sheernessCd = pick(in.sheerness(), Set.of("NONE", "SLIGHT", "HIGH"), "비침");
        List<String> care = in.careSymbols() == null ? List.of() : in.careSymbols().stream().distinct().toList();
        if (!codes.values("CARE_SYMBOL").keySet().containsAll(care)) throw bad("없는 세탁 기호입니다.");
        f.recommendedCareSymbolJson = care.isEmpty() ? null : JSON.writeValueAsString(care);
        f.fabricDesc = in.description() == null || in.description().isBlank() ? null : text(in.description(), 334, "설명");
        if (in.responsibleAdminUserId() != null && mapper.findAdmins().stream().noneMatch(a -> ((Number) a.get("adminUserId")).longValue() == in.responsibleAdminUserId())) throw bad("담당자를 다시 골라 주세요.");
        f.responsibleAdminUserId = in.responsibleAdminUserId();
        if (in.successorId() != null && (in.successorId().equals(f.fabricId) || mapper.find(in.successorId()) == null)) throw bad("후속 원단을 다시 골라 주세요.");
        f.successorFabricId = in.successorId();
    }

    private static String pick(String v, Set<String> allowed, String what) {
        if (v == null || v.isBlank()) return null;
        if (!allowed.contains(v)) throw bad(what + " 값이 잘못됐습니다.");
        return v;
    }

    static String text(String v, int max, String what) {
        if (v == null || v.isBlank()) throw bad(what + "을(를) 적어 주세요.");
        String s = v.strip();
        if (s.length() > max) throw bad(what + "은(는) " + max + "자까지입니다.");
        return s;
    }

    private static void unverify(Fabric f) {
        f.compositionVerifiedByAdminUserId = null;
        f.compositionVerifiedAt = null;
    }

    private Fabric lock(long id, Integer rowVersion) {
        Fabric f = mapper.lock(id);
        if (f == null) throw none();
        if (rowVersion == null) throw bad("행 버전이 필요합니다.");
        if (!f.rowVer.equals(rowVersion)) throw new RowVersionConflictException(TABLE, id);
        return f;
    }

    private void save(Fabric f) {
        RowVersions.requireUpdated(mapper.updateFabric(f), TABLE, f.fabricId);
    }

    private void log(long adminUserId, Fabric f, String work, String reason, Map<String, Object> more) {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("원단", f.fabricCd);
        x.putAll(more);
        workLog.together(adminUserId, MENU, TABLE, f.fabricId, work, reason, x);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private static BusinessException none() {
        return new BusinessException(ErrorCode.STYLE_NOT_FOUND, "원단이 없습니다.");
    }

    static BusinessException bad(String message) {
        return new BusinessException(ErrorCode.STYLE_INPUT_INVALID, message);
    }
}
