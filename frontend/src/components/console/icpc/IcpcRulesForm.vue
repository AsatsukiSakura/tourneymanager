<script setup lang="ts">
import type { IcpcConfigView } from '@/api/types'
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { icpc as icpcApi } from '@/api'
import { toastError } from '@/components/console/consoleContext'
import { formatNumber, parseShanghai } from '@/utils/format'
import { addMinutesLocal, subtractMinutesLocal } from './icpcStaffHelpers'
import SectionHeading from '@/components/SectionHeading.vue'
import ConsoleNotice from '@/components/console/ConsoleNotice.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import IcpcRuleChips from '@/components/icpc/IcpcRuleChips.vue'

const props = defineProps<{
  tournamentId: string
  config: IcpcConfigView
  teamMaxSize: number
  canManage: boolean
}>()

const emit = defineEmits<{
  saved: []
  refresh: []
}>()

const { t: tr } = useI18n()

const saving = ref(false)
const dirty = ref(false)

interface RulesDraft {
  contestStartAt: string | null
  contestEndAt: string | null
  durationMinutes: number
  solversRequired: number
  passScoreThreshold: number
  penaltyScoreThreshold: number
  wrongAttemptPenaltyMinutes: number
  maxSimultaneousPlayers: number
  freezeMinutesBeforeEnd: number
  problemsPublished: boolean
  notes: string
}

const form = reactive<RulesDraft>({
  contestStartAt: null,
  contestEndAt: null,
  durationMinutes: 180,
  solversRequired: 2,
  passScoreThreshold: 500000,
  penaltyScoreThreshold: 400000,
  wrongAttemptPenaltyMinutes: 15,
  maxSimultaneousPlayers: 1,
  freezeMinutesBeforeEnd: 60,
  problemsPublished: false,
  notes: '',
})

function syncFromServer(cfg: IcpcConfigView) {
  form.contestStartAt = cfg.contestStartAt || null
  form.contestEndAt = cfg.contestEndAt || null
  form.durationMinutes = cfg.durationMinutes
  form.solversRequired = cfg.solversRequired
  form.passScoreThreshold = cfg.passScoreThreshold
  form.penaltyScoreThreshold = cfg.penaltyScoreThreshold
  form.wrongAttemptPenaltyMinutes = cfg.wrongAttemptPenaltyMinutes
  form.maxSimultaneousPlayers = cfg.maxSimultaneousPlayers
  form.freezeMinutesBeforeEnd = cfg.freezeMinutesBeforeEnd
  form.problemsPublished = cfg.problemsPublished
  form.notes = cfg.notes || ''
  dirty.value = false
}

// Always reset when switching tournament.
watch(
  () => props.tournamentId,
  () => syncFromServer(props.config),
  { immediate: true },
)

// Polling updates only apply when user has no unsaved edits.
watch(
  () => props.config,
  (cfg) => {
    if (!dirty.value) syncFromServer(cfg)
  },
)

function markDirty() {
  dirty.value = true
}

const maxSolversAllowed = computed(() => Math.max(1, props.teamMaxSize || 3))
const status = computed(() => props.config.status)
const coreLocked = computed(() => !props.canManage || status.value !== 'SETUP')
const freezeLocked = computed(
  () => !props.canManage || status.value === 'COMPLETED' || props.config.scoreboardFrozen,
)
const publishLocked = computed(() => !props.canManage || status.value !== 'SETUP')
const notesLocked = computed(() => !props.canManage)

const lockNotice = computed<{ tone: string; text: string } | null>(() => {
  if (!props.canManage) {
    return { tone: 'info', text: tr('console.icpc.readOnly') }
  }
  if (status.value === 'LIVE' && !props.config.scoreboardFrozen) {
    return { tone: 'lock', text: tr('console.icpc.lockLive') }
  }
  if (status.value === 'LIVE' && props.config.scoreboardFrozen) {
    return { tone: 'lock', text: tr('console.icpc.lockFrozen') }
  }
  if (status.value === 'COMPLETED') {
    return { tone: 'lock', text: tr('console.icpc.lockCompleted') }
  }
  return null
})

// Client-side validation mirroring backend rules.
const errors = computed(() => {
  const errs: Record<string, string> = {}
  let windowMinutes = form.durationMinutes
  if (form.contestStartAt && form.contestEndAt) {
    const s = parseShanghai(form.contestStartAt)
    const e = parseShanghai(form.contestEndAt)
    if (s && e) windowMinutes = (e.getTime() - s.getTime()) / 60000
    if (windowMinutes <= 0) errs.contestEndAt = tr('console.icpc.errEndBeforeStart')
    else if (windowMinutes < 10 || windowMinutes > 1440) errs.contestEndAt = tr('errors.codes.INVALID_CONFIG')
  }
  if (form.solversRequired > maxSolversAllowed.value) {
    errs.solversRequired = tr('console.icpc.errSolversMax', { max: maxSolversAllowed.value })
  }
  if (form.penaltyScoreThreshold > form.passScoreThreshold) {
    errs.penaltyScoreThreshold = tr('console.icpc.errPenaltyGtPass')
  }
  if (form.freezeMinutesBeforeEnd > windowMinutes) {
    errs.freezeMinutesBeforeEnd = tr('console.icpc.errFreezeGtDuration')
  }
  return errs
})

const hasErrors = computed(() => Object.keys(errors.value).length > 0)

const previewFreezeStart = computed(() => {
  if (form.freezeMinutesBeforeEnd <= 0) return null
  const effectiveEnd =
    form.contestEndAt ||
    (form.contestStartAt ? addMinutesLocal(form.contestStartAt, form.durationMinutes) : null)
  if (!effectiveEnd) return null
  return subtractMinutesLocal(effectiveEnd, form.freezeMinutesBeforeEnd)
})

function revertDraft() {
  syncFromServer(props.config)
}

async function save() {
  if (saving.value || !props.canManage || !dirty.value || hasErrors.value) return
  saving.value = true
  try {
    const payload =
      status.value === 'SETUP'
        ? {
            contestStartAt: form.contestStartAt || null,
            contestEndAt: form.contestEndAt || null,
            durationMinutes: form.durationMinutes,
            solversRequired: form.solversRequired,
            passScoreThreshold: form.passScoreThreshold,
            penaltyScoreThreshold: form.penaltyScoreThreshold,
            wrongAttemptPenaltyMinutes: form.wrongAttemptPenaltyMinutes,
            maxSimultaneousPlayers: form.maxSimultaneousPlayers,
            freezeMinutesBeforeEnd: form.freezeMinutesBeforeEnd,
            problemsPublished: form.problemsPublished,
            notes: form.notes.trim(),
          }
        : {
            freezeMinutesBeforeEnd: freezeLocked.value ? undefined : form.freezeMinutesBeforeEnd,
            notes: form.notes.trim(),
          }
    const updated = await icpcApi.updateConfig(props.tournamentId, payload)
    syncFromServer(updated)
    ElMessage.success(tr('console.icpc.configSaved'))
    emit('saved')
  } catch (e) {
    const err = toastError(e)
    if (err.code === 'ICPC_CONFIG_LOCKED' || err.code === 'ICPC_FREEZE_LOCKED') {
      dirty.value = false
      emit('refresh')
    }
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <section class="rf">
    <SectionHeading
      index="02"
      :eyebrow="tr('console.icpc.s02Eyebrow')"
      :title="tr('console.icpc.s02Title')"
      :description="tr('console.icpc.s02Desc')"
      :level="3"
    >
      <template #actions>
        <TmButton
          variant="ghost"
          size="sm"
          :disabled="!dirty || saving"
          @click="revertDraft"
        >
          {{ tr('common.reset') }}
        </TmButton>
        <TmButton
          variant="primary"
          size="sm"
          :loading="saving"
          :disabled="!dirty || !canManage || hasErrors"
          @click="save"
        >
          {{ tr('common.save') }}
        </TmButton>
      </template>
    </SectionHeading>

    <div class="panel panel--pad rf__body">
      <ConsoleNotice v-if="lockNotice" :tone="lockNotice.tone">
        {{ lockNotice.text }}
      </ConsoleNotice>

      <div class="rf__grid">
        <div class="rf__field">
          <label class="tm-eyebrow rf__label">
            <span>{{ tr('console.icpc.cfgStartAt') }} (UTC+8)</span>
            <TmIcon v-if="coreLocked" name="lock" :size="12" class="rf__lock" />
          </label>
          <el-date-picker
            v-model="form.contestStartAt"
            type="datetime"
            value-format="YYYY-MM-DDTHH:mm:ss"
            format="YYYY-MM-DD HH:mm"
            clearable
            :disabled="coreLocked || saving"
            class="rf__full"
            @change="markDirty"
          />
        </div>

        <div class="rf__field">
          <label class="tm-eyebrow rf__label">
            <span>{{ tr('console.icpc.cfgEndAt') }} (UTC+8)</span>
            <TmIcon v-if="coreLocked" name="lock" :size="12" class="rf__lock" />
          </label>
          <el-date-picker
            v-model="form.contestEndAt"
            type="datetime"
            value-format="YYYY-MM-DDTHH:mm:ss"
            format="YYYY-MM-DD HH:mm"
            clearable
            :disabled="coreLocked || saving"
            :placeholder="tr('console.icpc.endAuto')"
            class="rf__full"
            @change="markDirty"
          />
          <span v-if="errors.contestEndAt" class="tm-xs rf__err">{{ errors.contestEndAt }}</span>
        </div>

        <div class="rf__field">
          <label class="tm-eyebrow rf__label">
            <span>{{ tr('console.icpc.cfgDuration') }}</span>
            <TmIcon v-if="coreLocked" name="lock" :size="12" class="rf__lock" />
          </label>
          <el-input-number
            v-model="form.durationMinutes"
            :min="10"
            :max="1440"
            :step="10"
            :disabled="coreLocked || saving"
            class="rf__full"
            @change="markDirty"
          />
        </div>

        <div class="rf__field">
          <label class="tm-eyebrow rf__label">
            <span>{{ tr('console.icpc.cfgSolvers') }}</span>
            <TmIcon v-if="coreLocked" name="lock" :size="12" class="rf__lock" />
          </label>
          <el-input-number
            v-model="form.solversRequired"
            :min="1"
            :max="maxSolversAllowed"
            :disabled="coreLocked || saving"
            class="rf__full"
            @change="markDirty"
          />
          <span v-if="errors.solversRequired" class="tm-xs rf__err">
            {{ errors.solversRequired }}
          </span>
        </div>

        <div class="rf__field">
          <label class="tm-eyebrow rf__label">
            <span>{{ tr('console.icpc.cfgPassScore') }}</span>
            <TmIcon v-if="coreLocked" name="lock" :size="12" class="rf__lock" />
          </label>
          <el-input-number
            v-model="form.passScoreThreshold"
            :min="1"
            :max="10000000"
            :step="10000"
            :controls="false"
            :disabled="coreLocked || saving"
            class="rf__full"
            @change="markDirty"
          />
          <span class="tm-xs tm-num tm-muted">{{ formatNumber(form.passScoreThreshold) }}</span>
        </div>

        <div class="rf__field">
          <label class="tm-eyebrow rf__label">
            <span>{{ tr('console.icpc.cfgPenaltyScore') }}</span>
            <TmIcon v-if="coreLocked" name="lock" :size="12" class="rf__lock" />
          </label>
          <el-input-number
            v-model="form.penaltyScoreThreshold"
            :min="0"
            :max="10000000"
            :step="10000"
            :controls="false"
            :disabled="coreLocked || saving"
            class="rf__full"
            @change="markDirty"
          />
          <span v-if="errors.penaltyScoreThreshold" class="tm-xs rf__err">
            {{ errors.penaltyScoreThreshold }}
          </span>
          <span v-else class="tm-xs tm-num tm-muted">
            {{ formatNumber(form.penaltyScoreThreshold) }}
          </span>
        </div>

        <div class="rf__field">
          <label class="tm-eyebrow rf__label">
            <span>{{ tr('console.icpc.cfgPenaltyMin') }}</span>
            <TmIcon v-if="coreLocked" name="lock" :size="12" class="rf__lock" />
          </label>
          <el-input-number
            v-model="form.wrongAttemptPenaltyMinutes"
            :min="0"
            :max="180"
            :disabled="coreLocked || saving"
            class="rf__full"
            @change="markDirty"
          />
        </div>

        <div class="rf__field">
          <label class="tm-eyebrow rf__label">
            <span>{{ tr('console.icpc.cfgMaxSimul') }}</span>
            <TmIcon v-if="coreLocked" name="lock" :size="12" class="rf__lock" />
          </label>
          <el-input-number
            v-model="form.maxSimultaneousPlayers"
            :min="1"
            :max="16"
            :disabled="coreLocked || saving"
            class="rf__full"
            @change="markDirty"
          />
        </div>

        <div class="rf__field">
          <label class="tm-eyebrow rf__label">
            <span>{{ tr('console.icpc.cfgFreezeMin') }}</span>
            <TmIcon v-if="freezeLocked" name="lock" :size="12" class="rf__lock" />
          </label>
          <el-input-number
            v-model="form.freezeMinutesBeforeEnd"
            :min="0"
            :max="1440"
            :step="5"
            :disabled="freezeLocked || saving"
            class="rf__full"
            @change="markDirty"
          />
          <span v-if="errors.freezeMinutesBeforeEnd" class="tm-xs rf__err">
            {{ errors.freezeMinutesBeforeEnd }}
          </span>
        </div>

        <div class="rf__field rf__switch-field">
          <label class="tm-eyebrow rf__label">
            <span>{{ tr('console.icpc.cfgPublished') }}</span>
            <TmIcon v-if="publishLocked" name="lock" :size="12" class="rf__lock" />
          </label>
          <el-switch
            v-model="form.problemsPublished"
            :disabled="publishLocked || saving"
            @change="markDirty"
          />
        </div>
      </div>

      <div class="rf__field">
        <label class="tm-eyebrow rf__label">
          <span>{{ tr('console.icpc.fieldNotes') }}</span>
          <TmIcon v-if="notesLocked" name="lock" :size="12" class="rf__lock" />
        </label>
        <el-input
          v-model="form.notes"
          type="textarea"
          :rows="3"
          :maxlength="500"
          show-word-limit
          :disabled="notesLocked || saving"
          @input="markDirty"
        />
      </div>

      <!-- Live rule chips preview -->
      <div class="rf__preview">
        <IcpcRuleChips
          :pass="form.passScoreThreshold"
          :penalty="form.penaltyScoreThreshold"
          :penalty-minutes="form.wrongAttemptPenaltyMinutes"
          :solvers="form.solversRequired"
          :max-per-room="form.maxSimultaneousPlayers"
        />
        <span v-if="previewFreezeStart" class="tm-xs tm-num rf__freeze-note">
          {{ tr('console.icpc.freezeStartsAt', { time: previewFreezeStart }) }}
        </span>
      </div>
    </div>
  </section>
</template>

<style scoped>
.rf {
  display: flex;
  flex-direction: column;
}

.rf__body {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.rf__grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: 12px 16px;
}

.rf__field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.rf__switch-field {
  justify-content: space-between;
}

.rf__label {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.rf__lock {
  color: var(--text-muted);
}

.rf__full {
  width: 100%;
}

.rf__err {
  color: var(--danger-text);
}

.rf__preview {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding-top: 10px;
  border-top: 1px solid var(--border);
}

.rf__freeze-note {
  color: var(--text-secondary);
}

.rf :deep(.el-input.is-disabled .el-input__wrapper),
.rf :deep(.el-textarea.is-disabled .el-textarea__inner) {
  background-color: var(--surface-2);
  box-shadow: 0 0 0 1px var(--border) inset;
}

.rf :deep(.el-input.is-disabled .el-input__inner),
.rf :deep(.el-textarea.is-disabled .el-textarea__inner) {
  color: var(--text-secondary);
  -webkit-text-fill-color: var(--text-secondary);
}

.rf :deep(.el-input-number.is-disabled .el-input-number__decrease),
.rf :deep(.el-input-number.is-disabled .el-input-number__increase) {
  background-color: var(--surface-2);
  color: var(--text-muted);
}
</style>
