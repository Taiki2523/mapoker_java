package com.mapoker.interfaces.http;

import com.jayway.jsonpath.JsonPath;
import com.mapoker.CompatibilityTestSupport;
import com.mapoker.application.auth.GoogleAuthService.LoginResult;
import com.mapoker.application.auth.User;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthCsrfCompatibilityTest extends CompatibilityTestSupport.Mvc {
    private static final String LOGIN_BODY = """
            {"idToken":"test-token"}
            """;

    @Test
    void loginRotatesSessionAndCsrfAndLogoutInvalidatesSession() throws Exception {
        mvc.perform(get("/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(""));
        var initial = getCsrf(get("/v1/auth/csrf"));
        var session = (MockHttpSession) initial.getRequest().getSession(false);
        assertThat(session).isNotNull();
        String preLoginId = session.getId();
        String preLoginToken = token(initial);

        mvc.perform(login().session(session)).andExpect(status().isForbidden());
        mvc.perform(login().session(session).header("X-CSRF-TOKEN", "invalid"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(google);

        var player = new User(1L, "public-player", "player", "0001", null, LocalDateTime.of(2026, 1, 2, 3, 4));
        when(google.loginWithGoogle("test-token")).thenReturn(new LoginResult(player, true));
        when(users.getByPublicId("public-player")).thenReturn(player);
        mvc.perform(login().session(session).header("X-CSRF-TOKEN", preLoginToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.public_id").value("public-player"))
                .andExpect(jsonPath("$.new_user").value(true));
        assertThat(session.getId()).isNotEqualTo(preLoginId);

        mvc.perform(get("/v1/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.public_id").value("public-player"))
                .andExpect(jsonPath("$.new_user").value(false));
        var fresh = getCsrf(get("/v1/auth/csrf").session(session));
        mvc.perform(post("/v1/auth/logout").session(session).header("X-CSRF-TOKEN", preLoginToken))
                .andExpect(status().isForbidden());
        mvc.perform(post("/v1/auth/logout").session(session).header("X-CSRF-TOKEN", token(fresh)))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void permitsCredentialedPreflightFromConfiguredOrigin() throws Exception {
        mvc.perform(options("/v1/auth/me/username")
                        .header("Origin", "http://localhost:3000")
                        .header("Access-Control-Request-Method", "PATCH")
                        .header("Access-Control-Request-Headers", "Content-Type, X-CSRF-TOKEN"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"))
                .andExpect(header().string("Access-Control-Allow-Methods", "GET,POST,PUT,PATCH,DELETE,OPTIONS"))
                .andExpect(header().string("Access-Control-Allow-Headers", containsString("Content-Type")))
                .andExpect(header().string("Access-Control-Allow-Headers", containsString("X-CSRF-TOKEN")));
        for (String origin : new String[]{"https://untrusted.example", "http://localhost:3001"}) {
            mvc.perform(options("/v1/auth/google").header("Origin", origin)
                            .header("Access-Control-Request-Method", "POST"))
                    .andExpect(status().isForbidden())
                    .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
        }
    }

    private MvcResult getCsrf(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.headerName").value("X-CSRF-TOKEN"))
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andReturn();
    }

    private static String token(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.token");
    }

    private static MockHttpServletRequestBuilder login() {
        return post("/v1/auth/google").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY);
    }
}

class LocalAuthCsrfCompatibilityTest extends CompatibilityTestSupport.LocalServer {

    @Test
    void localAllowsAnonymousChangesWithoutCsrfAndUsesConfiguredSessionCookie() throws Exception {
        var player = new User(1L, "public-player", "player", "0001", null, LocalDateTime.of(2026, 1, 2, 3, 4));
        when(google.loginWithGoogle("test-token")).thenReturn(new LoginResult(player, false));

        try (var client = HttpClient.newHttpClient()) {
            var games = client.send(request("/v1/games").GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(games.statusCode()).isEqualTo(200);

            var csrf = client.send(request("/v1/auth/csrf").GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(csrf.statusCode()).isEqualTo(200);
            assertThat(csrf.headers().firstValue("Cache-Control")).contains("no-store");
            var json = JsonPath.parse(csrf.body());
            assertThat((Object) json.read("$.headerName")).isNull();
            assertThat((Object) json.read("$.token")).isNull();

            var login = client.send(request("/v1/auth/google")
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString("""
                                    {"idToken":"test-token"}
                                    """)).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(login.statusCode()).isEqualTo(200);
            assertThat(login.headers().allValues("Set-Cookie")).anySatisfy(cookie ->
                    assertThat(cookie).startsWith("JSESSIONID=").contains("; Secure", "; HttpOnly", "; SameSite=Lax"));
        }
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).timeout(Duration.ofSeconds(5));
    }
}
