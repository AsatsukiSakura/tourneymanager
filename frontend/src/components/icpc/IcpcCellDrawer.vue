<script setup lang="ts">
import type { IcpcAttemptView, IcpcCellResult, IcpcProblemView, IcpcTeamStanding } from '@/api/types'
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { icpc as icpcApi } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { useIsMobile } from '@/composables/useMediaQuery'
import { formatScore } from '@/utils/format'
import {
  ICPC_CELL_STATUS_KIND,
  ICPC_OUTCOME_KIND,
  OSU_MATCH_URL,
  icpcCellStatusLabel,
  icpcOutcomeLabel,
} from '@/utils/labels'
import { safeBalloonColor } from './icpcUi'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'

const props = defineProps<{
  modelValue: boolean
  tournamentId: string
  team: IcpcTeamStanding | null
  problem: IcpcProblemView | null
  cell: IcpcCellResult | null
  solversRequired: number
  wrongAttemptPenaltyMinutes: number
  maxSimultaneousPlayers: number
  refreshToken: number
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  'open-problem': [problemId: number]
}>()

const { t: tr } = useI18n()
const isMobile = useIsMobile()

const attemptsReq = useAsync(
  (tid: string, entrantId: number, problemId: number, signal: AbortSignal) =>
    icpcApi.attempts(tid, { entrantId, problemId }, { signal }),
)

const cachedList = ref<IcpcAttemptView[]>([])
const lastKey = ref('')

const targetKey = computed(() =>
  props.tournamentId && props.team && props.problem
    ? `${props.tournamentId}:${props.team.entrantId}:${props.problem.id}`
    : '',
)

async function loadAttempts(silent = false) {
  if (!props.modelValue || !props.tournamentId || !props.team || !props.problem) return
  const key = targetKey.value
  if (!silent && key !== lastKey.value) {
    cachedList.value = []
    lastKey.value = key
  }
  const res = await attemptsReq.run(props.tournamentId, props.team.entrantId, props.problem.id)
  if (res.ok) {
    // Chronological ascending by elapsedMinutes -> attemptedAt -> id
    cachedList.value = [...res.data].sort((a, b) => {
      if (a.elapsedMinutes !== b.elapsedMinutes) return a.elapsedMinutes - b.elapsedMinutes
      if (a.attemptedAt !== b.attemptedAt) return a.attemptedAt.localeCompare(b.attemptedAt)
      return a.id - b.id
    })
    lastKey.value = key
  }
}

watch(
  [() => props.modelValue, targetKey],
  ([open]) => {
    if (open) void loadAttempts(false)
  },
  { immediate: true },
)

// Silently refresh attempts when the parent board polls while the drawer is open.
watch(
  () => props.refreshToken,
  () => {
    if (props.modelValue) void loadAttempts(true)
  },
)

const hasMasked = computed(
  () => cachedList.value.some((a) => a.masked) || (props.cell?.pendingFrozenCount ?? 0) > 0,
)

const cellStampKind = computed(() =>
  props.cell ? ICPC_CELL_STATUS_KIND[props.cell.cellStatus] || 'neutral' : 'neutral',
)

const penaltyTriesText = computed(() => {
  const w = props.cell?.wrongAttempts ?? 0
  if (w <= 0) return '0'
  const mins = w * props.wrongAttemptPenaltyMinutes
  return `-${w} (+${mins}m)`
})

function close() {
  emit('update:modelValue', false)
}

function openProblem() {
  if (!props.problem) return
  emit('open-problem', props.problem.id)
}

function showSubRow(a: IcpcAttemptView): boolean {
  if (a.masked) return false
  return a.status === 'VIOLATION_MULTI_PLAYER' || !!a.notes
}
</script>

<template>
  <el-drawer
    :model-value="modelValue"
    direction="rtl"
    :size="isMobile ? '100%' : '480px'"
    append-to-body
    :destroy-on-close="false"
    class="icpc-drawer"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
  >
    <template #header>
      <div
        v-if="problem && team && cell"
        class="icpc-dr__head"
        :style="{ '--balloon': safeBalloonColor(problem.balloonColor) }"
      >
        <div class="icpc-dr__head-main">
          <div class="icpc-dr__prob-row">
            <span class="icpc-dr__code">{{ problem.code }}</span>
            <span class="icpc-dr__prob-title" :title="`${problem.title} [${problem.version}]`">
              {{ problem.title }} · [{{ problem.version }}]
            </span>
          </div>
          <p class="icpc-dr__team">
            <span v-if="team.tag" class="tm-num tm-muted">[{{ team.tag }}]</span>
            <span>{{ team.displayName }}</span>
          </p>
        </div>
        <div class="icpc-dr__head-right">
          <StatusStamp :kind="cellStampKind" :label="icpcCellStatusLabel(cell.cellStatus, tr)" />
          <TmButton
            variant="ghost"
            size="sm"
            icon-left="refresh"
            :loading="attemptsReq.loading.value"
            :aria-label="tr('common.refresh')"
            @click="loadAttempts(true)"
          />
        </div>
      </div>
    </template>

    <div v-if="problem && team && cell" class="icpc-dr__body">
      <!-- Summary 4 (or 5) figures -->
      <dl class="icpc-dr__figs" :class="{ 'has-pending': cell.pendingFrozenCount > 0 }">
        <div class="icpc-dr__fig">
          <dt class="tm-eyebrow">{{ tr('icpc.dPasses') }}</dt>
          <dd class="tm-num">{{ cell.passCount }}/{{ solversRequired }}</dd>
        </div>
        <div class="icpc-dr__fig">
          <dt class="tm-eyebrow">{{ tr('icpc.dPenaltyTries') }}</dt>
          <dd class="tm-num">{{ penaltyTriesText }}</dd>
        </div>
        <div class="icpc-dr__fig">
          <dt class="tm-eyebrow">{{ tr('icpc.dSolveMinute') }}</dt>
          <dd class="tm-num">{{ cell.solveMinute !== null ? `${cell.solveMinute}'` : '—' }}</dd>
        </div>
        <div class="icpc-dr__fig">
          <dt class="tm-eyebrow">{{ tr('icpc.dPenaltyTotal') }}</dt>
          <dd class="tm-num">{{ cell.solved ? cell.penaltyMinutes : '—' }}</dd>
        </div>
        <div v-if="cell.pendingFrozenCount > 0" class="icpc-dr__fig icpc-dr__fig--warn">
          <dt class="tm-eyebrow">{{ tr('icpc.dPending') }}</dt>
          <dd class="tm-num">? {{ cell.pendingFrozenCount }}</dd>
        </div>
      </dl>

      <!-- Distinct teammate passes -->
      <section v-if="cell.passes.length" class="icpc-dr__section">
        <h4 class="tm-eyebrow">{{ tr('icpc.dPassesTitle') }}</h4>
        <ul class="icpc-dr__passes">
          <li v-for="ps in cell.passes" :key="ps.playerOsuUserId" class="icpc-dr__pass-row">
            <span class="icpc-dr__pass-name">{{ ps.playerUsername }}</span>
            <span class="tm-num icpc-dr__pass-score">{{ formatScore(ps.score) }}</span>
            <span class="tm-num tm-xs tm-muted">+{{ ps.elapsedMinutes }}'</span>
          </li>
        </ul>
      </section>

      <!-- Compact frozen notice -->
      <div v-if="hasMasked" class="icpc-dr__frozen" role="status">
        <TmIcon name="lock" :size="14" />
        <span class="tm-xs">{{ tr('icpc.dFrozenNotice') }}</span>
      </div>

      <!-- Attempts table -->
      <section class="icpc-dr__section">
        <h4 class="tm-eyebrow">{{ tr('icpc.dAttemptsTitle') }}</h4>

        <LoadingSkeleton v-if="attemptsReq.loading.value && !cachedList.length" variant="lines" :count="5" />
        <ErrorState
          v-else-if="attemptsReq.error.value && !cachedList.length"
          compact
          :error="attemptsReq.error.value"
          @retry="loadAttempts(false)"
        />
        <EmptyState
          v-else-if="!cachedList.length"
          compact
          icon="list"
          :title="tr('icpc.dNoAttempts')"
        />
        <div v-else class="panel data-table-wrap">
          <table class="tm-table icpc-dr__table">
            <thead>
              <tr>
                <th>{{ tr('icpc.dColMin') }}</th>
                <th>{{ tr('icpc.dColPlayer') }}</th>
                <th class="align-right">{{ tr('icpc.dColScore') }}</th>
                <th>{{ tr('icpc.dColMods') }}</th>
                <th>{{ tr('icpc.dColOutcome') }}</th>
                <th>{{ tr('icpc.dColMp') }}</th>
              </tr>
            </thead>
            <tbody>
              <template v-for="a in cachedList" :key="a.id">
                <tr
                  class="icpc-dr__row"
                  :class="{
                    'is-void': a.status === 'VOID',
                    'is-viol': a.status === 'VIOLATION_MULTI_PLAYER',
                    'is-oow': a.status === 'OUT_OF_WINDOW',
                    'is-masked': a.masked,
                  }"
                >
                  <td class="tm-num tm-xs">+{{ a.elapsedMinutes }}'</td>
                  <td class="icpc-dr__player">{{ a.playerUsername }}</td>
                  <td class="align-right tm-num icpc-dr__score">
                    <span v-if="a.masked" class="icpc-dr__masked-val">
                      <TmIcon name="lock" :size="12" />?
                    </span>
                    <span v-else-if="a.score === null">—</span>
                    <span v-else>{{ formatScore(a.score) }}</span>
                  </td>
                  <td class="tm-num tm-xs">
                    {{ a.masked ? '—' : a.playedMods || 'NM' }}
                  </td>
                  <td>
                    <StatusStamp
                      size="sm"
                      :kind="ICPC_OUTCOME_KIND[a.outcome] || 'neutral'"
                      :label="icpcOutcomeLabel(a.outcome, tr)"
                    />
                  </td>
                  <td class="tm-num tm-xs">
                    <a
                      v-if="a.mpMatchId && a.mpGameId && OSU_MATCH_URL(a.mpMatchId)"
                      :href="OSU_MATCH_URL(a.mpMatchId)!"
                      target="_blank"
                      rel="noopener noreferrer"
                      class="icpc-dr__mp-link"
                    >
                      #{{ a.mpGameId }}
                      <TmIcon name="external" :size="12" />
                    </a>
                    <span v-else-if="a.source === 'MANUAL'" class="tm-muted">{{ tr('icpc.sourceManual') }}</span>
                    <span v-else class="tm-muted">—</span>
                  </td>
                </tr>

                <tr v-if="showSubRow(a)" class="icpc-dr__note-row">
                  <td colspan="6">
                    <div
                      class="icpc-dr__note tm-xs"
                      :class="{
                        'is-viol': a.status === 'VIOLATION_MULTI_PLAYER',
                        'is-void': a.status === 'VOID',
                      }"
                    >
                      <TmIcon v-if="a.status === 'VIOLATION_MULTI_PLAYER'" name="alert" :size="12" />
                      <span v-if="a.status === 'VIOLATION_MULTI_PLAYER'">
                        {{ tr('icpc.dSimul', { n: a.simultaneousPlayerCount, max: maxSimultaneousPlayers }) }}
                      </span>
                      <span v-if="a.notes">{{ a.notes }}</span>
                    </div>
                  </td>
                </tr>
              </template>
            </tbody>
          </table>
        </div>
      </section>
    </div>

    <template #footer>
      <div class="icpc-dr__footer">
        <TmButton v-if="problem" variant="ghost" size="sm" icon-left="music" @click="openProblem">
          {{ tr('icpc.openProblem') }}
        </TmButton>
        <TmButton variant="secondary" size="sm" @click="close">
          {{ tr('common.close') }}
        </TmButton>
      </div>
    </template>
  </el-drawer>
</template>

<style scoped>
.icpc-dr__head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  padding-left: 12px;
  box-shadow: inset 3px 0 0 var(--balloon, var(--accent));
  width: 100%;
  min-width: 0;
}

.icpc-dr__head-main {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.icpc-dr__prob-row {
  display: flex;
  align-items: baseline;
  gap: 8px;
  min-width: 0;
}

.icpc-dr__code {
  font-family: var(--font-sans);
  font-size: 1.375rem;
  font-weight: 800;
  line-height: 1;
  color: var(--text);
  flex: none;
}

.icpc-dr__prob-title {
  font-size: 0.875rem;
  color: var(--text-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.icpc-dr__team {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 1.0625rem;
  font-weight: 700;
  color: var(--text);
}

.icpc-dr__head-right {
  display: flex;
  align-items: center;
  gap: 6px;
  flex: none;
}

.icpc-dr__body {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.icpc-dr__figs {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 8px;
}

.icpc-dr__fig {
  padding: 10px 10px;
  border: 1px solid var(--border);
  border-radius: var(--radius-control);
  background: var(--surface-2);
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.icpc-dr__fig dd {
  font-size: 1.0625rem;
  font-weight: 700;
  color: var(--text);
  line-height: 1.1;
}

.icpc-dr__fig--warn {
  grid-column: 1 / -1;
  background: var(--warning-bg);
  border-color: var(--warning-border);
}

.icpc-dr__fig--warn dd {
  color: var(--warning-text);
}

.icpc-dr__section {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.icpc-dr__passes {
  border: 1px solid var(--border);
  border-radius: var(--radius-panel);
  background: var(--surface);
  overflow: hidden;
}

.icpc-dr__pass-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto auto;
  gap: 12px;
  align-items: center;
  padding: 9px 12px;
  border-bottom: 1px solid var(--border);
}

.icpc-dr__pass-row:last-child {
  border-bottom: 0;
}

.icpc-dr__pass-name {
  font-weight: 500;
  color: var(--text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.icpc-dr__pass-score {
  font-weight: 600;
  color: var(--success-text);
}

.icpc-dr__frozen {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  border: 1px solid var(--warning-border);
  border-radius: var(--radius-control);
  background: var(--warning-bg);
  color: var(--warning-text);
}

.icpc-dr__table th,
.icpc-dr__table td {
  padding: 8px 8px;
}

.icpc-dr__row.is-masked td {
  background: var(--surface-2);
}

.icpc-dr__row.is-void td {
  color: var(--text-muted);
}

.icpc-dr__row.is-void .icpc-dr__player,
.icpc-dr__row.is-void .icpc-dr__score {
  text-decoration: line-through;
}

.icpc-dr__row.is-oow td {
  color: var(--text-muted);
}

.icpc-dr__row.is-viol td:first-child {
  box-shadow: inset 3px 0 0 var(--danger);
}

.icpc-dr__masked-val {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  color: var(--warning-text);
  font-weight: 700;
}

.icpc-dr__mp-link {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  white-space: nowrap;
}

.icpc-dr__note-row td {
  padding: 6px 10px;
  background: var(--surface-2);
}

.icpc-dr__note {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  color: var(--text-secondary);
}

.icpc-dr__note.is-viol {
  color: var(--danger-text);
}

.icpc-dr__note.is-void {
  color: var(--text-muted);
}

.icpc-dr__footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  width: 100%;
}

@media (max-width: 767px) {
  .icpc-dr__figs {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
