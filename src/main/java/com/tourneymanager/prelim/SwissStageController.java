package com.tourneymanager.prelim;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/tournaments/{tournamentId}/swiss")
@RequiredArgsConstructor
public class SwissStageController {
    private final SwissStageService service;

    @GetMapping
    public SwissStageService.SwissBoardView board(@PathVariable long tournamentId) {
        return service.board(tournamentId);
    }

    @PutMapping(value = "/config", consumes = MediaType.APPLICATION_JSON_VALUE)
    public SwissStageService.SwissBoardView updateConfig(@PathVariable long tournamentId,
                                                         @Valid @RequestBody SwissStageService.ConfigCommand request) {
        return service.updateConfig(tournamentId, request);
    }

    @PostMapping("/start")
    public SwissStageService.SwissBoardView start(@PathVariable long tournamentId) {
        return service.start(tournamentId);
    }

    @PostMapping("/next-round")
    public SwissStageService.SwissBoardView nextRound(@PathVariable long tournamentId) {
        return service.pairNextRound(tournamentId);
    }

    @PutMapping(value = "/tiebreak", consumes = MediaType.APPLICATION_JSON_VALUE)
    public SwissStageService.SwissBoardView updateTiebreak(@PathVariable long tournamentId,
                                                           @Valid @RequestBody TiebreakRequest request) {
        return service.updateTiebreak(tournamentId, request.items());
    }

    @PostMapping("/reset")
    public SwissStageService.SwissBoardView reset(@PathVariable long tournamentId) {
        return service.reset(tournamentId);
    }

    public record TiebreakRequest(@NotEmpty(message = "请提供同分顺位") List<SwissStageService.TiebreakItem> items) {
    }
}
