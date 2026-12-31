package com.tourneymanager.icpc;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/tournaments/{tournamentId}/icpc")
@RequiredArgsConstructor
public class IcpcController {
    private final IcpcService service;

    @GetMapping
    public IcpcService.BoardView board(@PathVariable long tournamentId,
                                       @RequestParam(defaultValue = "false") boolean includeFrozen) {
        return service.board(tournamentId, includeFrozen);
    }

    @GetMapping("/console")
    public IcpcService.ConsoleView console(@PathVariable long tournamentId,
                                           @RequestParam(defaultValue = "false") boolean includeFrozen) {
        return service.console(tournamentId, includeFrozen);
    }

    @PutMapping("/config")
    public IcpcService.ConfigView updateConfig(@PathVariable long tournamentId,
                                               @RequestBody IcpcService.ConfigCommand command) {
        return service.updateConfig(tournamentId, command);
    }

    @PostMapping("/problems")
    @ResponseStatus(HttpStatus.CREATED)
    public IcpcService.ProblemView addProblem(@PathVariable long tournamentId,
                                              @RequestBody IcpcService.ProblemInputCommand command) {
        return service.addProblem(tournamentId, command);
    }

    @PostMapping("/problems/batch")
    @ResponseStatus(HttpStatus.CREATED)
    public List<IcpcService.ProblemView> batchAddProblems(@PathVariable long tournamentId,
                                                          @RequestBody IcpcService.BatchProblemsCommand command) {
        return service.batchAddProblems(tournamentId, command);
    }

    @PatchMapping("/problems/{problemId}")
    public IcpcService.ProblemView updateProblem(@PathVariable long tournamentId,
                                                 @PathVariable long problemId,
                                                 @RequestBody IcpcService.ProblemInputCommand command) {
        return service.updateProblem(tournamentId, problemId, command);
    }

    @DeleteMapping("/problems/{problemId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteProblem(@PathVariable long tournamentId, @PathVariable long problemId) {
        service.deleteProblem(tournamentId, problemId);
    }

    @PostMapping("/start")
    public IcpcService.BoardView start(@PathVariable long tournamentId) {
        return service.start(tournamentId);
    }

    @PostMapping("/finish")
    public IcpcService.BoardView finish(@PathVariable long tournamentId,
                                        @RequestBody(required = false) IcpcService.FinishCommand command) {
        return service.finish(tournamentId, command);
    }

    @PostMapping("/unfreeze")
    public IcpcService.BoardView unfreeze(@PathVariable long tournamentId) {
        return service.unfreeze(tournamentId);
    }

    @GetMapping("/reset-preview")
    public IcpcService.ResetPreview resetPreview(@PathVariable long tournamentId) {
        return service.resetPreview(tournamentId);
    }

    @PostMapping("/reset")
    public IcpcService.BoardView reset(@PathVariable long tournamentId,
                                       @RequestBody IcpcService.ResetPreview confirmation) {
        return service.reset(tournamentId, confirmation);
    }

    @PutMapping("/rooms/{entrantId}")
    public IcpcService.TeamRoomView bindRoom(@PathVariable long tournamentId,
                                             @PathVariable long entrantId,
                                             @RequestBody IcpcService.BindRoomCommand command) {
        return service.bindRoom(tournamentId, entrantId, command);
    }

    @PostMapping("/rooms/{entrantId}/import")
    public IcpcService.RoomImportSummary importRoom(@PathVariable long tournamentId,
                                                    @PathVariable long entrantId,
                                                    @RequestBody(required = false) IcpcService.ImportRoomCommand command) {
        return service.importRoomFromMp(tournamentId, entrantId, command);
    }

    @PostMapping("/rooms/import-all")
    public IcpcService.BatchImportSummary importAll(@PathVariable long tournamentId) {
        return service.importAllRoomsFromMp(tournamentId);
    }

    @GetMapping("/attempts")
    public List<IcpcService.AttemptView> attempts(@PathVariable long tournamentId,
                                                  @RequestParam(required = false) Long entrantId,
                                                  @RequestParam(required = false) Long problemId,
                                                  @RequestParam(required = false) IcpcAttemptStatus status,
                                                  @RequestParam(defaultValue = "false") boolean includeFrozen) {
        return service.attempts(tournamentId, entrantId, problemId, status, includeFrozen);
    }

    @PostMapping("/attempts")
    @ResponseStatus(HttpStatus.CREATED)
    public IcpcService.AttemptView recordAttempt(@PathVariable long tournamentId,
                                                 @RequestBody IcpcService.RecordAttemptCommand command) {
        return service.recordAttempt(tournamentId, command);
    }

    @PostMapping("/attempts/{attemptId}/void")
    public IcpcService.AttemptView voidAttempt(@PathVariable long tournamentId,
                                               @PathVariable long attemptId,
                                               @RequestBody(required = false) IcpcService.VoidAttemptCommand command) {
        return service.voidAttempt(tournamentId, attemptId, command);
    }
}
