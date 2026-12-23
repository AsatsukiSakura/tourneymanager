package com.tourneymanager.registration;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/tournaments/{tournamentId}/roster")
@RequiredArgsConstructor
public class RosterController {
    private final RosterService rosterService;

    @GetMapping
    public RosterService.RosterResponse roster(@PathVariable long tournamentId) {
        return rosterService.roster(tournamentId);
    }
}
