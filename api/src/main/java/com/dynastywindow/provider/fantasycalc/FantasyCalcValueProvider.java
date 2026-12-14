package com.dynastywindow.provider.fantasycalc;

import com.dynastywindow.cache.DailyDataset;
import com.dynastywindow.cache.RefreshLog;
import com.dynastywindow.cache.ValueSnapshotStore;
import com.dynastywindow.domain.Cached;
import com.dynastywindow.domain.League;
import com.dynastywindow.domain.PickValue;
import com.dynastywindow.domain.PlayerValue;
import com.dynastywindow.domain.Position;
import com.dynastywindow.domain.ValueFormat;
import com.dynastywindow.domain.ValueSnapshot;
import com.dynastywindow.provider.ValueProvider;
import com.dynastywindow.provider.http.ResilientHttpClient;
import com.dynastywindow.provider.http.UpstreamException;
import com.dynastywindow.provider.fantasycalc.FantasyCalcDtos.EntryDto;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@link ValueProvider} backed by FantasyCalc's dynasty values, which are derived from real trades in other
 * leagues. Each format (QB count, team count, PPR) is a separate {@link DailyDataset}: fetched at most once per
 * TTL, stored as a dated snapshot, and memoized. Page loads never call FantasyCalc directly.
 */
public class FantasyCalcValueProvider implements ValueProvider {

    public static final String SOURCE = "fantasycalc";

    private static final Logger log = LoggerFactory.getLogger(FantasyCalcValueProvider.class);
    private static final TypeReference<List<EntryDto>> ENTRIES = new TypeReference<>() {};

    private final ResilientHttpClient client;
    private final ValueSnapshotStore store;
    private final RefreshLog refreshLog;
    private final JsonMapper json;
    private final FantasyCalcProperties props;
    private final Clock clock;
    private final Map<String, DailyDataset<ValueSnapshot>> datasets = new ConcurrentHashMap<>();

    public FantasyCalcValueProvider(ResilientHttpClient client, ValueSnapshotStore store, RefreshLog refreshLog,
            JsonMapper json, FantasyCalcProperties props, Clock clock) {
        this.client = client;
        this.store = store;
        this.refreshLog = refreshLog;
        this.json = json;
        this.props = props;
        this.clock = clock;
    }

    @Override
    public String sourceName() {
        return "FantasyCalc";
    }

    /**
     * Maps a league to FantasyCalc's parameters: superflex or 2+ QB slots means {@code numQbs=2}; team count rounds
     * to the nearest supported size; PPR rounds to 0, 0.5 or 1. TE premium and IDP aren't modeled by FantasyCalc,
     * so those leagues are flagged as approximate.
     */
    @Override
    public ValueFormat formatFor(League league) {
        List<String> approximations = new ArrayList<>();
        int numQbs = league.isSuperflex() ? 2 : 1;

        int teams = league.totalRosters();
        int numTeams = props.supportedTeamCounts().stream()
                .min(Comparator.comparingInt((Integer n) -> Math.abs(n - teams)).thenComparing(Comparator.reverseOrder()))
                .orElse(12);
        if (numTeams != teams) {
            approximations.add("Values are for %d-team leagues; this league has %d teams.".formatted(numTeams, teams));
        }

        double rec = league.scoring().pointsPerReception();
        double ppr = Math.max(0, Math.min(1, Math.round(rec * 2) / 2.0));
        if (ppr != rec) {
            approximations.add("Values use %s PPR; this league scores %s per reception.".formatted(fmt(ppr), fmt(rec)));
        }
        if (league.scoring().tightEndPremium() > 0) {
            approximations.add("TE premium (+%s per TE catch) isn't reflected in market values.".formatted(fmt(league.scoring().tightEndPremium())));
        }
        if (league.hasIdp()) {
            approximations.add("IDP players have no market values and are left out.");
        }
        return new ValueFormat(numQbs, numTeams, ppr, approximations);
    }

    @Override
    public Cached<ValueSnapshot> values(ValueFormat format) {
        return dataset(format).get();
    }

    /** Refreshes a format now, ignoring its age. For the scheduled daily refresh job. */
    public Cached<ValueSnapshot> refresh(ValueFormat format) {
        return dataset(format).forceRefresh();
    }

    private DailyDataset<ValueSnapshot> dataset(ValueFormat format) {
        ValueFormat key = new ValueFormat(format.numQbs(), format.numTeams(), format.ppr(), List.of());
        return datasets.computeIfAbsent(key.key(), k -> new DailyDataset<>(
                SOURCE + ":" + k, props.valuesTtl(), client, refreshLog, clock,
                () -> store.latest(SOURCE, key).map(s -> Cached.fresh(s, s.fetchedAt())),
                fetchedAt -> fetchAndStore(key, fetchedAt)));
    }

    private ValueSnapshot fetchAndStore(ValueFormat format, Instant fetchedAt) {
        String body = client.get("/values/current?isDynasty=true&numQbs={qbs}&numTeams={teams}&ppr={ppr}",
                format.numQbs(), format.numTeams(), fmt(format.ppr()));
        if (body == null) {
            throw new UpstreamException("FantasyCalc returned no values for " + format.key(), false, null);
        }
        ValueSnapshot snapshot = toSnapshot(json.readValue(body, ENTRIES), format, fetchedAt);
        if (snapshot.players().isEmpty()) {
            // An empty list would wipe out every value; treat it as a failed refresh and keep the old snapshot.
            throw new UpstreamException("FantasyCalc returned an empty value list for " + format.key(), false, null);
        }
        store.save(snapshot);
        store.deleteOlderThan(SOURCE, format, fetchedAt.minus(props.snapshotRetention()));
        return snapshot;
    }

    static ValueSnapshot toSnapshot(List<EntryDto> entries, ValueFormat format, Instant fetchedAt) {
        List<PlayerValue> players = new ArrayList<>();
        List<PickValue> picks = new ArrayList<>();
        for (EntryDto e : entries) {
            if (e.player() == null || e.value() == null) {
                continue;
            }
            if ("PICK".equals(e.player().position())) {
                Optional<PickValue> pick = PickLabelParser.parse(e.player().name(), e.value(), format.numTeams());
                pick.ifPresentOrElse(picks::add, () -> log.warn("Unrecognized FantasyCalc pick label: {}", e.player().name()));
            } else if (e.player().sleeperId() != null) {
                players.add(new PlayerValue(e.player().sleeperId(), e.player().name(), Position.parse(e.player().position()),
                        e.value(), orZero(e.redraftValue()), orZero(e.overallRank()), orZero(e.positionRank()), orZero(e.trend30Day())));
            }
        }
        return new ValueSnapshot(SOURCE, format, fetchedAt, players, picks);
    }

    private static int orZero(Integer i) {
        return i == null ? 0 : i;
    }

    private static String fmt(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }
}
