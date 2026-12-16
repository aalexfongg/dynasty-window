package com.dynastywindow.trade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dynastywindow.domain.WindowTier;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;

/** The shipped trades.yml binds, and its window weights say what the README promises. */
public class TradePropertiesTest {

    public static TradeProperties shipped() throws IOException {
        var sources = new YamlPropertySourceLoader().load("trades", new ClassPathResource("trades.yml"));
        return new Binder(ConfigurationPropertySources.from(sources)).bind("trades", TradeProperties.class).get();
    }

    @Test
    void bindsShippedDefaults() throws IOException {
        TradeProperties props = shipped();

        assertThat(props.fairness().minFairness()).isEqualTo(0.80);
        assertThat(props.fairness().maxPremium()).isEqualTo(0.15);
        assertThat(props.fairness().waiver()).isEqualTo(new TradeProperties.Waiver(true, 3));
        assertThat(props.depth().minBackupsKept()).isEqualTo(1);
        assertThat(props.search().maxPerPartner()).isEqualTo(5);
        // Contenders weight this season most; rebuilders weight two seasons out most.
        assertThat(props.weights(WindowTier.CONTENDER).getFirst()).isGreaterThan(props.weights(WindowTier.CONTENDER).getLast());
        assertThat(props.weights(WindowTier.REBUILD).getLast()).isGreaterThan(props.weights(WindowTier.REBUILD).getFirst());
    }

    @Test
    void rejectsWeightsThatDontSumToOne() throws IOException {
        TradeProperties ok = shipped();
        Map<WindowTier, List<Double>> bad = new java.util.EnumMap<>(ok.windowWeights());
        bad.put(WindowTier.REBUILD, List.of(0.5, 0.5, 0.5));

        assertThatThrownBy(() -> new TradeProperties(bad, ok.depth(), ok.fairness(), ok.minGainPct(), ok.windowFit(),
                ok.profile(), ok.scoreWeights(), ok.search())).hasMessageContaining("sum to 1");
    }
}
