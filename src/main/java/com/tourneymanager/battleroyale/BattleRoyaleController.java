package com.tourneymanager.battleroyale;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/tournaments/{tournamentId}/battle-royale")
@RequiredArgsConstructor
public class BattleRoyaleController {
    private final BattleRoyaleService service;

    @GetMapping
    public BattleRoyaleService.OverviewView overview(@PathVariable long tournamentId) {
        return service.overview(tournamentId);
    }

    @PutMapping("/config")
    public BattleRoyaleService.ConfigView updateConfig(@PathVariable long tournamentId,
                                                       @RequestBody BattleRoyaleService.ConfigCommand command) {
        return service.updateConfig(tournamentId, command);
    }

    @PostMapping("/rooms")
    @ResponseStatus(HttpStatus.CREATED)
    public BattleRoyaleService.RoomDetailView createRoom(@PathVariable long tournamentId,
                                                         @RequestBody BattleRoyaleService.RoomCreateCommand command) {
        return service.createRoom(tournamentId, command);
    }

    @PostMapping("/rooms/auto-assign")
    public BattleRoyaleService.OverviewView autoAssign(@PathVariable long tournamentId,
                                                       @RequestBody(required = false) BattleRoyaleService.AutoAssignCommand command) {
        return service.autoAssignRooms(tournamentId, command);
    }

    @GetMapping("/rooms/{roomId}")
    public BattleRoyaleService.RoomDetailView roomDetail(@PathVariable long tournamentId, @PathVariable long roomId) {
        return service.roomDetail(tournamentId, roomId);
    }

    @PatchMapping("/rooms/{roomId}")
    public BattleRoyaleService.RoomDetailView updateRoom(@PathVariable long tournamentId,
                                                         @PathVariable long roomId,
                                                         @RequestBody BattleRoyaleService.RoomUpdateCommand command) {
        return service.updateRoom(tournamentId, roomId, command);
    }

    @DeleteMapping("/rooms/{roomId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteRoom(@PathVariable long tournamentId, @PathVariable long roomId) {
        service.deleteRoom(tournamentId, roomId);
    }

    @PostMapping("/rooms/{roomId}/players")
    public BattleRoyaleService.RoomDetailView addPlayer(@PathVariable long tournamentId,
                                                        @PathVariable long roomId,
                                                        @RequestBody BattleRoyaleService.AddPlayerCommand command) {
        return service.addPlayer(tournamentId, roomId, command);
    }

    @PatchMapping("/rooms/{roomId}/players/{entrantId}")
    public BattleRoyaleService.RoomDetailView updatePlayer(@PathVariable long tournamentId,
                                                           @PathVariable long roomId,
                                                           @PathVariable long entrantId,
                                                           @RequestBody BattleRoyaleService.UpdatePlayerCommand command) {
        return service.updatePlayer(tournamentId, roomId, entrantId, command);
    }

    @DeleteMapping("/rooms/{roomId}/players/{entrantId}")
    public BattleRoyaleService.RoomDetailView removePlayer(@PathVariable long tournamentId,
                                                           @PathVariable long roomId,
                                                           @PathVariable long entrantId) {
        return service.removePlayer(tournamentId, roomId, entrantId);
    }

    @PutMapping("/rooms/{roomId}/self-pick")
    public BattleRoyaleService.RoomDetailView submitSelfPick(@PathVariable long tournamentId,
                                                             @PathVariable long roomId,
                                                             @RequestBody BattleRoyaleService.SelfPickCommand command) {
        return service.submitSelfPick(tournamentId, roomId, command);
    }

    @PostMapping("/rooms/{roomId}/maps")
    public BattleRoyaleService.RoomDetailView addMap(@PathVariable long tournamentId,
                                                     @PathVariable long roomId,
                                                     @RequestBody BattleRoyaleService.MapInputCommand command) {
        return service.addMap(tournamentId, roomId, command);
    }

    @PatchMapping("/rooms/{roomId}/maps/{mapId}")
    public BattleRoyaleService.RoomDetailView updateMap(@PathVariable long tournamentId,
                                                        @PathVariable long roomId,
                                                        @PathVariable long mapId,
                                                        @RequestBody BattleRoyaleService.MapInputCommand command) {
        return service.updateMap(tournamentId, roomId, mapId, command);
    }

    @DeleteMapping("/rooms/{roomId}/maps/{mapId}")
    public BattleRoyaleService.RoomDetailView deleteMap(@PathVariable long tournamentId,
                                                        @PathVariable long roomId,
                                                        @PathVariable long mapId) {
        return service.deleteMap(tournamentId, roomId, mapId);
    }

    @PostMapping("/rooms/{roomId}/start")
    public BattleRoyaleService.RoomDetailView startRoom(@PathVariable long tournamentId, @PathVariable long roomId) {
        return service.startRoom(tournamentId, roomId);
    }

    @PostMapping("/rooms/{roomId}/draw")
    public BattleRoyaleService.RoomDetailView drawNext(@PathVariable long tournamentId,
                                                       @PathVariable long roomId,
                                                       @RequestBody(required = false) BattleRoyaleService.DrawCommand command) {
        return service.drawNextMap(tournamentId, roomId, command);
    }

    @PutMapping("/rooms/{roomId}/games/{gameId}/scores")
    public BattleRoyaleService.RoomDetailView saveScores(@PathVariable long tournamentId,
                                                         @PathVariable long roomId,
                                                         @PathVariable long gameId,
                                                         @RequestBody BattleRoyaleService.SaveScoresCommand command) {
        return service.saveGameScores(tournamentId, roomId, gameId, command);
    }

    @PostMapping("/rooms/{roomId}/games/{gameId}/import")
    public BattleRoyaleService.RoomDetailView importGame(@PathVariable long tournamentId,
                                                         @PathVariable long roomId,
                                                         @PathVariable long gameId,
                                                         @RequestBody BattleRoyaleService.ImportGameCommand command) {
        return service.importGameFromMp(tournamentId, roomId, gameId, command);
    }

    @PostMapping("/rooms/{roomId}/advance-round")
    public BattleRoyaleService.RoomDetailView advanceRound(@PathVariable long tournamentId, @PathVariable long roomId) {
        return service.advanceRound(tournamentId, roomId);
    }

    @PostMapping("/rooms/{roomId}/reset")
    public BattleRoyaleService.RoomDetailView resetRoom(@PathVariable long tournamentId, @PathVariable long roomId) {
        return service.resetRoom(tournamentId, roomId);
    }
}
