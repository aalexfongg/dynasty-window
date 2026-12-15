package com.dynastywindow.projection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dynastywindow.domain.Position;
import java.io.IOException;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;

/** The shipped projector.yml binds, and its default curves match what the README promises. */
public class ProjectorPropertiesTest {

    public static ProjectorProperties shipped() throws IOException {
        var sources = new YamlPropertySourceLoader().load("projector", new ClassPathResource("projector.yml"));
        return new Binder(ConfigurationPropertySources.from(sources)).bind("projector", ProjectorProperties.class).get();
    }

    @Test
    void bindsShippedDefaults() throws IOException {
        ProjectorProperties props = shipped();

        assertThat(props.benchWeight()).isEqualTo(0.2);
        assertThat(props.pickWeight()).isEqualTo(0.5);
        assertThat(props.ageCurves()).containsOnlyKeys(Position.QB, Position.RB, Position.WR, Position.TE);
        assertThat(props.labels().contenderTop()).isEqualTo(0.33);
    }

    @Test
    void defaultCurvesMatchDocumentedShapes() throws IOException {
        Map<Position, Map<Double, Double>> curves = shipped().ageCurves();
        AgeCurve qb = new AgeCurve(curves.get(Position.QB));
        AgeCurve rb = new AgeCurve(curves.get(Position.RB));
        AgeCurve wr = new AgeCurve(curves.get(Position.WR));
        AgeCurve te = new AgeCurve(curves.get(Position.TE));

        assertThat(rb.level(26)).isEqualTo(1.0);
        assertThat(rb.level(27)).isLessThan(1.0);          // RBs decline after ~26
        assertThat(wr.level(29)).isEqualTo(1.0);
        assertThat(wr.level(30)).isLessThan(1.0);          // WRs decline after ~29
        assertThat(qb.level(33)).isEqualTo(1.0);           // QBs hold into their mid-30s
        assertThat(qb.level(35)).isGreaterThan(0.8);
        assertThat(te.level(25)).isEqualTo(1.0);           // TEs peak ~25-30
        assertThat(te.level(30)).isEqualTo(1.0);
        assertThat(te.level(22)).isLessThan(wr.level(22)); // and develop slowest
    }

    @Test
    void rejectsOutOfRangeSettings() {
        var labels = new ProjectorProperties.Labels(0.33, 0.5, 0.75, 0.25);
        assertThatThrownBy(() -> new ProjectorProperties(1.5, 0.5, 0.0, Map.of(), labels))
                .hasMessageContaining("bench-weight");
        assertThatThrownBy(() -> new ProjectorProperties.Labels(0.6, 0.5, 0.75, 0.25))
                .hasMessageContaining("contender-top <= fringe-top");
    }
}
