package com.tourneymanager.bracket;

import com.tourneymanager.tournament.BracketType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequiredArgsConstructor
public class BracketController {
    private final BracketService service;

    @PostMapping("/api/tournaments/{tournamentId}/bracket/generate")
    public BracketService.BracketResponse generate(@PathVariable long tournamentId,
                                                   @Valid @RequestBody(required = false) GenerateRequest request) {
        BracketService.GenerateCommand command = request == null
                ? new BracketService.GenerateCommand(null, false, null, null)
                : new BracketService.GenerateCommand(request.bracketType(), request.force(), request.bestOf(),
                        request.grandFinalResetEnabled());
        return service.generate(tournamentId, command);
    }

    @GetMapping("/api/tournaments/{tournamentId}/bracket")
    public BracketService.BracketResponse bracket(@PathVariable long tournamentId) {
        return service.bracket(tournamentId);
    }

    @GetMapping("/api/tournaments/{tournamentId}/matches")
    public List<BracketService.MatchSummary> matches(@PathVariable long tournamentId,
                                                     @RequestParam(required = false) MatchStatus status,
                                                     @RequestParam(required = false) BracketSection section) {
        return service.matches(tournamentId, status, section);
    }

    @GetMapping("/api/matches/{matchId}")
    public BracketService.MatchDetail match(@PathVariable long matchId) {
        return service.match(matchId);
    }

    @PatchMapping(value = "/api/matches/{matchId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public BracketService.MatchDetail update(@PathVariable long matchId, @Valid @RequestBody MatchUpdateRequest request) {
        return service.update(matchId, new BracketService.MatchUpdateCommand(request.scheduledAt(), request.bestOf(),
                request.mpLink(), request.notes()));
    }

    @PostMapping("/api/matches/{matchId}/start")
    public BracketService.MatchDetail start(@PathVariable long matchId) {
        return service.start(matchId);
    }

    @PostMapping(value = "/api/matches/{matchId}/import", consumes = MediaType.APPLICATION_JSON_VALUE)
    public BracketService.ImportSummary importMatch(@PathVariable long matchId, @Valid @RequestBody ImportRequest request) {
        return service.importMatch(matchId, request.mpLink());
    }

    @PostMapping(value = "/api/matches/{matchId}/games", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public BracketService.MatchDetail addGame(@PathVariable long matchId, @Valid @RequestBody GameRequest request) {
        return service.addGame(matchId, new BracketService.GameCommand(request.slotId(), request.beatmapId(),
                request.beatmapTitle(), request.mods(), request.entrant1Score(), request.entrant2Score(),
                request.winnerEntrantId(), request.status(), request.reviewNote()));
    }

    @PatchMapping(value = "/api/matches/{matchId}/games/{gameId}/review", consumes = MediaType.APPLICATION_JSON_VALUE)
    public BracketService.MatchDetail reviewGame(@PathVariable long matchId, @PathVariable long gameId,
                                                 @Valid @RequestBody ReviewRequest request) {
        return service.reviewGame(matchId, gameId, new BracketService.ReviewCommand(request.status(),
                request.entrant1Score(), request.entrant2Score(), request.winnerEntrantId(), request.reviewNote()));
    }

    @PostMapping("/api/matches/{matchId}/finalize")
    public BracketService.MatchDetail finalizeMatch(@PathVariable long matchId) {
        return service.finalizeMatch(matchId);
    }

    @PostMapping(value = "/api/matches/{matchId}/forfeit", consumes = MediaType.APPLICATION_JSON_VALUE)
    public BracketService.MatchDetail forfeit(@PathVariable long matchId, @Valid @RequestBody ForfeitRequest request) {
        return service.forfeit(matchId, new BracketService.ForfeitCommand(request.winnerEntrantId(), request.reason()));
    }

    @PostMapping(value = "/api/matches/{matchId}/banpicks", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public BracketService.BanPickView addBanPick(@PathVariable long matchId, @Valid @RequestBody BanPickRequest request) {
        return service.addBanPick(matchId, new BracketService.BanPickCommand(request.phase(), request.entrantId(),
                request.slotId(), request.actionOrder()));
    }

    @DeleteMapping("/api/matches/{matchId}/banpicks/{banPickId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteBanPick(@PathVariable long matchId, @PathVariable long banPickId) {
        service.deleteBanPick(matchId, banPickId);
    }

    public record GenerateRequest(BracketType bracketType, Boolean force,
                                  @Min(value = 1, message = "BO 至少为 1") @Max(value = 15, message = "BO 最多为 15") Integer bestOf,
                                  Boolean grandFinalResetEnabled) {
    }

    public record MatchUpdateRequest(LocalDateTime scheduledAt,
                                     @Min(value = 1, message = "BO 至少为 1") @Max(value = 15, message = "BO 最多为 15") Integer bestOf,
                                     @Size(max = 255, message = "mp link 不能超过 255 个字符") String mpLink,
                                     @Size(max = 500, message = "备注不能超过 500 个字符") String notes) {
    }

    public record ImportRequest(@NotBlank(message = "请输入 mp link 或房间 ID")
                                @Size(max = 255, message = "mp link 不能超过 255 个字符") String mpLink) {
    }

    public record GameRequest(@Positive(message = "槽位 ID 必须为正整数") Long slotId,
                              @Positive(message = "谱面 ID 必须为正整数") @Max(value = 2147483647, message = "谱面 ID 超出范围") Long beatmapId,
                              @Size(max = 255, message = "谱面标题过长") String beatmapTitle,
                              @Size(max = 64, message = "mods 不能超过 64 个字符") String mods,
                              @Min(value = 0, message = "分数不能为负数") @Max(value = 9999999999L, message = "分数超出范围") Long entrant1Score,
                              @Min(value = 0, message = "分数不能为负数") @Max(value = 9999999999L, message = "分数超出范围") Long entrant2Score,
                              Long winnerEntrantId,
                              GameStatus status,
                              @Size(max = 500, message = "复核备注不能超过 500 个字符") String reviewNote) {
    }

    public record ReviewRequest(@NotNull(message = "请选择对局裁定状态") GameStatus status,
                                @Min(value = 0, message = "分数不能为负数") @Max(value = 9999999999L, message = "分数超出范围") Long entrant1Score,
                                @Min(value = 0, message = "分数不能为负数") @Max(value = 9999999999L, message = "分数超出范围") Long entrant2Score,
                                Long winnerEntrantId,
                                @Size(max = 500, message = "复核备注不能超过 500 个字符") String reviewNote) {
    }

    public record ForfeitRequest(@NotNull(message = "请选择胜者") Long winnerEntrantId,
                                 @Size(max = 500, message = "弃权原因不能超过 500 个字符") String reason) {
    }

    public record BanPickRequest(@NotNull(message = "请选择 BAN 或 PICK") BanPickPhase phase,
                                 @NotNull(message = "请选择执行方") Long entrantId,
                                 @NotNull(message = "请选择图池槽位") Long slotId,
                                 @Min(value = 1, message = "行动顺序需在 1–99 之间") @Max(value = 99, message = "行动顺序需在 1–99 之间") Integer actionOrder) {
    }
}
