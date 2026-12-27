package com.tourneymanager.battleroyale;

import com.tourneymanager.auth.AuthUser;
import com.tourneymanager.auth.TournamentAuthService;
import com.tourneymanager.common.ApiException;
import com.tourneymanager.osu.OsuApiClient;
import com.tourneymanager.osu.OsuModels;
import com.tourneymanager.registration.Entrant;
import com.tourneymanager.registration.EntrantMapper;
import com.tourneymanager.registration.Registration;
import com.tourneymanager.registration.RegistrationMapper;
import com.tourneymanager.tournament.Tournament;
import com.tourneymanager.tournament.TournamentFormat;
import com.tourneymanager.tournament.TournamentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BattleRoyaleService {
    private static final Pattern MP_LINK_PATTERN = Pattern.compile("(?:/matches/|\\b)(\\d+)\\b");

    private final BrConfigMapper configMapper;
    private final BrRoomMapper roomMapper;
    private final BrRoomPlayerMapper playerMapper;
    private final BrRoomMapMapper mapMapper;
    private final BrRoomGameMapper gameMapper;
    private final BrGameScoreMapper scoreMapper;
    private final TournamentService tournamentService;
    private final EntrantMapper entrantMapper;
    private final RegistrationMapper registrationMapper;
    private final TournamentAuthService auth;
    private final OsuApiClient osuApiClient;

    // ------------------------------------------------------------- DTOs

    public record ConfigView(
            BrScoringFormula scoringFormula, BrFlowPreset flowPreset,
            boolean ensureFixedMapPerRound, boolean finaleFixedMapLast,
            BigDecimal bonusMultiplier, BigDecimal ezMultiplier,
            int maxPp, BigDecimal maxStarRating, int maxLengthSeconds,
            BigDecimal minAr, BigDecimal maxAr, BigDecimal maxCs, int lotteryMinRound
    ) {
    }

    public record RoomSummaryView(
            long id, String code, String name, String ppBandLabel, LocalDateTime scheduledAt,
            String mpLink, BrRoomStatus status, boolean selfPicksLocked, boolean fixedMapsPublished,
            Integer startingPlayerCount, int currentRound, int totalRounds,
            int playerCount, int aliveCount, int fixedMapCount, int selfPickCount, int hiddenSelfPickCount,
            int completedGames, int totalPlannedGames,
            Long winnerEntrantId, String winnerDisplayName
    ) {
    }

    public record PlayerView(
            long entrantId, String displayName, Long osuUserId, BigDecimal ppSnapshot,
            boolean checkedIn, BrPlayerStatus status, int rank, int survivedRounds,
            Integer eliminatedInRound, BigDecimal totalPoints, BigDecimal totalZScore,
            int gamesPlayed, boolean lotteryEligible, BigDecimal lotteryWeightPercent,
            Integer manualTiebreakOrder, boolean selfPickSubmitted, Boolean selfPickApproved
    ) {
    }

    public record MapView(
            long id, BrMapSource source, Long ownerEntrantId, String ownerDisplayName,
            long beatmapId, Long beatmapsetId, String artist, String title, String version, String mapper,
            BigDecimal starRating, Integer totalLength, BigDecimal bpm, BigDecimal ar, BigDecimal cs,
            String fixedMod, String bonusMod, String forcedMod, boolean isFinale,
            boolean approved, String reviewNote, boolean revealed,
            Integer playedInRound, Integer playedGameIndex, List<String> ruleWarnings
    ) {
    }

    public record GameScoreView(
            long entrantId, String displayName, long rawScore, String playedMods,
            boolean bonusApplied, boolean ezApplied, long adjustedScore,
            Integer rankPosition, BigDecimal pointsAwarded, BigDecimal zScore,
            boolean disconnected, String proofNote
    ) {
    }

    public record GameView(
            long id, int roundNumber, int gameIndex, int roundGameIndex,
            long mapId, String mapTitle, String mapArtist, String mapVersion,
            BrMapSource mapSource, String mapOwnerName, String fixedMod, String bonusMod, String forcedMod,
            boolean isFinale, int aliveCount, BrGameStatus status, Long mpGameId, String notes,
            List<GameScoreView> scores
    ) {
    }

    public record OverviewView(
            long tournamentId, ConfigView config, List<RoomSummaryView> rooms,
            List<EntrantBrief> unassignedEntrants,
            Map<Integer, List<BrShrinkFlowTable.RoundPlan>> flowTable,
            Long myRoomId, Long myEntrantId
    ) {
    }

    public record EntrantBrief(long entrantId, String displayName, Long osuUserId, Integer seedValue, BigDecimal pp) {
    }

    public record RoomDetailView(
            long tournamentId, ConfigView config, RoomSummaryView summary, String notes,
            List<BrShrinkFlowTable.RoundPlan> roundPlans,
            List<PlayerView> standings, List<MapView> maps, List<GameView> games,
            MapView mySelfPick, boolean canEditSelfPick
    ) {
    }

    public record ConfigCommand(
            BrScoringFormula scoringFormula, BrFlowPreset flowPreset,
            Boolean ensureFixedMapPerRound, Boolean finaleFixedMapLast,
            BigDecimal bonusMultiplier, BigDecimal ezMultiplier,
            Integer maxPp, BigDecimal maxStarRating, Integer maxLengthSeconds,
            BigDecimal minAr, BigDecimal maxAr, BigDecimal maxCs, Integer lotteryMinRound
    ) {
    }

    public record RoomCreateCommand(String code, String name, String ppBandLabel, LocalDateTime scheduledAt,
                                    String mpLink, Boolean fixedMapsPublished, Boolean selfPicksLocked, String notes) {
    }

    public record RoomUpdateCommand(String code, String name, String ppBandLabel, LocalDateTime scheduledAt,
                                    String mpLink, Boolean fixedMapsPublished, Boolean selfPicksLocked, String notes) {
    }

    public record AutoAssignCommand(Integer roomCount, Integer maxPlayersPerRoom) {
    }

    public record AddPlayerCommand(long entrantId, BigDecimal ppSnapshot) {
    }

    public record UpdatePlayerCommand(Boolean checkedIn, BigDecimal ppSnapshot, Integer manualTiebreakOrder) {
    }

    public record MapInputCommand(
            BrMapSource source, Long ownerEntrantId, long beatmapId, Long beatmapsetId,
            String artist, String title, String version, String mapper,
            BigDecimal starRating, Integer totalLength, BigDecimal bpm, BigDecimal ar, BigDecimal cs,
            String fixedMod, String bonusMod, String forcedMod, Boolean isFinale,
            Boolean approved, String reviewNote
    ) {
    }

    public record SelfPickCommand(
            long beatmapId, Long beatmapsetId, String artist, String title, String version, String mapper,
            BigDecimal starRating, Integer totalLength, BigDecimal bpm, BigDecimal ar, BigDecimal cs,
            String fixedMod, String bonusMod
    ) {
    }

    public record DrawCommand(Long explicitMapId) {
    }

    public record ScoreEntryCommand(long entrantId, long rawScore, String playedMods, Boolean disconnected, String proofNote) {
    }

    public record SaveScoresCommand(List<ScoreEntryCommand> scores, Boolean voidGame, String notes) {
    }

    public record ImportGameCommand(String mpLink, Long mpGameId) {
    }

    // ------------------------------------------------------------- read side

    public OverviewView overview(long tournamentId) {
        Tournament t = tournamentService.requireVisible(tournamentId);
        ensureBattleRoyale(t);
        AuthUser viewer = auth.currentUser().orElse(null);
        boolean isStaff = isStaffViewer(tournamentId, viewer);
        BrConfig cfg = findOrDefaultConfig(tournamentId);

        List<BrRoom> rooms = roomMapper.findByTournament(tournamentId);
        Map<Long, Entrant> entrants = entrantIndex(tournamentId);
        List<BrRoomPlayer> allPlayers = playerMapper.findByTournament(tournamentId);
        Set<Long> assignedEntrantIds = new HashSet<>();
        Long myRoomId = null;
        Long myEntrantId = findViewerEntrantId(t, viewer, entrants.values());

        for (BrRoomPlayer p : allPlayers) {
            assignedEntrantIds.add(p.getEntrantId());
            if (myEntrantId != null && myEntrantId.equals(p.getEntrantId())) {
                myRoomId = p.getRoomId();
            }
        }

        List<RoomSummaryView> roomViews = rooms.stream()
                .map(r -> toRoomSummary(cfg, r, entrants, isStaff))
                .toList();

        List<EntrantBrief> unassigned = entrants.values().stream()
                .filter(e -> "ACTIVE".equals(e.getStatus()) && !assignedEntrantIds.contains(e.getId()))
                .sorted(Comparator.comparing(Entrant::getId))
                .map(e -> new EntrantBrief(e.getId(), e.getDisplayName(), e.getOsuUserId(), e.getSeedValue(),
                        resolvePlayerPp(t, e)))
                .toList();

        return new OverviewView(
                tournamentId,
                toConfigView(cfg),
                roomViews,
                unassigned,
                BrShrinkFlowTable.fullTable(cfg.getFlowPreset()),
                myRoomId,
                myEntrantId
        );
    }

    public RoomDetailView roomDetail(long tournamentId, long roomId) {
        Tournament t = tournamentService.requireVisible(tournamentId);
        ensureBattleRoyale(t);
        AuthUser viewer = auth.currentUser().orElse(null);
        boolean isStaff = isStaffViewer(tournamentId, viewer);
        return buildRoomDetail(t, roomId, viewer, isStaff);
    }

    /** Internal room detail loader that skips HTTP session lookup (for dev seeder / tests). */
    public RoomDetailView roomDetailUnchecked(long tournamentId, long roomId) {
        Tournament t = tournamentService.requireEntity(tournamentId);
        ensureBattleRoyale(t);
        return buildRoomDetail(t, roomId, null, true);
    }

    private RoomDetailView buildRoomDetail(Tournament t, long roomId, AuthUser viewer, boolean isStaff) {
        long tournamentId = t.getId();
        BrRoom room = requireRoom(tournamentId, roomId);
        BrConfig cfg = findOrDefaultConfig(tournamentId);
        Map<Long, Entrant> entrants = entrantIndex(tournamentId);
        Long viewerEntrantId = findViewerEntrantId(t, viewer, entrants.values());

        List<BrRoomPlayer> players = playerMapper.findByRoom(roomId);
        List<BrRoomMap> allMaps = mapMapper.findByRoom(roomId);
        List<BrRoomGame> games = gameMapper.findByRoom(roomId);
        Map<Long, List<BrGameScore>> scoresByGame = loadScores(games);

        List<BrScoringEngine.StandingRow> computed = BrScoringEngine.computeStandings(cfg, room, players, games, scoresByGame);
        Map<Long, BrRoomPlayer> playerByEntrant = new HashMap<>();
        players.forEach(p -> playerByEntrant.put(p.getEntrantId(), p));
        Map<Long, BrRoomMap> selfPickByOwner = new HashMap<>();
        Set<Long> hostBeatmapIds = new HashSet<>();
        for (BrRoomMap m : allMaps) {
            if (m.getSource() == BrMapSource.HOST_FIXED) {
                hostBeatmapIds.add(m.getBeatmapId());
            } else if (m.getOwnerEntrantId() != null) {
                selfPickByOwner.put(m.getOwnerEntrantId(), m);
            }
        }

        List<PlayerView> standings = computed.stream().map(sr -> {
            BrRoomPlayer rp = playerByEntrant.get(sr.entrantId());
            Entrant e = entrants.get(sr.entrantId());
            BrRoomMap sp = selfPickByOwner.get(sr.entrantId());
            return new PlayerView(
                    sr.entrantId(),
                    e == null ? "#" + sr.entrantId() : e.getDisplayName(),
                    e == null ? null : e.getOsuUserId(),
                    rp == null ? null : rp.getPpSnapshot(),
                    rp == null || Boolean.TRUE.equals(rp.getCheckedIn()),
                    sr.status(), sr.rank(), sr.survivedRounds(), sr.eliminatedInRound(),
                    sr.totalPoints(), sr.totalZScore(), sr.gamesPlayed(),
                    sr.lotteryEligible(), sr.lotteryWeightPercent(), sr.manualTiebreakOrder(),
                    sp != null,
                    sp == null ? null : (isStaff || Boolean.TRUE.equals(sp.getRevealed()) || Objects.equals(viewerEntrantId, sr.entrantId())
                            ? sp.getApproved() : null)
            );
        }).toList();

        // Enforce strict hidden self-pick privacy for non-Staff viewers.
        List<MapView> visibleMaps = new ArrayList<>();
        Map<Long, BrRoomMap> mapById = new HashMap<>();
        for (BrRoomMap m : allMaps) {
            mapById.put(m.getId(), m);
            boolean visible;
            if (isStaff) {
                visible = true;
            } else if (m.getSource() == BrMapSource.HOST_FIXED) {
                visible = Boolean.TRUE.equals(room.getFixedMapsPublished())
                        || Boolean.TRUE.equals(m.getRevealed())
                        || m.getPlayedGameIndex() != null;
            } else {
                boolean isOwner = viewerEntrantId != null && viewerEntrantId.equals(m.getOwnerEntrantId());
                visible = Boolean.TRUE.equals(m.getRevealed()) || m.getPlayedGameIndex() != null || isOwner;
            }
            if (visible) {
                visibleMaps.add(toMapView(cfg, m, entrants, playerByEntrant, hostBeatmapIds, isStaff));
            }
        }

        List<GameView> gameViews = games.stream().map(g -> {
            BrRoomMap m = mapById.get(g.getMapId());
            List<GameScoreView> scoreViews = scoresByGame.getOrDefault(g.getId(), List.of()).stream()
                    .map(sc -> {
                        Entrant e = entrants.get(sc.getEntrantId());
                        return new GameScoreView(
                                sc.getEntrantId(),
                                e == null ? "#" + sc.getEntrantId() : e.getDisplayName(),
                                sc.getRawScore(), sc.getPlayedMods(),
                                Boolean.TRUE.equals(sc.getBonusApplied()),
                                Boolean.TRUE.equals(sc.getEzApplied()),
                                sc.getAdjustedScore(), sc.getRankPosition(),
                                sc.getPointsAwarded(), sc.getZScore(),
                                Boolean.TRUE.equals(sc.getDisconnected()),
                                sc.getProofNote()
                        );
                    }).toList();
            Entrant owner = m != null && m.getOwnerEntrantId() != null ? entrants.get(m.getOwnerEntrantId()) : null;
            return new GameView(
                    g.getId(), g.getRoundNumber(), g.getGameIndex(), g.getRoundGameIndex(),
                    g.getMapId(),
                    m == null ? "" : m.getTitle(),
                    m == null ? "" : m.getArtist(),
                    m == null ? "" : m.getVersion(),
                    m == null ? BrMapSource.HOST_FIXED : m.getSource(),
                    owner == null ? null : owner.getDisplayName(),
                    m == null ? "NM" : m.getFixedMod(),
                    m == null ? "NM" : m.getBonusMod(),
                    m == null ? "" : m.getForcedMod(),
                    m != null && Boolean.TRUE.equals(m.getIsFinale()),
                    g.getAliveCount(), g.getStatus(), g.getMpGameId(),
                    isStaff ? g.getNotes() : "",
                    scoreViews
            );
        }).toList();

        int effectivePlayerCount = room.getStartingPlayerCount() != null
                ? room.getStartingPlayerCount()
                : Math.min(15, Math.max(2, players.size()));
        List<BrShrinkFlowTable.RoundPlan> plans = players.size() >= 2 || room.getStartingPlayerCount() != null
                ? BrShrinkFlowTable.plan(cfg.getFlowPreset(), effectivePlayerCount)
                : List.of();

        BrRoomMap myPickEntity = viewerEntrantId == null ? null : selfPickByOwner.get(viewerEntrantId);
        MapView myPick = myPickEntity == null ? null
                : toMapView(cfg, myPickEntity, entrants, playerByEntrant, hostBeatmapIds, false);
        boolean canEditSelfPick = viewerEntrantId != null
                && playerByEntrant.containsKey(viewerEntrantId)
                && room.getStatus() == BrRoomStatus.SETUP
                && !Boolean.TRUE.equals(room.getSelfPicksLocked());

        return new RoomDetailView(
                tournamentId,
                toConfigView(cfg),
                toRoomSummary(cfg, room, entrants, isStaff),
                room.getNotes(),
                plans,
                standings,
                visibleMaps,
                gameViews,
                myPick,
                canEditSelfPick
        );
    }

    // ------------------------------------------------------------- write side: config & rooms

    @Transactional
    public ConfigView updateConfig(long tournamentId, ConfigCommand cmd) {
        Tournament t = requireWritable(tournamentId, TournamentAuthService.PERM_BRACKET);
        BrConfig cfg = getOrCreateConfig(t.getId());
        if (cmd.scoringFormula() != null) cfg.setScoringFormula(cmd.scoringFormula());
        if (cmd.flowPreset() != null) cfg.setFlowPreset(cmd.flowPreset());
        if (cmd.ensureFixedMapPerRound() != null) cfg.setEnsureFixedMapPerRound(cmd.ensureFixedMapPerRound());
        if (cmd.finaleFixedMapLast() != null) cfg.setFinaleFixedMapLast(cmd.finaleFixedMapLast());
        if (cmd.bonusMultiplier() != null) cfg.setBonusMultiplier(cmd.bonusMultiplier());
        if (cmd.ezMultiplier() != null) cfg.setEzMultiplier(cmd.ezMultiplier());
        if (cmd.maxPp() != null) cfg.setMaxPp(cmd.maxPp());
        if (cmd.maxStarRating() != null) cfg.setMaxStarRating(cmd.maxStarRating());
        if (cmd.maxLengthSeconds() != null) cfg.setMaxLengthSeconds(cmd.maxLengthSeconds());
        if (cmd.minAr() != null) cfg.setMinAr(cmd.minAr());
        if (cmd.maxAr() != null) cfg.setMaxAr(cmd.maxAr());
        if (cmd.maxCs() != null) cfg.setMaxCs(cmd.maxCs());
        if (cmd.lotteryMinRound() != null) cfg.setLotteryMinRound(cmd.lotteryMinRound());
        configMapper.update(cfg);
        return toConfigView(cfg);
    }

    @Transactional
    public RoomDetailView createRoom(long tournamentId, RoomCreateCommand cmd) {
        requireWritable(tournamentId, TournamentAuthService.PERM_BRACKET);
        BrRoom room = insertRoom(tournamentId, cmd);
        return roomDetail(tournamentId, room.getId());
    }

    @Transactional
    public BrRoom createRoomUnchecked(long tournamentId, RoomCreateCommand cmd) {
        return insertRoom(tournamentId, cmd);
    }

    private BrRoom insertRoom(long tournamentId, RoomCreateCommand cmd) {
        String code = normalize(cmd.code());
        String name = normalize(cmd.name());
        if (code == null || code.isEmpty() || name == null || name.isEmpty()) {
            throw ApiException.badRequest("INVALID_ROOM", "请填写房间代号与名称");
        }
        BrRoom room = new BrRoom();
        room.setTournamentId(tournamentId);
        room.setCode(code.toUpperCase(Locale.ROOT));
        room.setName(name);
        room.setPpBandLabel(cmd.ppBandLabel() == null ? "" : cmd.ppBandLabel().trim());
        room.setScheduledAt(cmd.scheduledAt());
        room.setMpLink(normalize(cmd.mpLink()));
        room.setStatus(BrRoomStatus.SETUP);
        room.setFixedMapsPublished(Boolean.TRUE.equals(cmd.fixedMapsPublished()));
        room.setSelfPicksLocked(Boolean.TRUE.equals(cmd.selfPicksLocked()));
        room.setNotes(cmd.notes() == null ? "" : cmd.notes().trim());
        roomMapper.insert(room);
        return room;
    }

    @Transactional
    public RoomDetailView updateRoom(long tournamentId, long roomId, RoomUpdateCommand cmd) {
        requireWritable(tournamentId, TournamentAuthService.PERM_BRACKET);
        BrRoom room = requireRoom(tournamentId, roomId);
        if (cmd.code() != null && !cmd.code().isBlank()) room.setCode(cmd.code().trim().toUpperCase(Locale.ROOT));
        if (cmd.name() != null && !cmd.name().isBlank()) room.setName(cmd.name().trim());
        if (cmd.ppBandLabel() != null) room.setPpBandLabel(cmd.ppBandLabel().trim());
        if (cmd.scheduledAt() != null) room.setScheduledAt(cmd.scheduledAt());
        if (cmd.mpLink() != null) room.setMpLink(normalize(cmd.mpLink()));
        if (cmd.fixedMapsPublished() != null) room.setFixedMapsPublished(cmd.fixedMapsPublished());
        if (cmd.selfPicksLocked() != null) room.setSelfPicksLocked(cmd.selfPicksLocked());
        if (cmd.notes() != null) room.setNotes(cmd.notes().trim());
        roomMapper.update(room);
        return roomDetail(tournamentId, roomId);
    }

    @Transactional
    public void deleteRoom(long tournamentId, long roomId) {
        requireWritable(tournamentId, TournamentAuthService.PERM_BRACKET);
        BrRoom room = requireRoom(tournamentId, roomId);
        if (room.getStatus() != BrRoomStatus.SETUP) {
            throw ApiException.conflict("ROOM_IN_PROGRESS", "仅 SETUP 状态的房间可以删除");
        }
        roomMapper.delete(roomId, tournamentId);
    }

    @Transactional
    public OverviewView autoAssignRooms(long tournamentId, AutoAssignCommand cmd) {
        Tournament t = requireWritable(tournamentId, TournamentAuthService.PERM_BRACKET);
        List<BrRoom> existingRooms = roomMapper.findByTournament(tournamentId);
        if (existingRooms.stream().anyMatch(r -> r.getStatus() != BrRoomStatus.SETUP)) {
            throw ApiException.conflict("ROOM_IN_PROGRESS", "已有房间开赛，无法自动重新分房");
        }
        List<Entrant> active = entrantMapper.findActiveByTournament(tournamentId);
        if (active.size() < 2) {
            throw ApiException.conflict("NOT_ENOUGH_ENTRANTS", "至少需要 2 名已通过选手才能分房");
        }
        Map<Long, BigDecimal> ppByEntrant = new HashMap<>();
        active.forEach(e -> ppByEntrant.put(e.getId(), resolvePlayerPp(t, e)));
        active.sort(Comparator.comparing((Entrant e) -> {
            BigDecimal pp = ppByEntrant.get(e.getId());
            return pp == null ? BigDecimal.ZERO : pp;
        }).reversed().thenComparing(Entrant::getId));

        int roomCount;
        if (cmd != null && cmd.roomCount() != null && cmd.roomCount() >= 1) {
            roomCount = cmd.roomCount();
        } else {
            int maxPerRoom = cmd != null && cmd.maxPlayersPerRoom() != null ? Math.min(15, Math.max(2, cmd.maxPlayersPerRoom())) : 12;
            roomCount = Math.max(1, (int) Math.ceil((double) active.size() / maxPerRoom));
        }

        // Clear players and recreate needed rooms if none exist
        playerMapper.deleteByTournament(tournamentId);
        List<BrRoom> rooms = new ArrayList<>(existingRooms);
        while (rooms.size() < roomCount) {
            char letter = (char) ('A' + rooms.size());
            BrRoom r = new BrRoom();
            r.setTournamentId(tournamentId);
            r.setCode(String.valueOf(letter));
            r.setName("Room " + letter);
            r.setPpBandLabel("");
            r.setStatus(BrRoomStatus.SETUP);
            roomMapper.insert(r);
            rooms.add(r);
        }
        rooms = rooms.subList(0, roomCount);

        int base = active.size() / roomCount;
        int rem = active.size() % roomCount;
        int idx = 0;
        for (int i = 0; i < roomCount; i++) {
            int take = base + (i < rem ? 1 : 0);
            if (take > 15) {
                throw ApiException.conflict("ROOM_TOO_LARGE", "单个房间人数不能超过 15 人，请增加房间数");
            }
            BrRoom room = rooms.get(i);
            for (int j = 0; j < take && idx < active.size(); j++) {
                Entrant e = active.get(idx++);
                BrRoomPlayer rp = new BrRoomPlayer();
                rp.setTournamentId(tournamentId);
                rp.setRoomId(room.getId());
                rp.setEntrantId(e.getId());
                rp.setPpSnapshot(ppByEntrant.get(e.getId()));
                rp.setCheckedIn(true);
                rp.setStatus(BrPlayerStatus.ALIVE);
                rp.setSurvivedRounds(0);
                playerMapper.insert(rp);
            }
        }
        return overview(tournamentId);
    }

    // ------------------------------------------------------------- write side: players & maps

    @Transactional
    public RoomDetailView addPlayer(long tournamentId, long roomId, AddPlayerCommand cmd) {
        Tournament t = requireWritable(tournamentId, TournamentAuthService.PERM_BRACKET);
        addPlayerUnchecked(t, roomId, cmd);
        return roomDetail(tournamentId, roomId);
    }

    @Transactional
    public void addPlayerUnchecked(Tournament t, long roomId, AddPlayerCommand cmd) {
        BrRoom room = requireRoom(t.getId(), roomId);
        if (room.getStatus() != BrRoomStatus.SETUP) {
            throw ApiException.conflict("ROOM_IN_PROGRESS", "房间已开赛，不能增减选手");
        }
        if (playerMapper.findByRoom(roomId).size() >= 15) {
            throw ApiException.conflict("ROOM_FULL", "单个吃鸡房间最多 15 名选手");
        }
        Entrant e = entrantMapper.findById(cmd.entrantId())
                .filter(x -> x.getTournamentId().equals(t.getId()) && "ACTIVE".equals(x.getStatus()))
                .orElseThrow(() -> ApiException.notFound("参赛选手不存在或未通过审核"));
        if (playerMapper.findByTournamentAndEntrant(t.getId(), e.getId()).isPresent()) {
            throw ApiException.conflict("PLAYER_ALREADY_ASSIGNED", "该选手已分配到其他房间");
        }
        BrRoomPlayer rp = new BrRoomPlayer();
        rp.setTournamentId(t.getId());
        rp.setRoomId(roomId);
        rp.setEntrantId(e.getId());
        rp.setPpSnapshot(cmd.ppSnapshot() != null ? cmd.ppSnapshot() : resolvePlayerPp(t, e));
        rp.setCheckedIn(true);
        rp.setStatus(BrPlayerStatus.ALIVE);
        rp.setSurvivedRounds(0);
        playerMapper.insert(rp);
    }

    @Transactional
    public RoomDetailView updatePlayer(long tournamentId, long roomId, long entrantId, UpdatePlayerCommand cmd) {
        requireWritable(tournamentId, TournamentAuthService.PERM_BRACKET);
        requireRoom(tournamentId, roomId);
        BrRoomPlayer rp = playerMapper.findByRoomAndEntrant(roomId, entrantId)
                .orElseThrow(() -> ApiException.notFound("房间内未找到该选手"));
        if (cmd.checkedIn() != null) rp.setCheckedIn(cmd.checkedIn());
        if (cmd.ppSnapshot() != null) rp.setPpSnapshot(cmd.ppSnapshot());
        if (cmd.manualTiebreakOrder() != null) rp.setManualTiebreakOrder(cmd.manualTiebreakOrder());
        playerMapper.update(rp);
        return roomDetail(tournamentId, roomId);
    }

    @Transactional
    public RoomDetailView removePlayer(long tournamentId, long roomId, long entrantId) {
        requireWritable(tournamentId, TournamentAuthService.PERM_BRACKET);
        BrRoom room = requireRoom(tournamentId, roomId);
        if (room.getStatus() != BrRoomStatus.SETUP) {
            throw ApiException.conflict("ROOM_IN_PROGRESS", "房间已开赛，不能移除选手");
        }
        playerMapper.delete(roomId, entrantId);
        return roomDetail(tournamentId, roomId);
    }

    @Transactional
    public RoomDetailView submitSelfPick(long tournamentId, long roomId, SelfPickCommand cmd) {
        Tournament t = tournamentService.requireVisible(tournamentId);
        ensureBattleRoyale(t);
        auth.requireNotArchived(t);
        AuthUser user = auth.requireAuthUser();
        BrRoom room = requireRoom(tournamentId, roomId);
        if (room.getStatus() != BrRoomStatus.SETUP || Boolean.TRUE.equals(room.getSelfPicksLocked())) {
            throw ApiException.conflict("SELF_PICK_LOCKED", "本房间自选图已锁定，无法修改");
        }
        Map<Long, Entrant> entrants = entrantIndex(tournamentId);
        Long entrantId = findViewerEntrantId(t, user, entrants.values());
        if (entrantId == null || playerMapper.findByRoomAndEntrant(roomId, entrantId).isEmpty()) {
            throw ApiException.forbidden("FORBIDDEN", "你不是该房间的参赛选手");
        }
        OsuModels.BeatmapInfo fetched = tryFetchBeatmap(cmd.beatmapId(), cmd.title(), cmd.artist());
        BrRoomMap existing = mapMapper.findSelfPick(roomId, entrantId).orElse(null);
        if (existing == null) {
            existing = new BrRoomMap();
            existing.setTournamentId(tournamentId);
            existing.setRoomId(roomId);
            existing.setSource(BrMapSource.SELF_PICK);
            existing.setOwnerEntrantId(entrantId);
            existing.setRevealed(false);
            existing.setApproved(true);
            applySelfPickFields(existing, cmd, fetched);
            mapMapper.insert(existing);
        } else {
            applySelfPickFields(existing, cmd, fetched);
            mapMapper.update(existing);
        }
        return roomDetail(tournamentId, roomId);
    }

    @Transactional
    public RoomDetailView addMap(long tournamentId, long roomId, MapInputCommand cmd) {
        Tournament t = requireWritable(tournamentId, TournamentAuthService.PERM_BRACKET);
        addMapUnchecked(t, roomId, cmd);
        return roomDetail(tournamentId, roomId);
    }

    @Transactional
    public void addMapUnchecked(Tournament t, long roomId, MapInputCommand cmd) {
        requireRoom(t.getId(), roomId);
        BrMapSource source = cmd.source() == null ? BrMapSource.HOST_FIXED : cmd.source();
        if (source == BrMapSource.SELF_PICK) {
            if (cmd.ownerEntrantId() == null) {
                throw ApiException.badRequest("INVALID_MAP", "自选图必须指定归属选手");
            }
            mapMapper.findSelfPick(roomId, cmd.ownerEntrantId())
                    .ifPresent(old -> mapMapper.delete(old.getId(), roomId));
        }
        OsuModels.BeatmapInfo fetched = tryFetchBeatmap(cmd.beatmapId(), cmd.title(), cmd.artist());
        BrRoomMap m = new BrRoomMap();
        m.setTournamentId(t.getId());
        m.setRoomId(roomId);
        m.setSource(source);
        m.setOwnerEntrantId(source == BrMapSource.SELF_PICK ? cmd.ownerEntrantId() : null);
        m.setBeatmapId(cmd.beatmapId());
        m.setBeatmapsetId(cmd.beatmapsetId() != null ? cmd.beatmapsetId() : (fetched == null ? null : fetched.beatmapsetId()));
        m.setArtist(fallback(cmd.artist(), fetched == null ? null : fetched.artist(), "Unknown Artist"));
        m.setTitle(fallback(cmd.title(), fetched == null ? null : fetched.title(), "Beatmap " + cmd.beatmapId()));
        m.setVersion(fallback(cmd.version(), fetched == null ? null : fetched.version(), "Diff"));
        m.setMapper(fallback(cmd.mapper(), fetched == null ? null : fetched.mapper(), ""));
        m.setStarRating(cmd.starRating() != null ? cmd.starRating() : (fetched == null ? null : fetched.starRating()));
        m.setTotalLength(cmd.totalLength() != null ? cmd.totalLength() : (fetched == null ? null : fetched.totalLength()));
        m.setBpm(cmd.bpm() != null ? cmd.bpm() : (fetched == null ? null : fetched.bpm()));
        m.setAr(cmd.ar());
        m.setCs(cmd.cs());
        m.setFixedMod(normalizeFixedMod(cmd.fixedMod()));
        m.setBonusMod(normalizeBonusMod(cmd.bonusMod()));
        m.setForcedMod(cmd.forcedMod() == null ? "" : cmd.forcedMod().trim().toUpperCase(Locale.ROOT));
        m.setIsFinale(source == BrMapSource.HOST_FIXED && Boolean.TRUE.equals(cmd.isFinale()));
        m.setApproved(cmd.approved() == null || cmd.approved());
        m.setReviewNote(cmd.reviewNote() == null ? "" : cmd.reviewNote().trim());
        m.setRevealed(source == BrMapSource.HOST_FIXED);
        mapMapper.insert(m);
    }

    @Transactional
    public RoomDetailView updateMap(long tournamentId, long roomId, long mapId, MapInputCommand cmd) {
        requireWritable(tournamentId, TournamentAuthService.PERM_BRACKET);
        requireRoom(tournamentId, roomId);
        BrRoomMap m = mapMapper.findById(mapId)
                .filter(x -> x.getRoomId().equals(roomId))
                .orElseThrow(() -> ApiException.notFound("图池谱面不存在"));
        if (cmd.beatmapId() > 0) m.setBeatmapId(cmd.beatmapId());
        if (cmd.beatmapsetId() != null) m.setBeatmapsetId(cmd.beatmapsetId());
        if (cmd.artist() != null) m.setArtist(cmd.artist().trim());
        if (cmd.title() != null) m.setTitle(cmd.title().trim());
        if (cmd.version() != null) m.setVersion(cmd.version().trim());
        if (cmd.mapper() != null) m.setMapper(cmd.mapper().trim());
        if (cmd.starRating() != null) m.setStarRating(cmd.starRating());
        if (cmd.totalLength() != null) m.setTotalLength(cmd.totalLength());
        if (cmd.bpm() != null) m.setBpm(cmd.bpm());
        if (cmd.ar() != null) m.setAr(cmd.ar());
        if (cmd.cs() != null) m.setCs(cmd.cs());
        if (cmd.fixedMod() != null) m.setFixedMod(normalizeFixedMod(cmd.fixedMod()));
        if (cmd.bonusMod() != null) m.setBonusMod(normalizeBonusMod(cmd.bonusMod()));
        if (cmd.forcedMod() != null) m.setForcedMod(cmd.forcedMod().trim().toUpperCase(Locale.ROOT));
        if (cmd.isFinale() != null && m.getSource() == BrMapSource.HOST_FIXED) m.setIsFinale(cmd.isFinale());
        if (cmd.approved() != null) m.setApproved(cmd.approved());
        if (cmd.reviewNote() != null) m.setReviewNote(cmd.reviewNote().trim());
        mapMapper.update(m);
        return roomDetail(tournamentId, roomId);
    }

    @Transactional
    public RoomDetailView deleteMap(long tournamentId, long roomId, long mapId) {
        requireWritable(tournamentId, TournamentAuthService.PERM_BRACKET);
        BrRoom room = requireRoom(tournamentId, roomId);
        BrRoomMap m = mapMapper.findById(mapId)
                .filter(x -> x.getRoomId().equals(roomId))
                .orElseThrow(() -> ApiException.notFound("图池谱面不存在"));
        if (m.getPlayedGameIndex() != null || room.getStatus() == BrRoomStatus.COMPLETED) {
            throw ApiException.conflict("MAP_LOCKED", "已抽出的赛图无法删除");
        }
        mapMapper.delete(mapId, roomId);
        return roomDetail(tournamentId, roomId);
    }

    // ------------------------------------------------------------- write side: live game engine

    @Transactional
    public RoomDetailView startRoom(long tournamentId, long roomId) {
        requireWritable(tournamentId, TournamentAuthService.PERM_MATCH);
        startRoomUnchecked(tournamentId, roomId);
        return roomDetail(tournamentId, roomId);
    }

    @Transactional
    public void startRoomUnchecked(long tournamentId, long roomId) {
        BrConfig cfg = getOrCreateConfig(tournamentId);
        BrRoom room = requireRoom(tournamentId, roomId);
        if (room.getStatus() != BrRoomStatus.SETUP) {
            throw ApiException.conflict("ROOM_ALREADY_STARTED", "房间已开赛或已完赛");
        }
        List<BrRoomPlayer> players = playerMapper.findByRoom(roomId);
        long checkedIn = players.stream().filter(p -> Boolean.TRUE.equals(p.getCheckedIn())).count();
        if (checkedIn < 2 || checkedIn > 15) {
            throw ApiException.conflict("INVALID_PLAYER_COUNT", "签到选手人数须在 2–15 人之间（当前 " + checkedIn + " 人）");
        }
        List<BrShrinkFlowTable.RoundPlan> plans = BrShrinkFlowTable.plan(cfg.getFlowPreset(), (int) checkedIn);
        for (BrRoomPlayer p : players) {
            if (!Boolean.TRUE.equals(p.getCheckedIn())) {
                p.setStatus(BrPlayerStatus.NO_SHOW);
                p.setSurvivedRounds(0);
            } else {
                p.setStatus(BrPlayerStatus.ALIVE);
                p.setSurvivedRounds(0);
            }
            p.setEliminatedInRound(null);
            playerMapper.update(p);
        }
        room.setSelfPicksLocked(true);
        room.setFixedMapsPublished(true);
        room.setStartingPlayerCount((int) checkedIn);
        room.setCurrentRound(1);
        room.setTotalRounds(plans.size());
        room.setStatus(BrRoomStatus.LIVE);
        room.setWinnerEntrantId(null);
        roomMapper.update(room);
    }

    @Transactional
    public RoomDetailView drawNextMap(long tournamentId, long roomId, DrawCommand cmd) {
        requireWritable(tournamentId, TournamentAuthService.PERM_MATCH);
        drawNextMapUnchecked(tournamentId, roomId, cmd == null ? null : cmd.explicitMapId(), new Random());
        return roomDetail(tournamentId, roomId);
    }

    @Transactional
    public BrRoomGame drawNextMapUnchecked(long tournamentId, long roomId, Long explicitMapId, Random rng) {
        BrConfig cfg = getOrCreateConfig(tournamentId);
        BrRoom room = requireRoom(tournamentId, roomId);
        if (room.getStatus() != BrRoomStatus.LIVE) {
            throw ApiException.conflict("ROOM_NOT_LIVE", "只有 LIVE 状态的房间可以抽图");
        }
        List<BrRoomGame> games = gameMapper.findByRoom(roomId);
        if (games.stream().anyMatch(g -> g.getStatus() == BrGameStatus.PENDING)) {
            throw ApiException.conflict("PENDING_GAME_EXISTS", "当前还有未录入比分的待完成对局，请先录入或作废");
        }
        BrShrinkFlowTable.RoundPlan plan = currentRoundPlan(cfg, room);
        List<BrRoomGame> roundGames = games.stream()
                .filter(g -> g.getRoundNumber().equals(room.getCurrentRound()) && g.getStatus() != BrGameStatus.VOID)
                .toList();
        if (roundGames.size() >= plan.gamesCount()) {
            throw ApiException.conflict("ROUND_GAMES_FULL", "本轮规定局数已全部完成，请先结算本轮缩圈");
        }
        int nextRoundGameIndex = roundGames.size() + 1;
        int nextGameIndex = games.stream().mapToInt(BrRoomGame::getGameIndex).max().orElse(0) + 1;
        List<BrRoomMap> allMaps = mapMapper.findByRoom(roomId);

        BrRoomMap chosen;
        if (explicitMapId != null) {
            chosen = allMaps.stream()
                    .filter(m -> m.getId().equals(explicitMapId) && m.getPlayedGameIndex() == null)
                    .findFirst()
                    .orElseThrow(() -> ApiException.conflict("MAP_UNAVAILABLE", "指定谱面不存在或已被抽出"));
        } else {
            chosen = BrMapDrawer.drawNext(cfg, plan, nextRoundGameIndex, allMaps, roundGames, rng);
            if (chosen == null) {
                throw ApiException.conflict("NO_MAPS_AVAILABLE", "房间剩余可用谱面不足，请先补充谱面");
            }
        }
        chosen.setRevealed(true);
        chosen.setPlayedInRound(room.getCurrentRound());
        chosen.setPlayedGameIndex(nextGameIndex);
        mapMapper.update(chosen);

        int aliveCount = (int) playerMapper.findByRoom(roomId).stream()
                .filter(p -> p.getStatus() == BrPlayerStatus.ALIVE).count();
        BrRoomGame game = new BrRoomGame();
        game.setRoomId(roomId);
        game.setRoundNumber(room.getCurrentRound());
        game.setGameIndex(nextGameIndex);
        game.setRoundGameIndex(nextRoundGameIndex);
        game.setMapId(chosen.getId());
        game.setAliveCount(Math.max(1, aliveCount));
        game.setStatus(BrGameStatus.PENDING);
        gameMapper.insert(game);
        return game;
    }

    @Transactional
    public RoomDetailView saveGameScores(long tournamentId, long roomId, long gameId, SaveScoresCommand cmd) {
        requireWritable(tournamentId, TournamentAuthService.PERM_MATCH);
        saveGameScoresUnchecked(tournamentId, roomId, gameId, cmd);
        return roomDetail(tournamentId, roomId);
    }

    @Transactional
    public void saveGameScoresUnchecked(long tournamentId, long roomId, long gameId, SaveScoresCommand cmd) {
        BrConfig cfg = getOrCreateConfig(tournamentId);
        BrRoom room = requireRoom(tournamentId, roomId);
        if (room.getStatus() == BrRoomStatus.SETUP) {
            throw ApiException.conflict("ROOM_NOT_LIVE", "房间尚未开赛");
        }
        BrRoomGame game = gameMapper.findById(gameId)
                .filter(g -> g.getRoomId().equals(roomId))
                .orElseThrow(() -> ApiException.notFound("对局不存在"));
        if (Boolean.TRUE.equals(cmd.voidGame())) {
            scoreMapper.deleteByGame(gameId);
            game.setStatus(BrGameStatus.VOID);
            if (cmd.notes() != null) game.setNotes(cmd.notes().trim());
            gameMapper.update(game);
            return;
        }
        if (cmd.scores() == null || cmd.scores().isEmpty()) {
            throw ApiException.badRequest("EMPTY_SCORES", "请提交本局选手成绩");
        }
        BrRoomMap map = mapMapper.findById(game.getMapId()).orElseThrow(() -> ApiException.notFound("对局谱面不存在"));
        List<BrScoringEngine.RawScoreInput> inputs = cmd.scores().stream()
                .map(s -> new BrScoringEngine.RawScoreInput(
                        s.entrantId(),
                        Math.max(0L, s.rawScore()),
                        s.playedMods() == null ? "" : s.playedMods(),
                        Boolean.TRUE.equals(s.disconnected()),
                        s.proofNote() == null ? "" : s.proofNote()))
                .toList();
        List<BrScoringEngine.ScoredEntry> scored = BrScoringEngine.scoreGame(cfg, map, game.getAliveCount(), inputs);

        scoreMapper.deleteByGame(gameId);
        for (BrScoringEngine.ScoredEntry se : scored) {
            BrGameScore gs = new BrGameScore();
            gs.setGameId(gameId);
            gs.setEntrantId(se.entrantId());
            gs.setRawScore(se.rawScore());
            gs.setPlayedMods(se.playedMods());
            gs.setBonusApplied(se.bonusApplied());
            gs.setEzApplied(se.ezApplied());
            gs.setAdjustedScore(se.adjustedScore());
            gs.setRankPosition(se.rankPosition());
            gs.setPointsAwarded(se.pointsAwarded());
            gs.setZScore(se.zScore());
            gs.setDisconnected(se.disconnected());
            gs.setProofNote(se.proofNote());
            scoreMapper.insert(gs);
        }
        game.setStatus(BrGameStatus.COMPLETED);
        if (cmd.notes() != null) game.setNotes(cmd.notes().trim());
        gameMapper.update(game);
    }

    @Transactional
    public RoomDetailView importGameFromMp(long tournamentId, long roomId, long gameId, ImportGameCommand cmd) {
        requireWritable(tournamentId, TournamentAuthService.PERM_MATCH);
        BrRoom room = requireRoom(tournamentId, roomId);
        BrRoomGame game = gameMapper.findById(gameId)
                .filter(g -> g.getRoomId().equals(roomId))
                .orElseThrow(() -> ApiException.notFound("对局不存在"));
        String link = cmd.mpLink() != null && !cmd.mpLink().isBlank() ? cmd.mpLink() : room.getMpLink();
        long mpMatchId = parseMpMatchId(link);
        OsuModels.MatchInfo info = osuApiClient.getMatch(mpMatchId);
        BrRoomMap map = mapMapper.findById(game.getMapId()).orElseThrow();
        OsuModels.GameInfo matched = info.games().stream()
                .filter(g -> cmd.mpGameId() != null ? g.id() == cmd.mpGameId() : g.beatmapId() == map.getBeatmapId())
                .reduce((first, second) -> second)
                .orElseThrow(() -> ApiException.notFound("MP 房间内未找到对应谱面的对局"));

        List<BrRoomPlayer> alivePlayers = playerMapper.findByRoom(roomId).stream()
                .filter(p -> p.getStatus() == BrPlayerStatus.ALIVE).toList();
        Map<Long, Entrant> entrants = entrantIndex(tournamentId);
        Map<Long, OsuModels.ScoreInfo> byOsuId = new HashMap<>();
        matched.scores().forEach(s -> byOsuId.put(s.userId(), s));

        List<ScoreEntryCommand> entries = new ArrayList<>();
        for (BrRoomPlayer p : alivePlayers) {
            Entrant e = entrants.get(p.getEntrantId());
            OsuModels.ScoreInfo sc = e == null || e.getOsuUserId() == null ? null : byOsuId.get(e.getOsuUserId());
            if (sc != null) {
                entries.add(new ScoreEntryCommand(p.getEntrantId(), sc.score(), sc.mods(), !sc.pass(), ""));
            } else {
                entries.add(new ScoreEntryCommand(p.getEntrantId(), 0L, "", true, "MP 未记录成绩"));
            }
        }
        game.setMpGameId(matched.id());
        gameMapper.update(game);
        saveGameScoresUnchecked(tournamentId, roomId, gameId, new SaveScoresCommand(entries, false, game.getNotes()));
        return roomDetail(tournamentId, roomId);
    }

    @Transactional
    public RoomDetailView advanceRound(long tournamentId, long roomId) {
        requireWritable(tournamentId, TournamentAuthService.PERM_MATCH);
        advanceRoundUnchecked(tournamentId, roomId);
        return roomDetail(tournamentId, roomId);
    }

    @Transactional
    public void advanceRoundUnchecked(long tournamentId, long roomId) {
        BrConfig cfg = getOrCreateConfig(tournamentId);
        BrRoom room = requireRoom(tournamentId, roomId);
        if (room.getStatus() != BrRoomStatus.LIVE) {
            throw ApiException.conflict("ROOM_NOT_LIVE", "只有 LIVE 状态的房间可以结算缩圈");
        }
        BrShrinkFlowTable.RoundPlan plan = currentRoundPlan(cfg, room);
        List<BrRoomGame> games = gameMapper.findByRoom(roomId);
        List<BrRoomGame> currentValid = games.stream()
                .filter(g -> g.getRoundNumber().equals(room.getCurrentRound()) && g.getStatus() != BrGameStatus.VOID)
                .toList();
        if (currentValid.size() < plan.gamesCount()) {
            throw ApiException.conflict("ROUND_INCOMPLETE",
                    "第 " + room.getCurrentRound() + " 轮需要完成 " + plan.gamesCount() + " 局（当前 " + currentValid.size() + " 局）");
        }
        if (currentValid.stream().anyMatch(g -> g.getStatus() != BrGameStatus.COMPLETED)) {
            throw ApiException.conflict("PENDING_GAME_EXISTS", "本轮仍有待录入比分的对局");
        }

        List<BrRoomPlayer> players = playerMapper.findByRoom(roomId);
        Map<Long, List<BrGameScore>> scoresByGame = loadScores(games);
        List<BrScoringEngine.StandingRow> standings = BrScoringEngine.computeStandings(cfg, room, players, games, scoresByGame);
        Map<Long, BrRoomPlayer> playerByEntrant = new HashMap<>();
        players.forEach(p -> playerByEntrant.put(p.getEntrantId(), p));

        List<BrScoringEngine.StandingRow> aliveStandings = standings.stream()
                .filter(s -> s.status() == BrPlayerStatus.ALIVE)
                .toList();

        if (plan.finalRound()) {
            for (int i = 0; i < aliveStandings.size(); i++) {
                BrRoomPlayer rp = playerByEntrant.get(aliveStandings.get(i).entrantId());
                rp.setSurvivedRounds(room.getCurrentRound());
                if (i == 0) {
                    rp.setStatus(BrPlayerStatus.WINNER);
                    room.setWinnerEntrantId(rp.getEntrantId());
                } else {
                    rp.setStatus(BrPlayerStatus.ALIVE);
                }
                playerMapper.update(rp);
            }
            room.setStatus(BrRoomStatus.COMPLETED);
            roomMapper.update(room);
            return;
        }

        int elimCount = Math.min(plan.eliminateCount(), Math.max(0, aliveStandings.size() - 1));
        for (int i = aliveStandings.size() - 1; i >= aliveStandings.size() - elimCount; i--) {
            BrRoomPlayer rp = playerByEntrant.get(aliveStandings.get(i).entrantId());
            rp.setStatus(BrPlayerStatus.ELIMINATED);
            rp.setEliminatedInRound(room.getCurrentRound());
            rp.setSurvivedRounds(room.getCurrentRound());
            playerMapper.update(rp);
        }
        for (int i = 0; i < aliveStandings.size() - elimCount; i++) {
            BrRoomPlayer rp = playerByEntrant.get(aliveStandings.get(i).entrantId());
            rp.setSurvivedRounds(room.getCurrentRound());
            playerMapper.update(rp);
        }
        room.setCurrentRound(room.getCurrentRound() + 1);
        roomMapper.update(room);
    }

    @Transactional
    public RoomDetailView resetRoom(long tournamentId, long roomId) {
        requireWritable(tournamentId, TournamentAuthService.PERM_BRACKET);
        BrRoom room = requireRoom(tournamentId, roomId);
        gameMapper.deleteByRoom(roomId);
        mapMapper.resetRoomMaps(roomId);
        for (BrRoomPlayer rp : playerMapper.findByRoom(roomId)) {
            rp.setStatus(BrPlayerStatus.ALIVE);
            rp.setEliminatedInRound(null);
            rp.setSurvivedRounds(0);
            playerMapper.update(rp);
        }
        room.setStatus(BrRoomStatus.SETUP);
        room.setStartingPlayerCount(null);
        room.setCurrentRound(0);
        room.setTotalRounds(0);
        room.setWinnerEntrantId(null);
        room.setSelfPicksLocked(false);
        roomMapper.update(room);
        return roomDetail(tournamentId, roomId);
    }

    // ------------------------------------------------------------- helpers

    public BrConfig getOrCreateConfig(long tournamentId) {
        return configMapper.findByTournamentId(tournamentId).orElseGet(() -> {
            BrConfig c = new BrConfig();
            c.setTournamentId(tournamentId);
            configMapper.insert(c);
            return c;
        });
    }

    private BrConfig findOrDefaultConfig(long tournamentId) {
        return configMapper.findByTournamentId(tournamentId).orElseGet(() -> {
            BrConfig c = new BrConfig();
            c.setTournamentId(tournamentId);
            return c;
        });
    }

    private Tournament requireWritable(long tournamentId, String perm) {
        Tournament t = tournamentService.requireEntity(tournamentId);
        auth.requirePermission(tournamentId, perm);
        auth.requireNotArchived(t);
        ensureBattleRoyale(t);
        return t;
    }

    private static void ensureBattleRoyale(Tournament t) {
        if (t.getFormat() != TournamentFormat.BATTLE_ROYALE) {
            throw ApiException.conflict("FORMAT_MISMATCH", "该赛事不是吃鸡缩圈赛（BATTLE_ROYALE）");
        }
    }

    private BrRoom requireRoom(long tournamentId, long roomId) {
        return roomMapper.findById(roomId)
                .filter(r -> r.getTournamentId().equals(tournamentId))
                .orElseThrow(() -> ApiException.notFound("吃鸡房间不存在"));
    }

    private boolean isStaffViewer(long tournamentId, AuthUser viewer) {
        if (viewer == null) return false;
        Set<String> perms = auth.permissionsFor(tournamentId, viewer);
        return perms.contains(TournamentAuthService.PERM_BRACKET)
                || perms.contains(TournamentAuthService.PERM_MATCH)
                || perms.contains(TournamentAuthService.PERM_MAPPOOL)
                || perms.contains(TournamentAuthService.PERM_VIEW);
    }

    private Long findViewerEntrantId(Tournament t, AuthUser viewer, Collection<Entrant> entrants) {
        if (viewer == null) return null;
        return entrants.stream()
                .filter(e -> e.getOsuUserId() != null && e.getOsuUserId().equals(viewer.osuUserId()))
                .map(Entrant::getId)
                .findFirst().orElse(null);
    }

    private Map<Long, Entrant> entrantIndex(long tournamentId) {
        Map<Long, Entrant> map = new LinkedHashMap<>();
        entrantMapper.findByTournament(tournamentId).forEach(e -> map.put(e.getId(), e));
        return map;
    }

    private BigDecimal resolvePlayerPp(Tournament t, Entrant e) {
        if (e.getOsuUserId() == null) return null;
        return registrationMapper.findByTournamentAndOsuUserId(t.getId(), e.getOsuUserId())
                .map(Registration::getBwsScore)
                .orElse(null);
    }

    private Map<Long, List<BrGameScore>> loadScores(List<BrRoomGame> games) {
        Map<Long, List<BrGameScore>> out = new HashMap<>();
        for (BrRoomGame g : games) {
            out.put(g.getId(), scoreMapper.findByGame(g.getId()));
        }
        return out;
    }

    private BrShrinkFlowTable.RoundPlan currentRoundPlan(BrConfig cfg, BrRoom room) {
        List<BrShrinkFlowTable.RoundPlan> plans = BrShrinkFlowTable.plan(cfg.getFlowPreset(), room.getStartingPlayerCount());
        int idx = Math.max(0, Math.min(plans.size() - 1, room.getCurrentRound() - 1));
        return plans.get(idx);
    }

    private RoomSummaryView toRoomSummary(BrConfig cfg, BrRoom room, Map<Long, Entrant> entrants, boolean isStaff) {
        List<BrRoomPlayer> players = playerMapper.findByRoom(room.getId());
        List<BrRoomMap> maps = mapMapper.findByRoom(room.getId());
        List<BrRoomGame> games = gameMapper.findByRoom(room.getId());
        int aliveCount = (int) players.stream()
                .filter(p -> p.getStatus() == BrPlayerStatus.ALIVE || p.getStatus() == BrPlayerStatus.WINNER).count();
        int fixedMapCount = (int) maps.stream().filter(m -> m.getSource() == BrMapSource.HOST_FIXED).count();
        int selfPickCount = (int) maps.stream().filter(m -> m.getSource() == BrMapSource.SELF_PICK).count();
        int hiddenSelf = (int) maps.stream()
                .filter(m -> m.getSource() == BrMapSource.SELF_PICK && !Boolean.TRUE.equals(m.getRevealed())).count();
        int completedGames = (int) games.stream().filter(g -> g.getStatus() == BrGameStatus.COMPLETED).count();
        int totalPlanned = room.getStartingPlayerCount() != null
                ? BrShrinkFlowTable.plan(cfg.getFlowPreset(), room.getStartingPlayerCount()).stream().mapToInt(BrShrinkFlowTable.RoundPlan::gamesCount).sum()
                : (players.size() >= 2 && players.size() <= 15
                    ? BrShrinkFlowTable.plan(cfg.getFlowPreset(), players.size()).stream().mapToInt(BrShrinkFlowTable.RoundPlan::gamesCount).sum()
                    : 0);
        Entrant winner = room.getWinnerEntrantId() == null ? null : entrants.get(room.getWinnerEntrantId());
        return new RoomSummaryView(
                room.getId(), room.getCode(), room.getName(), room.getPpBandLabel(),
                room.getScheduledAt(), room.getMpLink(), room.getStatus(),
                Boolean.TRUE.equals(room.getSelfPicksLocked()),
                isStaff || Boolean.TRUE.equals(room.getFixedMapsPublished()),
                room.getStartingPlayerCount(), room.getCurrentRound(), room.getTotalRounds(),
                players.size(), aliveCount, fixedMapCount, selfPickCount, hiddenSelf,
                completedGames, totalPlanned,
                room.getWinnerEntrantId(), winner == null ? null : winner.getDisplayName()
        );
    }

    private MapView toMapView(BrConfig cfg, BrRoomMap m, Map<Long, Entrant> entrants,
                              Map<Long, BrRoomPlayer> playersByEntrant, Set<Long> hostBeatmapIds, boolean isStaff) {
        Entrant owner = m.getOwnerEntrantId() == null ? null : entrants.get(m.getOwnerEntrantId());
        BrRoomPlayer rp = m.getOwnerEntrantId() == null ? null : playersByEntrant.get(m.getOwnerEntrantId());
        List<String> warnings = m.getSource() == BrMapSource.SELF_PICK
                ? BrScoringEngine.validateSelfPick(cfg, m, rp == null ? null : rp.getPpSnapshot(), hostBeatmapIds)
                : List.of();
        return new MapView(
                m.getId(), m.getSource(), m.getOwnerEntrantId(),
                owner == null ? null : owner.getDisplayName(),
                m.getBeatmapId(), m.getBeatmapsetId(), m.getArtist(), m.getTitle(), m.getVersion(), m.getMapper(),
                m.getStarRating(), m.getTotalLength(), m.getBpm(), m.getAr(), m.getCs(),
                m.getFixedMod(), m.getBonusMod(), m.getForcedMod(), Boolean.TRUE.equals(m.getIsFinale()),
                Boolean.TRUE.equals(m.getApproved()), isStaff ? m.getReviewNote() : "",
                Boolean.TRUE.equals(m.getRevealed()), m.getPlayedInRound(), m.getPlayedGameIndex(), warnings
        );
    }

    private static ConfigView toConfigView(BrConfig c) {
        return new ConfigView(
                c.getScoringFormula(), c.getFlowPreset(),
                Boolean.TRUE.equals(c.getEnsureFixedMapPerRound()),
                Boolean.TRUE.equals(c.getFinaleFixedMapLast()),
                c.getBonusMultiplier(), c.getEzMultiplier(),
                c.getMaxPp(), c.getMaxStarRating(), c.getMaxLengthSeconds(),
                c.getMinAr(), c.getMaxAr(), c.getMaxCs(), c.getLotteryMinRound()
        );
    }

    private void applySelfPickFields(BrRoomMap m, SelfPickCommand cmd, OsuModels.BeatmapInfo fetched) {
        m.setBeatmapId(cmd.beatmapId());
        m.setBeatmapsetId(cmd.beatmapsetId() != null ? cmd.beatmapsetId() : (fetched == null ? null : fetched.beatmapsetId()));
        m.setArtist(fallback(cmd.artist(), fetched == null ? null : fetched.artist(), "Unknown Artist"));
        m.setTitle(fallback(cmd.title(), fetched == null ? null : fetched.title(), "Beatmap " + cmd.beatmapId()));
        m.setVersion(fallback(cmd.version(), fetched == null ? null : fetched.version(), "Diff"));
        m.setMapper(fallback(cmd.mapper(), fetched == null ? null : fetched.mapper(), ""));
        m.setStarRating(cmd.starRating() != null ? cmd.starRating() : (fetched == null ? null : fetched.starRating()));
        m.setTotalLength(cmd.totalLength() != null ? cmd.totalLength() : (fetched == null ? null : fetched.totalLength()));
        m.setBpm(cmd.bpm() != null ? cmd.bpm() : (fetched == null ? null : fetched.bpm()));
        m.setAr(cmd.ar());
        m.setCs(cmd.cs());
        m.setFixedMod(normalizeFixedMod(cmd.fixedMod()));
        m.setBonusMod(normalizeBonusMod(cmd.bonusMod()));
        m.setForcedMod("");
        m.setIsFinale(false);
    }

    private OsuModels.BeatmapInfo tryFetchBeatmap(long beatmapId, String title, String artist) {
        if ((title != null && !title.isBlank()) && (artist != null && !artist.isBlank())) {
            return null;
        }
        if (!osuApiClient.configured() || beatmapId <= 0) {
            return null;
        }
        try {
            return osuApiClient.getBeatmap(beatmapId);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String normalizeFixedMod(String mod) {
        if (mod == null) return "NM";
        String u = mod.trim().toUpperCase(Locale.ROOT);
        return ("DT".equals(u) || "HT".equals(u)) ? u : "NM";
    }

    private static String normalizeBonusMod(String mod) {
        return BrScoringEngine.normalizeOptionalMods(mod, "NM");
    }

    private static String fallback(String a, String b, String def) {
        if (a != null && !a.isBlank()) return a.trim();
        if (b != null && !b.isBlank()) return b.trim();
        return def;
    }

    private static String normalize(String s) {
        return s == null ? null : s.trim();
    }

    private static long parseMpMatchId(String link) {
        if (link == null || link.isBlank()) {
            throw ApiException.badRequest("INVALID_MP_LINK", "请提供有效的 mp link");
        }
        Matcher m = MP_LINK_PATTERN.matcher(link);
        if (!m.find()) {
            throw ApiException.badRequest("INVALID_MP_LINK", "无法从 mp link 解析房间 ID");
        }
        return Long.parseLong(m.group(1));
    }
}
