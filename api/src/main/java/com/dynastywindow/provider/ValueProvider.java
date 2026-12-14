package com.dynastywindow.provider;

import com.dynastywindow.domain.Cached;
import com.dynastywindow.domain.League;
import com.dynastywindow.domain.ValueFormat;
import com.dynastywindow.domain.ValueSnapshot;

/** Source of market values for players and picks. FantasyCalc today; swappable for another source later. */
public interface ValueProvider {

    /** Name to credit in the UI. */
    String sourceName();

    /** The closest format this source supports for a league, listing anything that had to be approximated. */
    ValueFormat formatFor(League league);

    /** Values for a format, refreshed from the source at most once a day. */
    Cached<ValueSnapshot> values(ValueFormat format);
}
