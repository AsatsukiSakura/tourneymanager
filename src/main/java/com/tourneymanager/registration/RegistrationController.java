package com.tourneymanager.registration;

import com.tourneymanager.common.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/tournaments/{tournamentId}/registrations")
@RequiredArgsConstructor
public class RegistrationController {
    private final RegistrationService service;

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public RegistrationService.RegistrationView register(@PathVariable long tournamentId,
                                                         @Valid @RequestBody RegisterRequest request) {
        return service.register(tournamentId, new RegistrationService.RegisterCommand(
                request.rank(), request.badgeCount(), request.note(), request.captainVolunteer()));
    }

    @GetMapping("/me")
    public RegistrationService.MyRegistration mine(@PathVariable long tournamentId) {
        return service.mine(tournamentId);
    }

    @PostMapping("/me/withdraw")
    public RegistrationService.RegistrationView withdrawMine(@PathVariable long tournamentId) {
        return service.withdrawMine(tournamentId);
    }

    @GetMapping
    public PageResponse<RegistrationService.RegistrationView> list(
            @PathVariable long tournamentId,
            @RequestParam(required = false) RegistrationStatus status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.list(tournamentId, status, page, size);
    }

    @PostMapping(value = "/{registrationId}/review", consumes = MediaType.APPLICATION_JSON_VALUE)
    public RegistrationService.RegistrationView review(@PathVariable long tournamentId,
                                                       @PathVariable long registrationId,
                                                       @Valid @RequestBody ReviewRequest request) {
        return service.review(tournamentId, registrationId,
                new RegistrationService.ReviewCommand(request.status(), request.note()));
    }

    public record RegisterRequest(
            @Positive(message = "Rank 必须为正整数") @Max(value = 2147483647, message = "Rank 超出范围") Integer rank,
            @Min(value = 0, message = "徽章数量不能为负数") @Max(value = 20, message = "徽章数量不能超过 20") Integer badgeCount,
            @Size(max = 500, message = "备注不能超过 500 个字符") String note,
            Boolean captainVolunteer) {
    }

    public record ReviewRequest(
            @jakarta.validation.constraints.NotNull(message = "请选择审核结果") RegistrationStatus status,
            @Size(max = 500, message = "审核备注不能超过 500 个字符") String note) {
    }
}
