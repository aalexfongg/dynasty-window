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
 * Positional strength and depth for every team this season: where a team is thin (a buyer), strong, or deep (a
 * seller).
 *
 * <p>For each position group with dedicated starting slots (QB, RB, WR, TE; superflex counts as a second QB slot):
 * <ul>
 *   <li><b>Room rank.</b> Everyone who starts at the position in the optimal lineup (FLEX included) plus
 *       {@code backup-weight} x the two best startable backups, ranked across the league. This is the headline:
 *       a top-third room is never thin.</li>
 *   <li><b>Starters vs the league.</b> A team's best player at the position against the league median best player,
 *       its second best against the median second best, and so on for each dedicated slot. The total shortfall
 *       over the medians' total is the need. "RB2" is reported when the second slot is furthest below.</li>
 *   <li><b>Startable backups.</b> Bench players worth at least {@code startable-fraction} of the median last
 *       dedicated starter (the median RB2 in a 2-RB league).</li>
 * </ul>
 * THIN needs a starter shortfall of at least {@code need-shortfall} and a bottom-half room. DEEP is at least
 * {@code deep-backups} startable backups, or a top-third room with one. STRONG is a top-third room with nothing to
 * spare. Lacking a backup alone no longer makes a group thin: that used to label a team with three elite starting
 * WRs and an empty bench "thin at WR".
 */
final class DepthAnalyzer {

    static final List<Position> GROUPS = List.of(Position.QB, Position.RB, Position.WR, Position.TE);
    /** Need added for a bottom-half room with no startable backup: a real gap, but smaller than a weak starter. */
    static final double NO_BACKUP_NEED = 0.05;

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
        byTeam.putAll(analyzeAll());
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

    /** First pass: everything that doesn't depend on other teams' rooms. */
    private record Raw(Position position, int slots, int starterValue, int medianTotal, int shortfall, String weakest,
            List<LineupOptimizer.Candidate> backups, int roomValue) {}

    private Map<Integer, Map<Position, PositionDepth>> analyzeAll() {
        Map<Integer, Map<Position, Raw>> raw = new HashMap<>();
        for (LeagueModel.TeamModel team : model.teams()) {
            Map<Position, Raw> perPosition = new EnumMap<>(Position.class);
            for (Map.Entry<Position, Integer> e : dedicated.entrySet()) {
                perPosition.put(e.getKey(), raw(team, e.getKey(), e.getValue()));
            }
            raw.put(team.rosterId(), perPosition);
        }
        int teams = raw.size();
        int strongCutoff = Math.max(1, (int) Math.round(props.strongTop() * teams));
        int thinCutoff = (int) Math.round(props.thinBottom() * teams);
        Map<Integer, Map<Position, PositionDepth>> result = new HashMap<>();
        raw.keySet().forEach(id -> result.put(id, new EnumMap<>(Position.class)));
        for (Position p : dedicated.keySet()) {
            // Rank rooms, best first; ties broken by roster ID so results are stable.
            List<Integer> order = raw.keySet().stream()
                    .sorted(java.util.Comparator.comparingInt((Integer id) -> -raw.get(id).get(p).roomValue())
                            .thenComparingInt(id -> id))
                    .toList();
            for (int i = 0; i < order.size(); i++) {
                int rosterId = order.get(i);
                int rank = i + 1;
                result.get(rosterId).put(p, classify(raw.get(rosterId).get(p), rank, strongCutoff, thinCutoff));
            }
        }
        return result;
    }

    private Raw raw(LeagueModel.TeamModel team, Position p, int slots) {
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
        List<LineupOptimizer.Candidate> backups = team.current().benchNow().stream()
                .filter(c -> c.position() == p && c.value() >= bar && c.value() > 0)
                .sorted(java.util.Comparator.comparingDouble(LineupOptimizer.Candidate::value).reversed())
                .toList();
        // The room: everyone starting at the position (FLEX and superflex included), plus part of the best backups.
        double starting = team.current().startersNow().stream().filter(c -> c.position() == p)
                .mapToDouble(LineupOptimizer.Candidate::value).sum();
        double cover = backups.stream().limit(2).mapToDouble(LineupOptimizer.Candidate::value).sum();
        int roomValue = (int) Math.round(starting + props.backupWeight() * cover);
        return new Raw(p, slots, starterValue, medianTotal, shortfall, weakest, backups, roomValue);
    }

    private PositionDepth classify(Raw r, int rank, int strongCutoff, int thinCutoff) {
        int backupValue = (int) Math.round(r.backups().stream().mapToDouble(LineupOptimizer.Candidate::value).sum());
        double shortfallRatio = r.medianTotal() == 0 ? 0 : r.shortfall() / (double) r.medianTotal();
        boolean bottom = rank > thinCutoff;
        boolean top = rank <= strongCutoff;
        boolean starterNeed = bottom && shortfallRatio >= props.needShortfall();
        int backups = r.backups().size();
        DepthStatus status;
        if (starterNeed) {
            status = DepthStatus.THIN;
        } else if (backups >= props.deepBackups() || (top && backups >= 1)) {
            status = DepthStatus.DEEP;
        } else if (top) {
            status = DepthStatus.STRONG;
        } else {
            status = DepthStatus.SOLID;
        }
        // Need: how far starters fall short, for a bottom-half room; a little more with no cover at all.
        double need = (starterNeed ? shortfallRatio : 0) + (bottom && backups == 0 ? NO_BACKUP_NEED : 0);
        double avgMedian = r.medianTotal() / (double) r.slots();
        double depthScore = avgMedian == 0 ? 0 : backupValue / avgMedian;
        return new PositionDepth(r.position(), status, r.slots(), r.starterValue(), r.medianTotal(), r.shortfall(),
                starterNeed ? r.weakest() : null, backups, backupValue, round2(need), round2(depthScore),
                r.roomValue(), rank);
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
