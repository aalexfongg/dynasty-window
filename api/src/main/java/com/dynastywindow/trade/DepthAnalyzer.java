package com.dynastywindow.trade;

import com.dynastywindow.domain.DepthStatus;
import com.dynastywindow.domain.Position;
import com.dynastywindow.domain.PositionDepth;
import com.dynastywindow.domain.RosterSlot;
import com.dynastywindow.projection.LineupOptimizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Positional depth for every team this season: where a team is thin (a buyer) and where it is deep (a seller).
 *
 * <p>For each position group with dedicated starting slots (QB, RB, WR, TE; superflex counts as a second QB slot):
 * <ul>
 *   <li><b>Starters vs the league.</b> A team's best player at the position is compared with the league median best
 *       player, its second best with the median second best, and so on for each dedicated slot. The total shortfall
 *       over the medians' total is the need. "RB2" is reported when the second slot is furthest below.</li>
 *   <li><b>Startable backups.</b> Players outside the optimal lineup whose value is at least
 *       {@code startable-fraction} of the median last dedicated starter (the median RB2 in a 2-RB league). A FLEX
 *       starter is in the lineup, so isn't a backup.</li>
 * </ul>
 * THIN means starters below the medians by at least {@code need-shortfall}, or no startable backup at all. DEEP means
 * at least {@code deep-backups} startable backups and no shortfall need.
 */
final class DepthAnalyzer {

    static final List<Position> GROUPS = List.of(Position.QB, Position.RB, Position.WR, Position.TE);
    /** Need added for having no startable backup: a real gap, but smaller than a weak starter. */
    static final double NO_BACKUP_NEED = 0.10;

    private final TradeProperties.Depth props;
    private final LeagueModel model;
    private final Map<Position, Integer> dedicated = new EnumMap<>(Position.class);
    private final Map<Position, int[]> medians = new EnumMap<>(Position.class);
    private final Map<Position, Double> startableBar = new EnumMap<>(Position.class);
    private final Map<Integer, Map<Position, PositionDepth>> byTeam = new HashMap<>();

    DepthAnalyzer(LeagueModel model, TradeProperties.Depth props) {
        this.props = props;
        this.model = model;
        for (Position p : GROUPS) {
            int slots = (int) model.slots().stream().filter(s -> s == RosterSlot.valueOf(p.name())).count();
            if (p == Position.QB) {
                slots += (int) model.slots().stream().filter(s -> s == RosterSlot.SUPER_FLEX).count();
            }
            if (slots == 0) {
                continue;
            }
            dedicated.put(p, slots);
            int[] med = new int[slots];
            for (int r = 0; r < slots; r++) {
                int rr = r;
                med[r] = median(model.teams().stream().map(t -> nthBest(t.players(), p, rr)).toList());
            }
            medians.put(p, med);
            startableBar.put(p, props.startableFraction() * med[slots - 1]);
        }
        for (LeagueModel.TeamModel team : model.teams()) {
            byTeam.put(team.rosterId(), analyze(team));
        }
    }

    Map<Position, PositionDepth> depth(int rosterId) {
        return byTeam.get(rosterId);
    }

    List<PositionDepth> depthList(int rosterId) {
        return GROUPS.stream().map(byTeam.get(rosterId)::get).filter(d -> d != null).toList();
    }

    PositionDepth depth(int rosterId, Position position) {
        return position == null ? null : byTeam.get(rosterId).get(position);
    }

    boolean isDeep(int rosterId, Position position) {
        PositionDepth d = depth(rosterId, position);
        return d != null && d.status() == DepthStatus.DEEP;
    }

    boolean isThin(int rosterId, Position position) {
        PositionDepth d = depth(rosterId, position);
        return d != null && d.status() == DepthStatus.THIN;
    }

    /** Startable backups at a position among a bench (this season's values). */
    int startableBackups(Collection<LineupOptimizer.Candidate> bench, Position position) {
        Double bar = startableBar.get(position);
        if (bar == null) {
            return 0;
        }
        return (int) bench.stream().filter(c -> c.position() == position && c.value() >= bar && c.value() > 0).count();
    }

    Collection<Position> groups() {
        return dedicated.keySet();
    }

    /**
     * How well two teams' depth complements each other: one's need times the other's depth, both ways, summed over
     * positions. 0 when nothing lines up; about 1 to 2 for a strong match (thin at QB and deep at WR meets the
     * reverse).
     */
    double complementarity(int a, int b) {
        double total = 0;
        for (Position p : dedicated.keySet()) {
            PositionDepth da = byTeam.get(a).get(p);
            PositionDepth db = byTeam.get(b).get(p);
            total += da.needScore() * Math.min(1.5, db.depthScore()) + db.needScore() * Math.min(1.5, da.depthScore());
        }
        return total;
    }

    private Map<Position, PositionDepth> analyze(LeagueModel.TeamModel team) {
        Map<Position, PositionDepth> result = new EnumMap<>(Position.class);
        List<LineupOptimizer.Candidate> bench = team.current().benchNow();
        for (Map.Entry<Position, Integer> e : dedicated.entrySet()) {
            Position p = e.getKey();
            int slots = e.getValue();
            int[] med = medians.get(p);
            int starterValue = 0;
            int medianTotal = 0;
            int shortfall = 0;
            int worstGap = 0;
            String weakest = null;
            for (int r = 0; r < slots; r++) {
                int v = nthBest(team.players(), p, r);
                starterValue += v;
                medianTotal += med[r];
                int gap = med[r] - v;
                if (gap > 0) {
                    shortfall += gap;
                    if (gap > worstGap) {
                        worstGap = gap;
                        weakest = slots == 1 ? p.name() : p.name() + (r + 1);
                    }
                }
            }
            double bar = startableBar.get(p);
            List<LineupOptimizer.Candidate> backups = bench.stream()
                    .filter(c -> c.position() == p && c.value() >= bar && c.value() > 0).toList();
            int backupValue = (int) Math.round(backups.stream().mapToDouble(LineupOptimizer.Candidate::value).sum());
            double shortfallRatio = medianTotal == 0 ? 0 : shortfall / (double) medianTotal;
            boolean starterNeed = shortfallRatio >= props.needShortfall();
            double need = (starterNeed ? shortfallRatio : 0) + (backups.isEmpty() ? NO_BACKUP_NEED : 0);
            double avgMedian = medianTotal / (double) slots;
            double depthScore = avgMedian == 0 ? 0 : backupValue / avgMedian;
            DepthStatus status = starterNeed || backups.isEmpty() ? DepthStatus.THIN
                    : backups.size() >= props.deepBackups() ? DepthStatus.DEEP : DepthStatus.SOLID;
            result.put(p, new PositionDepth(p, status, slots, starterValue, medianTotal, shortfall,
                    starterNeed ? weakest : null, backups.size(), backupValue, round2(need), round2(depthScore)));
        }
        return result;
    }

    /** This season's projected value of the team's (r+1)-th best player at a position, or 0 if it has fewer. */
    private static int nthBest(List<LeagueModel.Asset> players, Position p, int r) {
        List<Integer> values = new ArrayList<>(players.stream().filter(a -> a.position() == p)
                .map(a -> a.projected()[0]).toList());
        values.sort((x, y) -> Integer.compare(y, x));
        return r < values.size() ? values.get(r) : 0;
    }

    private static int median(List<Integer> values) {
        List<Integer> sorted = values.stream().sorted().toList();
        int n = sorted.size();
        if (n == 0) {
            return 0;
        }
        return n % 2 == 1 ? sorted.get(n / 2) : (int) Math.round((sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2.0);
    }

    private static double round2(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
