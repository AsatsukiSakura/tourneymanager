package com.tourneymanager.mappool;

import com.tourneymanager.auth.AuthUser;
import com.tourneymanager.auth.TournamentAuthService;
import com.tourneymanager.bracket.BracketMatchMapper;
import com.tourneymanager.common.ApiException;
import com.tourneymanager.osu.OsuApiClient;
import com.tourneymanager.osu.OsuApiException;
import com.tourneymanager.osu.OsuModels.BeatmapInfo;
import com.tourneymanager.qualifier.QualifierSessionMapper;
import com.tourneymanager.tournament.Tournament;
import com.tourneymanager.tournament.TournamentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MappoolService {
    private final StageMapper stageMapper;
    private final MappoolMapper mappoolMapper;
    private final MappoolSlotMapper slotMapper;
    private final BracketMatchMapper bracketMatchMapper;
    private final QualifierSessionMapper qualifierSessionMapper;
    private final TournamentService tournamentService;
    private final TournamentAuthService auth;
    private final OsuApiClient osuApiClient;
    private final TransactionTemplate transactions;

    public record StageCommand(String name, StageType type, Integer sortOrder) {
    }

    public record StageUpdateCommand(String name, Integer sortOrder) {
    }

    public record MappoolUpdateCommand(String name, String description) {
    }

    public record SlotCommand(SlotCategory category, Integer orderIndex, Long beatmapId, Long beatmapsetId,
                              String artist, String title, String version, String mapper, BigDecimal starRating,
                              String mode, Integer totalLength, BigDecimal bpm, String customNote) {
    }

    public record MappoolSummary(long id, String name, boolean published, long slotCount,
                                 LocalDateTime publishedAt, LocalDateTime updatedAt) {
    }

    public record StageView(long id, long tournamentId, String name, StageType type, int sortOrder,
                            MappoolSummary mappool) {
    }

    public record SlotView(long id, long mappoolId, SlotCategory category, int orderIndex, String label,
                           long beatmapId, Long beatmapsetId, String artist, String title, String version,
                           String mapper, BigDecimal starRating, String mode, Integer totalLength,
                           BigDecimal bpm, String customNote, LocalDateTime updatedAt) {
    }

    public record MappoolView(long id, long tournamentId, long stageId, String stageName, StageType stageType, String name,
                              String description, boolean published, LocalDateTime publishedAt,
                              List<SlotView> slots, LocalDateTime updatedAt) {
    }

    public List<StageView> stages(long tournamentId) {
        tournamentService.requireVisible(tournamentId);
        return stageMapper.findByTournament(tournamentId).stream().map(this::toStageView).toList();
    }

    @Transactional
    public StageView createStage(long tournamentId, StageCommand command) {
        Tournament tournament = tournamentService.requireEntity(tournamentId);
        auth.requirePermission(tournamentId, TournamentAuthService.PERM_MAPPOOL);
        auth.requireNotArchived(tournament);
        if (command.type() == null) {
            throw ApiException.badRequest("INVALID_STAGE_TYPE", "请选择赛段类型");
        }
        String name = normalizeName(command.name(), 64, "请填写赛段名称", "赛段名称不能超过 64 个字符");
        if (stageMapper.findByTournamentAndType(tournamentId, command.type().name()).isPresent()) {
            throw ApiException.conflict("STAGE_TYPE_EXISTS", "该赛事已存在同类型赛段：" + command.type());
        }
        int sortOrder = command.sortOrder() == null ? stageMapper.maxSortOrder(tournamentId) + 1 : command.sortOrder();
        if (sortOrder < 0) {
            throw ApiException.badRequest("INVALID_SORT_ORDER", "排序值不能为负数");
        }
        Stage stage = new Stage();
        stage.setTournamentId(tournamentId);
        stage.setName(name);
        stage.setType(command.type());
        stage.setSortOrder(sortOrder);
        stageMapper.insert(stage);

        Mappool pool = new Mappool();
        pool.setStageId(stage.getId());
        pool.setName(name + " Mappool");
        pool.setDescription("");
        pool.setPublished(false);
        mappoolMapper.insert(pool);
        return toStageView(stage);
    }

    @Transactional
    public StageView updateStage(long stageId, StageUpdateCommand command) {
        Stage stage = requireStage(stageId);
        Tournament tournament = tournamentService.requireEntity(stage.getTournamentId());
        auth.requirePermission(tournament.getId(), TournamentAuthService.PERM_MAPPOOL);
        auth.requireNotArchived(tournament);
        String name = command.name() == null ? stage.getName()
                : normalizeName(command.name(), 64, "请填写赛段名称", "赛段名称不能超过 64 个字符");
        int sortOrder = command.sortOrder() == null ? stage.getSortOrder() : command.sortOrder();
        if (sortOrder < 0) {
            throw ApiException.badRequest("INVALID_SORT_ORDER", "排序值不能为负数");
        }
        stage.setName(name);
        stage.setSortOrder(sortOrder);
        stageMapper.update(stage);
        return toStageView(stageMapper.findById(stage.getId()).orElseThrow());
    }

    @Transactional
    public void deleteStage(long stageId) {
        Stage stage = requireStage(stageId);
        Tournament tournament = tournamentService.requireEntity(stage.getTournamentId());
        auth.requirePermission(tournament.getId(), TournamentAuthService.PERM_MAPPOOL);
        auth.requireNotArchived(tournament);
        if (bracketMatchMapper.countByStage(stageId) > 0) {
            throw ApiException.conflict("STAGE_IN_USE", "该赛段已被对阵使用，不能删除");
        }
        if (qualifierSessionMapper.countByStage(stageId) > 0) {
            throw ApiException.conflict("STAGE_IN_USE", "该赛段已被资格赛场次使用，不能删除");
        }
        stageMapper.delete(stageId);
    }

    public MappoolView mappool(long stageId) {
        Stage stage = requireStage(stageId);
        Tournament tournament = tournamentService.requireVisible(stage.getTournamentId());
        Mappool pool = mappoolMapper.findByStageId(stageId)
                .orElseThrow(() -> ApiException.notFound("图池不存在"));
        if (!Boolean.TRUE.equals(pool.getPublished())) {
            AuthUser viewer = auth.currentUser().orElse(null);
            boolean allowed = viewer != null && auth.hasPermission(tournament.getId(), viewer, TournamentAuthService.PERM_MAPPOOL);
            if (!allowed) {
                throw ApiException.forbidden("MAPPOOL_UNPUBLISHED", "图池尚未发布");
            }
        }
        return toMappoolView(pool, stage);
    }

    public MappoolView mappoolForStaff(long mappoolId) {
        Mappool pool = requirePool(mappoolId);
        Stage stage = requireStage(pool.getStageId());
        Tournament tournament = tournamentService.requireEntity(stage.getTournamentId());
        auth.requirePermission(tournament.getId(), TournamentAuthService.PERM_MAPPOOL);
        return toMappoolView(pool, stage);
    }

    @Transactional
    public MappoolView updateMappool(long mappoolId, MappoolUpdateCommand command) {
        Mappool pool = requirePool(mappoolId);
        Stage stage = requireStage(pool.getStageId());
        Tournament tournament = tournamentService.requireEntity(stage.getTournamentId());
        auth.requirePermission(tournament.getId(), TournamentAuthService.PERM_MAPPOOL);
        auth.requireNotArchived(tournament);
        String name = normalizeName(command.name(), 100, "请填写图池名称", "图池名称不能超过 100 个字符");
        String description = command.description() == null ? "" : command.description().trim();
        if (description.length() > 500) {
            throw ApiException.badRequest("INVALID_DESCRIPTION", "图池说明不能超过 500 个字符");
        }
        pool.setName(name);
        pool.setDescription(description);
        mappoolMapper.update(pool);
        return toMappoolView(mappoolMapper.findById(mappoolId).orElseThrow(), stage);
    }

    @Transactional
    public MappoolView publish(long mappoolId, boolean published) {
        Mappool pool = requirePool(mappoolId);
        Stage stage = requireStage(pool.getStageId());
        Tournament tournament = tournamentService.requireEntity(stage.getTournamentId());
        auth.requirePermission(tournament.getId(), TournamentAuthService.PERM_MAPPOOL);
        auth.requireNotArchived(tournament);
        pool.setPublished(published);
        pool.setPublishedAt(published ? LocalDateTime.now() : null);
        mappoolMapper.updatePublished(pool);
        return toMappoolView(mappoolMapper.findById(mappoolId).orElseThrow(), stage);
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public SlotView addSlot(long mappoolId, SlotCommand command) {
        return saveSlot(mappoolId, null, command);
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public SlotView updateSlot(long slotId, SlotCommand command) {
        return saveSlot(null, slotId, command);
    }

    private SlotView saveSlot(Long poolId, Long slotId, SlotCommand command) {
        Stage stage = transactions.execute(status -> {
            Stage authorized = checkSlotAccess(poolId, slotId);
            if (slotId != null) checkIdentityChange(requireSlot(slotId), command);
            return authorized;
        });
        BeatmapInfo info = fetchMissingMetadata(command);
        return transactions.execute(status -> {
            Tournament tournament = tournamentService.lockTournament(stage.getTournamentId());
            MappoolSlot slot = slotId == null ? new MappoolSlot() : lockSlot(slotId);
            Stage current = checkSlotAccess(poolId, slotId);
            if (!current.getId().equals(stage.getId())) {
                throw ApiException.conflict("STAGE_CHANGED", "图池所属赛段已变更");
            }
            if (slotId == null) {
                slot.setMappoolId(poolId);
            } else {
                checkIdentityChange(slot, command);
            }
            SlotCategory previous = slot.getCategory();
            applySlot(slot, command, slotId, info);
            if (stage.getType() == StageType.QUALIFIERS && previous != command.category()) {
                tournamentService.invalidateSeeding(tournament);
            }
            if (slotId == null) slotMapper.insert(slot);
            else slotMapper.update(slot);
            return toSlotView(requireSlot(slot.getId()));
        });
    }

    private Stage checkSlotAccess(Long poolId, Long slotId) {
        Mappool pool = requirePool(slotId == null ? poolId : requireSlot(slotId).getMappoolId());
        Stage stage = requireStage(pool.getStageId());
        Tournament tournament = tournamentService.requireEntity(stage.getTournamentId());
        auth.requirePermission(tournament.getId(), TournamentAuthService.PERM_MAPPOOL);
        auth.requireNotArchived(tournament);
        return stage;
    }

    private MappoolSlot lockSlot(long slotId) {
        return slotMapper.lockById(slotId).orElseThrow(() -> ApiException.notFound("图池槽位不存在"));
    }

    private void checkIdentityChange(MappoolSlot slot, SlotCommand command) {
        if (slot.getCategory() != command.category() || !slot.getBeatmapId().equals(command.beatmapId())) {
            requireUnused(slot.getId());
        }
    }

    private void requireUnused(long slotId) {
        if (slotMapper.referenced(slotId)) {
            throw ApiException.conflict("SLOT_IN_USE", "槽位已有成绩或选禁记录，不能删除、更换谱面或类别");
        }
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public void deleteSlot(long slotId) {
        Stage stage = transactions.execute(status -> checkSlotAccess(null, slotId));
        transactions.executeWithoutResult(status -> {
            Tournament tournament = tournamentService.lockTournament(stage.getTournamentId());
            lockSlot(slotId);
            checkSlotAccess(null, slotId);
            requireUnused(slotId);
            if (stage.getType() == StageType.QUALIFIERS) tournamentService.invalidateSeeding(tournament);
            slotMapper.delete(slotId);
        });
    }

    private BeatmapInfo fetchMissingMetadata(SlotCommand command) {
        if (command.beatmapId() == null || command.beatmapId() <= 0
                || (trimToNull(command.artist()) != null && trimToNull(command.title()) != null
                    && trimToNull(command.version()) != null)) return null;
        try {
            return osuApiClient.getBeatmap(command.beatmapId());
        } catch (OsuApiException ex) {
            throw new ApiException(ex.toApiException().status(), ex.toApiException().code(),
                    ex.toApiException().getMessage() + "；请手工填写谱面艺术家、标题与难度名");
        }
    }

    private void applySlot(MappoolSlot slot, SlotCommand command, Long existingId, BeatmapInfo info) {
        if (command.category() == null) {
            throw ApiException.badRequest("INVALID_CATEGORY", "请选择槽位类别");
        }
        if (command.orderIndex() == null || command.orderIndex() < 1 || command.orderIndex() > 99) {
            throw ApiException.badRequest("INVALID_ORDER", "槽位序号需在 1–99 之间");
        }
        if (command.beatmapId() == null || command.beatmapId() <= 0) {
            throw ApiException.badRequest("INVALID_BEATMAP", "请填写有效的谱面 ID");
        }
        String label = labelFor(command.category(), command.orderIndex());
        // Check the one-TB rule first: every TB slot shares the label "TB", so the label check would mask it.
        if (command.category() == SlotCategory.TB) {
            boolean otherTb = slotMapper.findByMappoolId(slot.getMappoolId()).stream()
                    .anyMatch(s -> s.getCategory() == SlotCategory.TB && (existingId == null || !s.getId().equals(existingId)));
            if (otherTb) {
                throw ApiException.conflict("TB_SLOT_EXISTS", "每个图池只能有一个 TB 槽位");
            }
        }
        boolean duplicateLabel = slotMapper.findByMappoolAndLabel(slot.getMappoolId(), label)
                .filter(s -> existingId == null || !s.getId().equals(existingId)).isPresent();
        if (duplicateLabel) {
            throw ApiException.conflict("SLOT_LABEL_EXISTS", "槽位 " + label + " 已存在");
        }
        boolean duplicateOrder = slotMapper.findByCategoryOrder(slot.getMappoolId(), command.category().name(), command.orderIndex())
                .filter(s -> existingId == null || !s.getId().equals(existingId)).isPresent();
        if (duplicateOrder) {
            throw ApiException.conflict("SLOT_EXISTS", "该类别与序号的槽位已存在");
        }
        String artist = trimToNull(command.artist());
        String title = trimToNull(command.title());
        String version = trimToNull(command.version());
        String mapper = trimToNull(command.mapper());
        Long beatmapsetId = command.beatmapsetId();
        BigDecimal starRating = command.starRating();
        String mode = trimToNull(command.mode());
        Integer totalLength = command.totalLength();
        BigDecimal bpm = command.bpm();

        if (info != null) {
            if (artist == null) {
                artist = info.artist();
            }
            if (title == null) {
                title = info.title();
            }
            if (version == null) {
                version = info.version();
            }
            if (mapper == null) {
                mapper = info.mapper();
            }
            if (beatmapsetId == null) {
                beatmapsetId = info.beatmapsetId() > 0 ? info.beatmapsetId() : null;
            }
            if (starRating == null) {
                starRating = info.starRating();
            }
            if (mode == null) {
                mode = info.mode();
            }
            if (totalLength == null) {
                totalLength = info.totalLength();
            }
            if (bpm == null) {
                bpm = info.bpm();
            }
        }
        if (artist == null || artist.isBlank() || title == null || title.isBlank()
                || version == null || version.isBlank()) {
            throw ApiException.badRequest("INVALID_BEATMAP_METADATA", "请手工填写谱面艺术家、标题与难度名");
        }
        if (artist.length() > 255 || title.length() > 255 || version.length() > 255) {
            throw ApiException.badRequest("INVALID_BEATMAP_METADATA", "谱面元数据过长");
        }
        if (mapper != null && mapper.length() > 128) {
            throw ApiException.badRequest("INVALID_BEATMAP_METADATA", "谱师名称不能超过 128 个字符");
        }
        if (mode != null && mode.length() > 8) {
            throw ApiException.badRequest("INVALID_BEATMAP_METADATA", "游戏模式格式不正确");
        }
        if (starRating != null && (starRating.signum() < 0 || starRating.compareTo(BigDecimal.valueOf(100)) > 0)) {
            throw ApiException.badRequest("INVALID_BEATMAP_METADATA", "星数需在 0–100 之间");
        }
        if (totalLength != null && totalLength < 0) {
            throw ApiException.badRequest("INVALID_BEATMAP_METADATA", "谱面时长不能为负数");
        }
        if (bpm != null && (bpm.signum() < 0 || bpm.compareTo(BigDecimal.valueOf(10000)) > 0)) {
            throw ApiException.badRequest("INVALID_BEATMAP_METADATA", "BPM 超出范围");
        }
        String note = command.customNote() == null ? "" : command.customNote().trim();
        if (note.length() > 500) {
            throw ApiException.badRequest("INVALID_NOTE", "槽位备注不能超过 500 个字符");
        }
        slot.setCategory(command.category());
        slot.setOrderIndex(command.orderIndex());
        slot.setLabel(label);
        slot.setBeatmapId(command.beatmapId());
        slot.setBeatmapsetId(beatmapsetId);
        slot.setArtist(artist);
        slot.setTitle(title);
        slot.setVersion(version);
        slot.setMapper(mapper == null ? "" : mapper);
        slot.setStarRating(starRating);
        slot.setMode(mode);
        slot.setTotalLength(totalLength);
        slot.setBpm(bpm);
        slot.setCustomNote(note);
    }

    private static String labelFor(SlotCategory category, int orderIndex) {
        return category == SlotCategory.TB ? "TB" : category.name() + orderIndex;
    }

    private StageView toStageView(Stage stage) {
        Mappool pool = mappoolMapper.findByStageId(stage.getId()).orElse(null);
        MappoolSummary summary = null;
        if (pool != null) {
            summary = new MappoolSummary(pool.getId(), pool.getName(), Boolean.TRUE.equals(pool.getPublished()),
                    slotMapper.countByMappool(pool.getId()), pool.getPublishedAt(), pool.getUpdatedAt());
        }
        return new StageView(stage.getId(), stage.getTournamentId(), stage.getName(), stage.getType(),
                stage.getSortOrder(), summary);
    }

    private MappoolView toMappoolView(Mappool pool, Stage stage) {
        List<SlotView> slots = slotMapper.findByMappoolId(pool.getId()).stream()
                .sorted(Comparator.comparingInt((MappoolSlot s) -> categoryRank(s.getCategory()))
                        .thenComparing(MappoolSlot::getOrderIndex))
                .map(this::toSlotView).toList();
        return new MappoolView(pool.getId(), stage.getTournamentId(), stage.getId(), stage.getName(), stage.getType(), pool.getName(),
                pool.getDescription(), Boolean.TRUE.equals(pool.getPublished()), pool.getPublishedAt(), slots,
                pool.getUpdatedAt());
    }

    private SlotView toSlotView(MappoolSlot s) {
        return new SlotView(s.getId(), s.getMappoolId(), s.getCategory(), s.getOrderIndex(), s.getLabel(),
                s.getBeatmapId(), s.getBeatmapsetId(), s.getArtist(), s.getTitle(), s.getVersion(), s.getMapper(),
                s.getStarRating(), s.getMode(), s.getTotalLength(), s.getBpm(), s.getCustomNote(), s.getUpdatedAt());
    }

    private static int categoryRank(SlotCategory category) {
        return switch (category) {
            case NM -> 0;
            case HD -> 1;
            case HR -> 2;
            case DT -> 3;
            case FM -> 4;
            case TB -> 5;
        };
    }

    private Stage requireStage(long stageId) {
        return stageMapper.findById(stageId).orElseThrow(() -> ApiException.notFound("赛段不存在"));
    }

    private Mappool requirePool(long mappoolId) {
        return mappoolMapper.findById(mappoolId).orElseThrow(() -> ApiException.notFound("图池不存在"));
    }

    private MappoolSlot requireSlot(long slotId) {
        return slotMapper.findById(slotId).orElseThrow(() -> ApiException.notFound("图池槽位不存在"));
    }

    private static String normalizeName(String raw, int max, String emptyMessage, String longMessage) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) {
            throw ApiException.badRequest("INVALID_NAME", emptyMessage);
        }
        if (value.length() > max) {
            throw ApiException.badRequest("INVALID_NAME", longMessage);
        }
        return value;
    }

    private static String trimToNull(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        return value.isEmpty() ? null : value;
    }
}
