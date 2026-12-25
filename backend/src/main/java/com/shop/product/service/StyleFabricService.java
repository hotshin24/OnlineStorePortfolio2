package com.shop.product.service;

import com.shop.admin.web.AdminWorkLog;
import com.shop.common.code.CodeCache;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.domain.DisplaySource;
import com.shop.product.domain.FabricRows.*;
import com.shop.product.mapper.FabricMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 상품의 원단 (PC-401 A, 원단 확정표 3·4장). 자리(컬러, 구성품, 부위)마다 적고 다른 관리자가 확인한다.
 * 확인한 줄은 고치지 않는다: 그 자리의 줄을 모두 새로 적어 확인하면 앞의 줄이 물러나고 상품의 표시 이력에 새 버전이 생긴다.
 */
@Service
public class StyleFabricService {

    static final String TABLE = "PRD_STYLE_FABRIC", MENU = "PRD_STYLE";
    private static final Set<String> PARTS = Set.of("SHELL", "LINING", "FILLING", "TRIM");
    private static final Pattern YM = Pattern.compile("[0-9]{4}(0[1-9]|1[0-2])");
    private static final int SLOT_MAX = 10;

    public record Slot(Long colorId, Integer piece, String part) {
        String key() {
            return (colorId == null ? "-" : colorId) + "/" + (piece == null ? 1 : piece) + "/" + part;
        }
    }
    /** composition을 비우면 원단의 혼용률. 다르게 적으면 완제품 성적서(finishedEvidence)가 필요하다 */
    public record RowInput(Long fabricId, String partName, Boolean inNotice, List<Compositions.Part> composition, String finishedEvidence, String startYm, String endYm) {}
    public record SaveInput(Slot slot, List<Seen> seen, List<RowInput> rows) {}
    public record Seen(Long id, Integer rowVersion) {}
    public record VerifyInput(Slot slot, List<Seen> seen) {}

    private final FabricMapper mapper;
    private final FunctionalClaimService claims;
    private final MaterialDisplay display;
    private final DisplayPublisher publisher;
    private final DisplayVersioner versioner;
    private final EvidenceFiles files;
    private final CodeCache codes;
    private final AdminWorkLog workLog;
    private final java.time.Clock clock;

    public StyleFabricService(FabricMapper mapper, FunctionalClaimService claims, MaterialDisplay display, DisplayPublisher publisher, DisplayVersioner versioner, EvidenceFiles files, CodeCache codes, AdminWorkLog workLog, java.time.Clock clock) {
        this.clock = clock;
        this.mapper = mapper;
        this.claims = claims;
        this.display = display;
        this.publisher = publisher;
        this.versioner = versioner;
        this.files = files;
        this.codes = codes;
        this.workLog = workLog;
    }

    // ---------------------------------------------------------------- 조회

    /** textNow는 지금 원단에서 만든 글, textAfter는 기다리는 줄을 모두 확인하면 만들어질 글. null이면 고시에 적은 글을 그대로 쓴다 */
    @Transactional(readOnly = true)
    public Map<String, Object> list(long styleId) {
        List<DisplaySource.Color> colors = mapper.findColors(styleId);
        List<StyleFabric> all = mapper.findStyleFabrics(styleId);
        List<StyleFabric> now = all.stream().filter(StyleFabric::current).toList(), waiting = all.stream().filter(StyleFabric::pending).toList();
        Set<String> replaced = waiting.stream().map(StyleFabric::slot).collect(Collectors.toSet());
        List<StyleFabric> after = new ArrayList<>(now.stream().filter(r -> !replaced.contains(r.slot())).toList());
        after.addAll(waiting);
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("rows", all.stream().map(StyleFabricService::view).toList());
        x.put("textNow", display.text(styleId, now, colors));
        x.put("textAfter", waiting.isEmpty() ? null : display.text(styleId, after, colors));
        List<Claim> posted = mapper.findPosted(styleId, java.time.LocalDate.now(clock));
        x.put("waiting", waiting.stream().map(StyleFabric::slot).distinct().map(slot -> {
            List<StyleFabric> in = waiting.stream().filter(r -> r.slot().equals(slot)).toList(), old = now.stream().filter(r -> r.slot().equals(slot)).toList(), then = new ArrayList<>(now.stream().filter(r -> !r.slot().equals(slot)).toList());
            then.addAll(in);
            StyleFabric one = in.getFirst();
            Map<String, Object> y = new LinkedHashMap<>();
            y.put("colorId", one.styleColorId);
            y.put("piece", one.pieceSn);
            y.put("part", one.fabricPartCd);
            y.put("claimsToStop", claims.wouldStop(posted, then, !old.isEmpty() && !same(old, in)));
            return y;
        }).toList());
        x.put("outdated", now.stream().anyMatch(r -> !r.fabricCompositionVer.equals(r.currentVer)));
        x.put("pieces", mapper.findPieces(styleId).stream().map(p -> {
            Map<String, Object> y = new LinkedHashMap<>();
            y.put("piece", p.pieceSn);
            y.put("name", p.nm);
            return y;
        }).toList());
        return x;
    }

    private static Map<String, Object> view(StyleFabric r) {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("styleFabricId", r.styleFabricId);
        x.put("rowVersion", r.rowVer);
        x.put("colorId", r.styleColorId);
        x.put("colorName", r.colorDisplayNm);
        x.put("piece", r.pieceSn);
        x.put("part", r.fabricPartCd);
        x.put("partName", r.fabricPartNm);
        x.put("fabricId", r.fabricId);
        x.put("fabricCode", r.fabricCd);
        x.put("fabricName", r.fabricNm);
        x.put("fabricVersion", r.fabricCompositionVer);
        x.put("currentVersion", r.currentVer);
        x.put("inNotice", "Y".equals(r.noticeIncludedYn));
        x.put("composition", Compositions.read(r.noticeCompositionJson));
        x.put("hasFinishedEvidence", r.finishedEvidenceFileUrl != null);
        x.put("startYm", r.applyStartManufacturedYm);
        x.put("endYm", r.applyEndManufacturedYm);
        x.put("state", r.pending() ? "PENDING" : r.current() ? "CURRENT" : "ENDED");
        x.put("registeredByAdminUserId", r.registeredByAdminUserId);
        x.put("registeredByName", r.registeredByNm);
        x.put("verifiedByName", r.verifiedByNm);
        x.put("verifiedAt", r.verifiedAt);
        x.put("endedAt", r.appliedEndAt);
        return x;
    }

    public String upload(long styleId, MultipartFile file) {
        return files.save(EvidenceFiles.finished(styleId), file);
    }

    public byte[] evidence(long styleId, long id) {
        StyleFabric r = mapper.findStyleFabric(id);
        if (r == null || r.styleId != styleId || r.finishedEvidenceFileUrl == null) throw none();
        return files.read(r.finishedEvidenceFileUrl);
    }

    // ---------------------------------------------------------------- 바꾸기

    /** 한 자리의 줄을 통째로 새로 적는다. 기다리던 줄은 바뀌고, 비우면 기다리던 줄만 지운다. 고객이 보는 글은 확인할 때까지 그대로다 */
    @Transactional
    public void save(long styleId, SaveInput in, long adminUserId) {
        Slot slot = slot(in.slot());
        List<RowInput> rows = in.rows() == null ? List.of() : in.rows();
        if (rows.size() > SLOT_MAX || rows.stream().anyMatch(r -> r == null || r.fabricId() == null)) throw FabricService.bad("원단을 골라 주세요. 한 자리에 " + SLOT_MAX + "개까지입니다.");
        Map<Long, Fabric> fabrics = share(rows.stream().map(RowInput::fabricId).toList());
        lock(styleId);
        StyleRef s = mapper.findStyle(styleId);
        int pieces = "SET".equals(s.styleCompositionTypeCd) ? s.pieceQty : 1;
        if (slot.piece < 1 || slot.piece > pieces) throw FabricService.bad("구성품 번호가 잘못됐습니다.");
        if (slot.colorId != null && mapper.countColor(styleId, slot.colorId) == 0) throw FabricService.bad("이 상품의 컬러가 아닙니다.");
        List<StyleFabric> before = pending(styleId, slot);
        seen(before, in.seen(), styleId);
        for (StyleFabric r : before) if (mapper.deletePending(r.styleFabricId) == 0) throw new RowVersionConflictException(TABLE, r.styleFabricId);
        Set<String> same = new HashSet<>();
        int n = 0;
        for (RowInput in1 : rows) {
            Fabric f = fabrics.get(in1.fabricId());
            if (f == null || !"Y".equals(f.useYn)) throw FabricService.bad("쓸 수 없는 원단입니다.");
            if (!same.add(in1.fabricId() + "/" + in1.startYm())) throw FabricService.bad("같은 원단을 두 번 적었습니다.");
            StyleFabric r = new StyleFabric();
            r.styleId = styleId;
            r.styleColorId = slot.colorId;
            r.pieceSn = slot.piece;
            r.fabricPartCd = slot.part;
            r.fabricPartNm = in1.partName() == null || in1.partName().isBlank() ? null : FabricService.text(in1.partName(), 34, "부위 이름");
            r.fabricId = f.fabricId;
            r.fabricCompositionVer = f.compositionVer;
            r.noticeIncludedYn = Boolean.FALSE.equals(in1.inNotice()) ? "N" : "Y";
            r.noticeCompositionJson = in1.composition() == null ? f.compositionJson : Compositions.write(in1.composition(), codes.values("FIBER").keySet());
            r.finishedEvidenceFileUrl = in1.finishedEvidence() == null || in1.finishedEvidence().isBlank() ? null : EvidenceFiles.require(EvidenceFiles.finished(styleId), in1.finishedEvidence());
            if (r.finishedEvidenceFileUrl == null && !Compositions.same(r.noticeCompositionJson, f.compositionJson)) throw FabricService.bad("원단과 다른 혼용률을 보이려면 완제품 시험성적서가 필요합니다.");
            r.applyStartManufacturedYm = ym(in1.startYm());
            r.applyEndManufacturedYm = ym(in1.endYm());
            if (r.applyStartManufacturedYm != null && r.applyEndManufacturedYm != null && r.applyStartManufacturedYm.compareTo(r.applyEndManufacturedYm) > 0) throw FabricService.bad("제조 연월의 시작이 끝보다 뒤입니다.");
            r.sortSn = ++n;
            r.registeredByAdminUserId = adminUserId;
            mapper.insertStyleFabric(r);
        }
        if ("SHELL".equals(slot.part) && n > 0 && rows.stream().allMatch(r -> Boolean.FALSE.equals(r.inNotice()))) throw FabricService.bad("겉감은 소재 표시에 넣어야 합니다.");
        log(adminUserId, styleId, "상품의 원단 적기", Map.of("자리", slot.key(), "줄", n));
    }

    /**
     * 기다리는 줄을 확인한다. 앞의 줄은 같은 때에 물러난다.
     *
     * @return 원단이 달라져 내린 기능성 표시 번호. 다시 보이려면 새로 적어 승인받는다
     */
    @Transactional
    public List<Long> verify(long styleId, VerifyInput in, long adminUserId) {
        Slot slot = slot(in.slot());
        // 원단을 먼저 잠그려고 잠그기 전에 읽는다. 그사이 달라졌으면 아래의 행 버전에서 걸린다
        Map<Long, Fabric> fabrics = share(pending(styleId, slot).stream().map(r -> r.fabricId).toList());
        DisplayPublisher.Locked l = lock(styleId);
        List<StyleFabric> waiting = pending(styleId, slot);
        if (waiting.isEmpty()) throw state("확인을 기다리는 원단이 없습니다.");
        seen(waiting, in.seen(), styleId);
        for (StyleFabric r : waiting) {
            Fabric f = fabrics.get(r.fabricId);
            if (r.registeredByAdminUserId == adminUserId) throw new BusinessException(ErrorCode.STYLE_SELF_APPROVAL, "적은 사람은 확인할 수 없습니다.");
            if (f == null || f.compositionVerifiedAt == null) throw state("원단의 혼용률이 아직 확인되지 않았습니다: " + r.fabricCd);
            if (!f.compositionVer.equals(r.fabricCompositionVer)) throw state("원단의 혼용률이 그사이 바뀌었습니다. 새로 적어 주세요: " + r.fabricCd);
        }
        List<StyleFabric> old = mapper.findCurrent(styleId).stream().filter(r -> r.slot().equals(slot.key())).toList();
        retire(old, l);
        for (StyleFabric r : waiting) {
            r.verifiedByAdminUserId = adminUserId;
            r.verifiedAt = l.at;
            RowVersions.requireUpdated(mapper.updateStyleFabric(r), TABLE, r.styleFabricId);
        }
        List<Long> stopped = after(styleId, l, !old.isEmpty() && !same(old, waiting), waiting.getFirst().registeredByAdminUserId, adminUserId, "상품의 원단 확인");
        log(adminUserId, styleId, "상품의 원단 확인", Map.of("자리", slot.key(), "확인한 줄", waiting.stream().map(r -> r.styleFabricId).toList(), "물러난 줄", old.stream().map(r -> r.styleFabricId).toList()));
        return stopped;
    }

    /** 이제 쓰지 않는 자리를 끝낸다. 겉감은 새 줄로만 바꾼다. 적은 사람이 아닌 관리자가 한다 */
    @Transactional
    public void end(long styleId, VerifyInput in, long adminUserId) {
        Slot slot = slot(in.slot());
        if ("SHELL".equals(slot.part)) throw FabricService.bad("겉감은 새 원단을 적어 바꿔 주세요.");
        DisplayPublisher.Locked l = lock(styleId);
        List<StyleFabric> now = mapper.findCurrent(styleId).stream().filter(r -> r.slot().equals(slot.key())).toList();
        if (now.isEmpty()) throw state("쓰고 있는 원단이 없습니다.");
        seen(now, in.seen(), styleId);
        if (now.stream().anyMatch(r -> r.registeredByAdminUserId == adminUserId)) throw new BusinessException(ErrorCode.STYLE_SELF_APPROVAL, "적은 사람은 끝낼 수 없습니다.");
        retire(now, l);
        after(styleId, l, true, adminUserId, adminUserId, "상품의 원단 끝내기");
        log(adminUserId, styleId, "상품의 원단 끝내기", Map.of("자리", slot.key(), "물러난 줄", now.stream().map(r -> r.styleFabricId).toList()));
    }

    // ----------------------------------------------------------------

    private void retire(List<StyleFabric> rows, DisplayPublisher.Locked l) {
        for (StyleFabric r : rows) {
            r.appliedEndAt = l.at;
            RowVersions.requireUpdated(mapper.updateStyleFabric(r), TABLE, r.styleFabricId);
        }
    }

    /** 원단과 버전이 그대로면 바뀐 것이 아니다 (부위 이름이나 표시할 값만 고친 것) */
    private static boolean same(List<StyleFabric> a, List<StyleFabric> b) {
        return key(a).equals(key(b));
    }

    private static Set<String> key(List<StyleFabric> rows) {
        return rows.stream().map(r -> r.fabricId + "/" + r.fabricCompositionVer).collect(Collectors.toSet());
    }

    /** 근거가 사라진 기능성 표시를 내리고, 상품의 표시 이력을 새로 만든다 */
    private List<Long> after(long styleId, DisplayPublisher.Locked l, boolean changed, long author, long approver, String why) {
        List<Long> stopped = claims.stopByStyleFabricChange(styleId, l, changed, approver);
        versioner.refresh(l, new DisplayVersioner.Meta("SOURCE_VALUE_CHANGED", why, author, approver, null));
        return stopped;
    }

    private Map<Long, Fabric> share(Collection<Long> ids) {
        return ids.isEmpty() ? Map.of() : mapper.lockShared(new TreeSet<>(ids)).stream().collect(Collectors.toMap(f -> f.fabricId, f -> f));
    }

    private DisplayPublisher.Locked lock(long styleId) {
        DisplayPublisher.Locked l = publisher.lock(styleId);
        if (l == null) throw new BusinessException(ErrorCode.STYLE_NOT_FOUND, "스타일이 없습니다: " + styleId);
        return l;
    }

    private List<StyleFabric> pending(long styleId, Slot slot) {
        return mapper.findStyleFabrics(styleId).stream().filter(r -> r.pending() && r.slot().equals(slot.key())).toList();
    }

    /** 화면에서 본 줄과 지금의 줄이 하나도 다르지 않아야 한다 */
    private static void seen(List<StyleFabric> now, List<Seen> seen, long styleId) {
        Map<Long, Integer> a = now.stream().collect(Collectors.toMap(r -> r.styleFabricId, r -> r.rowVer)), b = new HashMap<>();
        for (Seen s : seen == null ? List.<Seen>of() : seen) b.put(s.id(), s.rowVersion());
        if (!a.equals(b)) throw new RowVersionConflictException(TABLE, styleId);
    }

    private static Slot slot(Slot s) {
        if (s == null || s.part() == null || !PARTS.contains(s.part())) throw FabricService.bad("부위를 골라 주세요.");
        return new Slot(s.colorId(), s.piece() == null ? 1 : s.piece(), s.part());
    }

    private static String ym(String v) {
        if (v == null || v.isBlank()) return null;
        if (!YM.matcher(v).matches()) throw FabricService.bad("제조 연월은 202609처럼 적어 주세요.");
        return v;
    }

    private void log(long adminUserId, long styleId, String work, Map<String, Object> more) {
        workLog.together(adminUserId, MENU, "PRD_STYLE", styleId, work, null, more);
    }

    private static BusinessException state(String message) {
        return new BusinessException(ErrorCode.STYLE_STATE_CONFLICT, message);
    }

    private static BusinessException none() {
        return new BusinessException(ErrorCode.STYLE_NOT_FOUND, "파일이 없습니다.");
    }
}
