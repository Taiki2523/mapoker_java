package com.mapoker.interfaces.http;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.mapoker.application.table.TableLifecycleService;
import com.mapoker.application.table.TableMemberRecord;
import com.mapoker.application.table.TableMembershipService;
import com.mapoker.application.table.TableQueryService;
import com.mapoker.application.table.TableRecord;
import com.mapoker.application.auth.UserService;
import com.mapoker.interfaces.http.dto.CreateTableRequest;
import com.mapoker.interfaces.http.dto.GameResponse;
import com.mapoker.interfaces.http.dto.TableMembershipRequest;
import com.mapoker.interfaces.http.dto.TableResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Spring の {@code @RestController} としてテーブル管理 API を提供するコントローラです。
 */
@RestController
@RequestMapping("/v1/tables")
public class TableController {

    private final TableQueryService tableQueryService;
    private final TableMembershipService tableMembershipService;
    private final TableLifecycleService tableLifecycleService;
    private final UserService userService;

    public TableController(TableQueryService tableQueryService,
                           TableMembershipService tableMembershipService,
                           TableLifecycleService tableLifecycleService,
                           UserService userService) {
        this.tableQueryService = tableQueryService;
        this.tableMembershipService = tableMembershipService;
        this.tableLifecycleService = tableLifecycleService;
        this.userService = userService;
    }

    /**
     * 新しいテーブルを作成します。
     *
     * @param request テーブル作成条件
     * @param principal 認証済みユーザー
     * @return 作成結果
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TableResponse createTable(@Valid @RequestBody CreateTableRequest request,
                                     @AuthenticationPrincipal UserDetails principal) {
        String creatorName = null;
        if (principal == null) {
            creatorName = request.creatorName();
        } else if (request.tableName() == null || request.tableName().isBlank()) {
            creatorName = userService.getByPublicId(principal.getUsername()).username();
        }
        TableLifecycleService.CreateTableResult result;
        if ("offline".equals(request.gameType())) {
            result = tableLifecycleService.createOfflineTable(
                    new TableLifecycleService.CreateOfflineTableInput(
                            request.tableName(), request.playerCount(),
                            request.bigBlind(), request.visibility(),
                            request.ante(), request.straddleEnabled(), creatorName));
        } else {
            result = tableLifecycleService.createRingTable(
                    new TableLifecycleService.CreateRingTableInput(
                            request.tableName(), request.playerCount(),
                            request.smallBlind(), request.bigBlind(),
                            request.visibility(), request.flags(),
                            request.ante(), request.straddleEnabled(), creatorName));
        }
        return TableResponse.from(result.table(),
                tableQueryService.getMembers(result.table().id()),
                GameResponse.from(result.game(), null, false));
    }

    /**
     * 条件に一致するテーブル一覧を取得します。
     *
     * @param visibility 公開設定の絞り込み条件
     * @param flags 必須フラグの絞り込み条件
     * @return テーブル一覧
     */
    @GetMapping
    public List<TableResponse> listTables(@RequestParam(required = false) String visibility,
                                          @RequestParam(required = false) String flags) {
        return tableQueryService.listTables(visibility, flags).stream()
                .map(table -> TableResponse.from(table, tableQueryService.getMembers(table.id()), null))
                .toList();
    }

    /**
     * 指定テーブルの詳細を取得します。
     *
     * @param id テーブル ID
     * @return テーブル詳細
     */
    @GetMapping("/{id}")
    public TableResponse getTable(@PathVariable String id) {
        TableRecord table = tableQueryService.getTable(id);
        return TableResponse.from(table, tableQueryService.getMembers(id),
                GameResponse.from(tableQueryService.getTableGame(id), null, false));
    }

    /**
     * 指定テーブルの参加者一覧を取得します。
     *
     * @param id テーブル ID
     * @return 参加者一覧
     */
    @GetMapping("/{id}/members")
    public MembersResponse getMembers(@PathVariable String id) {
        return new MembersResponse(toMembers(tableQueryService.getMembers(id)));
    }

    /**
     * 認証ユーザーまたは指定名義でテーブルへ参加します。
     *
     * @param id テーブル ID
     * @param body 参加リクエスト
     * @param principal 認証済みユーザー
     * @return 割り当て席と参加者一覧
     */
    @PostMapping("/{id}/join")
    public JoinResponse join(@PathVariable String id,
                             @Valid @RequestBody(required = false) TableMembershipRequest body,
                             @AuthenticationPrincipal UserDetails principal) {
        String name = resolveName(principal, body);
        int buyIn = body != null && body.buyIn() != null ? body.buyIn() : 0;
        String[] userInfo = resolveUserInfo(principal, name);
        TableMembershipService.JoinResult result =
                tableMembershipService.join(id, name, buyIn, userInfo[0], userInfo[1], userInfo[2]);
        return new JoinResponse(result.assignedSeatIndex(), toMembers(result.members()));
    }

    /**
     * 認証ユーザーまたは指定名義でテーブルから退出します。
     *
     * @param id テーブル ID
     * @param body 退出リクエスト
     * @param principal 認証済みユーザー
     * @return 更新後の参加者一覧
     */
    @PostMapping("/{id}/leave")
    public MembersResponse leave(@PathVariable String id,
                                 @Valid @RequestBody(required = false) TableMembershipRequest body,
                                 @AuthenticationPrincipal UserDetails principal) {
        String name = resolveName(principal, body);
        String publicId = principal != null ? principal.getUsername() : null;
        return new MembersResponse(toMembers(tableMembershipService.leave(id, name, seatIndexOf(body), publicId)));
    }

    /** [displayName, avatarUrl] を返す。未認証時または解決失敗時は [name, null]。 */
    private String[] resolveUserInfo(UserDetails principal, String name) {
        if (principal != null) {
            try {
                var user = userService.getByPublicId(principal.getUsername());
                return new String[]{ user.displayName(), user.avatarUrl(), user.publicId() };
            } catch (Exception ignored) {}
        }
        return new String[]{ name, null, null };
    }

    private static Integer seatIndexOf(TableMembershipRequest body) {
        return body != null ? body.seatIndex() : null;
    }

    private String resolveName(UserDetails principal, TableMembershipRequest body) {
        if (principal != null) {
            return userService.getByPublicId(principal.getUsername()).username();
        }
        return body != null ? body.name() : null;
    }

    private List<TableResponse.MemberDto> toMembers(List<TableMemberRecord> members) {
        return members.stream()
                .map(member -> {
                    String avatarUrl = member.avatarUrl();
                    if (avatarUrl == null && member.publicId() != null) {
                        try { avatarUrl = userService.getByPublicId(member.publicId()).avatarUrl(); }
                        catch (Exception ignored) {}
                    }
                    return new TableResponse.MemberDto(member.name(), member.seatIndex(), member.joinedAt(),
                            member.pendingLeave(), member.displayName(), avatarUrl);
                })
                .toList();
    }

    /**
     * 参加者一覧レスポンスです。
     *
     * @param members 参加者一覧
     */
    public record MembersResponse(List<TableResponse.MemberDto> members) {}

    /**
     * 参加結果レスポンスです。
     *
     * @param assignedSeatIndex 割り当て席番号
     * @param members 更新後の参加者一覧
     */
    public record JoinResponse(
            @JsonProperty("assigned_seat_index") int assignedSeatIndex,
            List<TableResponse.MemberDto> members
    ) {}
}
