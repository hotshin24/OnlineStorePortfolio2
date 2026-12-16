package com.shop.product;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(com.shop.product.media.MediaProperties.class)
public class ProductConfig {
}
