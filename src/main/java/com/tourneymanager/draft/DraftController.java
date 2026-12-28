package com.tourneymanager.draft;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/tournaments/{tournamentId}/draft")
@RequiredArgsConstructor
public class DraftController {
    private final DraftService service;

    @GetMapping
    public DraftService.BoardView board(@PathVariable long tournamentId) {
        return service.board(tournamentId);
    }

    @PutMapping(value = "/config", consumes = MediaType.APPLICATION_JSON_VALUE)
    public DraftService.BoardView updateConfig(@PathVariable long tournamentId,
                                               @Valid @RequestBody ConfigRequest request) {
        return service.updateConfig(tournamentId, request.rosterSize());
    }

    @PostMapping(value = "/captains", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public DraftService.BoardView addCaptain(@PathVariable long tournamentId,
                                             @Valid @RequestBody AddCaptainRequest request) {
        return service.addCaptain(tournamentId, new DraftService.AddCaptainCommand(
                request.registrationId(), request.coachRegistrationId(),
                request.teamName(), request.teamTag(), request.teamDescription()));
    }

    @PutMapping(value = "/captains/{captainId}/playing-captain", consumes = MediaType.APPLICATION_JSON_VALUE)
    public DraftService.BoardView setPlayingCaptain(@PathVariable long tournamentId,
                                                    @PathVariable long captainId,
                                                    @Valid @RequestBody SetPlayingCaptainRequest request) {
        return service.setPlayingCaptain(tournamentId, captainId, request.osuUserId());
    }

    @PatchMapping(value = "/captains/{captainId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public DraftService.BoardView updateCaptain(@PathVariable long tournamentId,
                                                @PathVariable long captainId,
                                                @Valid @RequestBody UpdateCaptainRequest request) {
        return service.updateCaptainTeam(tournamentId, captainId, new DraftService.UpdateCaptainTeamCommand(
                request.teamName(), request.teamTag(), request.teamDescription()));
    }

    @DeleteMapping("/captains/{captainId}")
    public DraftService.BoardView removeCaptain(@PathVariable long tournamentId, @PathVariable long captainId) {
        return service.removeCaptain(tournamentId, captainId);
    }

    @PutMapping(value = "/order", consumes = MediaType.APPLICATION_JSON_VALUE)
    public DraftService.BoardView reorder(@PathVariable long tournamentId,
                                          @Valid @RequestBody ReorderRequest request) {
        return service.reorderCaptains(tournamentId, new DraftService.ReorderCommand(
                request.captainIds(), request.sortBy()));
    }

    @PostMapping("/start")
    public DraftService.BoardView start(@PathVariable long tournamentId) {
        return service.start(tournamentId);
    }

    @PostMapping(value = "/picks", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public DraftService.BoardView makePick(@PathVariable long tournamentId,
                                           @Valid @RequestBody PickRequest request) {
        return service.makePick(tournamentId, request.registrationId(), request.sessionId(), request.pickNumber(), request.captainId());
    }

    @PostMapping("/picks/undo")
    public DraftService.BoardView undoLastPick(@PathVariable long tournamentId, @Valid @RequestBody UndoRequest request) {
        return service.undoLastPick(tournamentId, request.latestPickId());
    }

    @PostMapping("/complete")
    public DraftService.BoardView completeEarly(@PathVariable long tournamentId) {
        return service.completeEarly(tournamentId);
    }

    @PostMapping("/reset")
    public DraftService.BoardView reset(@PathVariable long tournamentId) {
        return service.reset(tournamentId);
    }

    @PostMapping("/finalize")
    public DraftService.BoardView finalizeDraft(@PathVariable long tournamentId) {
        return service.finalizeDraft(tournamentId);
    }

    public record ConfigRequest(
            @NotNull(message = "请填写每队目标人数")
            @Min(value = 2, message = "每队目标人数至少为 2")
            @Max(value = 16, message = "每队目标人数最多为 16") Integer rosterSize) {
    }

    public record AddCaptainRequest(
            @Positive(message = "registrationId 必须为正整数") Long registrationId,
            @Positive(message = "coachRegistrationId 必须为正整数") Long coachRegistrationId,
            @Size(max = 80, message = "队伍名称不能超过 80 个字符") String teamName,
            @Size(max = 12, message = "队伍简称不能超过 12 个字符") String teamTag,
            @Size(max = 500, message = "队伍简介不能超过 500 个字符") String teamDescription) {
    }

    public record SetPlayingCaptainRequest(
            @NotNull(message = "请选择要设为场上队长的队员") @Positive(message = "osuUserId 必须为正整数")
            Long osuUserId) {
    }

    public record UpdateCaptainRequest(
            @NotBlank(message = "请填写队伍名称") @Size(max = 80, message = "队伍名称不能超过 80 个字符") String teamName,
            @Size(max = 12, message = "队伍简称不能超过 12 个字符") String teamTag,
            @Size(max = 500, message = "队伍简介不能超过 500 个字符") String teamDescription) {
    }

    public record ReorderRequest(List<Long> captainIds, DraftOrderSort sortBy) {
    }

    public record PickRequest(
            @NotNull(message = "请选择要选中的选手") @Positive(message = "registrationId 必须为正整数")
            Long registrationId, @NotNull @Positive Long sessionId, @NotNull @Positive Integer pickNumber,
            @NotNull @Positive Long captainId) {
    }

    public record UndoRequest(@NotNull @Positive Long latestPickId) {
    }
}
