package com.shop.product.media;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** 공개 주소 /media/** 는 정한 폴더의 파일만 내보낸다. DB 없음 */
class LocalMediaWebConfigTest {

    @TempDir Path root;

    @EnableWebMvc
    static class Web {}

    @Test
    @DisplayName("정한 폴더의 사진은 열리고, 저장소의 다른 폴더와 맨 위 파일은 이름과 상관없이 404")
    void onlyPublicFolders() throws Exception {
        for (String f : new String[]{"styles/1/a.jpg", "demo/a.webp", "editorial/a.webp", "exhibitions/a.jpg", "price-uploads/2026/a.xlsx", "other/a.jpg", "a.jpg"}) {
            Files.createDirectories(root.resolve(f).getParent());
            Files.writeString(root.resolve(f), "x");
        }
        try (var ctx = new AnnotationConfigWebApplicationContext()) {
            ctx.setServletContext(new MockServletContext());
            ctx.register(Web.class);
            ctx.addBeanFactoryPostProcessor(f -> f.registerSingleton("media", new LocalMediaWebConfig(props())));
            ctx.refresh();
            MockMvc mvc = MockMvcBuilders.webAppContextSetup(ctx).build();
            for (String ok : new String[]{"styles/1/a.jpg", "demo/a.webp", "editorial/a.webp", "exhibitions/a.jpg"}) assertThat(status(mvc, ok)).as(ok).isEqualTo(200);
            for (String no : new String[]{"price-uploads/2026/a.xlsx", "other/a.jpg", "a.jpg"}) assertThat(status(mvc, no)).as(no).isEqualTo(404);
        }
    }

    private static int status(MockMvc mvc, String path) throws Exception {
        return mvc.perform(get("/media/" + path)).andReturn().getResponse().getStatus();
    }

    private MediaProperties props() {
        return new MediaProperties("local", root.toString(), 1000, 1000);
    }
}
