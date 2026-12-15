package com.shop.admin;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({AdminProperties.class, com.shop.admin.query.AdminQueryProperties.class,
        com.shop.admin.query.AuditProperties.class})
public class AdminConfig {
}
