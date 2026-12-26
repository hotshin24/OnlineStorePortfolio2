package com.shop.review.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.media.LocalMediaStorage;
import com.shop.product.media.MediaProperties;
import com.shop.product.media.MediaStorage;
import com.shop.review.domain.ReviewRows.Media;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.UncheckedIOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReviewPhotoMissingTest {
    @TempDir Path root;

    @Test
    void absentLocalFileUsesTheExistingNotFoundResponse() {
        var storage = new LocalMediaStorage(new MediaProperties("local", root.toString(), 1024, 1024));
        var store = new ReviewPhotoStore(null, storage, null, null);
        var media = new Media();
        media.fileUrl = "review/2026/11/1/1.jpg";
        assertThatThrownBy(() -> store.read(media)).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.code()).isEqualTo(ErrorCode.REVIEW_NOT_FOUND));
    }

    @Test
    void otherIoFailuresAreNotDisguisedAsMissingPhotos() {
        var storage = mock(MediaStorage.class);
        var failure = new UncheckedIOException(new AccessDeniedException("review/denied.jpg"));
        when(storage.read("review/denied.jpg")).thenThrow(failure);
        var media = new Media();
        media.fileUrl = "review/denied.jpg";
        assertThatThrownBy(() -> new ReviewPhotoStore(null, storage, null, null).read(media)).isSameAs(failure);
    }
}
