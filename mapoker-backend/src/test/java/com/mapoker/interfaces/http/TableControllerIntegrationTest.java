package com.mapoker.interfaces.http;

import com.mapoker.application.ports.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class TableControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Test
    void legalActionsDriveAHandAndOutOfRangeRaisesLeaveStateUnchanged() throws Exception {
        var created = mockMvc.perform(post("/v1/games")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"players":[{"id":"sb","stack":1000},{"id":"bb","stack":1000}],
                                 "button_index":0,"big_blind":100,"seed":42}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse();
        var initial = objectMapper.readTree(created.getContentAsString());
        assertThat(initial.get("legal_actions").isNull()).isTrue();
        String id = initial.get("id").asText();

        mockMvc.perform(post("/v1/games/{id}/start", id)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"big_blind\":100}"))
                .andExpect(status().isOk());
        var before = readGame(id);
        var raise = before.get("legal_actions").get("raise");
        int actor = before.get("current_player").asInt();
        for (int amount : new int[] {raise.get("min").asInt() - 1, raise.get("max").asInt() + 1}) {
            mockMvc.perform(post("/v1/games/{id}/actions", id)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(actionBody(actor, "raise", amount)))
                    .andExpect(status().isBadRequest());
            assertThat(readGame(id)).isEqualTo(before);
        }

        var game = before;
        for (int i = 0; i < 8; i++) {
            var legal = game.get("legal_actions");
            boolean check = legal.has("check");
            var response = mockMvc.perform(post("/v1/games/{id}/actions", id)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(actionBody(game.get("current_player").asInt(), check ? "check" : "call",
                                    check ? 0 : legal.get("call").get("amount").asInt())))
                    .andExpect(status().isOk())
                    .andReturn().getResponse();
            game = readGame(id);
            assertThat(game.get("legal_actions")).isEqualTo(
                    objectMapper.readTree(response.getContentAsString()).get("legal_actions"));
        }
        assertThat(game.get("status").asText()).isEqualTo("finished");
        assertThat(game.get("legal_actions").isNull()).isTrue();
    }

    private JsonNode readGame(String id) throws Exception {
        var response = mockMvc.perform(get("/v1/games/{id}", id))
                .andExpect(status().isOk()).andReturn().getResponse();
        return objectMapper.readTree(response.getContentAsString());
    }

    private static String actionBody(int playerIndex, String type, int amount) {
        return """
                {"player_index":%d,"action":{"type":"%s","amount":%d}}
                """.formatted(playerIndex, type, amount);
    }

    @Test
    void standaloneGameDealsOnStartAndMovesTheButtonOnTheNextHand() throws Exception {
        var created = mockMvc.perform(post("/v1/games")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"players":[{"id":"p1","stack":100},{"id":"p2","stack":100}],
                                 "button_index":0,"big_blind":10,"seed":42}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("finished"))
                .andExpect(jsonPath("$.button_index").value(0))
                .andExpect(jsonPath("$.can_start_hand").value(true))
                .andExpect(jsonPath("$.pot_total").value(0))
                .andExpect(jsonPath("$.players[0].hole").doesNotExist())
                .andReturn().getResponse();
        String id = objectMapper.readTree(created.getContentAsString()).get("id").asText();

        mockMvc.perform(post("/v1/games/{id}/showdown", id))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("invalid_action"));
        mockMvc.perform(post("/v1/games/{id}/actions", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"player_index":0,"action":{"type":"fold","amount":0}}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("invalid_action"));

        mockMvc.perform(post("/v1/games/{id}/start", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"big_blind":10}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("in_progress"))
                .andExpect(jsonPath("$.button_index").value(0))
                .andExpect(jsonPath("$.small_blind_idx").value(0))
                .andExpect(jsonPath("$.big_blind_idx").value(1))
                .andExpect(jsonPath("$.pot_total").value(15))
                .andExpect(jsonPath("$.players[0].stack").value(95))
                .andExpect(jsonPath("$.players[1].stack").value(90));

        for (int seat = 0; seat < 2; seat++) {
            mockMvc.perform(get("/v1/games/{id}", id).param("viewer_index", String.valueOf(seat)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.players[" + seat + "].hole.length()").value(2))
                    .andExpect(jsonPath("$.players[" + seat + "].hole[0]").isNotEmpty())
                    .andExpect(jsonPath("$.players[" + seat + "].hole[1]").isNotEmpty());
        }

        mockMvc.perform(post("/v1/games/{id}/actions", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"player_index":0,"action":{"type":"fold","amount":0}}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("finished"));

        mockMvc.perform(post("/v1/games/{id}/start", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"big_blind":10}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.button_index").value(1));
    }

    @Test
    void createJoinAndListTableMembers() throws Exception {
        String createBody = """
                {
                  "table_name": "  Cash Orbit Tokyo  ",
                  "player_count": 3,
                  "big_blind": 10,
                  "visibility": "private",
                  "flags": ["casual", "newbie"]
                }
                """;

        String createResponse = mockMvc.perform(post("/v1/tables")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Cash Orbit Tokyo"))
                .andExpect(jsonPath("$.max_players").value(3))
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode table = objectMapper.readTree(createResponse);
        String tableId = table.get("id").asText();
        assertThat(tableId).isNotBlank();

        mockMvc.perform(post("/v1/tables/{id}/join", tableId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"alice"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assigned_seat_index").isNumber())
                .andExpect(jsonPath("$.members[0].name").value("alice"))
                .andExpect(jsonPath("$.members[0].seat_index").isNumber());

        mockMvc.perform(get("/v1/tables/{id}/members", tableId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members.length()").value(1))
                .andExpect(jsonPath("$.members[0].name").value("alice"))
                .andExpect(jsonPath("$.members[0].seat_index").isNumber());

        mockMvc.perform(get("/v1/rooms/{id}/members", tableId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members.length()").value(1))
                .andExpect(jsonPath("$.members[0].name").value("alice"));
    }

    @Test
    void defaultsToAuthenticatedUsernameAndIgnoresGuestName() throws Exception {
        var user = userRepository.createWithGoogle("room-owner", "1234", null);
        var response = mockMvc.perform(post("/v1/tables")
                        .with(SecurityMockMvcRequestPostProcessors.user(user.publicId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"player_count":2,"big_blind":10,"creator_name":"Other"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse();

        JsonNode table = objectMapper.readTree(response.getContentAsString());
        assertThat(table.get("name").asText())
                .isEqualTo(user.username() + "-" + table.get("id").asText().substring(0, 6));
    }

    @ParameterizedTest
    @CsvSource({
            "ring, '  Visitor  ', Visitor",
            "ring, , Guest",
            "ring, '   ', Guest",
            "offline, Host, Host"
    })
    void defaultsToGuestName(String gameType, String creatorName, String expectedPrefix) throws Exception {
        var request = objectMapper.createObjectNode()
                .put("player_count", 2)
                .put("big_blind", 10)
                .put("game_type", gameType)
                .put("table_name", "   ");
        if (creatorName != null) {
            request.put("creator_name", creatorName);
        }
        var response = mockMvc.perform(post("/v1/tables")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request.toString()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.game_type").value(gameType))
                .andReturn().getResponse();

        JsonNode table = objectMapper.readTree(response.getContentAsString());
        String tableId = table.get("id").asText();
        String expectedName = expectedPrefix + "-" + tableId.substring(0, 6);
        assertThat(table.get("name").asText()).isEqualTo(expectedName);
        mockMvc.perform(get("/v1/tables/{id}", tableId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(expectedName));
    }

    @Test
    void rejectsGuestCreatorNameOverFiftyCharacters() throws Exception {
        mockMvc.perform(post("/v1/tables")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"player_count":2,"big_blind":10,"creator_name":"%s"}
                                """.formatted("a".repeat(51))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void tracksAuthenticatedUserHistoryAcrossJoinAndLeave() throws Exception {
        // publicId ベース認証のため、事前にユーザーを作成して publicId をプリンシパルとして使用する
        var alice = userRepository.createWithGoogle("alice-history", "0000", null);
        String alicePublicId = alice.publicId();

        String tableId = createTable();

        mockMvc.perform(post("/v1/tables/{id}/join", tableId)
                        .with(SecurityMockMvcRequestPostProcessors.user(alicePublicId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/v1/auth/history")
                        .with(SecurityMockMvcRequestPostProcessors.user(alicePublicId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].table_id").value(tableId))
                .andExpect(jsonPath("$[0].seat_index").isNumber())
                .andExpect(jsonPath("$[0].active").value(true))
                .andExpect(jsonPath("$[0].left_at").doesNotExist());

        mockMvc.perform(post("/v1/tables/{id}/leave", tableId)
                        .with(SecurityMockMvcRequestPostProcessors.user(alicePublicId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/v1/auth/history")
                        .with(SecurityMockMvcRequestPostProcessors.user(alicePublicId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].table_id").value(tableId))
                .andExpect(jsonPath("$[0].active").value(false))
                .andExpect(jsonPath("$[0].left_at").isString());
    }

    @Test
    void rejectsJoinWhenTableIsFull() throws Exception {
        String tableId = createTable();

        mockMvc.perform(post("/v1/tables/{id}/join", tableId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"alice"}
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(post("/v1/tables/{id}/join", tableId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"bob"}
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(post("/v1/tables/{id}/join", tableId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"carol"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("invalid_request"))
                .andExpect(jsonPath("$.error.message").value("table is full"));
    }

    @Test
    void filtersTableListByVisibilityAndFlags() throws Exception {
        createTable("Lobby Filter Public", "public", "[\"casual\", \"newbie\"]");
        createTable("Lobby Filter Serious", "public", "[\"serious\"]");
        createTable("Lobby Filter Private", "private", "[\"casual\", \"newbie\"]");

        String response = mockMvc.perform(get("/v1/tables")
                        .param("visibility", "public")
                        .param("flags", "casual,newbie"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode tables = objectMapper.readTree(response);
        assertThat(tables.isArray()).isTrue();
        assertThat(tables.size()).isPositive();
        assertThat(tables.findValuesAsString("name"))
                .contains("Lobby Filter Public")
                .doesNotContain("Lobby Filter Serious", "Lobby Filter Private");
    }

    @Test
    void validatesCreateTableRequest() throws Exception {
        mockMvc.perform(post("/v1/tables")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "table_name": "bad",
                                  "player_count": 1,
                                  "big_blind": 0,
                                  "visibility": "secret",
                                  "flags": ["NotAllowed"]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("invalid_request"))
                .andExpect(jsonPath("$.error.message").exists());
    }

    @Test
    void validatesGoogleAuthRequest() throws Exception {
        mockMvc.perform(post("/v1/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "idToken": ""
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("invalid_request"));
    }

    @Test
    void reportsMissingRouteAsNotFound() throws Exception {
        mockMvc.perform(get("/v1/nonexistent"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"))
                .andExpect(jsonPath("$.error.message").isString());
    }

    @Test
    void preservesAllowHeaderForUnsupportedMethod() throws Exception {
        mockMvc.perform(delete("/v1/tables"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string(HttpHeaders.ALLOW, containsString("GET")))
                .andExpect(header().string(HttpHeaders.ALLOW, containsString("POST")))
                .andExpect(jsonPath("$.error.code").value("method_not_allowed"));
    }

    @Test
    void preservesSupportedMediaTypesForUnsupportedContentType() throws Exception {
        mockMvc.perform(post("/v1/tables").contentType(MediaType.TEXT_PLAIN).content("{}"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(header().string(HttpHeaders.ACCEPT, containsString(MediaType.APPLICATION_JSON_VALUE)))
                .andExpect(jsonPath("$.error.code").value("unsupported_media_type"));
    }

    @Test
    void reportsQueryTypeMismatchAsBadRequest() throws Exception {
        mockMvc.perform(get("/v1/games/unused").param("viewer_index", "invalid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("invalid_request"));
    }

    @Test
    void reportsMissingRequiredMultipartParameterAsBadRequest() throws Exception {
        mockMvc.perform(multipart("/v1/auth/me/avatar"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("invalid_request"));
    }

    @Test
    void reportsUnsupportedAcceptAsNotAcceptable() throws Exception {
        mockMvc.perform(get("/v1/tables").accept(MediaType.IMAGE_PNG))
                .andExpect(status().isNotAcceptable())
                .andExpect(jsonPath("$.error.code").value("not_acceptable"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            /v1/tables/unused/leave | {"seat_index":1.7}
            /v1/tables/unused/leave | {"seat_index":-0.5}
            /v1/tables/unused/join | {"name":"alice","buy_in":100.9}
            /v1/games/unused/actions | {"player_index":0,"action":{"type":"bet","amount":30.7}}
            """)
    void rejectsFractionalJsonIntegers(String path, String body) throws Exception {
        mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("invalid_request"))
                .andExpect(jsonPath("$.error.message").value("malformed request body"));
    }

    @Test
    void acceptsIntegerBuyInAndSeatIndex() throws Exception {
        String tableId = createTable();
        String response = mockMvc.perform(post("/v1/tables/{id}/join", tableId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"alice","buy_in":200}
                                """))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        int seatIndex = objectMapper.readTree(response).get("assigned_seat_index").asInt();

        mockMvc.perform(post("/v1/tables/{id}/leave", tableId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"alice","seat_index":%d}
                                """.formatted(seatIndex)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members").isEmpty());
    }

    private String createTable() throws Exception {
        return createTable("Quick Table", "public", "[\"casual\"]");
    }

    private String createTable(String tableName, String visibility, String flagsJson) throws Exception {
        String response = mockMvc.perform(post("/v1/tables")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "table_name": "%s",
                                  "player_count": 2,
                                  "big_blind": 10,
                                  "visibility": "%s",
                                  "flags": %s
                                }
                                """.formatted(tableName, visibility, flagsJson)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(response).get("id").asText();
    }
}
