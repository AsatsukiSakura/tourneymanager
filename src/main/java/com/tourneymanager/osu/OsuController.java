package com.tourneymanager.osu;

import cn.dev33.satoken.annotation.SaCheckLogin;
import com.tourneymanager.osu.OsuModels.BeatmapInfo;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/osu")
@RequiredArgsConstructor
public class OsuController {
    private final OsuApiClient osuApiClient;

    @SaCheckLogin
    @GetMapping("/beatmaps/{beatmapId}")
    public BeatmapInfo beatmap(@PathVariable @Positive(message = "谱面 ID 必须为正整数")
                               @Max(value = 2147483647, message = "谱面 ID 超出范围") long beatmapId) {
        try {
            return osuApiClient.getBeatmap(beatmapId);
        } catch (OsuApiException ex) {
            throw ex.toApiException();
        }
    }
}
