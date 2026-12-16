package com.mapoker.domain.game;

import com.mapoker.domain.rules.ActionType;

/** ゲームに適用した直近のプレイヤー行動。 */
public record LastAction(int seq, int playerIndex, ActionType type, int amount) {}
