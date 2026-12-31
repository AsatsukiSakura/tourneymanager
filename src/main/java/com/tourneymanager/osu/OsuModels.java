package com.tourneymanager.osu;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class OsuModels {
    private OsuModels() {
    }

    public record BeatmapInfo(
            long id, long beatmapsetId, String artist, String title, String version, String mapper,
            BigDecimal starRating, String mode, Integer totalLength, BigDecimal bpm, String coverUrl,
            String status) {
        public BeatmapInfo(
                long id, long beatmapsetId, String artist, String title, String version, String mapper,
                BigDecimal starRating, String mode, Integer totalLength, BigDecimal bpm, String coverUrl) {
            this(id, beatmapsetId, artist, title, version, mapper, starRating, mode, totalLength, bpm, coverUrl, "");
        }
    }

    public record MatchInfo(long id, List<GameInfo> games) {
    }

    public record GameInfo(long id, long beatmapId, String beatmapTitle, String mods, List<ScoreInfo> scores,
                           Instant startTime, Instant endTime) {
        public GameInfo(long id, long beatmapId, String beatmapTitle, String mods, List<ScoreInfo> scores) {
            this(id, beatmapId, beatmapTitle, mods, scores, null, null);
        }
    }

    public record ScoreInfo(long userId, long score, Double accuracy, Integer maxCombo, boolean pass, String mods) {
    }
}
