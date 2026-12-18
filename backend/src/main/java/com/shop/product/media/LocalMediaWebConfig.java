package com.shop.product.media;

import org.springframework.core.io.Resource;
import org.springframework.web.servlet.resource.PathResourceResolver;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Path;

/**
 * 로컬 저장소의 미디어 파일을 /media/** 로 내보낸다 (구현 IM-337 A·IM-343 A). MEDIA_URL은 저장소 상대 경로라 화면은 /media/ + MEDIA_URL로 부른다.
 * 운영 저장소(배포 단계)는 CDN이 내보내므로 storage = local일 때만 켠다. 경로는 보안 체인의 나머지 경로(permitAll)에 든다.
 */
@Configuration
@ConditionalOnProperty(prefix = "shop.product.media", name = "storage", havingValue = "local", matchIfMissing = true)
public class LocalMediaWebConfig implements WebMvcConfigurer {

    private final MediaProperties props;

    public LocalMediaWebConfig(MediaProperties props) {
        this.props = props;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String root = Path.of(props.root()).toAbsolutePath().normalize().toUri().toString();
        // 가격 변경 엑셀 원본은 공개 경로로 내보내지 않는다. 관리자 API로만 내려받는다 (구현 IM-779 A 반영 해석)
        registry.addResourceHandler("/media/price-uploads/**").resourceChain(false).addResolver(new PathResourceResolver() {
            @Override
            protected Resource getResource(String resourcePath, Resource location) {
                return null;
            }
        });
        registry.addResourceHandler("/media/**").addResourceLocations(root.endsWith("/") ? root : root + "/");
    }
}
