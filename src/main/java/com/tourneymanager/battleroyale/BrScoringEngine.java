package com.tourneymanager.battleroyale;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.*;

/**
 * Pure MP5 Battle Royale scoring, mod-multiplier, Z-score, standing, lottery weight, and self-pick rule validator.
 */
public final class BrScoringEngine {
    private static final MathContext MC = new MathContext(16, RoundingMode.HALF_UP);
    private static final Set<String> OPTIONAL_MODS = Set.of("EZ", "HD", "HR");
    private static final Set<String> IGNORED_MODS = Set.of("NF", "V2", "SCOREV2");

    private BrScoringEngine() {
    }

    public record RawScoreInput(long entrantId, long rawScore, String playedMods, boolean disconnected, String proofNote) {
    }

    public record ScoredEntry(long entrantId, long rawScore, String playedMods, boolean bonusApplied, boolean ezApplied,
                              long adjustedScore, int rankPosition, BigDecimal pointsAwarded, BigDecimal zScore,
                              boolean disconnected, String proofNote) {
    }

    public record StandingRow(long entrantId, int rank, BrPlayerStatus status, int survivedRounds,
                              Integer eliminatedInRound, BigDecimal totalPoints, BigDecimal totalZScore,
                              int gamesPlayed, boolean lotteryEligible, BigDecimal lotteryWeightPercent,
                              Integer manualTiebreakOrder) {
    }

    /** Normalizes a mod string into canonical sorted optional mods (e.g. "NFHDHRDT" with fixed "DT" -> "HDHR"). */
    public static String normalizeOptionalMods(String rawMods, String fixedMod) {
        if (rawMods == null || rawMods.isBlank()) {
            return "NM";
        }
        String cleaned = rawMods.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        if ("NM".equals(cleaned) || "NONE".equals(cleaned)) {
            return "NM";
        }
        String fixed = fixedMod == null ? "NM" : fixedMod.trim().toUpperCase(Locale.ROOT);
        Set<String> tokens = new TreeSet<>();
        for (int i = 0; i + 1 < cleaned.length(); i += 2) {
            String tok = cleaned.substring(i, i + 2);
            if (IGNORED_MODS.contains(tok) || "NM".equals(tok) || tok.equals(fixed)) {
                continue;
            }
            if (OPTIONAL_MODS.contains(tok)) {
                tokens.add(tok);
            } else {
                // Unknown/non-bonus mod present -> include so it won't falsely match bonusMod
                tokens.add(tok);
            }
        }
        if (tokens.isEmpty()) {
            return "NM";
        }
        return String.join("", tokens);
    }

    public static List<ScoredEntry> scoreGame(BrConfig config, BrRoomMap map, int aliveCount, List<RawScoreInput> inputs) {
        if (aliveCount < 1 || inputs.size() != aliveCount
                || inputs.stream().map(RawScoreInput::entrantId).distinct().count() != aliveCount) {
            throw new IllegalArgumentException("Expected one score per surviving entrant");
        }
        int n = aliveCount;
        BrScoringFormula formula = config.getScoringFormula() == null ? BrScoringFormula.MP5_2026 : config.getScoringFormula();
        BigDecimal bonusMult = config.getBonusMultiplier() == null ? new BigDecimal("1.50") : config.getBonusMultiplier();
        BigDecimal ezMult = config.getEzMultiplier() == null ? new BigDecimal("1.50") : config.getEzMultiplier();
        String fixedMod = map.getFixedMod() == null ? "NM" : map.getFixedMod();
        String bonusMod = normalizeOptionalMods(map.getBonusMod(), fixedMod);
        boolean hasForcedMod = map.getForcedMod() != null && !map.getForcedMod().isBlank();

        record Temp(RawScoreInput input, boolean bonusApplied, boolean ezApplied, long adjusted) {
        }

        List<Temp> temps = new ArrayList<>(inputs.size());
        for (RawScoreInput in : inputs) {
            long raw = Math.max(0L, in.rawScore());
            String normPlayed = normalizeOptionalMods(in.playedMods(), fixedMod);
            boolean bonusApplied = !hasForcedMod && !"NM".equals(bonusMod) && normPlayed.equals(bonusMod);
            boolean ezApplied = normPlayed.contains("EZ") && isOnlyAllowedEz(normPlayed);
            BigDecimal adj = BigDecimal.valueOf(raw);
            if (bonusApplied) {
                adj = adj.multiply(bonusMult, MC);
            }
            if (ezApplied) {
                adj = adj.multiply(ezMult, MC);
            }
            long adjusted = adj.setScale(0, RoundingMode.HALF_UP).longValue();
            temps.add(new Temp(in, bonusApplied, ezApplied, adjusted));
        }

        // Compute population mean and stddev of adjusted scores for Z-score
        BigDecimal sum = BigDecimal.ZERO;
        for (Temp t : temps) {
            sum = sum.add(BigDecimal.valueOf(t.adjusted()));
        }
        BigDecimal mean = sum.divide(BigDecimal.valueOf(temps.size()), MC);
        BigDecimal varSum = BigDecimal.ZERO;
        for (Temp t : temps) {
            BigDecimal d = BigDecimal.valueOf(t.adjusted()).subtract(mean, MC);
            varSum = varSum.add(d.multiply(d, MC), MC);
        }
        BigDecimal variance = varSum.divide(BigDecimal.valueOf(temps.size()), MC);
        double stdDev = Math.sqrt(variance.doubleValue());

        // Sort descending by adjusted score to assign ranks and tie-averaged points
        temps.sort(Comparator.comparingLong(Temp::adjusted).reversed()
                .thenComparingLong(t -> t.input().entrantId()));

        List<ScoredEntry> out = new ArrayList<>(temps.size());
        int idx = 0;
        while (idx < temps.size()) {
            int end = idx;
            long scoreVal = temps.get(idx).adjusted();
            while (end < temps.size() && temps.get(end).adjusted() == scoreVal) {
                end++;
            }
            int rankPos = idx + 1; // 1-indexed competition rank (e.g., 1,1,1,4)
            BigDecimal ptsSum = BigDecimal.ZERO;
            for (int r = idx + 1; r <= end; r++) {
                ptsSum = ptsSum.add(rawPoints(formula, n, r), MC);
            }
            BigDecimal avgPts = ptsSum.divide(BigDecimal.valueOf(end - idx), 6, RoundingMode.HALF_UP);
            for (int k = idx; k < end; k++) {
                Temp t = temps.get(k);
                BigDecimal z;
                if (stdDev == 0.0) {
                    z = BigDecimal.ZERO.setScale(6, RoundingMode.HALF_UP);
                } else {
                    z = BigDecimal.valueOf((t.adjusted() - mean.doubleValue()) / stdDev)
                            .setScale(6, RoundingMode.HALF_UP);
                }
                String playedModsDisplay = t.input().playedMods() == null ? "" : t.input().playedMods().trim().toUpperCase(Locale.ROOT);
                out.add(new ScoredEntry(
                        t.input().entrantId(),
                        Math.max(0L, t.input().rawScore()),
                        playedModsDisplay,
                        t.bonusApplied(),
                        t.ezApplied(),
                        t.adjusted(),
                        rankPos,
                        avgPts,
                        z,
                        t.input().disconnected(),
                        t.input().proofNote() == null ? "" : t.input().proofNote().trim()
                ));
            }
            idx = end;
        }
        return out;
    }

    private static boolean isOnlyAllowedEz(String normPlayed) {
        // MP5 rule: EZ or EZHD (and EZHR if combined) gets the EZ 1.5x offset; ignore if unrelated mods exist.
        return normPlayed.contains("EZ");
    }

    static BigDecimal rawPoints(BrScoringFormula formula, int n, int r) {
        if (n <= 1) {
            return new BigDecimal("100");
        }
        if (formula == BrScoringFormula.MP5_2025) {
            return BigDecimal.valueOf(n - r + 1)
                    .multiply(BigDecimal.valueOf(100), MC)
                    .divide(BigDecimal.valueOf(n), MC);
        }
        // MP5_2026: (n - r) / (n - 1) * 100
        return BigDecimal.valueOf(n - r)
                .multiply(BigDecimal.valueOf(100), MC)
                .divide(BigDecimal.valueOf(n - 1), MC);
    }

    public static List<StandingRow> computeStandings(BrConfig config, BrRoom room,
                                                     List<BrRoomPlayer> players,
                                                     List<BrRoomGame> games,
                                                     Map<Long, List<BrGameScore>> scoresByGame) {
        Map<Long, BigDecimal> ptsByEntrant = new HashMap<>();
        Map<Long, BigDecimal> zByEntrant = new HashMap<>();
        Map<Long, Integer> playedByEntrant = new HashMap<>();
        for (BrRoomGame g : games) {
            if (g.getStatus() != BrGameStatus.COMPLETED) {
                continue;
            }
            for (BrGameScore s : scoresByGame.getOrDefault(g.getId(), List.of())) {
                ptsByEntrant.merge(s.getEntrantId(),
                        s.getPointsAwarded() == null ? BigDecimal.ZERO : s.getPointsAwarded(), BigDecimal::add);
                zByEntrant.merge(s.getEntrantId(),
                        s.getZScore() == null ? BigDecimal.ZERO : s.getZScore(), BigDecimal::add);
                playedByEntrant.merge(s.getEntrantId(), 1, Integer::sum);
            }
        }

        boolean completed = room.getStatus() == BrRoomStatus.COMPLETED;
        int lotteryMinRound = config.getLotteryMinRound() == null ? 3 : config.getLotteryMinRound();

        List<BrRoomPlayer> sorted = new ArrayList<>(players);
        Comparator<BrRoomPlayer> cmp = (a, b) -> {
            if (completed) {
                int s = Integer.compare(safeInt(b.getSurvivedRounds()), safeInt(a.getSurvivedRounds()));
                if (s != 0) return s;
            } else {
                int ga = statusGroup(a.getStatus());
                int gb = statusGroup(b.getStatus());
                if (ga != gb) return Integer.compare(ga, gb);
                if (a.getStatus() == BrPlayerStatus.ELIMINATED && b.getStatus() == BrPlayerStatus.ELIMINATED) {
                    int er = Integer.compare(safeInt(b.getEliminatedInRound()), safeInt(a.getEliminatedInRound()));
                    if (er != 0) return er;
                }
            }
            BigDecimal pa = ptsByEntrant.getOrDefault(a.getEntrantId(), BigDecimal.ZERO);
            BigDecimal pb = ptsByEntrant.getOrDefault(b.getEntrantId(), BigDecimal.ZERO);
            int p = pb.compareTo(pa);
            if (p != 0) return p;
            BigDecimal za = zByEntrant.getOrDefault(a.getEntrantId(), BigDecimal.ZERO);
            BigDecimal zb = zByEntrant.getOrDefault(b.getEntrantId(), BigDecimal.ZERO);
            int z = zb.compareTo(za);
            if (z != 0) return z;
            int ma = a.getManualTiebreakOrder() == null ? Integer.MAX_VALUE : a.getManualTiebreakOrder();
            int mb = b.getManualTiebreakOrder() == null ? Integer.MAX_VALUE : b.getManualTiebreakOrder();
            if (ma != mb) return Integer.compare(ma, mb);
            return Long.compare(a.getEntrantId(), b.getEntrantId());
        };
        sorted.sort(cmp);

        // Supporter lottery weight pool: players who survived into round >= lotteryMinRound (or reached it while alive)
        BigDecimal lotteryTotalPts = BigDecimal.ZERO;
        Map<Long, Boolean> eligibleMap = new HashMap<>();
        for (BrRoomPlayer p : sorted) {
            boolean eligible = p.getStatus() != BrPlayerStatus.NO_SHOW
                    && Math.max(safeInt(p.getSurvivedRounds()), safeInt(p.getEliminatedInRound())) >= lotteryMinRound;
            eligibleMap.put(p.getEntrantId(), eligible);
            if (eligible) {
                lotteryTotalPts = lotteryTotalPts.add(ptsByEntrant.getOrDefault(p.getEntrantId(), BigDecimal.ZERO));
            }
        }

        List<StandingRow> out = new ArrayList<>(sorted.size());
        for (int i = 0; i < sorted.size(); i++) {
            BrRoomPlayer p = sorted.get(i);
            BigDecimal totalPts = ptsByEntrant.getOrDefault(p.getEntrantId(), BigDecimal.ZERO).setScale(4, RoundingMode.HALF_UP);
            BigDecimal totalZ = zByEntrant.getOrDefault(p.getEntrantId(), BigDecimal.ZERO).setScale(4, RoundingMode.HALF_UP);
            boolean eligible = Boolean.TRUE.equals(eligibleMap.get(p.getEntrantId()));
            BigDecimal weight = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
            if (eligible && lotteryTotalPts.signum() > 0) {
                weight = ptsByEntrant.getOrDefault(p.getEntrantId(), BigDecimal.ZERO)
                        .multiply(BigDecimal.valueOf(100), MC)
                        .divide(lotteryTotalPts, 2, RoundingMode.HALF_UP);
            }
            out.add(new StandingRow(
                    p.getEntrantId(),
                    i + 1,
                    p.getStatus(),
                    safeInt(p.getSurvivedRounds()),
                    p.getEliminatedInRound(),
                    totalPts,
                    totalZ,
                    playedByEntrant.getOrDefault(p.getEntrantId(), 0),
                    eligible,
                    weight,
                    p.getManualTiebreakOrder()
            ));
        }
        return out;
    }

    /** Returns non-blocking MP5 self-pick rule warning codes. */
    public static List<String> validateSelfPick(BrConfig config, BrRoomMap pick, BigDecimal playerPp, Set<Long> hostBeatmapIds) {
        List<String> warnings = new ArrayList<>();
        if (hostBeatmapIds != null && hostBeatmapIds.contains(pick.getBeatmapId())) {
            warnings.add("DUPLICATE_HOST_MAP");
        }
        BigDecimal maxSr = config.getMaxStarRating() == null ? new BigDecimal("6.50") : config.getMaxStarRating();
        if (pick.getStarRating() != null) {
            if (pick.getStarRating().compareTo(maxSr) > 0) {
                warnings.add("STAR_EXCEEDS_MAX");
            } else if (playerPp != null) {
                double pp = playerPp.doubleValue();
                double sr = pick.getStarRating().doubleValue();
                double tierCap = pp < 4200 ? 5.75 : (pp < 4800 ? 6.00 : (pp < 5400 ? 6.25 : maxSr.doubleValue()));
                if (sr > tierCap) {
                    warnings.add("STAR_EXCEEDS_PP_TIER");
                }
            }
        }
        if (pick.getTotalLength() != null && config.getMaxLengthSeconds() != null
                && pick.getTotalLength() > config.getMaxLengthSeconds()) {
            warnings.add("LENGTH_EXCEEDS_MAX");
        }
        if (pick.getAr() != null) {
            boolean exemptLowStar = pick.getStarRating() != null && pick.getStarRating().compareTo(new BigDecimal("4.00")) <= 0;
            if (config.getMaxAr() != null && pick.getAr().compareTo(config.getMaxAr()) > 0) {
                warnings.add("AR_OUT_OF_RANGE");
            } else if (!exemptLowStar && config.getMinAr() != null && pick.getAr().compareTo(config.getMinAr()) < 0) {
                warnings.add("AR_OUT_OF_RANGE");
            }
        }
        if (pick.getCs() != null && config.getMaxCs() != null && pick.getCs().compareTo(config.getMaxCs()) > 0) {
            warnings.add("CS_EXCEEDS_MAX");
        }
        return warnings;
    }

    private static int statusGroup(BrPlayerStatus s) {
        if (s == BrPlayerStatus.WINNER || s == BrPlayerStatus.ALIVE) return 0;
        if (s == BrPlayerStatus.ELIMINATED) return 1;
        return 2;
    }

    private static int safeInt(Integer v) {
        return v == null ? 0 : v;
    }
}
