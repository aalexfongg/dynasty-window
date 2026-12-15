package com.dynastywindow.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ValueFormatTest {

    @Test
    void keyRoundTrips() {
        for (ValueFormat format : new ValueFormat[] {
                ValueFormat.exact(1, 12, 0), ValueFormat.exact(2, 14, 0.5), ValueFormat.exact(2, 10, 1)}) {
            assertThat(ValueFormat.fromKey(format.key())).contains(format);
        }
    }

    @Test
    void rejectsUnknownKeys() {
        assertThat(ValueFormat.fromKey("redraft-qb1-t12-ppr1")).isEmpty();
        assertThat(ValueFormat.fromKey("dynasty-qb1-t12")).isEmpty();
    }
}
