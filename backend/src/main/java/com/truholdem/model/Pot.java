package com.truholdem.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A pot and the players who can win it.
 */
public record Pot(int amount, List<UUID> eligiblePlayerIds) {

    /**
     * Splits the chips in the middle into the main pot and the side pots. An all-in player can win
     * from everybody, folded players included, only as much as that player put in.
     *
     * @param players everybody who was dealt in
     * @param total   all chips in the middle
     */
    static List<Pot> split(List<Player> players, int total) {
        if (total <= 0) {
            return List.of();
        }
        List<Player> contenders = players.stream().filter(p -> !p.isFolded()).toList();
        List<Integer> allInLevels = contenders.stream()
                .filter(p -> p.isAllIn() && p.getTotalBetInRound() > 0)
                .map(Player::getTotalBetInRound)
                .distinct()
                .sorted()
                .toList();

        List<Pot> pots = new ArrayList<>();
        int unassigned = total;
        int previous = 0;
        for (int level : allInLevels) {
            int amount = chipsBetween(players, previous, level);
            pots.add(new Pot(amount, contenders.stream()
                    .filter(p -> !p.isAllIn() || p.getTotalBetInRound() >= level)
                    .map(Player::getId)
                    .toList()));
            unassigned -= amount;
            previous = level;
        }

        int above = chipsBetween(players, previous, Integer.MAX_VALUE);
        List<UUID> stillBetting = contenders.stream().filter(p -> !p.isAllIn()).map(Player::getId).toList();
        if (above > 0 && !stillBetting.isEmpty()) {
            pots.add(new Pot(above, stillBetting));
            unassigned -= above;
        }

        if (pots.isEmpty()) {
            return List.of(new Pot(total, contenders.stream().map(Player::getId).toList()));
        }
        if (unassigned != 0) {
            Pot main = pots.getFirst();
            pots.set(0, new Pot(main.amount() + unassigned, main.eligiblePlayerIds()));
        }
        return pots;
    }

    private static int chipsBetween(List<Player> players, int from, int to) {
        return players.stream()
                .mapToInt(p -> Math.max(0, Math.min(p.getTotalBetInRound(), to) - from))
                .sum();
    }
}
