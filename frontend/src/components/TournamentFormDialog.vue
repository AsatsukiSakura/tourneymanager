<script setup lang="ts">
import type { PropType } from 'vue'
import type { FormInstance } from 'element-plus'
import type { TournamentDetail } from '@/api/types'
import type { TournamentInput } from '@/api/inputs'
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { tournaments as tournamentsApi, errorMessage, toApiError } from '@/api'
import {
  BRACKET_TYPES,
  DRAFT_MODES,
  DRAFT_TIMINGS,
  FORMATS,
  PRELIM_FORMATS,
  RULESET_LABELS,
  SEEDING_METHODS,
  bracketTypeLabel,
  draftModeLabel,
  draftTimingLabel,
  formatLabel,
  prelimFormatLabel,
  seedingMethodLabel,
} from '@/utils/labels'
import { useIsMobile } from '@/composables/useMediaQuery'

/**
 * Create / edit tournament dialog. Sends only fields known to the backend (strict Jackson).
 * v-model controls visibility. Emits `saved` with the server response.
 */
const props = defineProps({
  modelValue: { type: Boolean, default: false },
  mode: { type: String, default: 'create' },
  tournament: { type: Object as PropType<TournamentDetail | null>, default: null },
})
const emit = defineEmits<{ 'update:modelValue': [open: boolean]; saved: [tournament: TournamentDetail] }>()

const { t: tr } = useI18n()
const isMobile = useIsMobile()
const formRef = ref<FormInstance | null>(null)
const saving = ref(false)
const serverError = ref('')
const fieldErrors = ref<Record<string, string>>({})

type TournamentForm = Omit<Required<TournamentInput>, 'minBws' | 'maxBws'> & {
  minBws: number | '' | null
  maxBws: number | '' | null
}

function blank(): TournamentForm {
  return {
    name: '',
    ruleset: 'OSU',
    format: 'SOLO_1V1',
    draftTiming: 'BEFORE_QUALIFIERS',
    draftMode: 'CAPTAIN',
    coachEnabled: false,
    startDate: '',
    description: '',
    registrationOpensAt: '',
    registrationClosesAt: '',
    minRank: null,
    maxRank: null,
    minBws: null,
    maxBws: null,
    teamMinSize: 2,
    teamMaxSize: 4,
    seedingMethod: 'Z_SCORE',
    prelimFormat: 'NONE',
    bracketType: 'SINGLE_ELIMINATION',
    grandFinalResetEnabled: true,
  }
}

const form = reactive(blank())
const isEdit = computed(() => props.mode === 'edit')
const isDraft = computed(() => !isEdit.value || props.tournament?.status === 'DRAFT')
const isDraftFormat = computed(() => form.format === 'TEAM_DRAFT')
const isBattleRoyale = computed(() => form.format === 'BATTLE_ROYALE')
const isIcpc = computed(() => form.format === 'ICPC')
const isTeam = computed(() => form.format === 'TEAM_PREMADE' || form.format === 'TEAM_DRAFT' || form.format === 'ICPC')
const teamSizeMinBound = computed(() => (isIcpc.value ? 1 : 2))
const teamSizePreview = computed(() => {
  const min = intOrNull(form.teamMinSize)
  const max = intOrNull(form.teamMaxSize)
  if (min == null && max == null) return ''
  return min === max ? `TS${min}` : `TS${min ?? teamSizeMinBound.value}–TS${max ?? min ?? 16}`
})
const icpcSolversWarning = computed(() => isIcpc.value && (intOrNull(form.teamMaxSize) ?? 3) < 2)

watch(
  () => form.format,
  (fmt, prev) => {
    if (!props.modelValue || isEdit.value || !prev || fmt === prev) return
    if (fmt === 'ICPC' && form.teamMinSize === 2 && form.teamMaxSize === 4) {
      form.teamMinSize = 3
      form.teamMaxSize = 3
    } else if (prev === 'ICPC' && form.teamMinSize === 3 && form.teamMaxSize === 3) {
      form.teamMinSize = 2
      form.teamMaxSize = 4
    }
  },
)

watch(
  () => props.modelValue,
  (open) => {
    if (!open) return
    serverError.value = ''
    fieldErrors.value = {}
    Object.assign(form, blank())
    if (isEdit.value && props.tournament) {
      const t = props.tournament
      function copyField<K extends keyof TournamentForm>(key: K) {
        const value: TournamentForm[K] | undefined = t[key]
        if (value != null) form[key] = value
      }
      for (const key of Object.keys(form) as (keyof TournamentForm)[]) copyField(key)
      if (t.minBws != null) form.minBws = Number(t.minBws)
      if (t.maxBws != null) form.maxBws = Number(t.maxBws)
    }
  },
  { immediate: true },
)

const rules = computed(() => ({
  name: [
    { required: true, message: tr('tournament.form.nameRequired'), trigger: 'blur' },
    { max: 120, message: tr('tournament.form.nameMax'), trigger: 'blur' },
  ],
  ruleset: [{ required: true, message: tr('tournament.form.rulesetRequired'), trigger: 'change' }],
  description: [{ max: 2000, message: tr('tournament.form.descriptionMax'), trigger: 'blur' }],
}))

function nullable(v: string | null | undefined) {
  return v === '' || v === undefined ? null : v
}

function intOrNull(v: string | number | null | undefined) {
  if (v === '' || v === null || v === undefined) return null
  const n = Number(v)
  return Number.isFinite(n) ? Math.trunc(n) : null
}

function payload(): TournamentInput {
  return {
    name: form.name.trim(),
    ruleset: form.ruleset,
    format: form.format,
    draftTiming: isDraftFormat.value ? form.draftTiming : null,
    draftMode: isDraftFormat.value ? form.draftMode : null,
    coachEnabled: form.format === 'TEAM_PREMADE'
      ? Boolean(form.coachEnabled)
      : (isDraftFormat.value && form.draftMode === 'COACH'),
    startDate: nullable(form.startDate),
    description: nullable(form.description?.trim()),
    registrationOpensAt: nullable(form.registrationOpensAt),
    registrationClosesAt: nullable(form.registrationClosesAt),
    minRank: intOrNull(form.minRank),
    maxRank: intOrNull(form.maxRank),
    minBws: form.minBws === null || form.minBws === undefined || form.minBws === '' ? null : Number(form.minBws),
    maxBws: form.maxBws === null || form.maxBws === undefined || form.maxBws === '' ? null : Number(form.maxBws),
    teamMinSize: isTeam.value ? intOrNull(form.teamMinSize) : null,
    teamMaxSize: isTeam.value ? intOrNull(form.teamMaxSize) : null,
    seedingMethod: form.seedingMethod,
    prelimFormat: isBattleRoyale.value || isIcpc.value ? 'NONE' : form.prelimFormat,
    bracketType: form.bracketType,
    grandFinalResetEnabled: isBattleRoyale.value || isIcpc.value || form.bracketType === 'SINGLE_ELIMINATION' ? true : Boolean(form.grandFinalResetEnabled),
  }
}

function close() {
  emit('update:modelValue', false)
}

async function submit() {
  serverError.value = ''
  fieldErrors.value = {}
  let valid = false
  try {
    valid = (await formRef.value?.validate()) ?? false
  } catch {
    valid = false
  }
  if (!valid) return
  const body = payload()
  for (const key of ['minRank', 'maxRank'] as const) {
    const value = body[key]
    if (value != null && (!Number.isInteger(value) || value < 1 || value > 2147483647)) {
      fieldErrors.value = { [key]: tr('tournament.registration.rankInvalid') }
      return
    }
  }
  for (const key of ['minBws', 'maxBws'] as const) {
    const value = body[key]
    if (value != null && !/^\d{1,10}(?:\.\d{1,2})?$/.test(String(value))) {
      fieldErrors.value = { [key]: tr('audit.bws') }
      return
    }
  }
  if (body.minRank && body.maxRank && body.minRank > body.maxRank) {
    fieldErrors.value = { maxRank: tr('tournament.form.rankRangeError') }
    return
  }
  if (isTeam.value && body.teamMinSize && body.teamMaxSize && body.teamMinSize > body.teamMaxSize) {
    fieldErrors.value = { teamMaxSize: tr('tournament.form.teamSizeError') }
    return
  }
  const tournament = props.tournament
  if (isEdit.value && !tournament) return
  saving.value = true
  try {
    const res = isEdit.value && tournament
      ? await tournamentsApi.update(tournament.id, body)
      : await tournamentsApi.create(body)
    ElMessage.success(isEdit.value ? tr('tournament.form.savedToast') : tr('tournament.form.createdToast'))
    emit('saved', res)
    close()
  } catch (error) {
    const err = toApiError(error)
    fieldErrors.value = err.fieldErrors || {}
    serverError.value = errorMessage(err)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="isEdit ? tr('tournament.form.editTitle') : tr('tournament.form.createTitle')"
    width="640px"
    :fullscreen="isMobile"
    :close-on-click-modal="false"
    append-to-body
    @update:model-value="emit('update:modelValue', $event)"
  >
    <el-form ref="formRef" :model="form" :rules="rules" label-position="top" class="tfd" @submit.prevent="submit">
      <p class="tfd__intro tm-sm tm-muted">
        {{ tr('tournament.form.intro') }}
      </p>

      <el-form-item :label="tr('tournament.form.name')" prop="name" :error="fieldErrors.name">
        <el-input v-model="form.name" maxlength="120" show-word-limit :placeholder="tr('tournament.form.namePlaceholder')" />
      </el-form-item>

      <div class="tfd__grid">
        <el-form-item :label="tr('tournament.form.ruleset')" prop="ruleset" :error="fieldErrors.ruleset">
          <el-select v-model="form.ruleset" :disabled="!isDraft">
            <el-option v-for="(label, key) in RULESET_LABELS" :key="key" :label="label" :value="key" />
          </el-select>
        </el-form-item>
        <el-form-item :label="tr('tournament.form.format')" :error="fieldErrors.format">
          <el-select v-model="form.format" :disabled="!isDraft">
            <el-option v-for="f in FORMATS" :key="f" :label="formatLabel(f, tr)" :value="f" />
          </el-select>
          <p v-if="isIcpc" class="tm-xs tm-muted tfd__hint">
            {{ tr('tournament.form.icpcHint') }}
          </p>
        </el-form-item>
        <el-form-item v-if="isDraftFormat" :label="tr('tournament.form.draftTiming')" :error="fieldErrors.draftTiming">
          <el-select v-model="form.draftTiming" :disabled="!isDraft">
            <el-option v-for="key in DRAFT_TIMINGS" :key="key" :label="draftTimingLabel(key, tr)" :value="key" />
          </el-select>
          <p class="tm-xs tm-muted" style="margin-top: 4px">
            {{ form.draftTiming === 'AFTER_QUALIFIERS' ? tr('tournament.form.draftTimingAfterHint') : tr('tournament.form.draftTimingBeforeHint') }}
          </p>
        </el-form-item>
        <el-form-item v-if="isDraftFormat" :label="tr('tournament.form.draftMode')" :error="fieldErrors.draftMode">
          <el-select v-model="form.draftMode" :disabled="!isDraft">
            <el-option v-for="key in DRAFT_MODES" :key="key" :label="draftModeLabel(key, tr)" :value="key" />
          </el-select>
          <p class="tm-xs tm-muted" style="margin-top: 4px">
            {{ form.draftMode === 'COACH' ? tr('tournament.form.draftModeCoachHint') : tr('tournament.form.draftModeCaptainHint') }}
          </p>
        </el-form-item>
        <el-form-item v-if="form.format === 'TEAM_PREMADE'" :label="tr('tournament.form.coachEnabled')" :error="fieldErrors.coachEnabled">
          <div class="tfd__switch-field">
            <el-switch v-model="form.coachEnabled" :disabled="!isDraft" />
            <p class="tm-xs tm-muted">{{ tr('tournament.form.coachEnabledHint') }}</p>
          </div>
        </el-form-item>
        <el-form-item :label="tr('tournament.form.startDate')" :error="fieldErrors.startDate">
          <el-date-picker v-model="form.startDate" type="date" value-format="YYYY-MM-DD" :placeholder="tr('common.pickDate')" style="width: 100%" />
        </el-form-item>
        <el-form-item v-if="!isBattleRoyale && !isIcpc" :label="tr('tournament.form.seedingMethod')" :error="fieldErrors.seedingMethod">
          <el-select v-model="form.seedingMethod">
            <el-option v-for="key in SEEDING_METHODS" :key="key" :label="seedingMethodLabel(key, tr)" :value="key" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="!isBattleRoyale && !isIcpc" :label="tr('tournament.form.prelimFormat')" :error="fieldErrors.prelimFormat">
          <el-select v-model="form.prelimFormat" :disabled="!isDraft">
            <el-option v-for="key in PRELIM_FORMATS" :key="key" :label="prelimFormatLabel(key, tr)" :value="key" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="!isBattleRoyale && !isIcpc" :label="tr('tournament.form.bracketType')" :error="fieldErrors.bracketType">
          <el-select v-model="form.bracketType">
            <el-option v-for="key in BRACKET_TYPES" :key="key" :label="bracketTypeLabel(key, tr)" :value="key" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="!isBattleRoyale && !isIcpc && form.bracketType !== 'SINGLE_ELIMINATION'" :label="tr('tournament.form.grandFinalReset')">
          <div class="tfd__switch-field">
            <el-switch v-model="form.grandFinalResetEnabled" />
            <p class="tm-xs tm-muted">{{ tr('tournament.form.grandFinalResetHint') }}</p>
          </div>
        </el-form-item>
      </div>

      <el-form-item :label="tr('tournament.form.description')" prop="description" :error="fieldErrors.description">
        <el-input v-model="form.description" type="textarea" :rows="4" maxlength="2000" show-word-limit :placeholder="tr('tournament.form.descriptionPlaceholder')" />
      </el-form-item>

      <div class="tfd__group">
        <p class="tm-eyebrow">{{ tr('tournament.form.windowGroup') }}</p>
        <div class="tfd__grid">
          <el-form-item :label="tr('tournament.form.opensAt')" :error="fieldErrors.registrationOpensAt">
            <el-date-picker
              v-model="form.registrationOpensAt"
              type="datetime"
              value-format="YYYY-MM-DDTHH:mm:ss"
              format="YYYY-MM-DD HH:mm"
              :placeholder="tr('common.unlimited')"
              style="width: 100%"
            />
          </el-form-item>
          <el-form-item :label="tr('tournament.form.closesAt')" :error="fieldErrors.registrationClosesAt">
            <el-date-picker
              v-model="form.registrationClosesAt"
              type="datetime"
              value-format="YYYY-MM-DDTHH:mm:ss"
              format="YYYY-MM-DD HH:mm"
              :placeholder="tr('common.unlimited')"
              style="width: 100%"
            />
          </el-form-item>
        </div>
      </div>

      <div class="tfd__group">
        <p class="tm-eyebrow">{{ tr('tournament.form.eligibilityGroup') }}</p>
        <div class="tfd__grid tfd__grid--4">
          <el-form-item :label="tr('tournament.form.minRank')" :error="fieldErrors.minRank">
            <el-input-number v-model="form.minRank" :max="2147483647" :min="1" :step="1" step-strictly controls-position="right" placeholder="1" style="width: 100%" />
          </el-form-item>
          <el-form-item :label="tr('tournament.form.maxRank')" :error="fieldErrors.maxRank">
            <el-input-number v-model="form.maxRank" :max="2147483647" :min="1" :step="1" step-strictly controls-position="right" :placeholder="tr('common.unlimited')" style="width: 100%" />
          </el-form-item>
          <el-form-item :label="tr('tournament.form.minBws')" :error="fieldErrors.minBws">
            <el-input-number v-model="form.minBws" :max="9999999999.99" :min="0" :precision="2" controls-position="right" :placeholder="tr('common.unlimited')" style="width: 100%" />
          </el-form-item>
          <el-form-item :label="tr('tournament.form.maxBws')" :error="fieldErrors.maxBws">
            <el-input-number v-model="form.maxBws" :max="9999999999.99" :min="0" :precision="2" controls-position="right" :placeholder="tr('common.unlimited')" style="width: 100%" />
          </el-form-item>
        </div>
      </div>

      <div v-if="isTeam" class="tfd__group">
        <div class="tfd__group-head">
          <p class="tm-eyebrow">{{ isIcpc ? tr('tournament.form.teamSizeGroupIcpc') : tr('tournament.form.teamSizeGroup') }}</p>
          <span v-if="isIcpc && teamSizePreview" class="tm-xs tm-num tm-muted">{{ teamSizePreview }}</span>
        </div>
        <div class="tfd__grid">
          <el-form-item :label="tr('tournament.form.teamMinSize')" :error="fieldErrors.teamMinSize">
            <el-input-number v-model="form.teamMinSize" :min="teamSizeMinBound" :max="16" :step="1" step-strictly class="tfd__full" />
          </el-form-item>
          <el-form-item :label="tr('tournament.form.teamMaxSize')" :error="fieldErrors.teamMaxSize">
            <el-input-number v-model="form.teamMaxSize" :min="teamSizeMinBound" :max="16" :step="1" step-strictly class="tfd__full" />
          </el-form-item>
        </div>
        <p v-if="icpcSolversWarning" class="tm-xs tfd__warn">
          {{ tr('tournament.form.icpcSolversWarn') }}
        </p>
      </div>

      <el-alert v-if="serverError" type="error" :title="serverError" :closable="false" show-icon class="tfd__alert" />
    </el-form>

    <template #footer>
      <div class="tfd__footer">
        <el-button @click="close">{{ tr('common.cancel') }}</el-button>
        <el-button type="primary" :loading="saving" @click="submit">{{ isEdit ? tr('tournament.form.saveConfig') : tr('tournament.form.createTitle') }}</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.tfd__intro {
  margin-bottom: 16px;
}

.tfd__grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 16px;
}

.tfd__group {
  margin-top: 4px;
  padding-top: 14px;
  border-top: 1px solid var(--border);
}

.tfd__group > .tm-eyebrow,
.tfd__group-head {
  margin-bottom: 10px;
}

.tfd__group-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.tfd__full {
  width: 100%;
}

.tfd__hint {
  margin-top: 4px;
}

.tfd__warn {
  color: var(--warning-text);
  margin-top: -6px;
}

.tfd__alert {
  margin-top: 8px;
}

.tfd__footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}

.tfd__switch-field {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;
}

@media (max-width: 560px) {
  .tfd__grid {
    grid-template-columns: 1fr;
  }
}
</style>
