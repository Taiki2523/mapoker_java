package com.mapoker.infrastructure.config;

import com.mapoker.application.table.TableResolutionPolicy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * {@code local} プロファイルでは、開発用の単体ゲーム（{@code /v1/games}）も卓として扱う。
 */
@Configuration
public class TableResolutionConfig {

    @Bean
    @Profile("local")
    public TableResolutionPolicy localTableResolutionPolicy() {
        return () -> false;
    }

    @Bean
    @Profile("!local")
    public TableResolutionPolicy registeredTableResolutionPolicy() {
        return () -> true;
    }
}
