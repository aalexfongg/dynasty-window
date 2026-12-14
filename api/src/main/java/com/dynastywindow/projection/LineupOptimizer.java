package com.dynastywindow.projection;

import com.dynastywindow.domain.Position;
import com.dynastywindow.domain.RosterSlot;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Picks the starting lineup with the highest total value.
 *
 * <p>Filling slots one at a time ("best QB, then best RBs, then best FLEX") is not always optimal once a league
 * has overlapping flex slots. For example, with a WR/RB flex and a WR/TE flex, the best WR should take the WR/TE
 * slot so the best RB can take the other. Instead this goes through players from most to least valuable and starts
 * each one if the lineup can be rearranged to fit them (an augmenting path in the player-to-slot bipartite graph).
 * Sets of players that can start together form a transversal matroid, and greedy by weight on a matroid gives the
 * maximum-weight set, so the result is optimal. It runs in O(players x slots^2), trivial for a fantasy roster.
 */
public final class LineupOptimizer {

    /** A player who could start. {@code id} only has to be unique within the roster. */
    public record Candidate(String id, Position position, double value) {}

    /** A starting slot and who fills it ({@code null} when nobody eligible is left). */
    public record Assignment(RosterSlot slot, Candidate player) {}

    /** Starters in the league's slot order, and the bench from most to least valuable. */
    public record Lineup(List<Assignment> starters, List<Candidate> bench) {

        public double starterValue() {
            return starters.stream().filter(a -> a.player() != null).mapToDouble(a -> a.player().value()).sum();
        }

        public double benchValue() {
            return bench.stream().mapToDouble(Candidate::value).sum();
        }
    }

    private static final Comparator<Candidate> MOST_VALUABLE_FIRST =
            Comparator.comparingDouble(Candidate::value).reversed().thenComparing(Candidate::id);

    /**
     * @param slots the league's starting slots in display order (non-starter slots such as BENCH are ignored)
     */
    public Lineup optimize(List<RosterSlot> slots, List<Candidate> roster) {
        List<RosterSlot> starterSlots = slots.stream().filter(RosterSlot::isStarter).toList();
        // Try the narrowest slots first so players land in their natural slot (the best RB in RB, not FLEX).
        // This only affects which equivalent slot a player is shown in, never the total.
        int[] slotSearchOrder = IntStream.range(0, starterSlots.size()).boxed()
                .sorted(Comparator.comparingInt((Integer i) -> eligibleCount(starterSlots.get(i))).thenComparing(i -> i))
                .mapToInt(Integer::intValue)
                .toArray();

        List<Candidate> sorted = roster.stream().sorted(MOST_VALUABLE_FIRST).toList();
        Candidate[] slotOwner = new Candidate[starterSlots.size()];
        List<Candidate> bench = new ArrayList<>();
        for (Candidate player : sorted) {
            boolean[] visited = new boolean[starterSlots.size()];
            if (!tryStart(player, starterSlots, slotSearchOrder, slotOwner, visited)) {
                bench.add(player);
            }
        }

        tidy(starterSlots, slotOwner);
        List<Assignment> starters = IntStream.range(0, starterSlots.size())
                .mapToObj(i -> new Assignment(starterSlots.get(i), slotOwner[i]))
                .toList();
        return new Lineup(starters, List.copyOf(bench));
    }

    /** Kuhn's augmenting path: put {@code player} in a slot, moving already-placed starters if that frees one. */
    private static boolean tryStart(Candidate player, List<RosterSlot> slots, int[] order, Candidate[] owner, boolean[] visited) {
        for (int i : order) {
            if (visited[i] || !slots.get(i).accepts(player.position())) {
                continue;
            }
            visited[i] = true;
            if (owner[i] == null || tryStart(owner[i], slots, order, owner, visited)) {
                owner[i] = player;
                return true;
            }
        }
        return false;
    }

    /**
     * Augmenting paths can leave a starter in a wider slot than needed (the best RB in FLEX, a lesser RB in RB).
     * Swap pairs of starters, where both are eligible for each other's slot, so the narrower or earlier slot holds
     * the more valuable player. Swaps never change who starts, so the total stays optimal.
     */
    private static void tidy(List<RosterSlot> slots, Candidate[] owner) {
        boolean swapped = true;
        for (int pass = 0; swapped && pass < owner.length * owner.length; pass++) {
            swapped = false;
            for (int i = 0; i < owner.length; i++) {
                for (int j = 0; j < owner.length; j++) {
                    if (preferred(slots, i, j) && value(owner[i]) < value(owner[j])
                            && fits(owner[j], slots.get(i)) && fits(owner[i], slots.get(j))) {
                        Candidate tmp = owner[i];
                        owner[i] = owner[j];
                        owner[j] = tmp;
                        swapped = true;
                    }
                }
            }
        }
    }

    /** Whether slot {@code i} should hold the better of two players: it is narrower, or as narrow and earlier. */
    private static boolean preferred(List<RosterSlot> slots, int i, int j) {
        int wi = eligibleCount(slots.get(i));
        int wj = eligibleCount(slots.get(j));
        return wi < wj || (wi == wj && i < j);
    }

    private static boolean fits(Candidate player, RosterSlot slot) {
        return player == null || slot.accepts(player.position());
    }

    private static double value(Candidate player) {
        return player == null ? Double.NEGATIVE_INFINITY : player.value();
    }

    private static int eligibleCount(RosterSlot slot) {
        return (int) Arrays.stream(Position.values()).filter(slot::accepts).count();
    }
}
