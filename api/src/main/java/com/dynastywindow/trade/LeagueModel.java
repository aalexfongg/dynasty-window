package com.dynastywindow.trade;

import com.dynastywindow.domain.LineupSpot;
import com.dynastywindow.domain.Position;
import com.dynastywindow.domain.ProjectedPlayer;
import com.dynastywindow.domain.Projection;
import com.dynastywindow.domain.RosterSlot;
import com.dynastywindow.domain.SeasonProjection;
import com.dynastywindow.domain.TeamProjection;
import com.dynastywindow.domain.TradeAsset;
import com.dynastywindow.domain.ValuedPick;
import com.dynastywindow.projection.LineupOptimizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Every team's tradeable assets with their projected value in each season, plus a way to re-score a roster after a
 * hypothetical trade. Built from a {@link Projection}, so a trade is judged by exactly the same lineup optimizer,
 * age curves, bench weight and pick weight as the window projector.
 */
final class LeagueModel {

    /**
     * A player or pick on a roster.
     *
     * @param projected for a player, projected value in each season (current first); for a pick, its market value
     *     in every season from its draft onward and 0 before
     * @param ageNow age this season, null for picks or when unknown
     */
    record Asset(TradeAsset view, int rosterId, Position position, Double ageNow, int[] projected, int pickSeason) {

        String id() {
            return view.id();
        }

        boolean isPick() {
            return view.isPick();
        }

        int market() {
            return view.marketValue();
        }
    }

    /** One team: its projection, assets, window weights and current window-weighted strength. */
    record TeamModel(TeamProjection projection, List<Asset> players, List<Asset> picks, List<Double> weights,
            Evaluation current) {

        int rosterId() {
            return projection.rosterId();
        }

        double windowStrength() {
            return current.windowStrength();
        }
    }

    /**
     * A roster's strength in each season, its window-weighted strength, and who starts and who sits this season.
     */
    record Evaluation(double[] strength, double windowStrength, List<LineupOptimizer.Candidate> startersNow,
            List<LineupOptimizer.Candidate> benchNow) {}

    private final List<Integer> seasons;
    private final List<RosterSlot> slots;
    private final double benchWeight;
    private final double pickWeight;
    private final int waiverValue;
    private final Map<Integer, TeamModel> teams = new LinkedHashMap<>();
    private final LineupOptimizer optimizer = new LineupOptimizer();

    /** A league with no free agents worth anything, so uneven trades earn no waiver credit. */
    LeagueModel(Projection projection, List<RosterSlot> slots, TradeProperties props) {
        this(projection, slots, props, 0);
    }

    /**
     * @param waiverValue what an open roster spot is worth in this league ({@link WaiverAdjustment#waiverValue})
     */
    LeagueModel(Projection projection, List<RosterSlot> slots, TradeProperties props, int waiverValue) {
        this.waiverValue = Math.max(0, waiverValue);
        this.seasons = projection.seasons();
        this.slots = List.copyOf(slots);
        this.benchWeight = projection.benchWeight();
        this.pickWeight = projection.pickWeight();
        for (TeamProjection team : projection.teams()) {
            List<Asset> players = players(team);
            List<Asset> picks = picks(team);
            List<Double> weights = props.weights(team.window().tier());
            teams.put(team.rosterId(), new TeamModel(team, players, picks, weights, evaluate(players, picks, weights)));
        }
    }

    List<Integer> seasons() {
        return seasons;
    }

    /** What an open roster spot is worth: the value of a typical top free agent in this league. */
    int waiverValue() {
        return waiverValue;
    }

    /** Every rostered player's ID, across all teams. */
    static java.util.Set<String> rosteredIds(Projection projection) {
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (TeamProjection team : projection.teams()) {
            players(team).forEach(a -> ids.add(a.id()));
        }
        return ids;
    }

    List<RosterSlot> slots() {
        return slots;
    }

    Collection<TeamModel> teams() {
        return teams.values();
    }

    TeamModel team(int rosterId) {
        TeamModel team = teams.get(rosterId);
        if (team == null) {
            throw new IllegalArgumentException("No roster " + rosterId);
        }
        return team;
    }

    /** Strength in each season, exactly as the projector computes it, for any set of players and picks. */
    Evaluation evaluate(Collection<Asset> players, Collection<Asset> picks, List<Double> weights) {
        double[] strength = new double[seasons.size()];
        double window = 0;
        List<LineupOptimizer.Candidate> benchNow = List.of();
        List<LineupOptimizer.Candidate> startersNow = List.of();
        for (int k = 0; k < seasons.size(); k++) {
            int kk = k;
            // Players worth nothing (kickers, defenses, unvalued players) never change a total, so they're skipped.
            List<LineupOptimizer.Candidate> candidates = new ArrayList<>(players.size());
            for (Asset a : players) {
                if (a.projected()[kk] > 0) {
                    candidates.add(new LineupOptimizer.Candidate(a.id(), a.position(), a.projected()[kk]));
                }
            }
            LineupOptimizer.Lineup lineup = optimizer.optimize(slots, candidates);
            double pickValue = picks.stream().mapToInt(p -> p.projected()[kk]).sum();
            strength[k] = lineup.starterValue() + benchWeight * lineup.benchValue() + pickWeight * pickValue;
            window += weights.get(k) * strength[k];
            if (k == 0) {
                benchNow = lineup.bench();
                startersNow = lineup.starters().stream().map(LineupOptimizer.Assignment::player)
                        .filter(Objects::nonNull).toList();
            }
        }
        return new Evaluation(strength, window, startersNow, benchNow);
    }

    /** The lineup a team would field if each player were valued by the team's window weights. */
    LineupOptimizer.Lineup windowLineup(TeamModel team) {
        List<LineupOptimizer.Candidate> candidates = team.players().stream()
                .map(a -> new LineupOptimizer.Candidate(a.id(), a.position(), windowValue(a, team.weights())))
                .toList();
        return optimizer.optimize(slots, candidates);
    }

    static double windowValue(Asset asset, List<Double> weights) {
        double v = 0;
        for (int k = 0; k < weights.size(); k++) {
            v += weights.get(k) * asset.projected()[k];
        }
        return v;
    }

    private static List<Asset> players(TeamProjection team) {
        // Every rostered player appears in each season as a starter or on the bench; collect values by season.
        Map<String, ProjectedPlayer> first = new LinkedHashMap<>();
        Map<String, int[]> projected = new HashMap<>();
        int n = team.seasons().size();
        for (int k = 0; k < n; k++) {
            SeasonProjection season = team.season(k);
            List<ProjectedPlayer> all = new ArrayList<>(season.starters().stream()
                    .map(LineupSpot::player).filter(Objects::nonNull).toList());
            all.addAll(season.bench());
            for (ProjectedPlayer p : all) {
                if (k == 0) {
                    first.put(p.playerId(), p);
                }
                projected.computeIfAbsent(p.playerId(), id -> new int[n])[k] = p.projectedValue();
            }
        }
        List<Asset> assets = new ArrayList<>();
        first.forEach((id, p) -> assets.add(new Asset(
                new TradeAsset(TradeAsset.Kind.PLAYER, id, p.name(), p.position(), p.nflTeam(), p.age(), p.marketValue()),
                team.rosterId(), p.position(), p.age(), projected.get(id), 0)));
        assets.sort(Comparator.comparingInt(Asset::market).reversed().thenComparing(Asset::id));
        return List.copyOf(assets);
    }

    private List<Asset> picks(TeamProjection team) {
        // The last season's counted picks are every owned pick drafted within the projection window.
        List<ValuedPick> owned = team.seasons().getLast().picks();
        List<Asset> assets = new ArrayList<>();
        for (ValuedPick pick : owned) {
            int[] projected = new int[seasons.size()];
            for (int k = 0; k < seasons.size(); k++) {
                projected[k] = pick.season() <= seasons.get(k) ? pick.value() : 0;
            }
            String id = "pick:%d:%d:%d".formatted(pick.season(), pick.round(), pick.originalRosterId());
            assets.add(new Asset(new TradeAsset(TradeAsset.Kind.PICK, id, pick.label(), null, null, null, pick.value()),
                    team.rosterId(), null, null, projected, pick.season()));
        }
        assets.sort(Comparator.comparingInt(Asset::market).reversed().thenComparing(Asset::id));
        return List.copyOf(assets);
    }
}
