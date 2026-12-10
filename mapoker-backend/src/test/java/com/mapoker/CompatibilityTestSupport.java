package com.mapoker;

import com.mapoker.application.auth.GoogleAuthService;
import com.mapoker.application.auth.UserService;
import com.mapoker.application.game.GameActionService;
import com.mapoker.application.game.GameLifecycleService;
import com.mapoker.application.game.GameReadService;
import com.mapoker.application.history.HandHistoryService;
import com.mapoker.application.history.UserTableHistoryService;
import com.mapoker.application.ports.UserRepository;
import com.mapoker.application.table.OfflineSessionService;
import com.mapoker.application.table.TableLifecycleService;
import com.mapoker.application.table.TableMembershipService;
import com.mapoker.application.table.TableQueryService;
import com.mapoker.application.wallet.WalletService;
import com.mapoker.infrastructure.config.CorsProperties;
import com.mapoker.infrastructure.config.GameProperties;
import com.mapoker.infrastructure.config.SecurityConfig;
import com.mapoker.infrastructure.config.WebSocketConfig;
import com.mapoker.infrastructure.config.WebSocketSecurityConfigProd;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.websocket.servlet.WebSocketMessagingAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;

public final class CompatibilityTestSupport {

    private CompatibilityTestSupport() {}

    @WebMvcTest(properties = "avatar.storage-path=${java.io.tmpdir}")
    @ActiveProfiles("postgresql")
    @Import({SecurityConfig.class, WebSocketConfig.class, WebSocketSecurityConfigProd.class})
    @ImportAutoConfiguration(WebSocketMessagingAutoConfiguration.class)
    @EnableConfigurationProperties({CorsProperties.class, GameProperties.class})
    public abstract static class Mvc {
        @Autowired protected MockMvc mvc;

        @MockitoBean protected GoogleAuthService google;
        @MockitoBean protected UserService users;
        @MockitoBean protected UserRepository userRepository;
        @MockitoBean protected GameReadService gameRead;
        @MockitoBean protected GameLifecycleService gameLifecycle;
        @MockitoBean protected GameActionService gameAction;
        @MockitoBean protected TableQueryService tables;
        @MockitoBean protected TableLifecycleService tableLifecycle;
        @MockitoBean protected TableMembershipService tableMembership;
        @MockitoBean protected OfflineSessionService offline;
        @MockitoBean protected UserTableHistoryService tableHistory;
        @MockitoBean protected HandHistoryService handHistory;
        @MockitoBean protected WalletService wallets;
    }

    @SpringBootTest(classes = MapokerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
    @ActiveProfiles("local")
    public abstract static class LocalServer {
        @LocalServerPort protected int port;
        @MockitoBean protected GoogleAuthService google;
    }

    @SpringBootTest(classes = MapokerApplication.class)
    @Import(TestcontainersConfiguration.class)
    @ActiveProfiles("postgresql")
    @Testcontainers(disabledWithoutDocker = true)
    public abstract static class Postgres {}
}
