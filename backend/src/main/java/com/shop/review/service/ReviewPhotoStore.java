package com.shop.review.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.media.MediaStorage;
import com.shop.review.ReviewPolicy;
import com.shop.review.domain.ReviewRows.Media;
import com.shop.review.mapper.ReviewMapper;
import com.shop.common.photo.PhotoException;
import com.shop.common.photo.PhotoSanitizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 상품평 사진 파일. 트랜잭션 밖에서만 부른다: 그림을 푸는 동안 DB 연결과 잠금을 쥐지 않기 위해서다.
 * 파일은 `reviews/{무작위}.jpg`에 두고 정적 주소(/media/**)로 열지 않는다. 고객에게는 상태를 확인하는 API로만 나간다.
 */
@Component
public class ReviewPhotoStore {

    private static final Logger log = LoggerFactory.getLogger(ReviewPhotoStore.class);

    private final PhotoSanitizer sanitizer;
    private final MediaStorage storage;
    private final ReviewPolicy policy;
    private final ReviewMapper mapper;

    public ReviewPhotoStore(PhotoSanitizer sanitizer, MediaStorage storage, ReviewPolicy policy, ReviewMapper mapper) {
        this.sanitizer = sanitizer;
        this.storage = storage;
        this.policy = policy;
        this.mapper = mapper;
    }

    /** 검사하고 새 그림으로 저장한다. 한 장이라도 받을 수 없으면 앞에서 저장한 것까지 지우고 거절한다. photoIndex는 이번에 보낸 사진의 순서(0부터) */
    List<Media> save(List<MultipartFile> files) {
        if (files.size() > policy.photoMax())
            throw new BusinessException(ErrorCode.REVIEW_PHOTO_INVALID, "사진은 " + policy.photoMax() + "장까지입니다.", Map.of("reason", "TOO_MANY"));
        int maxBytes = Math.min(policy.photoMaxBytes(), PhotoSanitizer.MAX_BYTES);
        for (int i = 0; i < files.size(); i++) if (files.get(i).getSize() > maxBytes) throw invalid(PhotoException.Reason.TOO_LARGE, i);
        List<Media> saved = new ArrayList<>();
        try {
            for (int i = 0; i < files.size(); i++) saved.add(one(files.get(i), i));
            return saved;
        } catch (RuntimeException e) {
            discard(saved);
            throw e;
        }
    }

    private Media one(MultipartFile f, int index) {
        PhotoSanitizer.Photo p;
        try {
            p = sanitizer.sanitize(f.getBytes());
        } catch (PhotoException e) {
            throw invalid(e.reason, index);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        String name = UUID.randomUUID().toString().replace("-", "");
        Media m = new Media();
        m.fileUrl = storage.put("reviews/" + name.substring(0, 2) + "/" + name + ".jpg", p.jpeg()).path();
        m.fileSha256Hash = p.sha256();
        m.fileSizeByteVal = p.jpeg().length;
        m.widthPixelVal = p.width();
        m.heightPixelVal = p.height();
        return m;
    }

    /** 저장이 되돌려져 가리키는 행이 없는 파일. 지우지 못해도 요청의 결과는 바꾸지 않는다 */
    void discard(List<Media> files) {
        for (Media m : files) {
            try {
                storage.delete(m.fileUrl);
            } catch (RuntimeException e) {
                log.warn("되돌린 상품평 사진 파일을 지우지 못함: {}", m.fileUrl, e);
            }
        }
    }

    /**
     * 뺀 사진의 파일을 지우고 행을 지운다. 커밋 뒤에 부르고, 실패한 것은 정리 배치가 다시 지운다. 고객에게는 이미 보이지 않는다.
     * @return 지운 수
     */
    int purge(LocalDateTime due, Long reviewId, int limit) {
        int done = 0;
        for (Media m : mapper.findRemovedMedia(due, reviewId, limit)) {
            try {
                storage.delete(m.fileUrl);
                done += mapper.deleteMedia(m.reviewMediaId);   // 파일이 먼저: 행이 남아 있어야 다시 지울 수 있다
            } catch (RuntimeException e) {
                log.warn("뺀 상품평 사진을 지우지 못함. 정리 배치가 다시 지움: 사진 {}", m.reviewMediaId, e);
            }
        }
        return done;
    }

    byte[] read(Media m) {
        try {
            return storage.read(m.fileUrl);
        } catch (java.io.UncheckedIOException e) {
            if (e.getCause() instanceof java.nio.file.NoSuchFileException || e.getCause() instanceof java.io.FileNotFoundException)
                throw new BusinessException(ErrorCode.REVIEW_NOT_FOUND, "사진이 없습니다.");
            throw e;
        }
    }

    private static BusinessException invalid(PhotoException.Reason reason, int index) {
        if (reason == PhotoException.Reason.BUSY) return new BusinessException(ErrorCode.REVIEW_PHOTO_BUSY, "사진을 처리하는 요청이 많습니다. 잠시 뒤 다시 올려 주세요.");
        String why = switch (reason) {
            case TYPE -> "JPG와 PNG 사진만 올릴 수 있습니다.";
            case TOO_LARGE -> "사진 한 장의 크기가 한도를 넘습니다.";
            case TOO_MANY_PIXELS -> "사진이 너무 크거나 너무 길쭉합니다.";
            case BROKEN, BUSY -> "열 수 없는 사진입니다.";
        };
        return new BusinessException(ErrorCode.REVIEW_PHOTO_INVALID, why, Map.of("reason", reason.name(), "photoIndex", index));
    }
}
