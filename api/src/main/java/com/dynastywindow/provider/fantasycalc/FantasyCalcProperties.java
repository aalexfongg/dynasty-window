package com.dynastywindow.provider.fantasycalc;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param valuesTtl how often values are refreshed per format; FantasyCalc updates roughly daily
 * @param snapshotRetention how long old snapshots are kept; raise it to keep a value history
 * @param supportedTeamCounts league sizes FantasyCalc publishes values for; others round to the nearest
 */
@ConfigurationProperties("providers.fantasycalc")
public record FantasyCalcProperties(
        String baseUrl,
        Duration valuesTtl,
        Duration snapshotRetention,
        List<Integer> supportedTeamCounts) {}
