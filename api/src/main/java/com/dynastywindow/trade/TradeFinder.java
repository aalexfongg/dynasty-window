package com.dynastywindow.trade;

import com.dynastywindow.domain.DepthStatus;
import com.dynastywindow.domain.ManagerProfile;
import com.dynastywindow.domain.Position;
import com.dynastywindow.domain.PositionDepth;
import com.dynastywindow.domain.TradeAsset;
import com.dynastywindow.domain.TradeSuggestion;
import com.dynastywindow.domain.WindowTier;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Finds win-win trades between one team and each league-mate. Pure: everything comes in through the
 * {@link LeagueModel}, the {@link DepthAnalyzer} and the manager profiles.
 *
 * <ol>
 *   <li><b>Pools.</b> Each side offers only what it can spare: players outside its lineup this season or in its
 *       window season (a rebuilder's aging starter), and starters at positions where it is deep, plus its picks.
 *       Nothing is offered at a position where the other team is already deep. Pools are capped by value, so
 *       generation never brute-forces the whole roster.</li>
 *   <li><b>Shapes.</b> 1-for-1, 2-for-1, 1-for-2 and 2-for-2 from the pools. Pick-for-pick swaps are skipped.</li>
 *   <li><b>Value range.</b> Market values with the {@link TradeFairness} adjustments (consolidation premium and waiver credit) must be within
 *       {@code min-fairness}. This cheap check runs before any lineup is re-optimized.</li>
 *   <li><b>Depth rules.</b> No team takes on more players at a position where it is already deep, and no team is
 *       left with fewer startable backups than {@code min-backups-kept} (or than it had).</li>
 *   <li><b>Win-win.</b> Both rosters are re-scored with the projector's lineup optimizer for all three seasons, and
 *       both teams' window-weighted strength must rise by at least {@code min-gain-pct}.</li>
 *   <li><b>Ranking.</b> My gain, the partner's acceptance (their gain + window fit + trade-history nudge), fairness,
 *       and how well the two teams' depth complements each other.</li>
 * </ol>
 */
final class TradeFinder {

    static final int MAX_SAME_OFFER = 2;

    private final TradeProperties props;
    private final TradeFairness fairness;

    TradeFinder(TradeProperties props) {
        this.props = props;
        this.fairness = new TradeFairness(props.fairness());
    }

    /**
     * @param profiles manager profiles by roster ID (the roster's current owner); missing entries mean no history
     */
    List<TradeSuggestion> find(LeagueModel model, DepthAnalyzer depth, int myRosterId, Map<Integer, ManagerProfile> profiles,
            double leagueTradeRate) {
        LeagueModel.TeamModel me = model.team(myRosterId);
        // Partners are independent, so they're searched in parallel; everything shared is read-only.
        List<Candidate> all = model.teams().parallelStream()
                .filter(partner -> partner.rosterId() != myRosterId)
                .flatMap(partner -> forPartner(model, depth, me, partner, profiles.get(partner.rosterId()), leagueTradeRate).stream())
                .toList();
        // The same package offered to many partners is one idea, not many: show it at most twice.
        Map<Set<String>, Integer> offered = new HashMap<>();
        return all.stream()
                .sorted(Comparator.comparingDouble(Candidate::score).reversed().thenComparing(Candidate::id))
                .filter(c -> offered.merge(c.giveIds(), 1, Integer::sum) <= MAX_SAME_OFFER)
                .limit(props.search().maxResults())
                .map(c -> c.toSuggestion(this, model, depth))
                .toList();
    }

    private List<Candidate> forPartner(LeagueModel model, DepthAnalyzer depth, LeagueModel.TeamModel me,
            LeagueModel.TeamModel partner, ManagerProfile profile, double leagueTradeRate) {
        List<LeagueModel.Asset> mine = pool(model, depth, me, partner);
        List<LeagueModel.Asset> theirs = pool(model, depth, partner, me);
        List<List<LeagueModel.Asset>> giveSides = sides(mine, props.search().minSecondAsset());
        List<List<LeagueModel.Asset>> getSides = sides(theirs, props.search().minSecondAsset());
        double complement = depth.complementarity(me.rosterId(), partner.rosterId());
        Map<String, LeagueModel.Evaluation> memoMe = new HashMap<>();
        Map<String, LeagueModel.Evaluation> memoThem = new HashMap<>();

        List<Candidate> found = new ArrayList<>();
        for (List<LeagueModel.Asset> give : giveSides) {
            for (List<LeagueModel.Asset> get : getSides) {
                if (give.stream().allMatch(LeagueModel.Asset::isPick) && get.stream().allMatch(LeagueModel.Asset::isPick)) {
                    continue;
                }
                TradeFairness.Result fair = fairness.evaluate(give, get, model.waiverValue());
                if (fair.fairness() < props.fairness().minFairness()) {
                    continue;
                }
                if (pilesOn(depth, me.rosterId(), get, give) || pilesOn(depth, partner.rosterId(), give, get)) {
                    continue;
                }
                LeagueModel.Evaluation meAfter = memoMe.computeIfAbsent(key(give, get), k -> after(model, me, give, get));
                double myGain = gainPct(me, meAfter);
                if (myGain < props.minGainPct()) {
                    continue;
                }
                LeagueModel.Evaluation themAfter = memoThem.computeIfAbsent(key(get, give), k -> after(model, partner, get, give));
                double theirGain = gainPct(partner, themAfter);
                if (theirGain < props.minGainPct()) {
                    continue;
                }
                if (stripsBackups(depth, me.rosterId(), meAfter) || stripsBackups(depth, partner.rosterId(), themAfter)) {
                    continue;
                }
                WindowTier partnerTier = partner.projection().window().tier();
                double fit = windowFit(partnerTier, give);
                ProfileSignal signal = profileSignal(profile, leagueTradeRate, give, get);
                double acceptance = theirGain + props.windowFit().weight() * fit + signal.nudge();
                double minF = props.fairness().minFairness();
                double fairnessPoints = minF >= 1 ? 5 : 5 * (fair.fairness() - minF) / (1 - minF);
                TradeProperties.ScoreWeights w = props.scoreWeights();
                // Past a point the partner is already sold; more of their gain doesn't make the trade better for you.
                double partnerTerm = Math.min(acceptance, w.acceptanceCap());
                double score = w.mine() * myGain + w.partner() * partnerTerm + w.fairness() * fairnessPoints + w.fit() * complement;
                found.add(new Candidate(me, partner, give, get, fair, meAfter, themAfter, myGain, theirGain, fit,
                        signal, acceptance, score));
            }
        }
        return best(found);
    }

    /**
     * What a team can spare for this partner: players benched this season or in its window lineup, or starters at a
     * position where it is deep; never at a position where the partner is already deep. Plus its most valuable picks.
     */
    private List<LeagueModel.Asset> pool(LeagueModel model, DepthAnalyzer depth, LeagueModel.TeamModel seller,
            LeagueModel.TeamModel buyer) {
        Set<String> spare = new HashSet<>();
        seller.current().benchNow().forEach(c -> spare.add(c.id()));
        model.windowLineup(seller).bench().forEach(c -> spare.add(c.id()));
        int min = props.search().minAssetValue();
        Stream<LeagueModel.Asset> players = seller.players().stream()
                .filter(a -> a.market() >= min && depth.groups().contains(a.position()))
                .filter(a -> spare.contains(a.id()) || depth.isDeep(seller.rosterId(), a.position()))
                .filter(a -> !depth.isDeep(buyer.rosterId(), a.position()))
                .limit(props.search().maxPlayersPerSide());
        Stream<LeagueModel.Asset> picks = seller.picks().stream()
                .filter(a -> a.market() >= min)
                .limit(props.search().maxPicksPerSide());
        return Stream.concat(players, picks).toList();
    }

    /**
     * Every one- and two-asset combination of a pool, except pairs where the lesser asset is under
     * {@code minSecond} of the greater: a throw-in that small doesn't change whether a trade works.
     */
    static List<List<LeagueModel.Asset>> sides(List<LeagueModel.Asset> pool, double minSecond) {
        List<List<LeagueModel.Asset>> sides = new ArrayList<>();
        for (int i = 0; i < pool.size(); i++) {
            sides.add(List.of(pool.get(i)));
        }
        for (int i = 0; i < pool.size(); i++) {
            for (int j = i + 1; j < pool.size(); j++) {
                LeagueModel.Asset a = pool.get(i);
                LeagueModel.Asset b = pool.get(j);
                if (Math.min(a.market(), b.market()) >= minSecond * Math.max(a.market(), b.market())) {
                    sides.add(List.of(a, b));
                }
            }
        }
        return sides;
    }

    /** A team already deep at a position shouldn't end up with more players there than it sends away. */
    private static boolean pilesOn(DepthAnalyzer depth, int rosterId, List<LeagueModel.Asset> incoming, List<LeagueModel.Asset> outgoing) {
        Map<Position, Integer> net = new EnumMap<>(Position.class);
        incoming.stream().filter(a -> !a.isPick()).forEach(a -> net.merge(a.position(), 1, Integer::sum));
        outgoing.stream().filter(a -> !a.isPick()).forEach(a -> net.merge(a.position(), -1, Integer::sum));
        return net.entrySet().stream().anyMatch(e -> e.getValue() > 0 && depth.isDeep(rosterId, e.getKey()));
    }

    /** Whether a trade leaves a team with fewer startable backups at a position than the rule allows. */
    private boolean stripsBackups(DepthAnalyzer depth, int rosterId, LeagueModel.Evaluation after) {
        for (Position p : depth.groups()) {
            int before = depth.depth(rosterId, p).startableBackups();
            int required = Math.min(props.depth().minBackupsKept(), before);
            if (depth.startableBackups(after.benchNow(), p) < required) {
                return true;
            }
        }
        return false;
    }

    private static LeagueModel.Evaluation after(LeagueModel model, LeagueModel.TeamModel team,
            List<LeagueModel.Asset> out, List<LeagueModel.Asset> in) {
        Set<String> outIds = out.stream().map(LeagueModel.Asset::id).collect(Collectors.toSet());
        List<LeagueModel.Asset> players = new ArrayList<>();
        List<LeagueModel.Asset> picks = new ArrayList<>();
        team.players().stream().filter(a -> !outIds.contains(a.id())).forEach(players::add);
        team.picks().stream().filter(a -> !outIds.contains(a.id())).forEach(picks::add);
        in.forEach(a -> (a.isPick() ? picks : players).add(a));
        return model.evaluate(players, picks, team.weights());
    }

    private static double gainPct(LeagueModel.TeamModel team, LeagueModel.Evaluation after) {
        double before = team.windowStrength();
        return before <= 0 ? 0 : 100 * (after.windowStrength() - before) / before;
    }

    /**
     * How well incoming assets suit a team's window, from -1 to 1, weighted by market value. Rebuild and retool
     * teams want picks (+1) and young players (+1), not veterans (-1). Contenders want proven players past the young
     * age (+1), not picks (-1). Fringe teams lean slightly away from picks (-0.5).
     */
    double windowFit(WindowTier tier, List<LeagueModel.Asset> incoming) {
        double total = 0;
        double weighted = 0;
        for (LeagueModel.Asset a : incoming) {
            double s = switch (tier) {
                case REBUILD, RETOOL -> a.isPick() || isYoung(a) ? 1 : isVeteran(a) ? -1 : 0;
                case CONTENDER -> a.isPick() ? -1 : a.ageNow() != null && a.ageNow() > props.windowFit().youngAge() ? 1 : 0;
                case FRINGE -> a.isPick() ? -0.5 : 0;
            };
            weighted += s * a.market();
            total += a.market();
        }
        return total == 0 ? 0 : weighted / total;
    }

    private boolean isYoung(LeagueModel.Asset a) {
        return a.ageNow() != null && a.ageNow() <= props.windowFit().youngAge();
    }

    private boolean isVeteran(LeagueModel.Asset a) {
        return a.ageNow() != null && a.ageNow() >= props.windowFit().veteranAge();
    }

    /** A profile's nudge on acceptance and the history behind it, from the partner's side of the trade. */
    record ProfileSignal(double nudge, List<String> reasons) {
        static final ProfileSignal NONE = new ProfileSignal(0, List.of());
    }

    /**
     * Nudges acceptance by how a trade matches the partner's history: how often they trade at all, whether they
     * tend to buy or sell picks, which positions they buy and sell, and whether they buy younger or older players.
     * Each part needs {@code min-events} behind it, and the total is capped at {@code max-nudge}.
     *
     * @param partnerGets what the partner receives (the user's give side)
     * @param partnerSends what the partner gives up
     */
    ProfileSignal profileSignal(ManagerProfile profile, double leagueRate, List<LeagueModel.Asset> partnerGets,
            List<LeagueModel.Asset> partnerSends) {
        if (profile == null || profile.seasons() == 0) {
            return ProfileSignal.NONE;
        }
        TradeProperties.Profile p = props.profile();
        double nudge = 0;
        List<String> reasons = new ArrayList<>();

        double ratio = Math.log((profile.tradesPerSeason() + 0.25) / (leagueRate + 0.25)) / Math.log(2);
        nudge += p.activityWeight() * clamp(ratio);
        if (profile.trades() == 0 && profile.seasons() >= 2) {
            reasons.add("They haven't made a trade in %d seasons, so expect a hard sell.".formatted(profile.seasons()));
        } else if (profile.trades() >= p.minEvents() && profile.tradesPerSeason() >= 1.5 * leagueRate && leagueRate > 0) {
            reasons.add("They're one of the league's active traders (%.1f trades a season).".formatted(profile.tradesPerSeason()));
        }

        int pickEvents = profile.picksAcquired() + profile.picksSent();
        long net = partnerGets.stream().filter(LeagueModel.Asset::isPick).count()
                - partnerSends.stream().filter(LeagueModel.Asset::isPick).count();
        if (pickEvents >= p.minEvents() && net != 0) {
            double lean = (profile.picksAcquired() - profile.picksSent()) / (double) pickEvents;
            nudge += p.pickWeight() * lean * Math.signum(net);
            if (lean > 0 && net > 0) {
                reasons.add("They've traded for %d picks before.".formatted(profile.picksAcquired()));
            } else if (lean < 0 && net < 0) {
                reasons.add("They've sold %d picks before.".formatted(profile.picksSent()));
            }
        }

        Set<String> matched = new LinkedHashSet<>();
        for (LeagueModel.Asset a : partnerGets) {
            if (!a.isPick() && profile.positionsAcquired().getOrDefault(a.position(), 0) >= p.minEvents()) {
                matched.add("They've acquired %d %ss in past trades.".formatted(
                        profile.positionsAcquired().get(a.position()), a.position().name()));
            }
        }
        for (LeagueModel.Asset a : partnerSends) {
            if (!a.isPick() && profile.positionsSent().getOrDefault(a.position(), 0) >= p.minEvents()) {
                matched.add("They've traded away %d %ss before.".formatted(
                        profile.positionsSent().get(a.position()), a.position().name()));
            }
        }
        nudge += p.positionWeight() * Math.min(1.0, matched.size() / 2.0);
        reasons.addAll(matched);

        Double ageIn = profile.averageAgeAcquired();
        Double ageOut = profile.averageAgeSent();
        Double getsAge = meanAge(partnerGets);
        Double sendsAge = meanAge(partnerSends);
        if (ageIn != null && ageOut != null && getsAge != null && sendsAge != null
                && profile.playersAcquired() >= p.minEvents() && profile.playersSent() >= p.minEvents()) {
            double lean = clamp((ageOut - ageIn) / 3);         // > 0: buys younger than they sell
            double delta = clamp((sendsAge - getsAge) / 3);    // > 0: this trade makes them younger
            nudge += p.ageWeight() * lean * delta;
            if (lean * delta > 0.25) {
                reasons.add("They tend to buy %s players, and this trade does that.".formatted(lean > 0 ? "younger" : "older"));
            }
        }

        double capped = Math.max(-p.maxNudge(), Math.min(p.maxNudge(), nudge));
        return new ProfileSignal(Math.round(capped * 100) / 100.0, reasons);
    }

    private static Double meanAge(List<LeagueModel.Asset> assets) {
        var ages = assets.stream().filter(a -> !a.isPick() && a.ageNow() != null).mapToDouble(LeagueModel.Asset::ageNow);
        var avg = ages.average();
        return avg.isPresent() ? avg.getAsDouble() : null;
    }

    private static double clamp(double v) {
        return Math.max(-1, Math.min(1, v));
    }

    /**
     * Best few per partner. A trade is dropped when a better-scoring one with the same partner uses a subset of its
     * assets (a 1-for-1 plus filler adds nothing), or receives exactly the same assets.
     */
    private List<Candidate> best(List<Candidate> found) {
        found.sort(Comparator.comparingDouble(Candidate::score).reversed().thenComparing(Candidate::id));
        List<Candidate> kept = new ArrayList<>();
        for (Candidate c : found) {
            boolean redundant = kept.stream().anyMatch(k -> c.assetIds().containsAll(k.assetIds())
                    || k.getIds().equals(c.getIds()) || k.giveIds().equals(c.giveIds()));
            if (!redundant) {
                kept.add(c);
                if (kept.size() >= props.search().maxPerPartner()) {
                    break;
                }
            }
        }
        return kept;
    }

    private static String key(List<LeagueModel.Asset> out, List<LeagueModel.Asset> in) {
        return ids(out) + "|" + ids(in);
    }

    private static String ids(List<LeagueModel.Asset> side) {
        return side.stream().map(LeagueModel.Asset::id).sorted().collect(Collectors.joining(","));
    }

    private record Candidate(LeagueModel.TeamModel me, LeagueModel.TeamModel partner, List<LeagueModel.Asset> give,
            List<LeagueModel.Asset> get, TradeFairness.Result fair, LeagueModel.Evaluation meAfter,
            LeagueModel.Evaluation themAfter, double myGain, double theirGain, double partnerFit, ProfileSignal signal,
            double acceptance, double score) {

        String id() {
            return partner.rosterId() + ":" + ids(give) + ">" + ids(get);
        }

        Set<String> assetIds() {
            return Stream.concat(give.stream(), get.stream()).map(LeagueModel.Asset::id).collect(Collectors.toSet());
        }

        Set<String> getIds() {
            return get.stream().map(LeagueModel.Asset::id).collect(Collectors.toSet());
        }

        Set<String> giveIds() {
            return give.stream().map(LeagueModel.Asset::id).collect(Collectors.toSet());
        }

        TradeSuggestion toSuggestion(TradeFinder finder, LeagueModel model, DepthAnalyzer depth) {
            List<Position> positions = Stream.concat(give.stream(), get.stream())
                    .filter(a -> !a.isPick()).map(LeagueModel.Asset::position).distinct().sorted().toList();
            // Side A is what the user gives, so a premium on side A means the partner receives the best asset, and a
            // waiver credit on side A means the partner receives fewer players and frees the roster spots.
            String bestAssetTo = side(fair.premium().premiumSide());
            String spotsFreedBy = side(fair.waiver().side());
            return new TradeSuggestion(
                    id(),
                    partner.rosterId(),
                    partner.projection().teamName(),
                    partner.projection().ownerName(),
                    partner.projection().window().tier(),
                    give.size() + "-for-" + get.size(),
                    give.stream().map(LeagueModel.Asset::view).toList(),
                    get.stream().map(LeagueModel.Asset::view).toList(),
                    positions,
                    impact(me, meAfter, myGain),
                    impact(partner, themAfter, theirGain),
                    new TradeSuggestion.Fairness(fair.rawA(), fair.rawB(), fair.premium().premium(), bestAssetTo,
                            fair.waiver().credit(), fair.waiver().spots(), spotsFreedBy, model.waiverValue(),
                            round(fair.fairness(), 3)),
                    round(partnerFit, 2),
                    signal.nudge(),
                    round(acceptance, 2),
                    round(score, 3),
                    finder.reasons(this, depth));
        }

        private static String side(int side) {
            return side == 1 ? "partner" : side == 2 ? "you" : null;
        }

        private static TradeSuggestion.Impact impact(LeagueModel.TeamModel team, LeagueModel.Evaluation after, double gain) {
            double[] before = team.current().strength();
            List<Integer> change = IntStream.range(0, before.length)
                    .mapToObj(k -> (int) Math.round(after.strength()[k] - before[k])).toList();
            return new TradeSuggestion.Impact((int) Math.round(team.windowStrength()),
                    (int) Math.round(after.windowStrength()), round(gain, 2), change);
        }
    }

    /** Plain-English reasons, most important first: depth, window, gains, fairness, then trade history. */
    private List<String> reasons(Candidate c, DepthAnalyzer depth) {
        List<String> reasons = new ArrayList<>();
        int me = c.me().rosterId();
        int them = c.partner().rosterId();
        WindowTier myTier = c.me().projection().window().tier();
        WindowTier theirTier = c.partner().projection().window().tier();

        // 1. Their need, met from my depth.
        positionsOf(c.give()).stream()
                .filter(p -> depth.isThin(them, p))
                .findFirst()
                .ifPresent(p -> reasons.add("They're %s and thin at %s (%s); %s.".formatted(
                        tierPhrase(theirTier), p, why(depth.depth(them, p)), myDepthPhrase(depth.depth(me, p), c.give(), p))));
        // 2. My need, met from their depth.
        positionsOf(c.get()).stream()
                .filter(p -> depth.isThin(me, p))
                .findFirst()
                .ifPresent(p -> reasons.add("You're thin at %s (%s), and %s.".formatted(
                        p, why(depth.depth(me, p)), theirDepthPhrase(depth.depth(them, p), c.get(), p))));
        // 3. Window fit for each side.
        windowReason(theirTier, c.give(), c.partnerFit(), true).ifPresent(reasons::add);
        windowReason(myTier, c.get(), windowFit(myTier, c.get()), false).ifPresent(reasons::add);
        // 4. Gains for both.
        reasons.add("Window-weighted strength rises %.1f%% for you and %.1f%% for them.".formatted(c.myGain(), c.theirGain()));
        // 5. Fairness.
        reasons.add(fairnessReason(c.fair()));
        // 6. Their trade history.
        reasons.addAll(c.signal().reasons().stream().limit(2).toList());
        return reasons;
    }

    /** e.g. "You get the best asset, worth a 1,200 consolidation premium, and free a roster spot (+650); ..." */
    static String fairnessReason(TradeFairness.Result fair) {
        int pct = (int) Math.round(100 * (1 - fair.fairness()));
        String verdict = pct == 0 ? "even" : "within " + pct + "%";
        List<String> parts = new ArrayList<>();
        if (fair.premium().premium() > 0) {
            parts.add("%s the best asset in the deal, worth a %,d consolidation premium".formatted(
                    fair.premium().premiumSide() == 1 ? "They get" : "You get", fair.premium().premium()));
        }
        WaiverAdjustment.Result w = fair.waiver();
        if (w.credit() > 0) {
            String who = w.side() == 1 ? "they" : "you";
            String spots = w.spots() == 1 ? "a roster spot" : w.spots() + " roster spots";
            parts.add(parts.isEmpty()
                    ? "%s free %s for a waiver pickup, worth %,d".formatted(capitalize(who), spots, w.credit())
                    : "%s free %s for a waiver pickup, worth %,d".formatted(who, spots, w.credit()));
        }
        if (parts.isEmpty()) {
            return pct == 0 ? "Market values are even." : "Market values are within %d%%.".formatted(pct);
        }
        return "%s; adjusted values are %s.".formatted(String.join(", and ", parts), verdict);
    }

    private static String capitalize(String s) {
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private java.util.Optional<String> windowReason(WindowTier tier, List<LeagueModel.Asset> incoming, double fit, boolean partner) {
        if (fit < 0.3) {
            return java.util.Optional.empty();
        }
        String who = partner ? "They're" : "You're";
        String what = switch (tier) {
            case REBUILD, RETOOL -> describeYouth(incoming);
            case CONTENDER -> describeVeterans(incoming);
            case FRINGE -> null;
        };
        if (what == null) {
            return java.util.Optional.empty();
        }
        String verb = tier == WindowTier.CONTENDER ? "help%s win now".formatted(incoming.size() == 1 ? "s" : "")
                : "fit%s the timeline".formatted(incoming.size() == 1 ? "s" : "");
        return java.util.Optional.of("%s %s, and %s %s.".formatted(who, tierPhrase(tier), what, verb));
    }

    private String describeYouth(List<LeagueModel.Asset> incoming) {
        List<String> parts = new ArrayList<>();
        for (LeagueModel.Asset a : incoming) {
            if (a.isPick()) {
                parts.add("the " + a.view().name());
            } else if (isYoung(a)) {
                parts.add("%s (%s)".formatted(a.view().name(), formatAge(a.ageNow())));
            }
        }
        return parts.isEmpty() ? null : String.join(" and ", parts);
    }

    private String describeVeterans(List<LeagueModel.Asset> incoming) {
        List<String> parts = incoming.stream()
                .filter(a -> !a.isPick() && a.ageNow() != null && a.ageNow() > props.windowFit().youngAge())
                .map(a -> "%s (%s)".formatted(a.view().name(), formatAge(a.ageNow())))
                .toList();
        return parts.isEmpty() ? null : String.join(" and ", parts);
    }

    private static String formatAge(double age) {
        return "%d".formatted((int) Math.floor(age));
    }

    private static List<Position> positionsOf(List<LeagueModel.Asset> side) {
        return side.stream().filter(a -> !a.isPick()).map(LeagueModel.Asset::position).distinct().toList();
    }

    private static String why(PositionDepth d) {
        String room = ordinalRoom(d);
        if (d.weakestSlot() != null) {
            return d.weakestSlot() + " below the league median, " + room;
        }
        return room;
    }

    /** "the 2nd-best WR room" / "the best WR room" / "the 10th-best RB room". */
    private static String ordinalRoom(PositionDepth d) {
        String rank = d.leagueRank() == 1 ? "best" : com.dynastywindow.projection.PickValuer.ordinal(d.leagueRank()) + "-best";
        return "the " + rank + " " + d.position() + " room";
    }

    private static String myDepthPhrase(PositionDepth mine, List<LeagueModel.Asset> give, Position p) {
        String name = give.stream().filter(a -> p == a.position()).map(a -> a.view().name()).findFirst().orElse("a player");
        if (mine != null && mine.status() == DepthStatus.DEEP) {
            return "you have %s with %d startable %s, so %s is spare".formatted(ordinalRoom(mine),
                    mine.startableBackups(), mine.startableBackups() == 1 ? "backup" : "backups", name);
        }
        return "%s is spare on your roster".formatted(name);
    }

    private static String theirDepthPhrase(PositionDepth theirs, List<LeagueModel.Asset> get, Position p) {
        String name = get.stream().filter(a -> p == a.position()).map(a -> a.view().name()).findFirst().orElse("a player");
        if (theirs != null && theirs.status() == DepthStatus.DEEP) {
            return "they have %s with %d startable %s, so they can spare %s".formatted(ordinalRoom(theirs),
                    theirs.startableBackups(), theirs.startableBackups() == 1 ? "backup" : "backups", name);
        }
        return "they can spare %s".formatted(name);
    }

    static String tierPhrase(WindowTier tier) {
        return switch (tier) {
            case CONTENDER -> "contending";
            case FRINGE -> "on the playoff fringe";
            case RETOOL -> "retooling";
            case REBUILD -> "rebuilding";
        };
    }

    private static double round(double v, int places) {
        double f = Math.pow(10, places);
        return Math.round(v * f) / f;
    }
}
