package com.dynastywindow.trade;

import com.dynastywindow.domain.ManagerProfile;
import com.dynastywindow.domain.Player;
import com.dynastywindow.domain.PlayerCatalog;
import com.dynastywindow.domain.Position;
import com.dynastywindow.domain.Trade;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds each manager's trading tendencies from every season of league history.
 *
 * <p>Trades are attributed to the Sleeper user who owned the roster in that season, not to the roster number, so a
 * manager's history follows them and an orphan takeover starts clean. Only counts and ages are used: old trades are
 * never priced at today's values (see {@link ManagerProfile}).
 */
final class ManagerProfiler {

    /** One season of a league: who owned each roster, and the trades completed that season. */
    record SeasonHistory(int season, Map<Integer, String> ownerByRoster, List<Trade> trades) {
        SeasonHistory {
            ownerByRoster = Map.copyOf(ownerByRoster);
            trades = List.copyOf(trades);
        }
    }

    private final int minEvents;

    ManagerProfiler(int minEvents) {
        this.minEvents = minEvents;
    }

    Map<String, ManagerProfile> profiles(List<SeasonHistory> history, PlayerCatalog catalog, LocalDate today) {
        Map<String, Tally> tallies = new HashMap<>();
        for (SeasonHistory season : history) {
            season.ownerByRoster().values().forEach(owner -> tallies.computeIfAbsent(owner, Tally::new).seasons.add(season.season()));
            Set<String> seen = new HashSet<>();
            for (Trade trade : season.trades()) {
                if (!seen.add(trade.transactionId())) {
                    continue;
                }
                LocalDate date = trade.completedAt() == null ? null : trade.completedAt().atZone(ZoneOffset.UTC).toLocalDate();
                for (int rosterId : trade.rosterIds()) {
                    String owner = season.ownerByRoster().get(rosterId);
                    if (owner == null) {
                        continue;
                    }
                    Tally t = tallies.computeIfAbsent(owner, Tally::new);
                    t.trades++;
                    int picksIn = (int) trade.picks().stream().filter(p -> p.toRosterId() == rosterId).count();
                    int picksOut = (int) trade.picks().stream().filter(p -> p.fromRosterId() == rosterId).count();
                    t.picksAcquired += picksIn;
                    t.picksSent += picksOut;
                    if (picksIn > picksOut) {
                        t.tradesForPicks++;
                    } else if (picksOut > picksIn) {
                        t.tradesSellingPicks++;
                    }
                    trade.playersReceived().forEach((playerId, to) -> {
                        if (to == rosterId) {
                            t.playersAcquired++;
                            record(catalog, playerId, date, today, t.positionsAcquired, t.agesAcquired);
                        }
                    });
                    trade.playersSent().forEach((playerId, from) -> {
                        if (from == rosterId) {
                            t.playersSent++;
                            record(catalog, playerId, date, today, t.positionsSent, t.agesSent);
                        }
                    });
                }
            }
        }
        Map<String, ManagerProfile> profiles = new HashMap<>();
        tallies.forEach((owner, t) -> profiles.put(owner, t.toProfile(minEvents)));
        return profiles;
    }

    /** Mean trades per season across managers with any history: the yardstick for "active". */
    static double leagueAverageRate(Map<String, ManagerProfile> profiles) {
        return profiles.values().stream().filter(p -> p.seasons() > 0)
                .mapToDouble(ManagerProfile::tradesPerSeason).average().orElse(0);
    }

    private static void record(PlayerCatalog catalog, String playerId, LocalDate date, LocalDate today,
            Map<Position, Integer> positions, List<Double> ages) {
        Player player = catalog.find(playerId).orElse(null);
        if (player == null) {
            return;
        }
        positions.merge(player.position(), 1, Integer::sum);
        Double age = ageAt(player, date, today);
        if (age != null) {
            ages.add(age);
        }
    }

    /** Age when the trade happened: exact from the birth date, or today's age minus the years since. */
    static Double ageAt(Player player, LocalDate when, LocalDate today) {
        if (when == null) {
            return null;
        }
        if (player.birthDate() != null) {
            return player.ageOn(when);
        }
        Double now = player.ageOn(today);
        return now == null ? null : now - (today.toEpochDay() - when.toEpochDay()) / 365.25;
    }

    private static final class Tally {
        final String owner;
        final Set<Integer> seasons = new HashSet<>();
        int trades;
        int playersAcquired;
        int playersSent;
        int picksAcquired;
        int picksSent;
        int tradesForPicks;
        int tradesSellingPicks;
        final Map<Position, Integer> positionsAcquired = new EnumMap<>(Position.class);
        final Map<Position, Integer> positionsSent = new EnumMap<>(Position.class);
        final List<Double> agesAcquired = new ArrayList<>();
        final List<Double> agesSent = new ArrayList<>();

        Tally(String owner) {
            this.owner = owner;
        }

        ManagerProfile toProfile(int minEvents) {
            int n = Math.max(1, seasons.size());
            double rate = Math.round(trades * 10.0 / n) / 10.0;
            Double ageIn = mean(agesAcquired);
            Double ageOut = mean(agesSent);
            List<String> highlights = new ArrayList<>();
            String span = seasons.size() == 1 ? "1 season" : seasons.size() + " seasons";
            if (trades == 0) {
                highlights.add("No trades in " + span + " of league history.");
            } else {
                highlights.add("Made %d %s in %s.".formatted(trades, trades == 1 ? "trade" : "trades", span));
            }
            if (tradesForPicks >= minEvents && tradesForPicks > tradesSellingPicks) {
                highlights.add("Traded for picks %s.".formatted(times(tradesForPicks)));
            } else if (tradesSellingPicks >= minEvents && tradesSellingPicks > tradesForPicks) {
                highlights.add("Traded picks away %s.".formatted(times(tradesSellingPicks)));
            }
            positionsAcquired.entrySet().stream()
                    .filter(e -> e.getValue() >= minEvents)
                    .max(Map.Entry.<Position, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey(Comparator.reverseOrder())))
                    .ifPresent(e -> highlights.add("Acquired %d %ss.".formatted(e.getValue(), e.getKey().name())));
            if (ageIn != null && ageOut != null && agesAcquired.size() >= minEvents && agesSent.size() >= minEvents
                    && Math.abs(ageOut - ageIn) >= 1.5) {
                highlights.add("Tends to buy %s players (%.1f in, %.1f out on average).".formatted(
                        ageIn < ageOut ? "younger" : "older", ageIn, ageOut));
            }
            return new ManagerProfile(owner, seasons.size(), trades, rate, playersAcquired, playersSent,
                    picksAcquired, picksSent, positionsAcquired, positionsSent,
                    ageIn == null ? null : Math.round(ageIn * 10) / 10.0,
                    ageOut == null ? null : Math.round(ageOut * 10) / 10.0, highlights);
        }

        private static Double mean(List<Double> values) {
            return values.isEmpty() ? null : values.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
        }

        private static String times(int n) {
            return switch (n) {
                case 1 -> "once";
                case 2 -> "twice";
                default -> n + " times";
            };
        }
    }
}
