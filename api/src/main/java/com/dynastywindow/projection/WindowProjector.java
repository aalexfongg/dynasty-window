package com.dynastywindow.projection;

import com.dynastywindow.domain.DraftPick;
import com.dynastywindow.domain.League;
import com.dynastywindow.domain.LeagueStatus;
import com.dynastywindow.domain.LineupSpot;
import com.dynastywindow.domain.PickTier;
import com.dynastywindow.domain.Player;
import com.dynastywindow.domain.PlayerCatalog;
import com.dynastywindow.domain.PlayerValue;
import com.dynastywindow.domain.Position;
import com.dynastywindow.domain.ProjectedPlayer;
import com.dynastywindow.domain.Projection;
import com.dynastywindow.domain.SeasonProjection;
import com.dynastywindow.domain.Team;
import com.dynastywindow.domain.TeamProjection;
import com.dynastywindow.domain.ValueSnapshot;
import com.dynastywindow.domain.ValuedPick;
import com.dynastywindow.domain.WindowLabel;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.ToDoubleFunction;
import java.util.stream.IntStream;

/**
 * Projects every team's strength for this season and the next two. Pure: all inputs are passed in, so it is tested
 * with small hand-built leagues and never touches the network.
 *
 * <p>For each team and season:
 * <ol>
 *   <li>This season, each player is worth a blend of dynasty and redraft value ({@link RedraftBlend}); in later
 *       seasons, their dynasty value adjusted by their position's {@link AgeCurve}.</li>
 *   <li>The {@link LineupOptimizer} picks the best legal starting lineup from those projected values.</li>
 *   <li>Strength = starters at full value + bench x bench weight + owned picks x pick weight. A pick counts from the
 *       season of its draft onward, because the rookie it becomes is on the roster from then on.</li>
 * </ol>
 * Pick tiers for the next draft come from each original team's projected rank this season, computed from players
 * only so that pick values don't feed back into the ranks they depend on.
 */
public final class WindowProjector {

    public static final int SEASONS = 3;

    private final ProjectorProperties props;
    private final Map<Position, AgeCurve> curves;
    private final LineupOptimizer optimizer = new LineupOptimizer();
    private final PickValuer pickValuer = new PickValuer();
    private final WindowLabeler labeler;

    public WindowProjector(ProjectorProperties props) {
        this.props = props;
        this.curves = new HashMap<>();
        props.ageCurves().forEach((position, levels) -> curves.put(position, new AgeCurve(levels)));
        this.labeler = new WindowLabeler(props.labels());
    }

    /** The first projected season: the league's season, or the next one once the league's season is over. */
    public static int firstSeason(League league) {
        return league.status() == LeagueStatus.COMPLETE ? league.season() + 1 : league.season();
    }

    public Projection project(League league, List<Team> teams, List<DraftPick> picks, PlayerCatalog catalog,
            ValueSnapshot values, LocalDate today) {
        int first = firstSeason(league);
        List<Integer> seasons = IntStream.range(0, SEASONS).mapToObj(k -> first + k).toList();
        Map<String, PlayerValue> valueById = values.byPlayerId();
        RedraftBlend blend = new RedraftBlend(props.redraftWeight(), values.players());
        int n = teams.size();

        // 1. Player-only lineups for every team and season.
        Map<Integer, List<SeasonLineup>> lineups = new HashMap<>();
        for (Team team : teams) {
            List<SeasonLineup> perSeason = new ArrayList<>();
            for (int k = 0; k < SEASONS; k++) {
                perSeason.add(lineup(league, team, k, catalog, valueById, blend, today));
            }
            lineups.put(team.rosterId(), perSeason);
        }

        // 2. Pick tiers for the next draft from this season's player-only ranks.
        Map<Integer, Integer> playerOnlyRank = rank(teams, t -> lineups.get(t.rosterId()).getFirst().playerStrength(props.benchWeight()));
        Map<Integer, PickTier> tierByRoster = new HashMap<>();
        playerOnlyRank.forEach((rosterId, rank) -> tierByRoster.put(rosterId, PickValuer.tierForRank(rank, n)));
        int nextDraft = league.nextDraftSeason();
        Map<Integer, List<ValuedPick>> picksByOwner = new HashMap<>();
        for (DraftPick pick : picks) {
            picksByOwner.computeIfAbsent(pick.ownerRosterId(), id -> new ArrayList<>())
                    .add(pickValuer.value(pick, nextDraft, tierByRoster, values));
        }
        picksByOwner.values().forEach(list -> list.sort(Comparator.comparingInt(ValuedPick::season)
                .thenComparingInt(ValuedPick::round).thenComparing(Comparator.comparingInt(ValuedPick::value).reversed())));

        // 3. Strength and rank per season.
        List<Map<Integer, Double>> strengthBySeason = new ArrayList<>();
        List<Map<Integer, Integer>> rankBySeason = new ArrayList<>();
        for (int k = 0; k < SEASONS; k++) {
            int season = seasons.get(k);
            int kk = k;
            Map<Integer, Double> strength = new HashMap<>();
            for (Team team : teams) {
                double pickValue = countedPicks(picksByOwner.getOrDefault(team.rosterId(), List.of()), season).stream()
                        .mapToInt(ValuedPick::value).sum() * props.pickWeight();
                strength.put(team.rosterId(), lineups.get(team.rosterId()).get(kk).playerStrength(props.benchWeight()) + pickValue);
            }
            strengthBySeason.add(strength);
            rankBySeason.add(rank(teams, t -> strength.get(t.rosterId())));
        }

        // 4. League-wide context for the label reasons.
        Map<Integer, Integer> oldestRank = rankNullsLast(teams, t -> lineups.get(t.rosterId()).getFirst().averageStarterAge());
        Map<Integer, Integer> pickTotals = new HashMap<>();
        for (Team team : teams) {
            pickTotals.put(team.rosterId(), picksByOwner.getOrDefault(team.rosterId(), List.of()).stream().mapToInt(ValuedPick::value).sum());
        }
        Map<Integer, Integer> pickRank = rank(teams, t -> pickTotals.get(t.rosterId()));

        // 5. Assemble.
        List<TeamProjection> result = new ArrayList<>();
        for (Team team : teams) {
            int id = team.rosterId();
            List<ValuedPick> owned = picksByOwner.getOrDefault(id, List.of());
            List<SeasonProjection> seasonProjections = new ArrayList<>();
            List<Integer> ranks = new ArrayList<>();
            for (int k = 0; k < SEASONS; k++) {
                SeasonLineup lineup = lineups.get(id).get(k);
                List<ValuedPick> counted = countedPicks(owned, seasons.get(k));
                int rank = rankBySeason.get(k).get(id);
                ranks.add(rank);
                // Rounded parts, and strength as their sum, so the displayed numbers always add up.
                int starterValue = (int) Math.round(lineup.starterValue());
                int benchValue = (int) Math.round(lineup.benchValue() * props.benchWeight());
                int pickValue = (int) Math.round(counted.stream().mapToInt(ValuedPick::value).sum() * props.pickWeight());
                seasonProjections.add(new SeasonProjection(
                        seasons.get(k), k,
                        starterValue + benchValue + pickValue,
                        rank,
                        labeler.tier(rank, n),
                        starterValue,
                        benchValue,
                        pickValue,
                        roundAge(lineup.averageStarterAge()),
                        lineup.starters(),
                        lineup.bench(),
                        counted));
            }
            WindowLabel window = labeler.label(new WindowLabeler.Facts(seasons, ranks, n,
                    roundAge(lineups.get(id).getFirst().averageStarterAge()), oldestRank.get(id),
                    owned.size(), pickTotals.get(id), pickRank.get(id)));
            result.add(new TeamProjection(id, team.ownerId(), team.ownerName(), team.teamName(), window, seasonProjections));
        }
        result.sort(Comparator.comparingInt((TeamProjection t) -> t.season(0).rank()));
        return new Projection(league.leagueId(), league.name(), seasons, result, props.benchWeight(), props.pickWeight());
    }

    private SeasonLineup lineup(League league, Team team, int yearsAhead, PlayerCatalog catalog,
            Map<String, PlayerValue> valueById, RedraftBlend blend, LocalDate today) {
        Map<String, ProjectedPlayer> byId = new HashMap<>();
        List<LineupOptimizer.Candidate> candidates = new ArrayList<>();
        for (String playerId : team.playerIds()) {
            Player player = catalog.find(playerId).orElse(null);
            PlayerValue value = valueById.get(playerId);
            Position position = player != null ? player.position() : value != null ? value.position() : Position.OTHER;
            String name = player != null ? player.fullName() : value != null ? value.name() : playerId;
            Double ageNow = player != null ? player.ageOn(today) : null;
            int market = value != null ? value.value() : 0;
            // This season blends in redraft value; later seasons are dynasty value carried forward by the age curve.
            double projected = yearsAhead == 0
                    ? blend.currentSeason(value)
                    : market * curves.getOrDefault(position, AgeCurve.FLAT).multiplier(ageNow, yearsAhead);
            Double ageThen = ageNow == null ? null : roundAge(ageNow + yearsAhead);
            byId.put(playerId, new ProjectedPlayer(playerId, name, position, player != null ? player.team() : null,
                    ageThen, market, (int) Math.round(projected)));
            candidates.add(new LineupOptimizer.Candidate(playerId, position, projected));
        }
        LineupOptimizer.Lineup lineup = optimizer.optimize(league.rosterSlots(), candidates);
        List<LineupSpot> starters = lineup.starters().stream()
                .map(a -> new LineupSpot(a.slot(), a.player() == null ? null : byId.get(a.player().id())))
                .toList();
        List<ProjectedPlayer> bench = lineup.bench().stream().map(c -> byId.get(c.id())).toList();
        return new SeasonLineup(starters, bench, lineup.starterValue(), lineup.benchValue());
    }

    private record SeasonLineup(List<LineupSpot> starters, List<ProjectedPlayer> bench, double starterValue, double benchValue) {

        double playerStrength(double benchWeight) {
            return starterValue + benchWeight * benchValue;
        }

        /** Mean age of starters who have a value and a known age; kickers and defenses would only add noise. */
        Double averageStarterAge() {
            return starters.stream()
                    .map(LineupSpot::player)
                    .filter(Objects::nonNull)
                    .filter(p -> p.age() != null && p.marketValue() > 0)
                    .mapToDouble(ProjectedPlayer::age)
                    .average()
                    .stream().boxed().findFirst().orElse(null);
        }
    }

    private static List<ValuedPick> countedPicks(List<ValuedPick> owned, int season) {
        return owned.stream().filter(p -> p.season() <= season).toList();
    }

    /** 1 = highest score; ties broken by roster ID so results are stable. */
    private static Map<Integer, Integer> rank(List<Team> teams, ToDoubleFunction<Team> score) {
        List<Team> sorted = teams.stream()
                .sorted(Comparator.comparingDouble(score).reversed().thenComparingInt(Team::rosterId))
                .toList();
        Map<Integer, Integer> ranks = new HashMap<>();
        for (int i = 0; i < sorted.size(); i++) {
            ranks.put(sorted.get(i).rosterId(), i + 1);
        }
        return ranks;
    }

    private static Map<Integer, Integer> rankNullsLast(List<Team> teams, java.util.function.Function<Team, Double> score) {
        return rank(teams, t -> {
            Double s = score.apply(t);
            return s == null ? Double.NEGATIVE_INFINITY : s;
        });
    }

    private static Double roundAge(Double age) {
        return age == null ? null : Math.round(age * 10) / 10.0;
    }
}
