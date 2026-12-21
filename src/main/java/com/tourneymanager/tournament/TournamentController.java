package com.tourneymanager.tournament;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/tournaments")
public class TournamentController {
    private final TournamentService service;

    public TournamentController(TournamentService service) {
        this.service = service;
    }

    @GetMapping
    public List<Tournament> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    public Tournament get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public Tournament create(@Valid @RequestBody CreateTournament request) {
        return service.create(request.name(), request.ruleset(), request.startDate(), request.description());
    }

    @GetMapping("/{id}/participants")
    public List<Participant> participants(@PathVariable long id) {
        return service.participants(id);
    }

    @PostMapping(value = "/{id}/participants", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public Participant addParticipant(@PathVariable long id, @Valid @RequestBody AddParticipant request) {
        return service.addParticipant(id, request.osuUserId(), request.username());
    }

    @DeleteMapping("/{id}/participants/{participantId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeParticipant(@PathVariable long id, @PathVariable long participantId) {
        service.removeParticipant(id, participantId);
    }

    public record CreateTournament(
            @NotBlank(message = "请填写赛事名称") @Size(max = 120, message = "赛事名称不能超过 120 个字符") String name,
            @NotNull(message = "请选择游戏模式") Ruleset ruleset,
            LocalDate startDate,
            @Size(max = 2000, message = "赛事简介不能超过 2000 个字符") String description) {
        public CreateTournament {
            name = normalize(name);
            description = description == null ? "" : normalize(description);
        }
    }

    public record AddParticipant(
            @NotNull(message = "请填写 osu! 用户 ID") @Positive(message = "osu! 用户 ID 必须为正整数")
            @Max(value = 2147483647, message = "osu! 用户 ID 超出范围") Long osuUserId,
            @NotBlank(message = "请填写用户名") @Size(max = 32, message = "用户名不能超过 32 个字符") String username) {
        public AddParticipant {
            username = normalize(username);
        }
    }

    private static String normalize(String value) {
        return value == null ? null : value.replaceAll("(?U)^\\s+|\\s+$", "");
    }
}
