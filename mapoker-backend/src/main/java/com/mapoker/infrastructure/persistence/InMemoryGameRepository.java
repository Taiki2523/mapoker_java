package com.mapoker.infrastructure.persistence;

import com.mapoker.application.game.ActionRecord;
import com.mapoker.application.ports.GameRepository;
import com.mapoker.domain.game.GameState;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Spring の {@code @Repository} としてローカル実行向けにゲーム状態をメモリ保持する実装です。
 *
 * <p>呼び出し側が変更中の {@link GameState} を保存済みの状態と共有しないよう、保存時と取得時に
 * ディープコピーする。更新が {@code update} で確定するまで他の読み取りには見えず、保存に失敗した
 * 場合は保存済みの状態がそのまま残る（PostgreSQL 実装のトランザクションと同じ見え方）。
 */
@Repository
@Profile("local & !postgresql")
public class InMemoryGameRepository implements GameRepository {

    private final Map<String, GameState> games = new LinkedHashMap<>();
    private final Map<String, List<ActionRecord>> actions = new LinkedHashMap<>();

    /**
     * 新しいゲームを保存します。
     *
     * @param id ゲーム ID
     * @param state 保存するゲーム状態
     */
    @Override
    public synchronized void create(String id, GameState state) {
        state.setId(id);
        games.put(id, state.copy());
        actions.put(id, new ArrayList<>());
    }

    /**
     * ゲーム状態とアクション履歴を更新します。
     *
     * @param id ゲーム ID
     * @param state 更新後のゲーム状態
     * @param action 追加するアクション履歴
     */
    @Override
    public synchronized void update(String id, GameState state, ActionRecord action) {
        state.setId(id);
        games.put(id, state.copy());
        actions.computeIfAbsent(id, k -> new ArrayList<>()).add(action);
    }

    /**
     * ゲーム状態と複数のアクション履歴を更新します。
     *
     * @param id ゲーム ID
     * @param state 更新後のゲーム状態
     * @param newActions 追加するアクション履歴
     */
    @Override
    public synchronized void update(String id, GameState state, List<ActionRecord> newActions) {
        state.setId(id);
        games.put(id, state.copy());
        actions.computeIfAbsent(id, k -> new ArrayList<>()).addAll(newActions);
    }

    /**
     * ゲーム状態のみを更新します。
     *
     * @param id ゲーム ID
     * @param state 更新後のゲーム状態
     */
    @Override
    public synchronized void update(String id, GameState state) {
        state.setId(id);
        games.put(id, state.copy());
    }

    /**
     * ID でゲーム状態を取得します。
     *
     * @param id ゲーム ID
     * @return 見つかったゲーム状態
     */
    @Override
    public synchronized Optional<GameState> findById(String id) {
        return Optional.ofNullable(games.get(id)).map(GameState::copy);
    }

    /**
     * 保存済みゲームを全件取得します。
     *
     * @return ゲーム状態一覧
     */
    @Override
    public synchronized List<GameState> findAll() {
        return new ArrayList<>(games.values().stream().map(GameState::copy).toList());
    }

    /**
     * 指定ゲームのアクション履歴を取得します。
     *
     * @param gameId ゲーム ID
     * @return アクション履歴一覧
     */
    @Override
    public synchronized void appendAction(String id, ActionRecord action) {
        actions.computeIfAbsent(id, k -> new ArrayList<>()).add(action);
    }

    @Override
    public synchronized List<ActionRecord> findActionsByGameId(String gameId) {
        return new ArrayList<>(actions.getOrDefault(gameId, List.of()));
    }
}
