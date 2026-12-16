package com.mapoker.application.table;

import java.time.Instant;
import java.util.List;
import java.util.regex.Pattern;

/**
 * テーブルの設定と状態を表すアプリケーション用レコードです。
 *
 * @param id テーブル ID
 * @param roomId ルーム ID
 * @param name テーブル名
 * @param gameType ゲーム種別
 * @param smallBlind スモールブラインド
 * @param bigBlind ビッグブラインド
 * @param minBuyIn 最小バイイン額
 * @param maxBuyIn 最大バイイン額
 * @param maxPlayers 最大参加人数
 * @param flags テーブル属性の一覧
 * @param visibility 公開設定
 * @param status テーブル状態
 * @param gameId 紐づくゲーム ID
 * @param createdAt 作成日時
 * @param everSeated 一度でも着席があったかどうか
 */
public record TableRecord(
        String id,
        String roomId,
        String name,
        String gameType,
        int smallBlind,
        int bigBlind,
        int minBuyIn,
        int maxBuyIn,
        int maxPlayers,
        List<String> flags,
        String visibility,
        String status,
        String gameId,
        Instant createdAt,
        boolean everSeated,
        int ante,
        boolean straddleEnabled,
        String inviteCode
) {
    private static final int NAME_SUFFIX_LENGTH = 6;
    private static final int LEGACY_NAME_SUFFIX_LENGTH = 8;
    private static final Pattern EDGE_WHITESPACE = Pattern.compile("^[\\p{Z}\\s]+|[\\p{Z}\\s]+$");

    public TableRecord {
        if (name == null || name.isBlank()) {
            name = resolveName(null, null, id);
        }
        if (gameType == null || gameType.isBlank()) {
            gameType = "ring";
        }
        flags = flags == null ? List.of() : List.copyOf(flags);
        if (visibility == null || visibility.isBlank()) {
            visibility = "public";
        }
        if (status == null || status.isBlank()) {
            status = "waiting";
        }
        if (createdAt == null) {
            createdAt = Instant.now();
        }
        ante = Math.max(0, ante);
    }

    static String resolveName(String tableName, String creatorName, String tableId) {
        String name = trimName(tableName);
        if (!name.isEmpty()) {
            return name;
        }
        String creator = trimName(creatorName);
        String prefix = creator.isEmpty() ? "Guest" : creator;
        return prefix + "-" + idPrefix(tableId, NAME_SUFFIX_LENGTH);
    }

    private static String trimName(String name) {
        return name == null ? "" : EDGE_WHITESPACE.matcher(name).replaceAll("");
    }

    // Games loaded without table metadata retain their historical display name.
    static String nameForGameWithoutTable(String tableId) {
        return "Cash Orbit " + idPrefix(tableId, LEGACY_NAME_SUFFIX_LENGTH);
    }

    private static String idPrefix(String tableId, int length) {
        return tableId.substring(0, Math.min(length, tableId.length()));
    }
}
