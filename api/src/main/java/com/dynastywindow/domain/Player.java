package com.dynastywindow.domain;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** NFL player metadata. {@code birthDate} is preferred over {@code age} for projections because it is exact. */
public record Player(
        String id,
        String fullName,
        Position position,
        String team,
        LocalDate birthDate,
        Integer age,
        Integer yearsExperience,
        String status) {

    /** Age in fractional years on the given date, or null when unknown. */
    public Double ageOn(LocalDate date) {
        if (birthDate != null) {
            return ChronoUnit.DAYS.between(birthDate, date) / 365.25;
        }
        return age == null ? null : age.doubleValue();
    }
}
