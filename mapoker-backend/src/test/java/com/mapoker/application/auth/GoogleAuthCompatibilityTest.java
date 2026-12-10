package com.mapoker.application.auth;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.mapoker.application.ports.UserAuthIdentityRepository;
import com.mapoker.application.ports.UserRepository;
import com.mapoker.application.wallet.WalletService;
import com.mapoker.infrastructure.config.GoogleProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.ObjectProvider;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

// Google library owns signature, expiry and cryptographic audience validation.
class GoogleAuthCompatibilityTest {
    private static final String CLIENT_ID = "compatibility-client";
    private static final String TOKEN = "test-token";

    private final UserRepository users = mock(UserRepository.class);
    private final UserAuthIdentityRepository identities = mock(UserAuthIdentityRepository.class);
    private final WalletService wallet = mock(WalletService.class);
    private final GoogleIdTokenVerifier verifier = mock(GoogleIdTokenVerifier.class);

    @Test
    void setsConfiguredAudienceAndRegistersUserFromVerifiedPayload() throws Exception {
        var payload = new GoogleIdToken.Payload();
        payload.setSubject("provider-subject");
        payload.set("name", "  Test   Player  ");
        payload.set("picture", "https://example.test/avatar.png");
        var token = mock(GoogleIdToken.class);
        when(token.getPayload()).thenReturn(payload);
        when(verifier.verify(TOKEN)).thenReturn(token);
        var created = new User(7L, "public-test", "Test Player", "0001",
                "https://example.test/avatar.png", LocalDateTime.of(2026, 1, 1, 0, 0));
        when(identities.findByProviderAndProviderUserId(AuthProvider.GOOGLE, "provider-subject"))
                .thenReturn(Optional.empty());
        when(users.createWithGoogle(eq("Test Player"), anyString(), eq(created.avatarUrl()))).thenReturn(created);

        withVerifier(service -> {
            var result = service.loginWithGoogle(TOKEN);
            assertThat(result.user()).isEqualTo(created);
            assertThat(result.isNewUser()).isTrue();
        });

        verify(identities).create(7L, AuthProvider.GOOGLE, "provider-subject");
        verify(wallet).initializeWallet("public-test");
    }

    @Test
    void rejectsNullVerificationResult() throws Exception {
        when(verifier.verify(TOKEN)).thenReturn(null);

        withVerifier(service -> assertThatThrownBy(() -> service.loginWithGoogle(TOKEN))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid Google ID token"));

        verifyNoInteractions(users, identities, wallet);
    }

    @ParameterizedTest
    @MethodSource("verificationFailures")
    void rejectsVerificationExceptionsAndRetainsCause(Exception failure) throws Exception {
        when(verifier.verify(TOKEN)).thenThrow(failure);
        withVerifier(service -> assertThatThrownBy(() -> service.loginWithGoogle(TOKEN))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Google token verification failed: " + failure.getMessage())
                .hasCause(failure));

        verifyNoInteractions(users, identities, wallet);
    }

    static List<Exception> verificationFailures() {
        return List.of(new IOException("unavailable"), new GeneralSecurityException("verification error"));
    }

    private void withVerifier(Consumer<GoogleAuthService> exercise) throws Exception {
        try (var builders = mockConstruction(GoogleIdTokenVerifier.Builder.class, (builder, context) -> {
            when(builder.setAudience(anyCollection())).thenReturn(builder);
            when(builder.build()).thenReturn(verifier);
        })) {
            @SuppressWarnings("unchecked")
            ObjectProvider<WalletService> wallets = mock(ObjectProvider.class);
            when(wallets.getIfAvailable()).thenReturn(wallet);
            exercise.accept(new GoogleAuthService(new GoogleProperties(CLIENT_ID), users, identities, wallets));
            assertThat(builders.constructed()).hasSize(1);
            verify(builders.constructed().getFirst()).setAudience(List.of(CLIENT_ID));
            verify(verifier).verify(TOKEN);
        }
    }
}
