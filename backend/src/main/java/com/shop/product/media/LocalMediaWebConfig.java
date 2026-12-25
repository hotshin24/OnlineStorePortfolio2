package com.shop.product.media;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Path;
import java.util.List;

/**
 * 로컬 저장소의 미디어 파일을 /media/** 로 내보낸다 (구현 IM-337 A·IM-343 A). MEDIA_URL은 저장소 상대 경로라 화면은 /media/ + MEDIA_URL로 부른다.
 * 운영 저장소(배포 단계)는 CDN이 내보내므로 storage = local일 때만 켠다. 경로는 보안 체인의 나머지 경로(permitAll)에 든다.
 * 로그인 없이 열리므로 아래에 적은 폴더만 내보낸다. 가격 변경 엑셀 원본처럼 공개하지 않는 파일은 관리자 API로만 내려받는다 (구현 IM-779 A).
 * 새 폴더에 저장하는 파일은 여기 적기 전에는 열리지 않는다.
 */
@Configuration
@ConditionalOnProperty(prefix = "shop.product.media", name = "storage", havingValue = "local", matchIfMissing = true)
public class LocalMediaWebConfig implements WebMvcConfigurer {

    /** 공개하는 폴더: 상품 사진·영상(StyleMediaService), 데모 상품 사진, 데모 메인 사진, 기획전 이미지 */
    static final List<String> PUBLIC_FOLDERS = List.of("styles", "demo", "editorial", "exhibitions", "contents");

    private final MediaProperties props;

    public LocalMediaWebConfig(MediaProperties props) {
        this.props = props;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        Path root = Path.of(props.root()).toAbsolutePath().normalize();
        for (String folder : PUBLIC_FOLDERS) {
            String location = root.resolve(folder).toUri().toString();
            registry.addResourceHandler("/media/" + folder + "/**").addResourceLocations(location.endsWith("/") ? location : location + "/");
        }
    }
}
