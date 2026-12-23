package com.tourneymanager.mappool;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequiredArgsConstructor
public class MappoolController {
    private final MappoolService service;

    @GetMapping("/api/tournaments/{tournamentId}/stages")
    public List<MappoolService.StageView> stages(@PathVariable long tournamentId) {
        return service.stages(tournamentId);
    }

    @PostMapping(value = "/api/tournaments/{tournamentId}/stages", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public MappoolService.StageView createStage(@PathVariable long tournamentId,
                                                @Valid @RequestBody StageRequest request) {
        return service.createStage(tournamentId, new MappoolService.StageCommand(request.name(), request.type(), request.sortOrder()));
    }

    @PatchMapping(value = "/api/stages/{stageId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public MappoolService.StageView updateStage(@PathVariable long stageId,
                                                @Valid @RequestBody StageUpdateRequest request) {
        return service.updateStage(stageId, new MappoolService.StageUpdateCommand(request.name(), request.sortOrder()));
    }

    @DeleteMapping("/api/stages/{stageId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteStage(@PathVariable long stageId) {
        service.deleteStage(stageId);
    }

    @GetMapping("/api/stages/{stageId}/mappool")
    public MappoolService.MappoolView mappool(@PathVariable long stageId) {
        return service.mappool(stageId);
    }

    @GetMapping("/api/mappools/{mappoolId}")
    public MappoolService.MappoolView staffMappool(@PathVariable long mappoolId) {
        return service.mappoolForStaff(mappoolId);
    }

    @PatchMapping(value = "/api/mappools/{mappoolId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public MappoolService.MappoolView updateMappool(@PathVariable long mappoolId,
                                                    @Valid @RequestBody MappoolUpdateRequest request) {
        return service.updateMappool(mappoolId, new MappoolService.MappoolUpdateCommand(request.name(), request.description()));
    }

    @PostMapping("/api/mappools/{mappoolId}/publish")
    public MappoolService.MappoolView publish(@PathVariable long mappoolId) {
        return service.publish(mappoolId, true);
    }

    @PostMapping("/api/mappools/{mappoolId}/unpublish")
    public MappoolService.MappoolView unpublish(@PathVariable long mappoolId) {
        return service.publish(mappoolId, false);
    }

    @PostMapping(value = "/api/mappools/{mappoolId}/slots", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public MappoolService.SlotView addSlot(@PathVariable long mappoolId, @Valid @RequestBody SlotRequest request) {
        return service.addSlot(mappoolId, request.toCommand());
    }

    @PutMapping(value = "/api/mappool-slots/{slotId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public MappoolService.SlotView updateSlot(@PathVariable long slotId, @Valid @RequestBody SlotRequest request) {
        return service.updateSlot(slotId, request.toCommand());
    }

    @DeleteMapping("/api/mappool-slots/{slotId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteSlot(@PathVariable long slotId) {
        service.deleteSlot(slotId);
    }

    public record StageRequest(
            @NotBlank(message = "请填写赛段名称") @Size(max = 64, message = "赛段名称不能超过 64 个字符") String name,
            @NotNull(message = "请选择赛段类型") StageType type,
            @Min(value = 0, message = "排序值不能为负数") Integer sortOrder) {
    }

    public record StageUpdateRequest(
            @Size(max = 64, message = "赛段名称不能超过 64 个字符") String name,
            @Min(value = 0, message = "排序值不能为负数") Integer sortOrder) {
    }

    public record MappoolUpdateRequest(
            @NotBlank(message = "请填写图池名称") @Size(max = 100, message = "图池名称不能超过 100 个字符") String name,
            @Size(max = 500, message = "图池说明不能超过 500 个字符") String description) {
    }

    public record SlotRequest(
            @NotNull(message = "请选择槽位类别") SlotCategory category,
            @NotNull(message = "请填写槽位序号") @Min(value = 1, message = "槽位序号需在 1–99 之间")
            @Max(value = 99, message = "槽位序号需在 1–99 之间") Integer orderIndex,
            @NotNull(message = "请填写谱面 ID") @Positive(message = "谱面 ID 必须为正整数")
            @Max(value = 2147483647, message = "谱面 ID 超出范围") Long beatmapId,
            @Positive(message = "谱面集 ID 必须为正整数") @Max(value = 2147483647, message = "谱面集 ID 超出范围") Long beatmapsetId,
            @Size(max = 255, message = "艺术家过长") String artist,
            @Size(max = 255, message = "标题过长") String title,
            @Size(max = 255, message = "难度名过长") String version,
            @Size(max = 128, message = "谱师名称过长") String mapper,
            @DecimalMin(value = "0.00", message = "星数不能为负数") @DecimalMax(value = "99.99", message = "星数不能超过 99.99")
            @Digits(integer = 2, fraction = 2, message = "星数最多两位小数") BigDecimal starRating,
            @Size(max = 8, message = "游戏模式过长") String mode,
            @Min(value = 0, message = "谱面时长不能为负数") @Max(value = 86400, message = "谱面时长超出范围") Integer totalLength,
            @DecimalMin(value = "0.00", message = "BPM 不能为负数") @DecimalMax(value = "10000.00", message = "BPM 超出范围")
            @Digits(integer = 5, fraction = 2, message = "BPM 最多两位小数") BigDecimal bpm,
            @Size(max = 500, message = "槽位备注不能超过 500 个字符") String customNote) {
        MappoolService.SlotCommand toCommand() {
            return new MappoolService.SlotCommand(category, orderIndex, beatmapId, beatmapsetId, artist, title,
                    version, mapper, starRating, mode, totalLength, bpm, customNote);
        }
    }
}
