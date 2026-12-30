<script setup lang="ts">
import type { IcpcAttemptView, IcpcProblemView } from '@/api/types'
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { ICPC_ATTEMPT_STATUS_KIND, OSU_MATCH_URL, icpcAttemptStatusLabel } from '@/utils/labels'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'

const props = defineProps<{
  attempts: readonly IcpcAttemptView[]
  problems: readonly IcpcProblemView[]
  maxSimultaneousPlayers: number
  canVoid: boolean
}>()

const emit = defineEmits<{
  void: [attempt: IcpcAttemptView]
  showAllViolations: []
}>()

const { t: tr } = useI18n()

const problemById = computed(() => {
  const map = new Map<number, IcpcProblemView>()
  for (const p of props.problems) map.set(p.id, p)
  return map
})

const allViolations = computed(() =>
  props.attempts.filter((a) => a.status === 'VIOLATION_MULTI_PLAYER'),
)
const topViolations = computed(() => allViolations.value.slice(0, 5))

const topFirstBloods = computed(() =>
  props.problems
    .filter((p) => p.firstBloodMinute != null && p.firstBloodTeamName)
    .slice()
    .sort((a, b) => (b.firstBloodMinute ?? 0) - (a.firstBloodMinute ?? 0))
    .slice(0, 5),
)

const hasAny = computed(() => topViolations.value.length > 0 || topFirstBloods.value.length > 0)
</script>

<template>
  <div class="ja">
    <template v-if="hasAny">
      <div v-if="topViolations.length" class="ja__group">
        <div class="ja__group-head">
          <span class="tm-eyebrow ja__viol-eyebrow">
            {{ tr('console.icpc.alertsViolations', { n: allViolations.length }) }}
          </span>
          <TmButton
            v-if="allViolations.length > 5"
            variant="link"
            size="sm"
            @click="emit('showAllViolations')"
          >
            {{ tr('console.icpc.alertsShowAll') }}
          </TmButton>
        </div>

        <div
          v-for="v in topViolations"
          :key="v.id"
          class="panel ja__row ja__row--viol"
        >
          <TmIcon name="alert" :size="16" class="ja__viol-icon" />
          <StatusStamp
            :kind="ICPC_ATTEMPT_STATUS_KIND[v.status] || 'danger'"
            :label="icpcAttemptStatusLabel(v.status, tr)"
            size="sm"
          />
          <strong class="ja__team break-anywhere">{{ v.teamName }}</strong>
          <span
            class="ja__prob"
            :style="{ '--balloon': problemById.get(v.problemId)?.balloonColor || 'var(--accent)' }"
          >
            {{ v.problemCode }}
          </span>
          <span class="tm-num tm-xs ja__viol-meta">
            {{ tr('console.icpc.alertsSimulPlayers', { n: v.simultaneousPlayerCount, max: maxSimultaneousPlayers }) }}
          </span>
          <span class="tm-num tm-xs tm-muted">+{{ v.elapsedMinutes }}'</span>
          <a
            v-if="v.mpMatchId"
            class="tm-num tm-xs ja__mp-link"
            :href="OSU_MATCH_URL(v.mpMatchId) || undefined"
            target="_blank"
            rel="noopener noreferrer"
          >
            #{{ v.mpGameId ?? v.mpMatchId }}
            <TmIcon name="external" :size="12" />
          </a>
          <span class="ja__spacer" />
          <TmButton
            v-if="canVoid"
            variant="ghost"
            size="sm"
            @click="emit('void', v)"
          >
            {{ tr('console.icpc.voidBtn') }}
          </TmButton>
        </div>
      </div>

      <div v-if="topFirstBloods.length" class="ja__group">
        <span class="tm-eyebrow">{{ tr('console.icpc.alertsFirstBloods') }}</span>
        <div
          v-for="p in topFirstBloods"
          :key="p.id"
          class="ja__row ja__row--fb"
        >
          <TmIcon name="flag" :size="14" class="ja__fb-icon" />
          <span
            class="ja__prob"
            :style="{ '--balloon': p.balloonColor || 'var(--accent)' }"
          >
            {{ p.code }}
          </span>
          <strong class="ja__team break-anywhere">{{ p.firstBloodTeamName }}</strong>
          <span class="ja__spacer" />
          <span class="tm-num tm-xs ja__fb-min">{{ p.firstBloodMinute }}'</span>
        </div>
      </div>
    </template>

    <p v-else class="tm-xs tm-muted ja__empty">{{ tr('console.icpc.noAlerts') }}</p>
  </div>
</template>

<style scoped>
.ja {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.ja__group {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.ja__group-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.ja__viol-eyebrow {
  color: var(--danger-text);
}

.ja__row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px 10px;
  border-radius: var(--radius-panel);
  color: var(--text);
  font-size: 0.875rem;
}

.ja__row--viol {
  padding: 10px 14px;
  background: var(--danger-bg);
  border: 1px solid var(--danger-border);
  box-shadow: inset 3px 0 0 var(--danger);
}

.ja__row--fb {
  padding: 8px 14px;
  background: var(--signal-soft);
  border: 1px solid var(--border);
  box-shadow: inset 3px 0 0 var(--signal-strong);
}

.ja__viol-icon {
  color: var(--danger-text);
}

.ja__viol-meta {
  color: var(--danger-text);
  font-weight: 600;
}

.ja__fb-icon {
  color: var(--signal-text);
}

.ja__fb-min {
  color: var(--signal-text);
  font-weight: 700;
}

.ja__team {
  font-weight: 600;
  color: var(--text);
}

.ja__prob {
  display: inline-grid;
  place-items: center;
  min-width: 32px;
  height: 24px;
  padding: 0 6px;
  border: 1px solid var(--border);
  border-radius: var(--radius-stamp);
  background: var(--surface-2);
  box-shadow: inset 0 3px 0 var(--balloon);
  font-weight: 800;
  font-size: 0.8125rem;
  color: var(--text);
}

.ja__mp-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--accent-text);
}

.ja__spacer {
  flex: 1 1 auto;
}

.ja__empty {
  margin: 0;
}
</style>
