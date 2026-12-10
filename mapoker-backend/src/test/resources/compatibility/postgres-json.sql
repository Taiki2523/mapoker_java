-- JSON representations derived from the Boot 3.5.16 repository writers.
INSERT INTO games (
    id, status, street, button_index, small_blind_idx, big_blind_idx, current_player,
    current_bet, last_raise_size, big_blind, pot_total, odd_chip_rule, deck,
    deck_pos, community, acted, raise_open, last_showdown, showdown_declarations
) VALUES (
    'compatibility-source', 'showdown', 'river', 0, 0, 1, -1,
    0, 10, 20, 20, 'low_index',
    '["AS","TH","KC","QD","2C","3D","4H","5S","9C","8D"]',
    9, '["2C","3D","4H","5S","9C"]', '[true,false]', true,
    '{"winnerIndexes":[0],"bestHand":{"rank":"Straight","kickers":["5"]},"payouts":[20,0]}',
    '{"0":true,"1":false}'
);

INSERT INTO players (
    game_id, player_index, player_id, stack, contributed, total_contrib, folded, all_in, hole
) VALUES
    ('compatibility-source', 0, 'first', 90, 0, 10, false, false, '["AS","TH"]'),
    ('compatibility-source', 1, 'second', 90, 0, 10, false, false, '["KC","QD"]');

INSERT INTO hand_history (table_id, hand_id, players, winners, pot, street, finished_at)
VALUES (
    'compatibility-source', 'compatibility-source-hand',
    '[{"name":"first","seatIndex":0,"stackBefore":100,"stackAfter":110,"folded":false,"holeCards":["??","??"]}]',
    '[0]', 20, 'river', '2026-01-02 03:04:05'
);

INSERT INTO user_table_sessions (username, table_id, table_name, seat_index, visibility, status, flags)
VALUES ('compatibility-player', 'compatibility-source', 'Test Table', 0, 'public', 'waiting', '["casual","newbie"]');
