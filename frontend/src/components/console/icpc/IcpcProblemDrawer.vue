<script setup lang="ts">
import type { BeatmapInfo, IcpcProblemView, IcpcStatus } from '@/api/types'
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { icpc as icpcApi, isAbortError, osu as osuApi } from '@/api'
import { useIsMobile } from '@/composables/useMediaQuery'
import { toastError } from '@/components/console/consoleContext'
import { formatDecimal, formatDuration } from '@/utils/format'
import {
  BALLOON_PALETTE,
  MAP_STATUS_OPTIONS,
  MOD_SPEC_OPTIONS,
  defaultBalloonForOrder,
  nextProblemCode,
  nextSortOrder,
  parseBeatmapId,
} from './icpcStaffHelpers'
import ConsoleNotice from '@/components/console/ConsoleNotice.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'

const props = defineProps<{
  modelValue: boolean
  tournamentId: string
  status: IcpcStatus
  problem: IcpcProblemView | null
  existingProblems: readonly IcpcProblemView[]
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  saved: []
}>()

const { t: tr } = useI18n()
const isMobile = useIsMobile()

const isEdit = computed(() => props.problem != null)
const isLocked = computed(
  () => isEdit.value && (props.status !== 'SETUP' || (props.problem?.attemptedTeams ?? 0) > 0),
)

const beatmapInput = ref('')
const lookupLoading = ref(false)
const lookupError = ref('')
const lookupResult = ref<BeatmapInfo | null>(null)
const submitting = ref(false)
let lookupAbort: AbortController | null = null

const form = reactive({
  code: '',
  sortOrder: 1,
  balloonColor: BALLOON_PALETTE[0],
  beatmapId: null as number | null,
  beatmapsetId: null as number | null,
  artist: '',
  title: '',
  version: '',
  mapper: '',
  starRating: null as number | null,
  totalLength: null as number | null,
  bpm: null as number | null,
  modSpec: 'NM',
  mapStatus: '',
  notes: '',
})

const predefineColors = [...BALLOON_PALETTE]

function abortLookup() {
  if (lookupAbort) {
    lookupAbort.abort()
    lookupAbort = null
  }
}

function resetForm() {
  abortLookup()
  lookupLoading.value = false
  lookupError.value = ''
  lookupResult.value = null

  if (props.problem) {
    const p = props.problem
    beatmapInput.value = String(p.beatmapId)
    form.code = p.code
    form.sortOrder = p.sortOrder
    form.balloonColor = p.balloonColor || defaultBalloonForOrder(p.sortOrder)
    form.beatmapId = p.beatmapId
    form.beatmapsetId = p.beatmapsetId
    form.artist = p.artist || ''
    form.title = p.title || ''
    form.version = p.version || ''
    form.mapper = p.mapper || ''
    form.starRating = p.starRating
    form.totalLength = p.totalLength
    form.bpm = p.bpm
    form.modSpec = p.modSpec || 'NM'
    form.mapStatus = p.mapStatus || ''
    form.notes = p.notes || ''
  } else {
    const order = nextSortOrder(props.existingProblems)
    beatmapInput.value = ''
    form.code = nextProblemCode(props.existingProblems)
    form.sortOrder = order
    form.balloonColor = defaultBalloonForOrder(order)
    form.beatmapId = null
    form.beatmapsetId = null
    form.artist = ''
    form.title = ''
    form.version = ''
    form.mapper = ''
    form.starRating = null
    form.totalLength = null
    form.bpm = null
    form.modSpec = 'NM'
    form.mapStatus = ''
    form.notes = ''
  }
}

watch(
  () => [props.modelValue, props.problem?.id ?? 'new', props.tournamentId],
  ([open]) => {
    if (open) resetForm()
    else abortLookup()
  },
  { immediate: true },
)

onBeforeUnmount(abortLookup)

const parsedBeatmapId = computed(() => parseBeatmapId(beatmapInput.value))
watch(parsedBeatmapId, (_nextId, previousId) => {
  abortLookup()
  lookupLoading.value = false
  lookupResult.value = null
  lookupError.value = ''
  // Map-specific fields belong to one ID. Keep the problem code, mods, colour and notes.
  if (form.beatmapId != null || previousId != null) {
    Object.assign(form, {
      beatmapId: null, beatmapsetId: null, artist: '', title: '', version: '', mapper: '',
      starRating: null, totalLength: null, bpm: null, mapStatus: '',
    })
  }
}, { flush: 'sync' })

const canSave = computed(() => {
  if (submitting.value) return false
  if (isLocked.value) return true
  if (form.beatmapId != null && form.beatmapId !== parsedBeatmapId.value) return false
  return parsedBeatmapId.value != null && form.sortOrder >= 1 && form.sortOrder <= 26
})

async function lookupBeatmap() {
  const id = parsedBeatmapId.value
  if (!id) {
    lookupError.value = tr('console.icpc.lookupInvalidId')
    lookupResult.value = null
    return
  }
  abortLookup()
  const ac = new AbortController()
  lookupAbort = ac
  lookupLoading.value = true
  lookupError.value = ''
  lookupResult.value = null
  try {
    const info = await osuApi.beatmap(id, { signal: ac.signal })
    if (lookupAbort !== ac) return
    if (id !== parsedBeatmapId.value || id !== info.id) throw new Error()
    lookupResult.value = info
  } catch (e) {
    if (isAbortError(e) || lookupAbort !== ac) return
    lookupError.value = tr('console.icpc.lookupFailed')
  } finally {
    if (lookupAbort === ac) {
      lookupLoading.value = false
      lookupAbort = null
    }
  }
}

function applyLookupResult() {
  const info = lookupResult.value
  if (!info || info.id !== parsedBeatmapId.value) return
  form.beatmapId = info.id
  form.mapStatus = info.status?.toUpperCase() ?? ''
  form.beatmapsetId = info.beatmapsetId ?? null
  form.artist = info.artist || ''
  form.title = info.title || ''
  form.version = info.version || ''
  form.mapper = info.mapper || ''
  form.starRating = info.starRating != null ? Number(info.starRating) : null
  form.totalLength = info.totalLength != null ? Math.trunc(info.totalLength) : null
  form.bpm = info.bpm != null ? Number(info.bpm) : null
  ElMessage.success(tr('console.icpc.lookupApplied'))
}

async function save() {
  if (!canSave.value) return
  submitting.value = true
  try {
    if (isEdit.value && props.problem) {
      if (isLocked.value) {
        await icpcApi.updateProblem(props.tournamentId, props.problem.id, {
          beatmapId: props.problem.beatmapId,
          balloonColor: form.balloonColor || props.problem.balloonColor,
          notes: form.notes.trim(),
        })
      } else {
        await icpcApi.updateProblem(props.tournamentId, props.problem.id, {
          code: form.code.trim().toUpperCase() || undefined,
          sortOrder: form.sortOrder,
          balloonColor: form.balloonColor || undefined,
          beatmapId: parsedBeatmapId.value!,
          beatmapsetId: form.beatmapsetId,
          artist: form.artist.trim() || undefined,
          title: form.title.trim() || undefined,
          version: form.version.trim() || undefined,
          mapper: form.mapper.trim() || undefined,
          starRating: form.starRating,
          totalLength: form.totalLength,
          bpm: form.bpm,
          modSpec: form.modSpec.trim().toUpperCase() || 'NM',
          mapStatus: form.mapStatus.trim().toUpperCase() || undefined,
          notes: form.notes.trim(),
        })
      }
      ElMessage.success(tr('console.icpc.problemUpdated'))
    } else {
      await icpcApi.addProblem(props.tournamentId, {
        code: form.code.trim().toUpperCase() || undefined,
        sortOrder: form.sortOrder,
        balloonColor: form.balloonColor || undefined,
        beatmapId: parsedBeatmapId.value!,
        beatmapsetId: form.beatmapsetId,
        artist: form.artist.trim() || undefined,
        title: form.title.trim() || undefined,
        version: form.version.trim() || undefined,
        mapper: form.mapper.trim() || undefined,
        starRating: form.starRating,
        totalLength: form.totalLength,
        bpm: form.bpm,
        modSpec: form.modSpec.trim().toUpperCase() || 'NM',
        mapStatus: form.mapStatus.trim().toUpperCase() || undefined,
        notes: form.notes.trim(),
      })
      ElMessage.success(tr('console.icpc.problemAdded'))
    }
    emit('update:modelValue', false)
    emit('saved')
  } catch (e) {
    toastError(e)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-drawer
    :model-value="modelValue"
    direction="rtl"
    :size="isMobile ? '100%' : '480px'"
    append-to-body
    :title="isEdit ? tr('console.icpc.editProblemTitle', { code: problem?.code || '' }) : tr('console.icpc.addProblemTitle')"
    @update:model-value="!submitting && emit('update:modelValue', $event)"
  >
    <div :key="problem?.id ?? 'new'" class="pd">
      <ConsoleNotice v-if="isLocked" tone="lock">
        {{ tr('console.icpc.problemLocked') }}
      </ConsoleNotice>

      <!-- Beatmap lookup -->
      <div class="pd__field">
        <label class="tm-eyebrow pd__label">
          <span>{{ tr('console.icpc.fieldBeatmap') }}</span>
          <TmIcon v-if="isLocked" name="lock" :size="12" class="pd__lock-icon" />
        </label>
        <div class="pd__lookup-row">
          <el-input
            v-model="beatmapInput"
            :disabled="isLocked || submitting"
            :placeholder="tr('console.icpc.beatmapPh')"
            clearable
            @keyup.enter="!isLocked && lookupBeatmap()"
          />
          <TmButton
            variant="secondary"
            size="sm"
            icon-left="search"
            :loading="lookupLoading"
            :disabled="isLocked || !parsedBeatmapId || submitting"
            @click="lookupBeatmap"
          >
            {{ tr('console.icpc.lookup') }}
          </TmButton>
        </div>
        <span v-if="beatmapInput.trim() && !parsedBeatmapId" class="tm-xs pd__err">
          {{ tr('console.icpc.lookupInvalidId') }}
        </span>
      </div>

      <ConsoleNotice v-if="lookupError" tone="warn">
        {{ lookupError }}
      </ConsoleNotice>

      <div v-if="lookupResult && !isLocked" class="panel pd__match">
        <div class="pd__match-body">
          <strong class="break-anywhere">{{ lookupResult.artist }} – {{ lookupResult.title }}</strong>
          <span class="tm-xs tm-muted">
            [{{ lookupResult.version }}] · {{ lookupResult.mapper }}
          </span>
          <span class="tm-xs tm-num tm-muted">
            SR {{ formatDecimal(lookupResult.starRating, 2) }} · BPM {{ lookupResult.bpm != null ? formatDecimal(lookupResult.bpm, 0) : '—' }} · {{ formatDuration(lookupResult.totalLength) }}
          </span>
        </div>
        <TmButton variant="primary" size="sm" @click="applyLookupResult">
          {{ tr('console.icpc.useBeatmap') }}
        </TmButton>
      </div>

      <div class="pd__row-2">
        <div class="pd__field">
          <label class="tm-eyebrow pd__label">
            <span>{{ tr('console.icpc.fieldCode') }}</span>
            <TmIcon v-if="isLocked" name="lock" :size="12" class="pd__lock-icon" />
          </label>
          <el-input
            v-model="form.code"
            :maxlength="8"
            :disabled="isLocked || submitting"
            :placeholder="tr('console.icpc.codeAutoPh')"
            @blur="form.code = form.code.trim().toUpperCase()"
          />
        </div>

        <div class="pd__field">
          <label class="tm-eyebrow pd__label">
            <span>{{ tr('console.icpc.fieldSortOrder') }}</span>
            <TmIcon v-if="isLocked" name="lock" :size="12" class="pd__lock-icon" />
          </label>
          <el-input-number
            v-model="form.sortOrder"
            :min="1"
            :max="26"
            :disabled="isLocked || submitting"
            class="pd__full"
          />
        </div>
      </div>

      <div class="pd__row-2">
        <div class="pd__field">
          <label class="tm-eyebrow pd__label">
            <span>{{ tr('console.icpc.fieldModSpec') }}</span>
            <TmIcon v-if="isLocked" name="lock" :size="12" class="pd__lock-icon" />
          </label>
          <el-select
            v-model="form.modSpec"
            filterable
            allow-create
            default-first-option
            :disabled="isLocked || submitting"
            class="pd__full"
          >
            <el-option v-for="m in MOD_SPEC_OPTIONS" :key="m" :value="m" :label="m" />
          </el-select>
        </div>

        <div class="pd__field">
          <label class="tm-eyebrow pd__label">
            <span>{{ tr('console.icpc.fieldMapStatus') }}</span>
            <TmIcon v-if="isLocked" name="lock" :size="12" class="pd__lock-icon" />
          </label>
          <el-select
            v-model="form.mapStatus"
            filterable
            allow-create
            clearable
            default-first-option
            :disabled="isLocked || submitting"
            class="pd__full"
          >
            <el-option v-for="st in MAP_STATUS_OPTIONS" :key="st" :value="st" :label="st" />
          </el-select>
        </div>
      </div>

      <div class="pd__row-2">
        <div class="pd__field">
          <label class="tm-eyebrow pd__label">
            <span>{{ tr('console.icpc.fieldArtist') }}</span>
            <TmIcon v-if="isLocked" name="lock" :size="12" class="pd__lock-icon" />
          </label>
          <el-input v-model="form.artist" :disabled="isLocked || submitting" />
        </div>

        <div class="pd__field">
          <label class="tm-eyebrow pd__label">
            <span>{{ tr('console.icpc.fieldTitle') }}</span>
            <TmIcon v-if="isLocked" name="lock" :size="12" class="pd__lock-icon" />
          </label>
          <el-input v-model="form.title" :disabled="isLocked || submitting" />
        </div>
      </div>

      <div class="pd__row-2">
        <div class="pd__field">
          <label class="tm-eyebrow pd__label">
            <span>{{ tr('console.icpc.fieldVersion') }}</span>
            <TmIcon v-if="isLocked" name="lock" :size="12" class="pd__lock-icon" />
          </label>
          <el-input v-model="form.version" :disabled="isLocked || submitting" />
        </div>

        <div class="pd__field">
          <label class="tm-eyebrow pd__label">
            <span>{{ tr('console.icpc.fieldMapper') }}</span>
            <TmIcon v-if="isLocked" name="lock" :size="12" class="pd__lock-icon" />
          </label>
          <el-input v-model="form.mapper" :disabled="isLocked || submitting" />
        </div>
      </div>

      <div class="pd__row-3">
        <div class="pd__field">
          <label class="tm-eyebrow pd__label">
            <span>SR</span>
            <TmIcon v-if="isLocked" name="lock" :size="12" class="pd__lock-icon" />
          </label>
          <el-input-number
            v-model="form.starRating"
            :min="0"
            :max="20"
            :precision="2"
            :step="0.1"
            :controls="false"
            :value-on-clear="null"
            :disabled="isLocked || submitting"
            class="pd__full"
          />
        </div>

        <div class="pd__field">
          <label class="tm-eyebrow pd__label">
            <span>BPM</span>
            <TmIcon v-if="isLocked" name="lock" :size="12" class="pd__lock-icon" />
          </label>
          <el-input-number
            v-model="form.bpm"
            :min="0"
            :max="999"
            :precision="2"
            :controls="false"
            :value-on-clear="null"
            :disabled="isLocked || submitting"
            class="pd__full"
          />
        </div>

        <div class="pd__field">
          <label class="tm-eyebrow pd__label">
            <span>{{ tr('console.icpc.fieldLength') }}</span>
            <TmIcon v-if="isLocked" name="lock" :size="12" class="pd__lock-icon" />
          </label>
          <el-input-number
            v-model="form.totalLength"
            :min="0"
            :max="7200"
            :controls="false"
            :value-on-clear="null"
            :disabled="isLocked || submitting"
            class="pd__full"
          />
          <span v-if="form.totalLength != null" class="tm-xs tm-num tm-muted">
            {{ formatDuration(form.totalLength) }}
          </span>
        </div>
      </div>

      <div class="pd__field">
        <label class="tm-eyebrow">{{ tr('console.icpc.fieldBalloon') }}</label>
        <div class="pd__balloon-picker">
          <el-color-picker
            v-model="form.balloonColor"
            :predefine="predefineColors"
            :disabled="submitting"
          />
          <span
            class="pd__balloon-bar"
            :style="{ '--balloon': form.balloonColor || 'var(--accent)' }"
            aria-hidden="true"
          />
          <span class="tm-num tm-xs tm-muted">{{ form.balloonColor || '—' }}</span>
        </div>
      </div>

      <div class="pd__field">
        <label class="tm-eyebrow">{{ tr('console.icpc.fieldNotes') }}</label>
        <el-input
          v-model="form.notes"
          type="textarea"
          :rows="3"
          :maxlength="500"
          show-word-limit
          :disabled="submitting"
        />
      </div>
    </div>

    <template #footer>
      <div class="pd__footer">
        <TmButton variant="secondary" size="sm" :disabled="submitting" @click="emit('update:modelValue', false)">
          {{ tr('common.cancel') }}
        </TmButton>
        <TmButton variant="primary" size="sm" :loading="submitting" :disabled="!canSave" @click="save">
          {{ tr('common.save') }}
        </TmButton>
      </div>
    </template>
  </el-drawer>
</template>

<style scoped>
.pd {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.pd__field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.pd__label {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.pd__lock-icon {
  color: var(--text-muted);
}

.pd__lookup-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

.pd__match {
  padding: 10px 12px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  background: var(--surface-2);
}

.pd__match-body {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
  font-size: 0.875rem;
}

.pd__row-2 {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.pd__row-3 {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
}

.pd__full {
  width: 100%;
}

.pd__balloon-picker {
  display: flex;
  align-items: center;
  gap: 10px;
}

.pd__balloon-bar {
  width: 48px;
  height: 12px;
  border-radius: var(--radius-stamp);
  border: 1px solid var(--border-strong);
  background: var(--balloon);
}

.pd__err {
  color: var(--danger-text);
}

.pd__footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
</style>
