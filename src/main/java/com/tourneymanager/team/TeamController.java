package com.tourneymanager.team;

import com.tourneymanager.common.PageResponse;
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
@RequiredArgsConstructor
public class TeamController {
    private final TeamService service;

    @GetMapping("/api/tournaments/{tournamentId}/teams")
    public PageResponse<TeamService.TeamSummary> list(@PathVariable long tournamentId,
                                                      @RequestParam(required = false) TeamStatus status,
                                                      @RequestParam(defaultValue = "false") boolean all,
                                                      @RequestParam(defaultValue = "false") boolean recruiting,
                                                      @RequestParam(defaultValue = "1") int page,
                                                      @RequestParam(defaultValue = "20") int size) {
        return service.list(tournamentId, status, all, recruiting, page, size);
    }

    @PostMapping(value = "/api/tournaments/{tournamentId}/teams", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public TeamService.TeamView create(@PathVariable long tournamentId, @Valid @RequestBody CreateTeamRequest request) {
        return service.create(tournamentId, new TeamService.CreateTeamCommand(request.name(), request.tag(),
                request.description(), request.rank(), request.badgeCount()));
    }

    @GetMapping("/api/tournaments/{tournamentId}/teams/mine")
    public TeamService.MyTeams mine(@PathVariable long tournamentId) {
        return service.mine(tournamentId);
    }

    @GetMapping("/api/teams/{teamId}")
    public TeamService.TeamView get(@PathVariable long teamId) {
        return service.get(teamId);
    }

    @PatchMapping(value = "/api/teams/{teamId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public TeamService.TeamView update(@PathVariable long teamId, @Valid @RequestBody UpdateTeamRequest request) {
        return service.update(teamId, new TeamService.UpdateTeamCommand(request.name(), request.tag(), request.description()));
    }

    @PostMapping("/api/teams/{teamId}/submit")
    public TeamService.TeamView submit(@PathVariable long teamId) {
        return service.submit(teamId);
    }

    @PostMapping("/api/teams/{teamId}/withdraw")
    public TeamService.TeamView withdraw(@PathVariable long teamId) {
        return service.withdraw(teamId);
    }

    @PostMapping(value = "/api/teams/{teamId}/invite", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public TeamService.MemberView invite(@PathVariable long teamId, @Valid @RequestBody InviteRequest request) {
        return service.invite(teamId, new TeamService.InviteCommand(request.osuUserId(), request.username()));
    }

    @PostMapping("/api/teams/{teamId}/invitations/{memberId}/accept")
    public TeamService.TeamView acceptInvitation(@PathVariable long teamId, @PathVariable long memberId) {
        return service.acceptInvitation(teamId, memberId);
    }

    @PostMapping("/api/teams/{teamId}/invitations/{memberId}/decline")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void declineInvitation(@PathVariable long teamId, @PathVariable long memberId) {
        service.declineInvitation(teamId, memberId);
    }

    @PostMapping("/api/teams/{teamId}/leave")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leave(@PathVariable long teamId) {
        service.leave(teamId);
    }

    @DeleteMapping("/api/teams/{teamId}/members/{memberId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeMember(@PathVariable long teamId, @PathVariable long memberId) {
        service.removeMember(teamId, memberId);
    }

    @PostMapping(value = "/api/teams/{teamId}/join-requests", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public TeamService.JoinRequestView requestJoin(@PathVariable long teamId,
                                                   @Valid @RequestBody JoinRequestInput request) {
        return service.requestJoin(teamId, new TeamService.JoinRequestCommand(request.tournamentId(), request.message()));
    }

    @PostMapping("/api/teams/{teamId}/join-requests/{requestId}/cancel")
    public TeamService.JoinRequestView cancelJoinRequest(@PathVariable long teamId, @PathVariable long requestId) {
        return service.cancelJoinRequest(teamId, requestId);
    }

    @GetMapping("/api/teams/{teamId}/join-requests")
    public List<TeamService.JoinRequestView> joinRequests(@PathVariable long teamId) {
        return service.listJoinRequests(teamId);
    }

    @PostMapping(value = "/api/teams/{teamId}/join-requests/{requestId}/review", consumes = MediaType.APPLICATION_JSON_VALUE)
    public TeamService.TeamView reviewJoinRequest(@PathVariable long teamId, @PathVariable long requestId,
                                                  @Valid @RequestBody JoinDecisionRequest request) {
        return service.reviewJoinRequest(teamId, requestId,
                new TeamService.JoinDecisionCommand(request.decision()));
    }

    @PostMapping(value = "/api/teams/{teamId}/review", consumes = MediaType.APPLICATION_JSON_VALUE)
    public TeamService.TeamView review(@PathVariable long teamId, @Valid @RequestBody TeamReviewRequest request) {
        return service.review(teamId, new TeamService.TeamReviewCommand(request.status(), request.note()));
    }

    public record CreateTeamRequest(
            @NotBlank(message = "请填写队伍名称") @Size(max = 80, message = "队伍名称不能超过 80 个字符") String name,
            @Size(max = 12, message = "队伍简称不能超过 12 个字符") String tag,
            @Size(max = 500, message = "队伍简介不能超过 500 个字符") String description,
            @Positive(message = "Rank 必须为正整数") @Max(value = 2147483647, message = "Rank 超出范围") Integer rank,
            @Min(value = 0, message = "徽章数量不能为负数") @Max(value = 20, message = "徽章数量不能超过 20") Integer badgeCount) {
    }

    public record UpdateTeamRequest(
            @NotBlank(message = "请填写队伍名称") @Size(max = 80, message = "队伍名称不能超过 80 个字符") String name,
            @Size(max = 12, message = "队伍简称不能超过 12 个字符") String tag,
            @Size(max = 500, message = "队伍简介不能超过 500 个字符") String description) {
    }

    public record InviteRequest(
            @NotNull(message = "请填写 osu! 用户 ID") @Positive(message = "osu! 用户 ID 必须为正整数")
            @Max(value = 2147483647, message = "osu! 用户 ID 超出范围") Long osuUserId,
            @Size(max = 64, message = "用户名不能超过 64 个字符") String username) {
    }

    public record JoinRequestInput(@NotNull @Positive Long tournamentId, @Size(max = 500, message = "申请留言不能超过 500 个字符") String message) {
    }

    public record JoinDecisionRequest(@NotBlank(message = "请选择处理结果") String decision) {
    }

    public record TeamReviewRequest(@NotNull(message = "请选择审核结果") TeamStatus status,
                                    @Size(max = 500, message = "审核备注不能超过 500 个字符") String note) {
    }
}
