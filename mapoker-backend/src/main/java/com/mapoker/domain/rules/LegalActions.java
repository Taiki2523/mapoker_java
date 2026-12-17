package com.mapoker.domain.rules;

/** 現在の手番で選べる行動と額。額が必要な行動の null は選べないことを表す。 */
public record LegalActions(boolean fold, boolean check, Integer call, Range bet, Range raise, Integer allIn) {
    public record Range(int min, int max) {}

    public static LegalActions from(TableState table, PlayerState player) {
        if (player.hasFolded() || player.isAllIn() || player.stack() <= 0) return null;

        int toCall = ActionValidator.currentToCall(table, player);
        int cap = player.contributed() + player.stack();
        boolean canIncreaseBet = table.raiseOpen() || !player.hasActed();
        long minTo = (long) table.currentBet() + ActionValidator.minRaiseSize(table.bigBlind(), table.currentBet());

        Integer call = toCall > 0 ? Math.min(toCall, player.stack()) : null;
        Range bet = table.currentBet() == 0 && player.stack() >= table.bigBlind()
                ? new Range(table.bigBlind(), player.stack()) : null;
        Range raise = table.currentBet() > 0 && canIncreaseBet && minTo <= cap
                ? new Range((int) minTo, cap) : null;
        Integer allIn = cap <= table.currentBet() || canIncreaseBet ? cap : null;
        return new LegalActions(true, toCall == 0, call, bet, raise, allIn);
    }
}
