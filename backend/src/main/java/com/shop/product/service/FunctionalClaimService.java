package com.shop.product.service;

import com.shop.admin.web.AdminWorkLog;
import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.FabricRows.*;
import com.shop.product.mapper.FabricMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Pattern;

/**
 * 기능성 표시와 시험성적서 (PC-401 A, 원단 확정표 5장): 작성 → 검수 대기 → 게시 → 중지.
 * 적은 사람이 아닌 관리자가 승인해야 보인다. 게시한 줄은 고치거나 지우지 않고, 새 줄을 승인하는 순간 같은 기능의 앞 줄이 내려간다.
 * 잠금은 원단 → 상품의 사이즈 → 상품 → 기능성 표시 순서다.
 */
@Service
public class FunctionalClaimService {

    static final String TABLE = "PRD_STYLE_FUNCTIONAL_CLAIM", COLUMN = "FUNCTIONAL_CLAIM_STATUS_CD", MENU = "PRD_STYLE";
    static final String DRAFT = "DRAFT", IN_REVIEW = "IN_REVIEW", POSTED = "POSTED", STOPPED = "STOPPED";
    private static final Set<String> TYPES = Set.of("WATERPROOF", "WATER_REPELLENT", "WINDPROOF", "COOLING", "HEAT_RETENTION", "MOISTURE_WICKING", "UV_PROTECTION", "ANTIBACTERIAL", "OTHER"),
            MANUAL_STOPS = Set.of("EVIDENCE_INSUFFICIENT", "TEXT_ERROR");
    /** 상품 설명에서 찾는 기능의 말. 찾은 것은 알려 주기만 하고 막지 않는다: "방수 천 느낌"처럼 주장이 아닌 글도 있다 (구현 상수) */
    private static final Map<String, Pattern> WORDS = new LinkedHashMap<>();
    static {
        WORDS.put("WATERPROOF", Pattern.compile("방수|waterproof", Pattern.CASE_INSENSITIVE));
        WORDS.put("WATER_REPELLENT", Pattern.compile("발수|water[- ]?repellent", Pattern.CASE_INSENSITIVE));
        WORDS.put("WINDPROOF", Pattern.compile("방풍|windproof", Pattern.CASE_INSENSITIVE));
        WORDS.put("COOLING", Pattern.compile("냉감|cooling", Pattern.CASE_INSENSITIVE));
        WORDS.put("HEAT_RETENTION", Pattern.compile("보온|발열|heat[- ]?retention|thermal", Pattern.CASE_INSENSITIVE));
        WORDS.put("MOISTURE_WICKING", Pattern.compile("흡한|속건|moisture[- ]?wicking|quick[- ]?dry", Pattern.CASE_INSENSITIVE));
        WORDS.put("UV_PROTECTION", Pattern.compile("자외선|UV[- ]?(차단|protection)", Pattern.CASE_INSENSITIVE));
        WORDS.put("ANTIBACTERIAL", Pattern.compile("항균|antibacterial", Pattern.CASE_INSENSITIVE));
    }

    /** report는 올린 파일의 경로. 고칠 때 비우면 지금 파일. 새로 적을 때 copyOf(이 상품의 앞 표시 번호)를 주면 그 성적서를 그대로 쓴다 */
    public record Input(Integer rowVersion, String type, String text, Integer sort, String target, Long fabricId, String report, String agency, String reportNo, LocalDate issuedOn, String method, String result, LocalDate validUntil, Long copyOf) {}
    /** 고객에게 보이는 한 줄 */
    public record PublicClaim(long claimId, String type, String text, String agency, String method, String result, String reportNo, LocalDate issuedOn, LocalDate validUntil) {}

    private final FabricMapper mapper;
    private final DisplayPublisher publisher;
    private final DisplayVersioner versioner;
    private final EvidenceFiles files;
    private final StatusHistory history;
    private final AdminWorkLog workLog;
    private final ProductQueryService products;
    private final Clock clock;

    public FunctionalClaimService(FabricMapper mapper, DisplayPublisher publisher, DisplayVersioner versioner, EvidenceFiles files, StatusHistory history, AdminWorkLog workLog, ProductQueryService products, Clock clock) {
        this.mapper = mapper;
        this.publisher = publisher;
        this.versioner = versioner;
        this.files = files;
        this.history = history;
        this.workLog = workLog;
        this.products = products;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 고객

    /** 성적서 기한은 작업을 기다리지 않고 읽을 때도 본다 */
    @Transactional(readOnly = true)
    public List<PublicClaim> posted(long styleId) {
        return mapper.findPosted(styleId, today()).stream().map(c -> new PublicClaim(c.styleFunctionalClaimId, c.functionalClaimCd, c.claimTextCn, c.testAgencyNm, c.testMethodNm, c.testResultCn, c.testReportNo, c.testIssuedDt, c.reportValidUntilDt)).toList();
    }

    /** 게시 중인 성적서만. 보이지 않는 상품의 것도 열지 못한다 */
    public byte[] publicReport(SalesChannel channel, String styleNo, long id) {
        Claim c = mapper.findClaim(id);
        if (c == null || products.cards(channel, List.of(styleNo)).stream().noneMatch(p -> p.styleId.equals(c.styleId)) || mapper.findPosted(c.styleId, today()).stream().noneMatch(p -> p.styleFunctionalClaimId == id)) throw none();
        return files.read(c.testReportFileUrl);
    }

    // ---------------------------------------------------------------- 관리자 조회

    @Transactional(readOnly = true)
    public Map<String, Object> list(long styleId, long adminUserId) {
        List<Claim> rows = mapper.findClaims(styleId);
        List<StyleFabric> fabrics = mapper.findCurrent(styleId);
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("items", rows.stream().map(c -> view(c, fabrics, adminUserId)).toList());
        x.put("unbackedWords", unbacked(styleId, rows));
        return x;
    }

    private Map<String, Object> view(Claim c, List<StyleFabric> fabrics, long adminUserId) {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("claimId", c.styleFunctionalClaimId);
        x.put("rowVersion", c.rowVer);
        x.put("type", c.functionalClaimCd);
        x.put("text", c.claimTextCn);
        x.put("sort", c.sortSn);
        x.put("target", c.testTargetCd);
        x.put("fabricId", c.fabricId);
        x.put("fabricCode", c.fabricCd);
        x.put("fabricVersion", c.fabricCompositionVer);
        x.put("agency", c.testAgencyNm);
        x.put("reportNo", c.testReportNo);
        x.put("issuedOn", c.testIssuedDt);
        x.put("method", c.testMethodNm);
        x.put("result", c.testResultCn);
        x.put("validUntil", c.reportValidUntilDt);
        x.put("status", c.functionalClaimStatusCd);
        x.put("statusChangedAt", c.statusChangedAt);
        x.put("registeredByName", c.registeredByNm);
        x.put("approvedByName", c.approvedByNm);
        x.put("approvedAt", c.approvedAt);
        x.put("displayStartAt", c.displayStartAt);
        x.put("displayEndAt", c.displayEndAt);
        x.put("stopReason", c.functionalClaimStopReasonCd);
        // 완제품을 시험한 표시: 쓰는 원단의 혼용률이 바뀌었는데 상품에서 아직 확인하지 않았거나, 승인한 뒤에 원단을 처음 적었다
        x.put("reviewNeeded", POSTED.equals(c.functionalClaimStatusCd) && c.fabricId == null && fabrics.stream().anyMatch(f -> !f.fabricCompositionVer.equals(f.currentVer) || f.verifiedAt.isAfter(c.approvedAt)));
        boolean mine = c.registeredByAdminUserId == adminUserId;
        x.put("actions", switch (c.functionalClaimStatusCd) {
            case DRAFT -> List.of("EDIT", "REQUEST_REVIEW", "DELETE");
            case IN_REVIEW -> mine ? List.of("REJECT") : List.of("APPROVE", "REJECT");
            case POSTED -> List.of("STOP");
            default -> List.of();
        });
        return x;
    }

    /** 상품 글에 있는데 게시 중인 표시가 없는 기능의 말 */
    private List<Map<String, Object>> unbacked(long styleId, List<Claim> rows) {
        String text = mapper.findTexts(styleId);
        if (text == null) return List.of();
        LocalDate today = today();
        List<Map<String, Object>> out = new ArrayList<>();
        WORDS.forEach((type, p) -> {
            if (rows.stream().anyMatch(c -> type.equals(c.functionalClaimCd) && POSTED.equals(c.functionalClaimStatusCd) && (c.reportValidUntilDt == null || !c.reportValidUntilDt.isBefore(today)))) return;
            Set<String> found = new TreeSet<>();
            for (var m = p.matcher(text); m.find(); ) found.add(m.group());
            if (!found.isEmpty()) out.add(Map.of("type", type, "words", List.copyOf(found)));
        });
        return out;
    }

    public byte[] report(long styleId, long id) {
        Claim c = mapper.findClaim(id);
        if (c == null || c.styleId != styleId) throw none();
        return files.read(c.testReportFileUrl);
    }

    public String upload(long styleId, MultipartFile file) {
        return files.save(EvidenceFiles.claim(styleId), file);
    }

    // ---------------------------------------------------------------- 쓰기

    @Transactional
    public long create(long styleId, Input in, long adminUserId) {
        share(in);
        lock(styleId);
        Claim c = new Claim();
        c.styleId = styleId;
        if (in.copyOf() != null) {
            Claim from = mapper.findClaim(in.copyOf());
            if (from == null || from.styleId != styleId) throw none();
            c.testReportFileUrl = from.testReportFileUrl;
        }
        fill(c, in);
        c.functionalClaimStatusCd = DRAFT;
        c.statusChangedAt = now();
        c.registeredByAdminUserId = adminUserId;
        requireNoWaiting(c);
        mapper.insertClaim(c);
        history.record(TABLE, c.styleFunctionalClaimId, COLUMN, null, DRAFT, null, c.statusChangedAt);
        log(adminUserId, c, "기능성 표시 적기", null);
        return c.styleFunctionalClaimId;
    }

    /** 고친 사람이 적은 사람이 된다: 승인은 마지막으로 고친 사람이 아닌 관리자가 한다 */
    @Transactional
    public void update(long styleId, long id, Input in, long adminUserId) {
        share(in);
        lock(styleId);
        Claim c = own(styleId, id, in.rowVersion());
        if (!DRAFT.equals(c.functionalClaimStatusCd)) throw state("작성 중인 표시만 고칠 수 있습니다.");
        fill(c, in);
        c.registeredByAdminUserId = adminUserId;
        requireNoWaiting(c);
        save(c);
        log(adminUserId, c, "기능성 표시 고치기", null);
    }

    /** 한 번도 게시하지 않은 것만 지운다 */
    @Transactional
    public void delete(long styleId, long id, Integer rowVersion, long adminUserId) {
        lock(styleId);
        Claim c = own(styleId, id, rowVersion);
        if (!DRAFT.equals(c.functionalClaimStatusCd) || mapper.deleteDraft(id, c.rowVer) == 0) throw state("작성 중인 표시만 지울 수 있습니다.");
        log(adminUserId, c, "기능성 표시 지우기", null);
    }

    @Transactional
    public void requestReview(long styleId, long id, Integer rowVersion, long adminUserId) {
        lock(styleId);
        Claim c = own(styleId, id, rowVersion);
        if (!DRAFT.equals(c.functionalClaimStatusCd)) throw state("작성 중인 표시가 아닙니다.");
        move(c, IN_REVIEW, null, now());
        save(c);
        log(adminUserId, c, "기능성 표시 검수 요청", null);
    }

    @Transactional
    public void reject(long styleId, long id, Integer rowVersion, String reason, long adminUserId) {
        String why = FabricService.text(reason, 167, "돌려보내는 까닭");
        lock(styleId);
        Claim c = own(styleId, id, rowVersion);
        if (!IN_REVIEW.equals(c.functionalClaimStatusCd)) throw state("검수를 기다리는 표시가 아닙니다.");
        move(c, DRAFT, why, now());
        save(c);
        log(adminUserId, c, "기능성 표시 반려", why);
    }

    /** 승인하면 바로 게시한다. 원단을 시험한 것은 이 상품이 지금 그 원단의 그 버전을 쓰고 있어야 한다 */
    @Transactional
    public void approve(long styleId, long id, Integer rowVersion, long adminUserId) {
        Claim seen = mapper.findClaim(id);
        if (seen == null || seen.styleId != styleId) throw none();
        Fabric fabric = seen.fabricId == null ? null : mapper.lockShared(List.of(seen.fabricId)).stream().findFirst().orElse(null);
        DisplayPublisher.Locked l = lock(styleId);
        Claim c = own(styleId, id, rowVersion);
        if (!IN_REVIEW.equals(c.functionalClaimStatusCd)) throw state("검수를 기다리는 표시가 아닙니다.");
        if (c.registeredByAdminUserId == adminUserId) throw new BusinessException(ErrorCode.STYLE_SELF_APPROVAL, "적은 사람은 승인할 수 없습니다.");
        if (c.reportValidUntilDt != null && c.reportValidUntilDt.isBefore(l.at.toLocalDate())) throw state("성적서의 기한이 지났습니다.");
        if (c.fabricId != null) {
            if (fabric == null || !fabric.fabricId.equals(c.fabricId) || !fabric.compositionVer.equals(c.fabricCompositionVer)) throw state("시험한 뒤에 원단의 혼용률이 바뀌었습니다.");
            if (mapper.findCurrent(styleId).stream().noneMatch(f -> f.fabricId.equals(c.fabricId) && f.fabricCompositionVer.equals(c.fabricCompositionVer))) throw state("이 상품이 지금 쓰는 원단이 아닙니다.");
        }
        byte[] file = files.read(c.testReportFileUrl);
        if (!MessageDigest.isEqual(sha256(file), c.testReportFileSha256Hash)) throw state("올린 뒤에 성적서 파일이 바뀌었습니다. 다시 올려 주세요.");
        for (Claim old : mapper.findClaims(styleId))
            if (POSTED.equals(old.functionalClaimStatusCd) && old.functionalClaimCd.equals(c.functionalClaimCd)) stop(old, "REPLACED", null, l.at);
        move(c, POSTED, null, l.at);
        c.approvedAt = c.displayStartAt = l.at;
        c.approvedByAdminUserId = adminUserId;
        save(c);
        refresh(l, "기능성 표시 승인", c.registeredByAdminUserId, adminUserId);
        log(adminUserId, c, "기능성 표시 승인", null);
    }

    @Transactional
    public void stopByAdmin(long styleId, long id, Integer rowVersion, String reasonCd, String detail, long adminUserId) {
        if (reasonCd == null || !MANUAL_STOPS.contains(reasonCd)) throw FabricService.bad("내리는 까닭을 골라 주세요.");
        String why = FabricService.text(detail, 167, "상세 까닭");
        DisplayPublisher.Locked l = lock(styleId);
        Claim c = own(styleId, id, rowVersion);
        if (!POSTED.equals(c.functionalClaimStatusCd)) throw state("게시 중인 표시가 아닙니다.");
        stop(c, reasonCd, why, l.at);
        refresh(l, "기능성 표시 내림", adminUserId, adminUserId);
        log(adminUserId, c, "기능성 표시 내리기", why);
    }

    // ---------------------------------------------------------------- 근거가 없어져 내림

    /**
     * 원단의 혼용률이 바뀐 트랜잭션에서. 부르는 쪽이 원단 행을 배타로 잡고 있다.
     * 그 원단을 시험한 표시만 내린다. 완제품 시험은 그 상품이 새 원단으로 만들어졌는지 아직 몰라 알리기만 하고(reviewNeeded), 상품에서 새 버전을 확인할 때 내린다
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Long> stopByFabricChange(long fabricId, long adminUserId) {
        List<Long> stopped = new ArrayList<>();
        for (long styleId : mapper.findStylesWithPostedFabric(fabricId)) {
            DisplayPublisher.Locked l = lock(styleId);
            int before = stopped.size();
            for (Claim c : mapper.findClaims(styleId))
                if (POSTED.equals(c.functionalClaimStatusCd) && c.fabricId != null && c.fabricId == fabricId) {
                    stop(c, "FABRIC_CHANGED", "원단의 혼용률이 바뀜", l.at);
                    stopped.add(c.styleFunctionalClaimId);
                }
            if (stopped.size() > before) refresh(l, "원단이 바뀌어 기능성 표시를 내림", adminUserId, adminUserId);
        }
        return stopped;
    }

    /**
     * 상품의 원단이 바뀐 뒤: 이제 쓰지 않는 원단을 시험한 표시와 완제품을 시험한 표시를 내린다. 표시 이력은 부르는 쪽이 한 번에 만든다.
     *
     * @param changed 쓰던 원단이 달라졌는가. 처음 적은 것이면 false이고 완제품 시험은 내리지 않는다
     */
    public List<Long> stopByStyleFabricChange(long styleId, DisplayPublisher.Locked l, boolean changed, long adminUserId) {
        List<Long> stopped = new ArrayList<>();
        List<StyleFabric> now = mapper.findCurrent(styleId);
        for (Claim c : mapper.findClaims(styleId)) {
            if (changed && c.fabricId == null && IN_REVIEW.equals(c.functionalClaimStatusCd)) {   // 옛 원단으로 만든 옷의 성적서로 승인하지 못하게 되돌린다
                move(c, DRAFT, "상품의 원단이 바뀜", l.at);
                save(c);
            }
            if (!POSTED.equals(c.functionalClaimStatusCd) || !losesBasis(c, now, changed)) continue;
            stop(c, "FABRIC_CHANGED", "상품의 원단이 바뀜", l.at);
            log(adminUserId, c, "원단이 바뀌어 기능성 표시를 내림", null);
            stopped.add(c.styleFunctionalClaimId);
        }
        return stopped;
    }

    /** @param now 바뀐 뒤 상품이 쓰는 원단 */
    private static boolean losesBasis(Claim c, List<StyleFabric> now, boolean changed) {
        return c.fabricId == null ? changed : now.stream().noneMatch(f -> f.fabricId.equals(c.fabricId) && f.fabricCompositionVer.equals(c.fabricCompositionVer));
    }

    /** 지금 확인하면 내려갈 표시 */
    public List<Map<String, Object>> wouldStop(List<Claim> posted, List<StyleFabric> after, boolean changed) {
        return posted.stream().filter(c -> losesBasis(c, after, changed)).map(c -> Map.<String, Object>of("claimId", c.styleFunctionalClaimId, "text", c.claimTextCn)).toList();
    }

    /** 기한이 어제까지였던 성적서 (작업). @return 내렸으면 true */
    @Transactional
    public boolean expire(long id) {
        Claim seen = mapper.findClaim(id);
        if (seen == null) return false;
        DisplayPublisher.Locked l = lock(seen.styleId);
        Claim c = mapper.lockClaim(id);
        if (c == null || !POSTED.equals(c.functionalClaimStatusCd) || c.reportValidUntilDt == null || !c.reportValidUntilDt.isBefore(l.at.toLocalDate())) return false;
        stop(c, "REPORT_EXPIRED", "성적서의 기한이 지남", l.at);
        refresh(l, "성적서의 기한이 지나 기능성 표시를 내림", null, null);
        return true;
    }

    // ----------------------------------------------------------------

    private void stop(Claim c, String reasonCd, String why, LocalDateTime at) {
        move(c, STOPPED, why, at);
        c.displayEndAt = at;
        c.functionalClaimStopReasonCd = reasonCd;
        save(c);
    }

    private void move(Claim c, String to, String why, LocalDateTime at) {
        history.record(TABLE, c.styleFunctionalClaimId, COLUMN, c.functionalClaimStatusCd, to, why, at);
        c.functionalClaimStatusCd = to;
        c.statusChangedAt = at;
    }

    private void refresh(DisplayPublisher.Locked l, String why, Long author, Long approver) {
        versioner.refresh(l, new DisplayVersioner.Meta("SOURCE_VALUE_CHANGED", why, author, approver, null));
    }

    private void share(Input in) {
        if (in.fabricId() != null && mapper.lockShared(List.of(in.fabricId())).isEmpty()) throw FabricService.bad("원단을 다시 골라 주세요.");
    }

    private void fill(Claim c, Input in) {
        if (in.type() == null || !TYPES.contains(in.type())) throw FabricService.bad("기능을 골라 주세요.");
        c.functionalClaimCd = in.type();
        c.claimTextCn = FabricService.text(in.text(), 167, "고객에게 보일 문구");
        if (in.sort() != null && in.sort() < 1) throw FabricService.bad("순서는 1부터입니다.");
        c.sortSn = in.sort() == null ? 1 : in.sort();
        boolean fabric = "FABRIC".equals(in.target());
        if (!fabric && !"FINISHED_GOODS".equals(in.target())) throw FabricService.bad("무엇을 시험했는지 골라 주세요.");
        if (fabric == (in.fabricId() == null)) throw FabricService.bad(fabric ? "시험한 원단을 골라 주세요." : "완제품 시험에는 원단을 적지 않습니다.");
        c.testTargetCd = in.target();
        c.fabricId = in.fabricId();
        c.fabricCompositionVer = fabric ? mapper.find(in.fabricId()).compositionVer : null;
        String path = in.report() == null || in.report().isBlank() ? c.testReportFileUrl : in.report();
        c.testReportFileUrl = EvidenceFiles.require(EvidenceFiles.claim(c.styleId), path);
        c.testReportFileSha256Hash = sha256(files.read(c.testReportFileUrl));
        c.testAgencyNm = FabricService.text(in.agency(), 67, "시험 기관");
        c.testReportNo = in.reportNo() == null || in.reportNo().isBlank() ? null : FabricService.text(in.reportNo(), 50, "성적서 번호");
        c.testMethodNm = FabricService.text(in.method(), 67, "시험 방법");
        c.testResultCn = FabricService.text(in.result(), 167, "시험 결과");
        if (in.issuedOn() == null || in.issuedOn().isAfter(today())) throw FabricService.bad("성적서의 발급일을 확인해 주세요.");
        if (in.validUntil() != null && !in.validUntil().isAfter(in.issuedOn())) throw FabricService.bad("성적서의 기한이 발급일보다 뒤여야 합니다.");
        c.testIssuedDt = in.issuedOn();
        c.reportValidUntilDt = in.validUntil();
    }

    /** 같은 기능을 두 줄로 준비하지 않는다 (DB의 유일 키와 같은 규칙). 상품 행을 잠근 뒤라 둘이 함께 만들지 못한다 */
    private void requireNoWaiting(Claim c) {
        for (Claim o : mapper.findClaims(c.styleId))
            if (o.functionalClaimCd.equals(c.functionalClaimCd) && !o.styleFunctionalClaimId.equals(c.styleFunctionalClaimId) && (DRAFT.equals(o.functionalClaimStatusCd) || IN_REVIEW.equals(o.functionalClaimStatusCd)))
                throw state("같은 기능의 표시를 이미 준비하고 있습니다.");
    }

    private DisplayPublisher.Locked lock(long styleId) {
        DisplayPublisher.Locked l = publisher.lock(styleId);
        if (l == null) throw new BusinessException(ErrorCode.STYLE_NOT_FOUND, "스타일이 없습니다: " + styleId);
        return l;
    }

    private Claim own(long styleId, long id, Integer rowVersion) {
        Claim c = mapper.lockClaim(id);
        if (c == null || c.styleId != styleId) throw none();
        if (rowVersion == null) throw FabricService.bad("행 버전이 필요합니다.");
        if (!c.rowVer.equals(rowVersion)) throw new RowVersionConflictException(TABLE, id);
        return c;
    }

    private void save(Claim c) {
        RowVersions.requireUpdated(mapper.updateClaim(c), TABLE, c.styleFunctionalClaimId);
        c.rowVer++;
    }

    private void log(long adminUserId, Claim c, String work, String reason) {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("표시번호", c.styleFunctionalClaimId);
        x.put("기능", c.functionalClaimCd);
        x.put("문구", c.claimTextCn);
        x.put("성적서", c.testReportFileUrl);
        workLog.together(adminUserId, MENU, "PRD_STYLE", c.styleId, work, reason, x);
    }

    private static byte[] sha256(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private static BusinessException state(String message) {
        return new BusinessException(ErrorCode.STYLE_STATE_CONFLICT, message);
    }

    private static BusinessException none() {
        return new BusinessException(ErrorCode.STYLE_NOT_FOUND, "기능성 표시가 없습니다.");
    }
}
