package com.tourneymanager.prelim;

import com.tourneymanager.mappool.StageType;

import java.util.*;

/**
 * Pure circle-method single round-robin group stage planner with MP5 dual-mappool assignment.
 */
public final class GroupStagePlanner {
    private GroupStagePlanner() {
    }

    public record Assignment(String groupCode, int slotNumber, long entrantId) {
    }

    public record PlannedGroupMatch(String groupCode, int roundNumber, int matchNumber, StageType stageType,
                                    long entrant1Id, long entrant2Id) {
    }

    public static String groupCode(int index) {
        return String.valueOf((char) ('A' + index));
    }

    public static List<Assignment> assign(List<Long> orderedEntrantIds, int groupCount, GroupAssignMode mode, Random rng) {
        if (groupCount < 2 || groupCount > 8) {
            throw new IllegalArgumentException("groupCount must be between 2 and 8");
        }
        List<Long> list = new ArrayList<>(orderedEntrantIds);
        if (list.size() < groupCount * 2) {
            throw new IllegalArgumentException("Each group requires at least 2 entrants");
        }
        if (mode == GroupAssignMode.RANDOM) {
            Collections.shuffle(list, rng == null ? new Random() : rng);
        }
        List<List<Long>> buckets = new ArrayList<>(groupCount);
        for (int i = 0; i < groupCount; i++) {
            buckets.add(new ArrayList<>());
        }
        for (int i = 0; i < list.size(); i++) {
            int row = i / groupCount;
            int col = i % groupCount;
            int target = (mode == GroupAssignMode.SNAKE_SEED && row % 2 == 1) ? (groupCount - 1 - col) : col;
            buckets.get(target).add(list.get(i));
        }
        List<Assignment> out = new ArrayList<>();
        for (int g = 0; g < groupCount; g++) {
            String code = groupCode(g);
            List<Long> members = buckets.get(g);
            for (int s = 0; s < members.size(); s++) {
                out.add(new Assignment(code, s + 1, members.get(s)));
            }
        }
        return out;
    }

    public static List<PlannedGroupMatch> planRoundRobin(List<GroupEntry> entries, DualMappoolMode poolMode) {
        Map<String, List<GroupEntry>> byGroup = new TreeMap<>();
        for (GroupEntry entry : entries) {
            byGroup.computeIfAbsent(entry.getGroupCode(), k -> new ArrayList<>()).add(entry);
        }
        DualMappoolMode effectivePoolMode = poolMode == null ? DualMappoolMode.SLOT_PARITY : poolMode;
        List<PlannedGroupMatch> result = new ArrayList<>();
        // Unique match_number per round across all groups (matches uq_bmatch_round_match).
        Map<Integer, Integer> nextMatchNumberByRound = new HashMap<>();
        for (Map.Entry<String, List<GroupEntry>> ge : byGroup.entrySet()) {
            String code = ge.getKey();
            List<GroupEntry> group = ge.getValue().stream()
                    .sorted(Comparator.comparingInt(GroupEntry::getSlotNumber))
                    .toList();
            int m = group.size();
            if (m < 2) {
                continue;
            }
            Map<Long, Integer> slotByEntrant = new HashMap<>();
            for (GroupEntry e : group) {
                slotByEntrant.put(e.getEntrantId(), e.getSlotNumber());
            }

            List<Long> ring = new ArrayList<>();
            for (GroupEntry e : group) {
                ring.add(e.getEntrantId());
            }
            if (m % 2 == 1) {
                ring.add(null); // bye slot for circle method
            }
            int ringSize = ring.size();
            int totalRounds = ringSize - 1;
            for (int r = 1; r <= totalRounds; r++) {
                for (int i = 0; i < ringSize / 2; i++) {
                    Long a = ring.get(i);
                    Long b = ring.get(ringSize - 1 - i);
                    if (a == null || b == null) {
                        continue;
                    }
                    // Keep deterministic lower slot as entrant1
                    int s1 = slotByEntrant.get(a);
                    int s2 = slotByEntrant.get(b);
                    long e1 = s1 <= s2 ? a : b;
                    long e2 = s1 <= s2 ? b : a;
                    int lo = Math.min(s1, s2);
                    int hi = Math.max(s1, s2);
                    StageType stageType = resolveStageType(effectivePoolMode, m, lo, hi, r, totalRounds);
                    int matchNo = nextMatchNumberByRound.merge(r, 1, Integer::sum);
                    result.add(new PlannedGroupMatch(code, r, matchNo, stageType, e1, e2));
                }
                // Rotate all elements except index 0
                Long last = ring.remove(ringSize - 1);
                ring.add(1, last);
            }
        }
        return result;
    }

    static StageType resolveStageType(DualMappoolMode mode, int groupSize, int slot1, int slot2,
                                      int roundNumber, int totalRounds) {
        return switch (mode) {
            case NONE -> StageType.GROUP_1;
            case ROUND_SPLIT -> roundNumber <= (totalRounds + 1) / 2 ? StageType.GROUP_1 : StageType.GROUP_2;
            case SLOT_PARITY -> {
                if (groupSize <= 3) {
                    yield StageType.GROUP_1;
                }
                int diff = Math.abs(slot1 - slot2);
                int cycleDist = Math.min(diff, groupSize - diff);
                yield cycleDist == 1 ? StageType.GROUP_1 : StageType.GROUP_2;
            }
        };
    }
}
