package com.shop.product.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.domain.StyleAdminRows;
import com.shop.product.mapper.StyleAdminMapper;
import com.shop.product.media.MediaProperties;
import com.shop.product.media.MediaStorage;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 스타일 미디어 등록·수정·검수·교체·사용 중지·삭제 (PC-167 A~PC-179 A, PC-270 A, 구현 IM-197 A~IM-199 A).
 * <ul>
 *   <li>파일은 서버가 받아 SHA-256·크기·형식(이미지는 픽셀)을 계산하고 저장소에 `styles/{스타일 ID}/{무작위}.{확장자}`로 둔다 (IM-197 A).</li>
 *   <li>등록은 검수 대기. 통과·반려는 등록자가 아닌 관리자 (IM-198 A). 교체본은 교체 대상을 적은 새 행이고 통과 때 옛 행을 논리 삭제한다.
 *       컬러칩은 같은 컬러의 통과한 컬러칩을 지운 뒤 통과로 바꾼다 (PC-270 A, IM-199 A).</li>
 *   <li>보이는 파일이 바뀌는 처리는 DisplayPublisher.lock 뒤 하고, 공개된 스타일이면 같은 트랜잭션에서 표시 버전을 교체한다 (IM-195 A, IM-196 A).
 *       검수 통과는 사유 REVISION_APPROVED(승인 = 검수자), 그 밖은 사유 OTHER와 상세 사유.</li>
 * </ul>
 */
@Service
public class StyleMediaService {

    static final Map<String, String> EXT = Map.of("image/jpeg", "jpg", "image/png", "png", "image/webp", "webp", "image/gif", "gif",
            "video/mp4", "mp4", "video/webm", "webm", "video/quicktime", "mov");
    static final Set<String> TYPES = Set.of("THUMBNAIL", "MAIN", "WEARING", "DETAIL", "FABRIC_CLOSEUP", "VIDEO_GALLERY", "SWATCH");
    static final Set<String> STOP_REASONS = Set.of("WRONG_CONTENT", "RIGHTS_REVOKED", "FILE_DEFECT");
    static final Set<String> DERIVATIVES = Set.of("CROP", "RESIZE", "TRANSCODE", "GRAPHIC_EDIT");
    static final Map<String, String> STOP_NM = Map.of("WRONG_CONTENT", "내용 오류", "RIGHTS_REVOKED", "사용 권한 철회", "FILE_DEFECT", "파일 결함");

    private final StyleAdminMapper mapper;
    private final MediaStorage storage;
    private final MediaProperties props;
    private final DisplayPublisher publisher;
    private final DisplayVersioner versioner;
    private final Clock clock;
    private final ProductChangeLog changes;

    public StyleMediaService(StyleAdminMapper mapper, MediaStorage storage, MediaProperties props, DisplayPublisher publisher,
                             DisplayVersioner versioner, Clock clock, ProductChangeLog changes) {
        this.changes = changes;
        this.mapper = mapper;
        this.storage = storage;
        this.props = props;
        this.publisher = publisher;
        this.versioner = versioner;
        this.clock = clock;
    }

    /** 등록 정보. 파일 칸(경로·해시·크기·형식·픽셀)은 서버가 채운다 */
    public record MediaInput(Long styleColorId, String mediaTitleNm, String mediaTypeCd, String mallDisplayChannelCd, String alternativeTextCn,
                             Integer sortSn, LocalDateTime capturedAt, LocalDateTime usageValidFromAt, LocalDateTime usageValidToAt,
                             String usageRightsNoteCn, Long sourceStyleMediaId, String derivativeTypeCd, Long replacedStyleMediaId,
                             Integer videoDurationSecondVal, BigDecimal videoFramePerSecondVal, String videoHasAudioYn, BigDecimal focalXRatioVal, BigDecimal focalYRatioVal) {}

    /** 고칠 수 있는 칸 (PC-171 A) */
    public record InfoInput(String mediaTitleNm, String mallDisplayChannelCd, String alternativeTextCn, Integer sortSn,
                            LocalDateTime usageValidFromAt, LocalDateTime usageValidToAt, String usageRightsNoteCn,
                            BigDecimal focalXRatioVal, BigDecimal focalYRatioVal) {}

    public record Result(long styleMediaId, String reviewStatusCd, int displayHistRows) {}

    // ---------------------------------------------------------------- 등록

    @Transactional
    public Result upload(long adminId, long styleId, MediaInput in, String originalFileNm, String contentType, byte[] bytes) {
        requireAdmin();
        if (mapper.lockStyleOnly(styleId) == null) throw new BusinessException(ErrorCode.STYLE_NOT_FOUND, "스타일이 없습니다: " + styleId);
        if (bytes == null || bytes.length == 0) throw invalid("빈 파일입니다.");
        String mime = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT).split(";")[0].trim();
        String ext = EXT.get(mime);
        if (ext == null) throw invalid("받지 않는 파일 형식입니다: " + contentType);
        String kind = mime.startsWith("video/") ? "VIDEO" : "IMAGE";
        long max = "VIDEO".equals(kind) ? props.maxVideoBytes() : props.maxImageBytes();
        if (bytes.length > max) throw invalid("파일이 너무 큽니다: " + bytes.length + "바이트 (한도 " + max + ")");
        if (blank(in.mediaTitleNm()) == null) throw invalid("관리 제목은 필수입니다.");
        if (in.mediaTypeCd() != null && !TYPES.contains(in.mediaTypeCd())) throw invalid("미디어 유형이 아닙니다: " + in.mediaTypeCd());
        if (in.mediaTypeCd() != null && "VIDEO_GALLERY".equals(in.mediaTypeCd()) != "VIDEO".equals(kind))
            throw invalid("상세 영상 자리에는 영상만, 영상은 상세 영상 자리에만 놓습니다.");
        if ("SWATCH".equals(in.mediaTypeCd()) && in.styleColorId() == null) throw invalid("컬러칩은 컬러를 골라야 합니다.");
        if (in.mallDisplayChannelCd() != null && in.mediaTypeCd() == null) throw invalid("쇼핑몰 노출 채널은 쇼핑몰 배치 유형이 있을 때만 고릅니다.");
        if ("VIDEO".equals(kind) && in.videoDurationSecondVal() == null) throw invalid("영상은 재생 시간이 필수입니다.");
        if ("IMAGE".equals(kind) && (in.videoDurationSecondVal() != null || in.videoFramePerSecondVal() != null || in.videoHasAudioYn() != null))
            throw invalid("이미지에는 영상 칸을 쓰지 않습니다.");
        if ((in.sourceStyleMediaId() == null) != (in.derivativeTypeCd() == null)) throw invalid("편집 원천과 편집 유형은 함께 적습니다.");
        if (in.derivativeTypeCd() != null && !DERIVATIVES.contains(in.derivativeTypeCd())) throw invalid("편집 유형이 아닙니다: " + in.derivativeTypeCd());
        if (in.styleColorId() != null && !Objects.equals(mapper.findStyleOfColor(in.styleColorId()), styleId))
            throw invalid("이 스타일의 컬러가 아닙니다: " + in.styleColorId());
        sameStyle(in.sourceStyleMediaId(), styleId, "편집 원천");
        if (in.replacedStyleMediaId() != null) {
            StyleAdminRows.Media old = sameStyle(in.replacedStyleMediaId(), styleId, "교체 대상");
            if (old.deletedAt != null) throw invalid("이미 삭제된 파일은 교체할 수 없습니다: " + old.styleMediaId);
        }
        StyleAdminRows.Media m = new StyleAdminRows.Media();
        m.styleId = styleId;
        m.styleColorId = in.styleColorId();
        m.mediaKindCd = kind;
        m.mediaTitleNm = in.mediaTitleNm().trim();
        m.mediaTypeCd = in.mediaTypeCd();
        m.mallDisplayChannelCd = in.mallDisplayChannelCd();
        m.alternativeTextCn = in.alternativeTextCn();
        m.sortSn = Objects.requireNonNullElse(in.sortSn(), 1);
        m.originalFileNm = originalFileNm;
        m.mimeTypeVal = mime;
        m.fileSizeByteVal = (long) bytes.length;
        m.fileSha256Hash = sha256(bytes);
        if ("IMAGE".equals(kind)) {
            int[] px = pixels(bytes);
            if (px != null) {
                m.widthPixelVal = px[0];
                m.heightPixelVal = px[1];
            }
        }
        m.capturedAt = in.capturedAt();
        m.usageValidFromAt = in.usageValidFromAt();
        m.usageValidToAt = in.usageValidToAt();
        m.usageRightsNoteCn = in.usageRightsNoteCn();
        m.sourceStyleMediaId = in.sourceStyleMediaId();
        m.derivativeTypeCd = in.derivativeTypeCd();
        m.replacedStyleMediaId = in.replacedStyleMediaId();
        m.videoDurationSecondVal = in.videoDurationSecondVal();
        m.videoFramePerSecondVal = in.videoFramePerSecondVal();
        m.videoHasAudioYn = in.videoHasAudioYn();
        m.focalXRatioVal = in.focalXRatioVal();
        m.focalYRatioVal = in.focalYRatioVal();
        // 파일을 먼저 두고 행을 넣는다. 행 INSERT가 실패하면 저장소에 고아 파일이 남는다 (파일 정리 배치는 남은 일)
        MediaStorage.Stored s = storage.put("styles/" + styleId + "/" + UUID.randomUUID() + "." + ext, bytes);
        m.mediaUrl = s.path();
        m.storageObjectVersionVal = s.objectVersion();
        mapper.insertMedia(m);
        return new Result(m.styleMediaId, "PENDING", 0);
    }

    // ---------------------------------------------------------------- 수정·검수

    @Transactional(isolation = Isolation.READ_COMMITTED)   // 잠금 뒤 읽기가 앞 트랜잭션 결과를 보게 (IM-196 A 반영 해석)
    public Result updateInfo(long adminId, long mediaId, InfoInput in) {
        requireAdmin();
        StyleAdminRows.Media cur = media(mediaId);
        DisplayPublisher.Locked l = publisher.lock(cur.styleId);
        cur = live(mediaId);
        if (blank(in.mediaTitleNm()) == null) throw invalid("관리 제목은 필수입니다.");
        if (in.mallDisplayChannelCd() != null && cur.mediaTypeCd == null) throw invalid("쇼핑몰 노출 채널은 쇼핑몰 배치 유형이 있을 때만 고릅니다.");
        cur.mediaTitleNm = in.mediaTitleNm().trim();
        cur.mallDisplayChannelCd = in.mallDisplayChannelCd();
        cur.alternativeTextCn = in.alternativeTextCn();
        cur.sortSn = Objects.requireNonNullElse(in.sortSn(), cur.sortSn);
        cur.usageValidFromAt = in.usageValidFromAt();
        cur.usageValidToAt = in.usageValidToAt();
        cur.usageRightsNoteCn = in.usageRightsNoteCn();
        cur.focalXRatioVal = in.focalXRatioVal();
        cur.focalYRatioVal = in.focalYRatioVal();
        if (mapper.updateMediaInfo(cur) != 1) throw conflict("이미 삭제된 파일입니다.");
        return new Result(mediaId, cur.fileReviewStatusCd, refresh(l, "OTHER", "미디어 정보 변경 (미디어 " + mediaId + ")", adminId, null));
    }

    /** 통과 (여러 건이면 한 스타일의 파일만, IM-198 A). 교체본이면 옛 행 논리 삭제, 컬러칩이면 같은 컬러의 통과한 컬러칩 논리 삭제 */
    @Transactional(isolation = Isolation.READ_COMMITTED)   // 잠금 뒤 읽기가 앞 트랜잭션 결과를 보게 (IM-196 A 반영 해석)
    public List<Result> approve(long adminId, List<Long> mediaIds) {
        requireAdmin();
        if (mediaIds == null || mediaIds.isEmpty()) throw invalid("통과할 파일을 고르세요.");
        List<Long> ids = mediaIds.stream().distinct().sorted().toList();
        Set<Long> styles = new HashSet<>();
        for (long id : ids) styles.add(media(id).styleId);
        if (styles.size() != 1) throw invalid("여러 건 통과는 한 스타일의 파일만 받습니다.");
        DisplayPublisher.Locked l = publisher.lock(styles.iterator().next());
        LocalDateTime retain = l.at.plusMonths(6);
        StyleAdminRows.Transition a = new StyleAdminRows.Transition();
        Long author = null;
        for (long id : ids) {
            StyleAdminRows.Media m = live(id);
            if (!"PENDING".equals(m.fileReviewStatusCd)) throw new BusinessException(ErrorCode.MEDIA_STATE_CONFLICT, "검수 대기 파일이 아닙니다: " + id);
            Long creator = creator(m);
            if (creator != null && creator == adminId)
                throw new BusinessException(ErrorCode.STYLE_SELF_APPROVAL, "파일을 올린 관리자는 검수할 수 없습니다: " + id);
            author = author == null ? creator : author;
            if (m.replacedStyleMediaId != null) mapper.deleteMedia(m.replacedStyleMediaId, l.at, retain, a);
            if ("SWATCH".equals(m.mediaTypeCd))
                for (long old : mapper.findPassedSwatches(m.styleColorId)) mapper.deleteMedia(old, l.at, retain, a);
            if (mapper.reviewMedia(id, "PASSED", null, l.at, adminId, a) != 1)
                throw new BusinessException(ErrorCode.MEDIA_STATE_CONFLICT, "검수 대기 파일이 아닙니다: " + id);
        }
        int rows = refresh(l, "REVISION_APPROVED", null, ids.size() == 1 ? author : null, adminId);
        List<Result> out = new ArrayList<>();
        for (long id : ids) out.add(new Result(id, "PASSED", rows));
        return out;
    }

    @Transactional
    public Result reject(long adminId, long mediaId, String reason) {
        requireAdmin();
        if (blank(reason) == null) throw invalid("반려 사유는 필수입니다.");
        StyleAdminRows.Media m = live(mediaId);
        Long creator = creator(m);
        if (creator != null && creator == adminId) throw new BusinessException(ErrorCode.STYLE_SELF_APPROVAL, "파일을 올린 관리자는 검수할 수 없습니다.");
        if (mapper.reviewMedia(mediaId, "FAILED", reason.trim(), LocalDateTime.now(clock), adminId, new StyleAdminRows.Transition()) != 1)
            throw new BusinessException(ErrorCode.MEDIA_STATE_CONFLICT, "검수 대기 파일이 아닙니다: " + mediaId);
        return new Result(mediaId, "FAILED", 0);
    }

    // ---------------------------------------------------------------- 사용 중지·해제·삭제

    @Transactional(isolation = Isolation.READ_COMMITTED)   // 잠금 뒤 읽기가 앞 트랜잭션 결과를 보게 (IM-196 A 반영 해석)
    public Result stop(long adminId, long mediaId, String reasonCd) {
        requireAdmin();
        if (!STOP_REASONS.contains(String.valueOf(reasonCd))) throw invalid("사용 중지 사유가 아닙니다: " + reasonCd);
        DisplayPublisher.Locked l = publisher.lock(media(mediaId).styleId);
        StyleAdminRows.Media m = live(mediaId);
        if (mapper.stopMedia(mediaId, l.at, reasonCd, new StyleAdminRows.Transition()) != 1)
            throw new BusinessException(ErrorCode.MEDIA_STATE_CONFLICT, "이미 사용 중지된 파일입니다.");
        changes.mediaUsage(mediaId, true, reasonCd);   // 데이터 변경 로그 (IM-274 A)
        return new Result(mediaId, m.fileReviewStatusCd, refresh(l, "OTHER", "미디어 사용 중지: " + STOP_NM.get(reasonCd) + " (미디어 " + mediaId + ")", adminId, null));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)   // 잠금 뒤 읽기가 앞 트랜잭션 결과를 보게 (IM-196 A 반영 해석)
    public Result resume(long adminId, long mediaId) {
        requireAdmin();
        DisplayPublisher.Locked l = publisher.lock(media(mediaId).styleId);
        StyleAdminRows.Media m = live(mediaId);
        if (mapper.resumeMedia(mediaId, new StyleAdminRows.Transition()) != 1)
            throw new BusinessException(ErrorCode.MEDIA_STATE_CONFLICT, "사용 중지된 파일이 아닙니다.");
        changes.mediaUsage(mediaId, false, null);
        return new Result(mediaId, m.fileReviewStatusCd, refresh(l, "OTHER", "미디어 사용 재개 (미디어 " + mediaId + ")", adminId, null));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)   // 잠금 뒤 읽기가 앞 트랜잭션 결과를 보게 (IM-196 A 반영 해석)
    public Result delete(long adminId, long mediaId) {
        requireAdmin();
        DisplayPublisher.Locked l = publisher.lock(media(mediaId).styleId);
        StyleAdminRows.Media m = live(mediaId);
        if (mapper.deleteMedia(mediaId, l.at, l.at.plusMonths(6), new StyleAdminRows.Transition()) != 1)
            throw new BusinessException(ErrorCode.MEDIA_STATE_CONFLICT, "이미 삭제된 파일입니다.");
        return new Result(mediaId, m.fileReviewStatusCd, refresh(l, "OTHER", "미디어 삭제 (미디어 " + mediaId + ")", adminId, null));
    }

    public Long brandOfMedia(long mediaId) {
        StyleAdminRows.Media m = mapper.findMedia(mediaId);
        return m == null ? null : mapper.findBrandOfStyle(m.styleId);
    }

    // ---------------------------------------------------------------- 도우미

    private int refresh(DisplayPublisher.Locked l, String reasonCd, String reasonCn, Long author, Long approver) {
        return versioner.refresh(l, new DisplayVersioner.Meta(reasonCd, reasonCn, author, approver, null)).total();
    }

    private StyleAdminRows.Media media(long id) {
        StyleAdminRows.Media m = mapper.findMedia(id);
        if (m == null) throw new BusinessException(ErrorCode.MEDIA_NOT_FOUND, "미디어가 없습니다: " + id);
        return m;
    }

    private StyleAdminRows.Media live(long id) {
        StyleAdminRows.Media m = media(id);
        if (m.deletedAt != null) throw new BusinessException(ErrorCode.MEDIA_STATE_CONFLICT, "삭제된 파일입니다: " + id);
        return m;
    }

    private StyleAdminRows.Media sameStyle(Long id, long styleId, String what) {
        if (id == null) return null;
        StyleAdminRows.Media m = mapper.findMedia(id);
        if (m == null || m.styleId != styleId) throw invalid(what + "는 같은 스타일의 파일이어야 합니다: " + id);
        return m;
    }

    private static Long creator(StyleAdminRows.Media m) {
        return m.getCreatedByTypeCd() == ActorType.ADMIN ? Long.valueOf(m.getCreatedBy()) : null;
    }

    static byte[] sha256(byte[] b) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(b);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 픽셀: ImageIO가 읽는 형식(JPEG·PNG·GIF)만, 못 읽으면 비움 (CK 픽셀 둘 다 NULL 허용) */
    static int[] pixels(byte[] b) {
        try {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(b));
            return img == null ? null : new int[]{img.getWidth(), img.getHeight()};
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static String blank(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    private static void requireAdmin() {
        if (ActorContext.current().type() != ActorType.ADMIN)
            throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "미디어 관리는 관리자만 할 수 있습니다.");
    }

    private static BusinessException invalid(String m) {
        return new BusinessException(ErrorCode.MEDIA_INPUT_INVALID, m);
    }

    private static BusinessException conflict(String m) {
        return new BusinessException(ErrorCode.MEDIA_STATE_CONFLICT, m);
    }
}
