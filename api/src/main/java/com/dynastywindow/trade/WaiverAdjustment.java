package com.dynastywindow.trade;

import com.dynastywindow.domain.PlayerValue;
import com.dynastywindow.domain.Position;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Credits the side of an uneven trade that frees roster spots with what those spots are worth on this league's
 * waiver wire.
 *
 * <p>In a 2-for-1 the team receiving two players has to cut someone to make room, and the team receiving one gains
 * an open spot it can fill with the best free agent. Summing market values ignores that, so a package of several
 * pieces looks better than it is. The package with fewer players is credited:
 *
 * <pre>
 *   extra    = players in the bigger package - players in the smaller one
 *   credit   = sum over the bigger package's {@code extra} least valuable players of min(waiver value, that player)
 *   waiver value = mean market value of the {@code poolSize} best players no team in the league rosters
 * </pre>
 *
 * Only players count: a draft pick doesn't take a roster spot until it's used. The cap at each throw-in's own value
 * means a throw-in can't count against the side that sends it; at worst it's worth nothing, because it would be cut.
 *
 * <p>The same idea appears in other calculators as a flat per-spot constant. Here the value comes from the league's
 * own free agents, so it's small in a deep league with a bare waiver wire and larger in a shallow one.
 */
public final class WaiverAdjustment {

    private static final Set<Position> ROSTERABLE = EnumSet.of(Position.QB, Position.RB, Position.WR, Position.TE);

    private final boolean enabled;

    public WaiverAdjustment(boolean enabled) {
        this.enabled = enabled;
    }

    public WaiverAdjustment(TradeProperties.Waiver props) {
        this(props.enabled());
    }

    /**
     * @param credit value added to the package with fewer players
     * @param side 1 when side A gets the credit, 2 for side B, 0 for none
     * @param spots how many more players the bigger package has
     */
    public record Result(int credit, int side, int spots) {
        static final Result NONE = new Result(0, 0, 0);
    }

    /**
     * @param playersA market values of the players (not picks) side A sends
     * @param playersB market values of the players side B sends
     * @param waiverValue what one open roster spot is worth in this league, from {@link #waiverValue}
     */
    public Result evaluate(List<Integer> playersA, List<Integer> playersB, int waiverValue) {
        int spots = Math.abs(playersA.size() - playersB.size());
        if (!enabled || spots == 0 || waiverValue <= 0) {
            return Result.NONE;
        }
        List<Integer> bigger = playersA.size() > playersB.size() ? playersA : playersB;
        int credit = bigger.stream().sorted().limit(spots).mapToInt(v -> Math.min(waiverValue, Math.max(0, v))).sum();
        if (credit == 0) {
            return Result.NONE;
        }
        return new Result(credit, playersA.size() < playersB.size() ? 1 : 2, spots);
    }

    /**
     * What an open roster spot is worth in a league: the mean market value of the {@code poolSize} most valuable
     * QBs, RBs, WRs and TEs that nobody rosters. A mean rather than the single best, so one injured star sitting on
     * waivers doesn't set the price. 0 when the source lists no free agents.
     */
    public static int waiverValue(Collection<PlayerValue> values, Set<String> rostered, int poolSize) {
        if (poolSize < 1) {
            return 0;
        }
        return (int) Math.round(values.stream()
                .filter(v -> ROSTERABLE.contains(v.position()) && !rostered.contains(v.playerId()))
                .mapToInt(PlayerValue::value)
                .boxed()
                .sorted((a, b) -> Integer.compare(b, a))
                .limit(poolSize)
                .mapToInt(Integer::intValue)
                .average()
                .orElse(0));
    }
}
