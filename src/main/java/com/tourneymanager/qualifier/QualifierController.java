package com.tourneymanager.qualifier;

import com.tourneymanager.tournament.SeedingMethod;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequiredArgsConstructor
public class QualifierController {
    private final QualifierService service;

    @GetMapping("/api/tournaments/{tournamentId}/qualifier-sessions")
    public List<QualifierService.SessionView> sessions(@PathVariable long tournamentId) {
        return service.listSessions(tournamentId);
    }

    @PostMapping(value = "/api/tournaments/{tournamentId}/qualifier-sessions", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public QualifierService.SessionView createSession(@PathVariable long tournamentId,
                                                      @Valid @RequestBody SessionCreateRequest request) {
        return service.createSession(tournamentId,
                new QualifierService.SessionCommand(request.stageId(), request.name(), request.mpLink(), request.playedAt()));
    }

    @PatchMapping(value = "/api/qualifier-sessions/{sessionId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public QualifierService.SessionView updateSession(@PathVariable long sessionId,
                                                      @Valid @RequestBody SessionUpdateRequest request) {
        return service.updateSession(sessionId, new QualifierService.SessionUpdateCommand(
                request.name(), request.mpLink(), request.playedAt(), request.status()));
    }

    @GetMapping("/api/qualifier-sessions/{sessionId}/detail")
    public QualifierService.SessionDetail detail(@PathVariable long sessionId) {
        return service.detail(sessionId);
    }

    @PutMapping(value = "/api/qualifier-sessions/{sessionId}/scores/{entrantId}/{slotId}",
            consumes = MediaType.APPLICATION_JSON_VALUE)
    public QualifierService.ScoreView putScore(@PathVariable long sessionId, @PathVariable long entrantId,
                                               @PathVariable long slotId, @Valid @RequestBody ScoreRequest request) {
        return service.putScore(sessionId, entrantId, slotId,
                new QualifierService.ScoreCommand(request.score(), request.accuracy(), request.maxCombo(), request.mods()));
    }

    @DeleteMapping("/api/qualifier-sessions/{sessionId}/scores/{entrantId}/{slotId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteScore(@PathVariable long sessionId, @PathVariable long entrantId, @PathVariable long slotId) {
        service.deleteScore(sessionId, entrantId, slotId);
    }

    @PostMapping(value = "/api/qualifier-sessions/{sessionId}/import", consumes = MediaType.APPLICATION_JSON_VALUE)
    public QualifierService.ImportSummary importMatch(@PathVariable long sessionId,
                                                      @Valid @RequestBody ImportRequest request) {
        return service.importMatch(sessionId, request.mpLink());
    }

    @PostMapping("/api/tournaments/{tournamentId}/seeding/generate")
    public QualifierService.SeedingResponse generateSeeding(@PathVariable long tournamentId,
                                                            @Valid @RequestBody(required = false) SeedingRequest request) {
        Long stageId = request == null ? null : request.stageId();
        SeedingMethod method = request == null ? null : request.method();
        return service.generateSeeding(tournamentId, stageId, method);
    }

    @GetMapping("/api/tournaments/{tournamentId}/seeding")
    public QualifierService.SeedingResponse seeding(@PathVariable long tournamentId,
                                                    @RequestParam(required = false) Long stageId,
                                                    @RequestParam(required = false) SeedingMethod method) {
        return service.seeding(tournamentId, stageId, method);
    }

    public record SessionCreateRequest(
            @NotNull(message = "请选择资格赛赛段") Long stageId,
            @NotBlank(message = "请填写场次名称") @Size(max = 80, message = "场次名称不能超过 80 个字符") String name,
            @Size(max = 255, message = "mp link 不能超过 255 个字符") String mpLink,
            LocalDateTime playedAt) {
    }

    public record SessionUpdateRequest(
            @Size(max = 80, message = "场次名称不能超过 80 个字符") String name,
            @Size(max = 255, message = "mp link 不能超过 255 个字符") String mpLink,
            LocalDateTime playedAt,
            QualifierSessionStatus status) {
    }

    public record ScoreRequest(
            @NotNull(message = "请填写分数") @Min(value = 0, message = "分数不能为负数")
            @Max(value = 9999999999L, message = "分数超出范围") Long score,
            @DecimalMin(value = "0.00", message = "准确率不能为负数") @DecimalMax(value = "100.00", message = "准确率不能超过 100")
            @Digits(integer = 3, fraction = 4, message = "准确率最多 4 位小数") BigDecimal accuracy,
            @Min(value = 0, message = "最大连击数不能为负数") @Max(value = 100000, message = "最大连击数超出范围") Integer maxCombo,
            @Size(max = 64, message = "mods 不能超过 64 个字符") String mods) {
    }

    public record ImportRequest(
            @NotBlank(message = "请输入 mp link 或房间 ID") @Size(max = 255, message = "mp link 不能超过 255 个字符") String mpLink) {
    }

    public record SeedingRequest(Long stageId, SeedingMethod method) {
    }
}
