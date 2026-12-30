<script setup lang="ts">
import type { IcpcAttemptView, IcpcProblemView } from '@/api/types'
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { formatScore } from '@/utils/format'
import { ICPC_OUTCOME_KIND, icpcOutcomeLabel } from '@/utils/labels'
import { safeBalloonColor } from './icpcUi'
import StatusStamp from '@/components/StatusStamp.vue'
import TmIcon from '@/components/TmIcon.vue'
import EmptyState from '@/components/EmptyState.vue'

const props = withDefaults(
  defineProps<{
    attempts: IcpcAttemptView[]
    problems: IcpcProblemView[]
    query?: string
    newAttemptIds?: ReadonlySet<number>
  }>(),
  {
    query: '',
    newAttemptIds: undefined,
  },
)

const emit = defineEmits<{
  'select-cell': [entrantId: number, problemId: number]
}>()

const { t: tr } = useI18n()

const balloonByProblem = computed(() => {
  const map = new Map<number, string>()
  for (const p of props.problems) {
    map.set(p.id, safeBalloonColor(p.balloonColor))
  }
  return map
})

const filteredAttempts = computed(() => {
  const q = props.query.trim().toLowerCase()
  if (!q) return props.attempts
  return props.attempts.filter(
    (a) =>
      a.teamName.toLowerCase().includes(q) ||
      a.playerUsername.toLowerCase().includes(q) ||
      a.problemCode.toLowerCase().includes(q),
  )
})
</script>

<template>
  <div class="icpc-feed-wrap">
    <EmptyState
      v-if="!filteredAttempts.length"
      compact
      icon="list"
      :title="query.trim() ? tr('icpc.noTeamMatch') : tr('icpc.feedEmpty')"
    />

    <section v-else class="panel icpc-feed" :aria-label="tr('icpc.viewFeed')">
      <ol class="icpc-feed__list">
        <li
          v-for="a in filteredAttempts"
          :key="a.id"
          class="icpc-feed__item"
          :class="{
            'is-masked': a.masked,
            'is-void': a.status === 'VOID',
            'is-viol': a.status === 'VIOLATION_MULTI_PLAYER',
            'is-new': newAttemptIds?.has(a.id),
          }"
        >
          <button
            type="button"
            class="icpc-feed__row"
            @click="emit('select-cell', a.entrantId, a.problemId)"
          >
            <span class="icpc-feed__min tm-num">+{{ a.elapsedMinutes }}'</span>

            <span
              class="icpc-feed__pbadge"
              :style="{ '--balloon': balloonByProblem.get(a.problemId) || 'var(--accent)' }"
            >
              {{ a.problemCode }}
            </span>

            <span class="icpc-feed__who">
              <span class="icpc-feed__team">{{ a.teamName }}</span>
              <span class="tm-xs tm-muted icpc-feed__player">{{ a.playerUsername }}</span>
            </span>

            <span class="icpc-feed__verdict">
              <StatusStamp
                size="sm"
                :kind="ICPC_OUTCOME_KIND[a.outcome] || 'neutral'"
                :label="icpcOutcomeLabel(a.outcome, tr)"
              />
            </span>

            <span class="icpc-feed__score tm-num">
              <span v-if="a.masked" class="icpc-feed__masked-val">
                <TmIcon name="lock" :size="12" />?
              </span>
              <span v-else-if="a.score === null">—</span>
              <span v-else>{{ formatScore(a.score) }}</span>
            </span>
          </button>
        </li>
      </ol>
      <footer class="icpc-feed__foot tm-xs tm-muted">
        {{ tr('icpc.feedLimit') }}
      </footer>
    </section>
  </div>
</template>

<style scoped>
.icpc-feed-wrap {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.icpc-feed {
  overflow: hidden;
}

.icpc-feed__item {
  border-bottom: 1px solid var(--border);
}

.icpc-feed__item:last-child {
  border-bottom: 0;
}

.icpc-feed__item.is-masked {
  background: var(--surface-2);
}

.icpc-feed__item.is-viol {
  box-shadow: inset 3px 0 0 var(--danger);
}

.icpc-feed__item.is-new:not(.is-viol) {
  box-shadow: inset 3px 0 0 var(--signal-strong);
}

.icpc-feed__row {
  width: 100%;
  border: 0;
  background: transparent;
  text-align: left;
  display: grid;
  grid-template-columns: 56px 44px minmax(0, 1fr) auto 104px;
  gap: 12px;
  align-items: center;
  padding: 10px 16px;
  min-height: 52px;
  transition: background-color var(--dur-1) var(--ease-out);
}

.icpc-feed__row:hover {
  background: var(--surface-2);
}

.icpc-feed__row:focus-visible {
  outline: 2px solid var(--focus);
  outline-offset: -2px;
}

.icpc-feed__min {
  font-size: 0.8125rem;
  font-weight: 600;
  color: var(--text-secondary);
}

.icpc-feed__pbadge {
  width: 32px;
  height: 24px;
  display: inline-grid;
  place-items: center;
  background: var(--surface-2);
  border: 1px solid var(--border);
  border-radius: var(--radius-stamp);
  box-shadow: inset 0 3px 0 var(--balloon, var(--accent));
  font-family: var(--font-sans);
  font-size: 0.8125rem;
  font-weight: 800;
  line-height: 1;
  color: var(--text);
}

.icpc-feed__who {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.icpc-feed__team {
  font-size: 0.875rem;
  font-weight: 600;
  color: var(--text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.icpc-feed__player {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.icpc-feed__verdict {
  display: inline-flex;
  align-items: center;
}

.icpc-feed__score {
  text-align: right;
  font-size: 0.875rem;
  font-weight: 600;
  color: var(--text);
}

.icpc-feed__masked-val {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  color: var(--warning-text);
  font-weight: 700;
}

.icpc-feed__item.is-void .icpc-feed__team,
.icpc-feed__item.is-void .icpc-feed__player,
.icpc-feed__item.is-void .icpc-feed__score {
  color: var(--text-muted);
  text-decoration: line-through;
}

.icpc-feed__foot {
  padding: 10px 16px;
  border-top: 1px solid var(--border);
  background: var(--surface-2);
}

@media (max-width: 767px) {
  .icpc-feed__row {
    grid-template-columns: 48px 40px minmax(0, 1fr);
    grid-template-rows: auto auto;
    gap: 6px 10px;
    padding: 10px 12px;
  }

  .icpc-feed__min {
    grid-column: 1;
    grid-row: 1;
  }

  .icpc-feed__pbadge {
    grid-column: 2;
    grid-row: 1;
  }

  .icpc-feed__who {
    grid-column: 3;
    grid-row: 1;
  }

  .icpc-feed__verdict {
    grid-column: 3;
    grid-row: 2;
    justify-self: start;
  }

  .icpc-feed__score {
    grid-column: 3;
    grid-row: 2;
    justify-self: end;
  }
}
</style>
