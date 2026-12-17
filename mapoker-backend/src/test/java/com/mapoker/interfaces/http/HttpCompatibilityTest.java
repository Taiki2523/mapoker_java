package com.mapoker.interfaces.http;

import com.mapoker.CompatibilityTestSupport;
import com.mapoker.application.auth.User;
import com.mapoker.application.game.ActionRecord;
import com.mapoker.application.game.GameLifecycleService.PlayerInput;
import com.mapoker.application.history.HandHistoryEntry;
import com.mapoker.application.history.HandHistoryEntry.PlayerSnapshot;
import com.mapoker.application.table.OfflineSessionService.PlayerSummary;
import com.mapoker.application.table.OfflineSessionService.SeatResult;
import com.mapoker.application.table.TableMemberRecord;
import com.mapoker.application.table.TableRecord;
import com.mapoker.application.table.TableMembershipService.JoinResult;
import com.mapoker.application.wallet.WalletEntry;
import com.mapoker.application.wallet.WalletLedgerEntry;
import com.mapoker.application.wallet.WalletService.NextClaimTimes;
import com.mapoker.domain.card.Card;
import com.mapoker.domain.card.Rank;
import com.mapoker.domain.game.GameState;
import com.mapoker.domain.game.GameStatus;
import com.mapoker.domain.game.OddChipRule;
import com.mapoker.domain.game.Player;
import com.mapoker.domain.game.ShowdownResult;
import com.mapoker.domain.hand.HandRank;
import com.mapoker.domain.hand.HandValue;
import com.mapoker.domain.rules.ActionType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class HttpCompatibilityTest extends CompatibilityTestSupport.Mvc {
    private static final Instant TIME = Instant.parse("2026-01-02T03:04:05Z");
    private static final String PUBLIC_ID = "public-player";
    private static final User PLAYER = new User(
            1L, PUBLIC_ID, "player", "0001", null, LocalDateTime.of(2026, 1, 2, 3, 4));

    @Autowired @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping requestMappingHandlerMapping;

    @Test
    void registersAllControllerRoutes() throws Exception {
        List<String> expected = new ClassPathResource("compatibility/routes.txt").getContentAsString(
                        StandardCharsets.UTF_8).lines()
                .map(line -> line.split("#", 2)[0].strip())
                .filter(line -> !line.isEmpty())
                .toList();

        var actual = requestMappingHandlerMapping.getHandlerMethods().entrySet().stream()
                .filter(entry -> entry.getValue().getBeanType().getName().startsWith("com.mapoker.interfaces.http."))
                .flatMap(entry -> {
                    var mapping = entry.getKey();
                    assertThat(mapping.getMethodsCondition().getMethods())
                            .as("HTTP methods for %s", mapping).isNotEmpty();
                    return mapping.getMethodsCondition().getMethods().stream()
                            .flatMap(method -> mapping.getPatternValues().stream().map(path -> method + " " + path));
                })
                .toList();

        assertThat(actual).containsExactlyInAnyOrderElementsOf(expected);
    }

    @Test
    void createsAndListsGamesUsingWireNamesAndEnumLabels() throws Exception {
        GameState game = GameState.newStandaloneGame(List.of(new Player("first", 100), new Player("second", 100)),
                0, 10, new Random(42), OddChipRule.BUTTON_LEFT);
        game.setId("game");
        when(gameLifecycle.createGame(List.of(new PlayerInput("first", 100), new PlayerInput("second", 100)),
                0, 10, 42L, OddChipRule.BUTTON_LEFT)).thenReturn(game);
        when(gameRead.listGames()).thenReturn(List.of(game()));

        mvc.perform(json(post("/v1/games"), """
                        {"players":[{"id":"first","stack":100},{"id":"second","stack":100}],
                         "button_index":0,"big_blind":10,"seed":42,"odd_chip_rule":"button_left"}
                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value("game"))
                .andExpect(jsonPath("$.current_player").isNumber())
                .andExpect(jsonPath("$.big_blind").value(10))
                .andExpect(jsonPath("$.status").value("finished"))
                .andExpect(jsonPath("$.street").value("preflop"))
                .andExpect(jsonPath("$.odd_chip_rule").value("button_left"))
                .andExpect(jsonPath("$.community").isArray())
                .andExpect(jsonPath("$.last_showdown").value(nullValue()));

        mvc.perform(get("/v1/games").with(user(PUBLIC_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].players[0].hole").value(nullValue()))
                .andExpect(jsonPath("$[0].players[0].all_in").value(false));
    }

    @Test
    void serializesBothCurrentHandShapesForAuthenticatedViewer() throws Exception {
        var game = game();
        game.getPlayers().get(1).setHole(new Card[] {Card.parse("KC"), Card.parse("KD")});
        when(gameRead.getGame("game")).thenReturn(game);
        when(tables.findSeatIndexByPublicId("game", PUBLIC_ID)).thenReturn(1);
        when(tables.getTable("game")).thenReturn(table("ring"));

        mvc.perform(get("/v1/games/game").with(user(PUBLIC_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.players[0].current_hand").value(nullValue()))
                .andExpect(jsonPath("$.players[1].current_hand")
                        .value(is(Map.of("kind", "pocket_pair", "ranks", List.of("K", "K")))));

        game.setCommunity(List.of(Card.parse("KH"), Card.parse("9D"), Card.parse("5H")));
        mvc.perform(get("/v1/games/game").param("viewer_index", "0").with(user(PUBLIC_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.players[0].current_hand").value(nullValue()))
                .andExpect(jsonPath("$.players[1].current_hand")
                        .value(is(Map.of("rank", "ThreeOfAKind", "kickers", List.of("K", "9", "5")))));
    }

    @Test
    void showsOwnCardsDuringPlayAndRevealsCardsAtShowdown() throws Exception {
        var game = game();
        when(gameRead.getGame("game")).thenReturn(game);
        when(tables.findSeatIndexByPublicId("game", PUBLIC_ID)).thenReturn(1);
        when(tables.getTable("game")).thenReturn(table("ring"));
        mvc.perform(get("/v1/games/game").param("viewer_index", "0").with(user(PUBLIC_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.players[0].hole").value(nullValue()))
                .andExpect(jsonPath("$.players[1].hole[0]").value("KC"))
                .andExpect(jsonPath("$.players[1].hole[1]").value("QD"));
        mvc.perform(get("/v1/games/game").param("spectator", "1").with(user(PUBLIC_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.players[1].hole").value(nullValue()));

        game.getPlayers().getFirst().setFolded(true);
        game.setStatus(GameStatus.SHOWDOWN);
        mvc.perform(get("/v1/games/game").with(user(PUBLIC_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("showdown"))
                .andExpect(jsonPath("$.players[0].folded").value(true))
                .andExpect(jsonPath("$.players[0].hole").value(nullValue()))
                .andExpect(jsonPath("$.players[1].hole[0]").value("KC"));

        game.setStatus(GameStatus.FINISHED);
        game.setLastShowdown(new ShowdownResult(List.of(1),
                new HandValue(HandRank.ONE_PAIR, List.of(Rank.KING)), List.of(15)));
        mvc.perform(post("/v1/games/game/showdown").with(user(PUBLIC_ID)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("finished"))
                .andExpect(jsonPath("$.last_showdown.winners[0]").value(1))
                .andExpect(jsonPath("$.last_showdown.best_hand.rank").value("OnePair"))
                .andExpect(jsonPath("$.last_showdown.best_hand.kickers[0]").value("K"))
                .andExpect(jsonPath("$.last_showdown.payouts[0]").value(15));
        verify(gameAction).resolveShowdown("game");
    }

    @Test
    void bindsHandStartStraddleAndActionRequests() throws Exception {
        var game = game();
        when(tables.getTable("game")).thenReturn(table("ring"));
        when(tables.findSeatIndexByPublicId("game", PUBLIC_ID)).thenReturn(1);
        when(tableLifecycle.startHand("game", 10, true)).thenReturn(game);
        when(gameAction.applyAction("game", 1, ActionType.CALL, 0)).thenReturn(game);
        when(gameRead.getActions("game")).thenReturn(List.of(new ActionRecord(1, 1, ActionType.CALL, 0)));

        mvc.perform(json(post("/v1/games/game/start"), """
                        {"big_blind":10,"straddle":true}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("in_progress"));
        mvc.perform(json(post("/v1/games/game/straddle-intent"), """
                        {"straddle":true}
                        """))
                .andExpect(status().isOk())
                .andExpect(content().string(""));
        verify(tableLifecycle).setStraddleIntent("game", true);

        mvc.perform(json(post("/v1/games/game/actions"), """
                        {"player_index":1,"action":{"type":"call","amount":0}}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.players[1].hole[0]").value("KC"));
        // amount 省略時は 0（オートコール）として扱う（移行前の挙動）
        mvc.perform(json(post("/v1/games/game/actions"), """
                        {"player_index":1,"action":{"type":"call"}}
                        """))
                .andExpect(status().isOk());
        mvc.perform(get("/v1/games/game/actions").with(user(PUBLIC_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.actions[0].seq").value(1))
                .andExpect(jsonPath("$.actions[0].player_index").value(1))
                .andExpect(jsonPath("$.actions[0].type").value("call"))
                .andExpect(jsonPath("$.actions[0].amount").value(0))
                .andExpect(jsonPath("$.actions[0].label").doesNotHaveJsonPath());
    }

    @Test
    void mapsValidationMalformedNotFoundAndForbiddenErrors() throws Exception {
        when(gameRead.getGame("missing")).thenThrow(new NoSuchElementException("Game not found"));
        when(tables.getTable("game")).thenReturn(table("ring"));
        mvc.perform(get("/v1/games/missing").with(user(PUBLIC_ID)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"))
                .andExpect(jsonPath("$.error.message").value("Game not found"));
        mvc.perform(json(post("/v1/games/game/cashout"), "{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("invalid_request"))
                .andExpect(jsonPath("$.error.message").value("malformed request body"));
        mvc.perform(json(post("/v1/games/game/cashout").locale(Locale.ENGLISH), """
                        {"seat_index":-1}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("invalid_request"))
                .andExpect(jsonPath("$.error.message").value("seatIndex: must be greater than or equal to 0"));
        when(tables.findSeatIndexByPublicId("game", PUBLIC_ID)).thenReturn(1);
        mvc.perform(json(post("/v1/games/game/actions").with(user(PUBLIC_ID)), """
                        {"player_index":0,"action":{"type":"call","amount":0}}
                        """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("forbidden"))
                .andExpect(jsonPath("$.error.message").value("cannot act for another player"));
    }

    @Test
    void mapsAllOfflineSessionEndpoints() throws Exception {
        var member = new TableMemberRecord("guest", 1, TIME.toString());
        when(offline.seatPlayer("game", 1, "guest", 200, "invite")).thenReturn(new SeatResult(1, List.of(member)));
        when(offline.cashout("game", 1)).thenReturn(250);
        when(offline.getSessionSummary("game"))
                .thenReturn(List.of(new PlayerSummary(1, "guest", 200, 250, 50, true)));
        var state = game();
        state.setStatus(GameStatus.SHOWDOWN);
        state.setShowdownDeclarations(Map.of(1, true));
        when(tables.getTable("game")).thenReturn(table("offline"));
        when(gameRead.getGame("game")).thenReturn(state);

        mvc.perform(json(post("/v1/games/game/seat"), """
                        {"seat_index":1,"name":"guest","buy_in":200,"invite_code":"invite"}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seat_index").value(1))
                .andExpect(jsonPath("$.members[0].name").value("guest"))
                .andExpect(jsonPath("$.members[0].seat_index").value(1));
        mvc.perform(json(post("/v1/games/game/cashout"), """
                        {"seat_index":1}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cash_out").value(250));
        mvc.perform(get("/v1/games/game/session-summary").with(user(PUBLIC_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.table_id").value("game"))
                .andExpect(jsonPath("$.players[0].buy_in").value(200))
                .andExpect(jsonPath("$.players[0].cash_out").value(250))
                .andExpect(jsonPath("$.players[0].profit").value(50))
                .andExpect(jsonPath("$.players[0].settled").value(true));
        mvc.perform(json(post("/v1/games/game/showdown/declare"), """
                        {"player_index":1,"win":true}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.showdown_declarations['1']").value(true));
        verify(gameAction).declareOfflineResult("game", 1, true);
        mvc.perform(post("/v1/games/game/close-session").with(user(PUBLIC_ID)).with(csrf()))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        verify(offline).closeSession("game");
    }

    @Test
    void mapsWalletBalanceLedgerAndDailyBonus() throws Exception {
        when(wallets.getBalance(PUBLIC_ID)).thenReturn(new WalletEntry(PUBLIC_ID, 3_000_000_000L, TIME));
        when(wallets.getNextClaimTimes(PUBLIC_ID)).thenReturn(new NextClaimTimes(null), new NextClaimTimes(TIME));
        when(wallets.getLedger(PUBLIC_ID, 100)).thenReturn(List.of(
                new WalletLedgerEntry(7, PUBLIC_ID, 100, 1250, "daily_bonus", null, null, TIME)));

        mvc.perform(get("/v1/wallet").with(user(PUBLIC_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.chip_balance").value(3_000_000_000L))
                .andExpect(jsonPath("$.next_daily_bonus_at").value(nullValue()));
        mvc.perform(get("/v1/wallet/ledger").param("limit", "101").with(user(PUBLIC_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(7))
                .andExpect(jsonPath("$[0].delta").value(100))
                .andExpect(jsonPath("$[0].balance_after").value(1250))
                .andExpect(jsonPath("$[0].reason").value("daily_bonus"))
                .andExpect(jsonPath("$[0].reference_id").value(nullValue()))
                .andExpect(jsonPath("$[0].created_at").value("2026-01-02T03:04:05Z"));
        mvc.perform(post("/v1/wallet/daily-bonus").with(user(PUBLIC_ID)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.next_daily_bonus_at").value("2026-01-02T03:04:05Z"));
        verify(wallets).claimDailyBonus(PUBLIC_ID);
    }

    @Test
    void mapsAdminGrantSuccessAndPermissionError() throws Exception {
        String body = """
                {"target_username":"player","amount":250}
                """;
        when(userRepository.findByUsername("player")).thenReturn(Optional.of(PLAYER));
        when(wallets.getBalance(PUBLIC_ID)).thenReturn(new WalletEntry(PUBLIC_ID, 250, TIME));
        when(wallets.getNextClaimTimes(PUBLIC_ID)).thenReturn(new NextClaimTimes(null));
        doThrow(new AccessDeniedException("admin grant denied")).when(wallets).adminGrant("non-admin", "player", 250);

        mvc.perform(json(post("/v1/admin/wallet/grants"), body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.chip_balance").value(250));
        verify(wallets).adminGrant(PUBLIC_ID, "player", 250);

        mvc.perform(post("/v1/admin/wallet/grants").with(user("non-admin")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("forbidden"))
                .andExpect(jsonPath("$.error.message").value("admin grant denied"));
    }

    @Test
    void mapsProfileUpdateAndHandHistory() throws Exception {
        when(users.getByPublicId(PUBLIC_ID)).thenReturn(PLAYER);
        when(users.updateUsername(PUBLIC_ID, "player")).thenReturn(PLAYER);
        when(users.updateUsername(PUBLIC_ID, "taken")).thenThrow(new IllegalArgumentException("duplicate"));
        when(handHistory.listRecentForUser("player", 20)).thenReturn(List.of(
                new HandHistoryEntry("game", "hand", List.of(
                        new PlayerSnapshot("player", 0, 100, 120, false, List.of("??", "??"))),
                        List.of(0), 20, "river", TIME)));

        mvc.perform(get("/v1/auth/me").with(user(PUBLIC_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.public_id").value(PUBLIC_ID))
                .andExpect(jsonPath("$.discriminator").value("0001"))
                .andExpect(jsonPath("$.display_name").value("player#0001"))
                .andExpect(jsonPath("$.avatar_url").value(nullValue()))
                .andExpect(jsonPath("$.new_user").value(false));
        mvc.perform(json(patch("/v1/auth/me/username"), """
                        {"newUsername":"player"}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("player"));
        mvc.perform(json(patch("/v1/auth/me/username"), """
                        {"newUsername":"taken"}
                        """))
                .andExpect(status().isConflict())
                .andExpect(content().string(""));
        mvc.perform(get("/v1/auth/hand-history").with(user(PUBLIC_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].table_id").value("game"))
                .andExpect(jsonPath("$[0].hand_id").value("hand"))
                .andExpect(jsonPath("$[0].players[0].hole_cards[0]").value("??"))
                .andExpect(jsonPath("$[0].winners[0]").value(0))
                .andExpect(jsonPath("$[0].pot").value(20))
                .andExpect(jsonPath("$[0].street").value("river"))
                .andExpect(jsonPath("$[0].finished_at").value("2026-01-02T03:04:05Z"));
    }

    @Test
    void mapsTableDetailAndRoomMembership() throws Exception {
        var member = new TableMemberRecord("player", 1, TIME.toString());
        when(tables.getTable("game")).thenReturn(table("ring"));
        when(tables.getTableGame("game")).thenReturn(game());
        when(tables.getMembers("game")).thenReturn(List.of(member));
        when(users.getByPublicId(PUBLIC_ID)).thenReturn(PLAYER);
        when(tableMembership.join("game", "player", 200, "player#0001", null, PUBLIC_ID))
                .thenReturn(new JoinResult(1, List.of(member)));
        when(tableMembership.leave("game", "player", null, PUBLIC_ID)).thenReturn(List.of());

        mvc.perform(get("/v1/tables/game").with(user(PUBLIC_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("game"))
                .andExpect(jsonPath("$.created_at").value("2026-01-02T03:04:05Z"))
                .andExpect(jsonPath("$.stake.big_blind").value(10))
                .andExpect(jsonPath("$.member_count").value(1));
        mvc.perform(json(post("/v1/rooms/game/join"), """
                        {"buy_in":200}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members[0].seat_index").value(1))
                .andExpect(jsonPath("$.members[0].joined_at").value("2026-01-02T03:04:05Z"))
                .andExpect(jsonPath("$.members[0].avatar_url").value(nullValue()));
        mvc.perform(post("/v1/rooms/game/leave").with(user(PUBLIC_ID)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members").isEmpty());
    }

    @Test
    void acceptsOnlySupportedImageUploadsAndServesStoredAvatar() throws Exception {
        String publicId = "compatibility-avatar-" + UUID.randomUUID();
        String filename = publicId + ".png";
        String url = "/api/v1/avatars/" + filename;
        var current = new User(2L, publicId, "player", "0002", null, PLAYER.createdAt());
        var updated = new User(2L, publicId, "player", "0002", url, PLAYER.createdAt());
        when(users.getByPublicId(publicId)).thenReturn(current, updated);
        mvc.perform(get("/v1/avatars/{filename}", filename))
                .andExpect(status().isNotFound())
                .andExpect(content().string(""));
        mvc.perform(multipart("/v1/auth/me/avatar")
                        .file(new MockMultipartFile("file", "invalid.txt", "text/plain", new byte[]{1}))
                        .with(user(PUBLIC_ID)).with(csrf()))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().string(""));

        var buffer = new ByteArrayOutputStream();
        assertThat(ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB), "png", buffer)).isTrue();
        byte[] png = buffer.toByteArray();
        try {
            mvc.perform(multipart("/v1/auth/me/avatar")
                            .file(new MockMultipartFile("file", "avatar.png", "image/png", png))
                            .with(user(publicId)).with(csrf()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.avatar_url").value(url));
            mvc.perform(get("/v1/avatars/{filename}", filename))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType(MediaType.IMAGE_PNG))
                    .andExpect(header().string("Cache-Control", "max-age=604800"))
                    .andExpect(content().bytes(png));
            verify(userRepository).updateAvatarUrl(publicId, url);
            verify(tableMembership).refreshAvatarUrl(publicId, url);
        } finally {
            Files.deleteIfExists(Path.of(System.getProperty("java.io.tmpdir"), filename));
        }
    }

    @Test
    void exposesVersionAsAString() throws Exception {
        mvc.perform(get("/v1/version"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").isString());
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.with(user(PUBLIC_ID)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static TableRecord table(String gameType) {
        return new TableRecord("game", "room", "Test Table", gameType, 5, 10, 200, 1000, 2,
                List.of(), "public", "waiting", "game", TIME, true, 0, true, null);
    }

    private static GameState newGame() {
        var game = GameState.newGame(List.of(new Player("first", 100), new Player("second", 100)),
                0, 10, new Random(42), OddChipRule.BUTTON_LEFT);
        game.setId("game");
        return game;
    }

    private static GameState game() {
        var game = newGame();
        game.startHand(10);
        game.getPlayers().get(0).setHole(new Card[]{Card.parse("AS"), Card.parse("TH")});
        game.getPlayers().get(1).setHole(new Card[]{Card.parse("KC"), Card.parse("QD")});
        return game;
    }
}
