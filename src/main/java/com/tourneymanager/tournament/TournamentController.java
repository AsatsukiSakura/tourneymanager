package com.tourneymanager.tournament;

import com.tourneymanager.common.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/tournaments")
@RequiredArgsConstructor
public class TournamentController {
    private final TournamentService service;

    @GetMapping
    public PageResponse<TournamentService.TournamentSummary> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "12") int size,
            @RequestParam(required = false) TournamentStatus status,
            @RequestParam(required = false) Ruleset ruleset,
            @RequestParam(required = false) TournamentFormat format,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "false") boolean mine,
            @RequestParam(required = false) String sort) {
        return service.list(page, size, status, ruleset, format, q, mine, sort);
    }

    @GetMapping("/{id}")
    public TournamentService.TournamentDetail get(@PathVariable long id) {
        return service.getDetail(id);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public TournamentService.TournamentDetail create(@Valid @RequestBody TournamentRequest request) {
        return service.create(request.toCommand());
    }

    @PutMapping(value = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public TournamentService.TournamentDetail update(@PathVariable long id,
                                                     @Valid @RequestBody TournamentRequest request) {
        return service.update(id, request.toCommand());
    }

    @PostMapping(value = "/{id}/status", consumes = MediaType.APPLICATION_JSON_VALUE)
    public TournamentService.TournamentDetail transition(@PathVariable long id,
                                                         @Valid @RequestBody StatusRequest request) {
        return service.transition(id, request.status());
    }

    @GetMapping("/{id}/staff")
    public List<TournamentService.StaffView> staff(@PathVariable long id) {
        return service.staff(id);
    }

    @PostMapping(value = "/{id}/staff", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public TournamentService.StaffView addStaff(@PathVariable long id,
                                                @Valid @RequestBody AddStaffRequest request) {
        return service.addStaff(id, request.osuUserId(), request.username(), request.role());
    }

    @DeleteMapping("/{id}/staff/{staffRoleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeStaff(@PathVariable long id, @PathVariable long staffRoleId) {
        service.removeStaff(id, staffRoleId);
    }

    public record TournamentRequest(
            @NotBlank(message = "请填写赛事名称") @Size(max = 120, message = "赛事名称不能超过 120 个字符") String name,
            @NotNull(message = "请选择游戏模式") Ruleset ruleset,
            TournamentFormat format,
            DraftTiming draftTiming,
            DraftMode draftMode,
            Boolean coachEnabled,
            LocalDate startDate,
            @Size(max = 2000, message = "赛事简介不能超过 2000 个字符") String description,
            LocalDateTime registrationOpensAt,
            LocalDateTime registrationClosesAt,
            @Positive(message = "Rank 下限必须为正整数") @Max(value = 2147483647, message = "Rank 超出范围") Integer minRank,
            @Positive(message = "Rank 上限必须为正整数") @Max(value = 2147483647, message = "Rank 超出范围") Integer maxRank,
            @DecimalMin(value = "0.00", message = "BWS 下限不能为负数") @Digits(integer = 10, fraction = 2, message = "BWS 最多两位小数") BigDecimal minBws,
            @DecimalMin(value = "0.00", message = "BWS 上限不能为负数") @Digits(integer = 10, fraction = 2, message = "BWS 最多两位小数") BigDecimal maxBws,
            @Min(value = 1, message = "队伍人数下限至少为 1") @Max(value = 16, message = "队伍人数上限最多为 16") Integer teamMinSize,
            @Min(value = 1, message = "队伍人数下限至少为 1") @Max(value = 16, message = "队伍人数上限最多为 16") Integer teamMaxSize,
            SeedingMethod seedingMethod,
            PrelimFormat prelimFormat,
            BracketType bracketType,
            Boolean grandFinalResetEnabled) {
        public TournamentRequest {
            name = normalize(name);
            description = description == null ? null : normalize(description);
        }

        public TournamentService.CreateCommand toCommand() {
            return new TournamentService.CreateCommand(name, ruleset, format, draftTiming, draftMode, coachEnabled,
                    startDate, description, registrationOpensAt, registrationClosesAt, minRank, maxRank, minBws, maxBws,
                    teamMinSize, teamMaxSize, seedingMethod, prelimFormat, bracketType, grandFinalResetEnabled);
        }
    }

    public record StatusRequest(@NotNull(message = "请选择目标状态") TournamentStatus status) {
    }

    public record AddStaffRequest(
            @NotNull(message = "请填写 osu! 用户 ID") @Positive(message = "osu! 用户 ID 必须为正整数")
            @Max(value = 2147483647, message = "osu! 用户 ID 超出范围") Long osuUserId,
            @Size(max = 64, message = "用户名不能超过 64 个字符") String username,
            @NotNull(message = "请选择 Staff 角色") StaffRole role) {
        public AddStaffRequest {
            username = username == null ? null : normalize(username);
        }
    }

    private static String normalize(String value) {
        return value == null ? null : value.replaceAll("(?U)^\\s+|\\s+$", "");
    }
}
