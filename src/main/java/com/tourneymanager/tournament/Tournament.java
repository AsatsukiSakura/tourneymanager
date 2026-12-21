package com.tourneymanager.tournament;

import java.time.LocalDate;

public record Tournament(long id, String name, Ruleset ruleset, LocalDate startDate,
                         String description, long participantCount) {
}
