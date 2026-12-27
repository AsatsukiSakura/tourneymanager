package com.tourneymanager.coach;

import com.tourneymanager.common.PageResponse;
import com.tourneymanager.registration.RegistrationStatus;
import jakarta.validation.Valid;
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
@RequiredArgsConstructor
public class CoachController {
    private final CoachService service;

    @PostMapping(value = "/api/tournaments/{tournamentId}/coaches/registrations", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public CoachService.CoachRegistrationView register(@PathVariable long tournamentId,
                                                       @Valid @RequestBody CoachRegisterRequest request) {
        return service.register(tournamentId, request.note());
    }

    @GetMapping("/api/tournaments/{tournamentId}/coaches/me")
    public CoachService.MyCoachView mine(@PathVariable long tournamentId) {
        return service.mine(tournamentId);
    }

    @PostMapping("/api/tournaments/{tournamentId}/coaches/me/withdraw")
    public CoachService.CoachRegistrationView withdrawMine(@PathVariable long tournamentId) {
        return service.withdrawMine(tournamentId);
    }

    @GetMapping("/api/tournaments/{tournamentId}/coaches")
    public PageResponse<CoachService.CoachRegistrationView> list(@PathVariable long tournamentId,
                                                                 @RequestParam(required = false) RegistrationStatus status,
                                                                 @RequestParam(defaultValue = "false") boolean all,
                                                                 @RequestParam(defaultValue = "1") int page,
                                                                 @RequestParam(defaultValue = "20") int size) {
        return service.list(tournamentId, status, all, page, size);
    }

    @PostMapping(value = "/api/tournaments/{tournamentId}/coaches/{coachRegId}/review", consumes = MediaType.APPLICATION_JSON_VALUE)
    public CoachService.CoachRegistrationView review(@PathVariable long tournamentId,
                                                     @PathVariable long coachRegId,
                                                     @Valid @RequestBody CoachReviewRequest request) {
        return service.review(tournamentId, coachRegId, request.status(), request.note());
    }

    @PostMapping("/api/tournaments/{tournamentId}/coaches/random-assign")
    public CoachService.RandomAssignResult randomAssign(@PathVariable long tournamentId,
                                                        @RequestBody(required = false) RandomAssignRequest request) {
        boolean approvedOnly = request != null && Boolean.TRUE.equals(request.approvedTeamsOnly());
        return service.randomAssign(tournamentId, approvedOnly);
    }

    @PostMapping(value = "/api/teams/{teamId}/coach/invite", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public CoachService.CoachProposalView inviteCoach(@PathVariable long teamId,
                                                      @Valid @RequestBody InviteCoachRequest request) {
        return service.inviteCoach(teamId, request.coachRegistrationId(), request.message());
    }

    @PostMapping(value = "/api/teams/{teamId}/coach/apply", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public CoachService.CoachProposalView applyToTeam(@PathVariable long teamId,
                                                      @Valid @RequestBody ApplyCoachRequest request) {
        return service.applyToTeam(teamId, request.message());
    }

    @GetMapping("/api/teams/{teamId}/coach/proposals")
    public List<CoachService.CoachProposalView> proposals(@PathVariable long teamId) {
        return service.listTeamProposals(teamId);
    }

    @PostMapping(value = "/api/teams/{teamId}/coach/proposals/{proposalId}/review", consumes = MediaType.APPLICATION_JSON_VALUE)
    public CoachService.CoachProposalView decideProposal(@PathVariable long teamId,
                                                         @PathVariable long proposalId,
                                                         @Valid @RequestBody ProposalDecisionRequest request) {
        return service.decideProposal(teamId, proposalId, request.decision());
    }

    @PostMapping("/api/teams/{teamId}/coach/proposals/{proposalId}/cancel")
    public CoachService.CoachProposalView cancelProposal(@PathVariable long teamId,
                                                         @PathVariable long proposalId) {
        return service.cancelProposal(teamId, proposalId);
    }

    @PutMapping(value = "/api/teams/{teamId}/coach", consumes = MediaType.APPLICATION_JSON_VALUE)
    public CoachService.CoachInfo assignCoach(@PathVariable long teamId,
                                              @Valid @RequestBody AssignCoachRequest request) {
        return service.assignCoachByStaff(teamId, request.coachRegistrationId());
    }

    @DeleteMapping("/api/teams/{teamId}/coach")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unbindCoach(@PathVariable long teamId) {
        service.unbindCoach(teamId);
    }

    public record CoachRegisterRequest(@Size(max = 500, message = "执教简介不能超过 500 个字符") String note) {
    }

    public record CoachReviewRequest(@NotNull(message = "请选择审核结果") RegistrationStatus status,
                                     @Size(max = 500, message = "审核备注不能超过 500 个字符") String note) {
    }

    public record InviteCoachRequest(
            @NotNull(message = "请选择要邀请的教练") @Positive(message = "coachRegistrationId 必须为正整数")
            Long coachRegistrationId,
            @Size(max = 500, message = "留言不能超过 500 个字符") String message) {
    }

    public record ApplyCoachRequest(@Size(max = 500, message = "申请留言不能超过 500 个字符") String message) {
    }

    public record ProposalDecisionRequest(@NotBlank(message = "请选择处理结果") String decision) {
    }

    public record AssignCoachRequest(
            @NotNull(message = "请选择要指派的教练") @Positive(message = "coachRegistrationId 必须为正整数")
            Long coachRegistrationId) {
    }

    public record RandomAssignRequest(Boolean approvedTeamsOnly) {
    }
}
