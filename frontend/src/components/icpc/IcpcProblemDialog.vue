<script setup lang="ts">
import type { IcpcProblemView } from '@/api/types'
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { useIsMobile } from '@/composables/useMediaQuery'
import { formatDecimal, formatDuration } from '@/utils/format'
import { OSU_BEATMAP_URL } from '@/utils/labels'
import { modBadgeLabel, modCategory, safeBalloonColor } from './icpcUi'
import SlotTicket from '@/components/SlotTicket.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'

const props = defineProps<{
  modelValue: boolean
  problem: IcpcProblemView | null
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
}>()

const { t: tr } = useI18n()
const isMobile = useIsMobile()

const osuHref = computed(() => (props.problem ? OSU_BEATMAP_URL(props.problem.beatmapId) : null))

function close() {
  emit('update:modelValue', false)
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :width="isMobile ? '92vw' : '560px'"
    append-to-body
    class="icpc-pd-dialog"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
  >
    <template #header>
      <div v-if="problem" class="icpc-pd__head">
        <span class="icpc-pd__code">{{ problem.code }}</span>
        <SlotTicket
          size="md"
          :category="modCategory(problem.modSpec)"
          :label="modBadgeLabel(problem.modSpec)"
        />
        <StatusStamp v-if="problem.mapStatus" kind="neutral" size="sm" :label="problem.mapStatus" />
      </div>
    </template>

    <div
      v-if="problem"
      class="icpc-pd__body"
      :style="{ '--balloon': safeBalloonColor(problem.balloonColor) }"
    >
      <!-- Beatmap identity -->
      <div class="icpc-pd__ident">
        <h3 class="icpc-pd__title break-anywhere">{{ problem.artist }} – {{ problem.title }}</h3>
        <p class="icpc-pd__sub">
          <span>[{{ problem.version }}]</span>
          <span v-if="problem.mapper"> · {{ problem.mapper }}</span>
        </p>
      </div>

      <!-- Beatmap stats -->
      <dl class="icpc-pd__stats">
        <div class="icpc-pd__stat">
          <dt class="tm-eyebrow">SR</dt>
          <dd class="tm-num icpc-pd__sr">
            <TmIcon name="star" :size="12" />
            <span>{{ problem.starRating != null ? formatDecimal(problem.starRating, 2) : '—' }}</span>
          </dd>
        </div>
        <div class="icpc-pd__stat">
          <dt class="tm-eyebrow">BPM</dt>
          <dd class="tm-num">{{ problem.bpm != null ? Math.round(problem.bpm) : '—' }}</dd>
        </div>
        <div class="icpc-pd__stat">
          <dt class="tm-eyebrow">{{ tr('icpc.length') }}</dt>
          <dd class="tm-num">{{ formatDuration(problem.totalLength) }}</dd>
        </div>
        <div class="icpc-pd__stat">
          <dt class="tm-eyebrow">ID</dt>
          <dd class="tm-num">{{ problem.beatmapId }}</dd>
        </div>
      </dl>

      <!-- Scoreboard stats -->
      <dl class="icpc-pd__stats">
        <div class="icpc-pd__stat">
          <dt class="tm-eyebrow">{{ tr('icpc.pStatSolved') }}</dt>
          <dd class="tm-num icpc-pd__ok">{{ problem.solvedCount }}</dd>
        </div>
        <div class="icpc-pd__stat">
          <dt class="tm-eyebrow">{{ tr('icpc.pStatTried') }}</dt>
          <dd class="tm-num">
            <span>{{ problem.attemptedTeams }}</span>
            <span v-if="problem.pendingFrozenCount > 0" class="icpc-pd__frozen"> ?{{ problem.pendingFrozenCount }}</span>
          </dd>
        </div>
        <div class="icpc-pd__stat">
          <dt class="tm-eyebrow">{{ tr('icpc.pStatWrong') }}</dt>
          <dd class="tm-num">{{ problem.wrongAttempts }}</dd>
        </div>
        <div class="icpc-pd__stat">
          <dt class="tm-eyebrow">{{ tr('icpc.pStatSafe') }}</dt>
          <dd class="tm-num">{{ problem.nearMissAttempts }}</dd>
        </div>
      </dl>

      <!-- First Blood Banner -->
      <div v-if="problem.firstBloodMinute !== null" class="ticket icpc-pd__fb">
        <TmIcon name="flag" :size="16" />
        <span class="tm-eyebrow icpc-pd__fb-lbl">{{ tr('icpc.firstBlood') }}</span>
        <strong class="icpc-pd__fb-team">{{ problem.firstBloodTeamName }}</strong>
        <span class="tm-num icpc-pd__fb-min">{{ problem.firstBloodMinute }}'</span>
      </div>
      <p v-else class="tm-xs tm-muted">{{ tr('icpc.noFirstBlood') }}</p>

      <!-- Optional problem notes -->
      <p v-if="problem.notes" class="icpc-pd__notes">{{ problem.notes }}</p>
    </div>

    <template #footer>
      <div class="icpc-pd__footer">
        <TmButton
          v-if="osuHref"
          variant="secondary"
          size="sm"
          icon-right="external"
          :href="osuHref"
          target="_blank"
        >
          {{ tr('icpc.openOsu') }}
        </TmButton>
        <TmButton variant="ghost" size="sm" @click="close">
          {{ tr('common.close') }}
        </TmButton>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.icpc-pd__head {
  display: flex;
  align-items: center;
  gap: 10px;
}

.icpc-pd__code {
  font-family: var(--font-sans);
  font-size: 2rem;
  font-weight: 800;
  line-height: 1;
  color: var(--text);
}

.icpc-pd__body {
  position: relative;
  padding-top: 14px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.icpc-pd__body::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 3px;
  background: var(--balloon, var(--accent));
}

.icpc-pd__ident {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.icpc-pd__title {
  font-size: 1.0625rem;
  font-weight: 700;
  color: var(--text);
}

.icpc-pd__sub {
  font-size: 0.875rem;
  color: var(--text-secondary);
}

.icpc-pd__stats {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 8px;
}

.icpc-pd__stat {
  padding: 10px;
  border: 1px solid var(--border);
  border-radius: var(--radius-control);
  background: var(--surface-2);
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.icpc-pd__stat dd {
  font-size: 0.9375rem;
  font-weight: 700;
  color: var(--text);
}

.icpc-pd__sr {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.icpc-pd__ok {
  color: var(--success-text);
}

.icpc-pd__frozen {
  color: var(--warning-text);
  font-size: 0.8125rem;
}

.icpc-pd__fb {
  padding: 10px 14px;
  background: var(--signal);
  color: var(--text-on-signal);
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.icpc-pd__fb-lbl {
  color: var(--text-on-signal);
}

.icpc-pd__fb-team {
  font-weight: 700;
}

.icpc-pd__fb-min {
  margin-left: auto;
  font-weight: 700;
}

.icpc-pd__notes {
  font-size: 0.875rem;
  color: var(--text-secondary);
  white-space: pre-wrap;
}

.icpc-pd__footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  width: 100%;
}

@media (max-width: 767px) {
  .icpc-pd__stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
