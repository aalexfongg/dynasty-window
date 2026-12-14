package com.dynastywindow.domain;

/** One filled starting slot. {@code player} is null when the roster has nobody eligible for the slot. */
public record LineupSpot(RosterSlot slot, ProjectedPlayer player) {}
