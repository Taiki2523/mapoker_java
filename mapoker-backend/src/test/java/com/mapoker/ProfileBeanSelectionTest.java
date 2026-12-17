package com.mapoker;

import com.mapoker.application.ports.GameRepository;
import com.mapoker.application.ports.HandHistoryRepository;
import com.mapoker.application.ports.OfflinePlayerRepository;
import com.mapoker.application.ports.UserAuthIdentityRepository;
import com.mapoker.application.ports.UserRepository;
import com.mapoker.application.ports.UserTableHistoryRepository;
import com.mapoker.application.ports.WalletRepository;
import com.mapoker.application.table.TableResolutionPolicy;
import com.mapoker.application.wallet.WalletService;
import com.mapoker.infrastructure.config.RateLimitConfig;
import com.mapoker.infrastructure.persistence.InMemoryGameRepository;
import com.mapoker.infrastructure.persistence.InMemoryHandHistoryRepository;
import com.mapoker.infrastructure.persistence.InMemoryOfflinePlayerRepository;
import com.mapoker.infrastructure.persistence.InMemoryUserAuthIdentityRepository;
import com.mapoker.infrastructure.persistence.InMemoryUserRepository;
import com.mapoker.infrastructure.persistence.InMemoryUserTableHistoryRepository;
import com.mapoker.infrastructure.persistence.PostgresGameRepository;
import com.mapoker.infrastructure.persistence.PostgresHandHistoryRepository;
import com.mapoker.infrastructure.persistence.PostgresOfflinePlayerRepository;
import com.mapoker.infrastructure.persistence.PostgresUserAuthIdentityRepository;
import com.mapoker.infrastructure.persistence.PostgresUserRepository;
import com.mapoker.infrastructure.persistence.PostgresUserTableHistoryRepository;
import com.mapoker.infrastructure.persistence.PostgresWalletRepository;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * プロファイルの組み合わせごとに、どの Bean が選ばれるかを固定する（Issue #204）。
 *
 * <ul>
 *   <li>{@code local}: インメモリのリポジトリ、DataSource と Flyway なし、認証なし、ウォレットなし</li>
 *   <li>{@code local,postgresql}: PostgreSQL のリポジトリとウォレット、Flyway あり、認証は local と同じく外れる</li>
 *   <li>{@code postgresql,production}: PostgreSQL のリポジトリ、認証とレートリミットあり</li>
 * </ul>
 *
 * PostgreSQL を使う組み合わせは Testcontainers で起動するため、Docker がない環境では飛ばされる。
 */
class ProfileBeanSelectionTest {

    private static final Map<Class<?>, Class<?>> IN_MEMORY = Map.of(
            GameRepository.class, InMemoryGameRepository.class,
            HandHistoryRepository.class, InMemoryHandHistoryRepository.class,
            OfflinePlayerRepository.class, InMemoryOfflinePlayerRepository.class,
            UserAuthIdentityRepository.class, InMemoryUserAuthIdentityRepository.class,
            UserRepository.class, InMemoryUserRepository.class,
            UserTableHistoryRepository.class, InMemoryUserTableHistoryRepository.class);

    private static final Map<Class<?>, Class<?>> POSTGRES = Map.of(
            GameRepository.class, PostgresGameRepository.class,
            HandHistoryRepository.class, PostgresHandHistoryRepository.class,
            OfflinePlayerRepository.class, PostgresOfflinePlayerRepository.class,
            UserAuthIdentityRepository.class, PostgresUserAuthIdentityRepository.class,
            UserRepository.class, PostgresUserRepository.class,
            UserTableHistoryRepository.class, PostgresUserTableHistoryRepository.class,
            WalletRepository.class, PostgresWalletRepository.class);

    /** 各ポートの実装が 1 つだけ登録され、期待どおりのクラスであること。 */
    private static void assertRepositories(ApplicationContext ctx, Map<Class<?>, Class<?>> expected) {
        expected.forEach((port, impl) -> {
            var beans = ctx.getBeansOfType(port);
            assertThat(beans).as(port.getSimpleName()).hasSize(1);
            assertThat(beans.values().iterator().next())
                    .as(port.getSimpleName())
                    .isInstanceOf(impl);
        });
    }

    /** local の認証なし構成（全許可のフィルタチェーン、レートリミットなし、単体ゲームも卓扱い）であること。 */
    private static void assertLocalSecurity(ApplicationContext ctx) {
        assertThat(ctx.containsBean("localSecurityFilterChain")).isTrue();
        assertThat(ctx.containsBean("defaultSecurityFilterChain")).isFalse();
        assertThat(ctx.getBeansOfType(SecurityFilterChain.class)).hasSize(1);
        assertThat(ctx.getBeansOfType(RateLimitConfig.class)).isEmpty();
        assertThat(ctx.getBean(TableResolutionPolicy.class).registeredTablesOnly())
                .isFalse();
    }

    /**
     * application.properties の共通部分がどの組み合わせでも読まれ、DB 除外は local 単独だけに効くこと。
     * 区切り行（#---）の直後にコメントを置くと区切りと認識されず、ファイル全体が local 単独でしか読まれなくなる。
     */
    private static void assertCommonProperties(ApplicationContext ctx, boolean excludesDatabase) {
        Environment env = ctx.getEnvironment();
        assertThat(env.getProperty("spring.application.name")).isEqualTo("mapoker-backend");
        assertThat(env.getProperty("spring.jackson.deserialization.accept-float-as-int"))
                .isEqualTo("false");
        assertThat(env.containsProperty("spring.autoconfigure.exclude")).isEqualTo(excludesDatabase);
    }

    @Nested
    @SpringBootTest(classes = MapokerApplication.class)
    @ActiveProfiles("local")
    class Local {
        @Autowired
        ApplicationContext ctx;

        @Test
        void usesInMemoryRepositoriesWithoutDatabase() {
            assertRepositories(ctx, IN_MEMORY);
            assertThat(ctx.getBeansOfType(DataSource.class)).isEmpty();
            assertThat(ctx.getBeansOfType(Flyway.class)).isEmpty();
            assertThat(ctx.getBeansOfType(WalletRepository.class)).isEmpty();
            assertThat(ctx.getBeansOfType(WalletService.class)).isEmpty();
            assertLocalSecurity(ctx);
            assertCommonProperties(ctx, true);
        }
    }

    @Nested
    @SpringBootTest(classes = MapokerApplication.class)
    @Import(TestcontainersConfiguration.class)
    @ActiveProfiles({"local", "postgresql"})
    @Testcontainers(disabledWithoutDocker = true)
    class LocalWithPostgresql {
        @Autowired
        ApplicationContext ctx;

        @Test
        void usesPostgresRepositoriesWithLocalSecurity() {
            assertRepositories(ctx, POSTGRES);
            assertThat(ctx.getBeansOfType(DataSource.class)).hasSize(1);
            assertThat(ctx.getBeansOfType(Flyway.class)).hasSize(1);
            assertThat(ctx.getBeansOfType(WalletService.class)).hasSize(1);
            assertLocalSecurity(ctx);
            assertCommonProperties(ctx, false);
        }
    }

    @Nested
    @SpringBootTest(classes = MapokerApplication.class)
    @Import(TestcontainersConfiguration.class)
    @ActiveProfiles({"postgresql", "production"})
    @Testcontainers(disabledWithoutDocker = true)
    class PostgresqlProduction {
        @Autowired
        ApplicationContext ctx;

        @Test
        void usesPostgresRepositoriesWithAuthentication() {
            assertRepositories(ctx, POSTGRES);
            assertThat(ctx.getBeansOfType(DataSource.class)).hasSize(1);
            assertThat(ctx.getBeansOfType(Flyway.class)).hasSize(1);
            assertThat(ctx.getBeansOfType(WalletService.class)).hasSize(1);
            assertThat(ctx.containsBean("defaultSecurityFilterChain")).isTrue();
            assertThat(ctx.containsBean("localSecurityFilterChain")).isFalse();
            assertThat(ctx.getBeansOfType(RateLimitConfig.class)).hasSize(1);
            assertThat(ctx.getBean(TableResolutionPolicy.class).registeredTablesOnly())
                    .isTrue();
            assertCommonProperties(ctx, false);
        }
    }
}
