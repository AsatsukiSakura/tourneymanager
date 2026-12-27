package com.tourneymanager.prelim;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/tournaments/{tournamentId}/groups")
@RequiredArgsConstructor
public class GroupStageController {
    private final GroupStageService service;

    @GetMapping
    public GroupStageService.GroupBoardView board(@PathVariable long tournamentId) {
        return service.board(tournamentId);
    }

    @PutMapping(value = "/config", consumes = MediaType.APPLICATION_JSON_VALUE)
    public GroupStageService.GroupBoardView updateConfig(@PathVariable long tournamentId,
                                                         @Valid @RequestBody GroupStageService.ConfigCommand request) {
        return service.updateConfig(tournamentId, request);
    }

    @PostMapping(value = "/assign", consumes = MediaType.APPLICATION_JSON_VALUE)
    public GroupStageService.GroupBoardView assign(@PathVariable long tournamentId,
                                                   @Valid @RequestBody(required = false) GroupStageService.AssignCommand request) {
        return service.assign(tournamentId, request);
    }

    @PostMapping("/generate-matches")
    public GroupStageService.GroupBoardView generateMatches(@PathVariable long tournamentId) {
        return service.generateMatches(tournamentId);
    }

    @PutMapping(value = "/tiebreak", consumes = MediaType.APPLICATION_JSON_VALUE)
    public GroupStageService.GroupBoardView updateTiebreak(@PathVariable long tournamentId,
                                                           @Valid @RequestBody TiebreakRequest request) {
        return service.updateTiebreak(tournamentId, request.items());
    }

    @PostMapping("/reset")
    public GroupStageService.GroupBoardView reset(@PathVariable long tournamentId) {
        return service.reset(tournamentId);
    }

    public record TiebreakRequest(@NotEmpty(message = "请提供同分顺位") List<GroupStageService.TiebreakItem> items) {
    }
}
