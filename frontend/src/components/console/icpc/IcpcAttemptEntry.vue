<script setup lang="ts">
import type { IcpcConfigView, IcpcProblemView, IcpcTeamRoomView } from '@/api/types'
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { icpc as icpcApi } from '@/api'
import { toastError } from '@/components/console/consoleContext'
import { usePolling } from '@/composables/usePolling'
import { parseShanghai } from '@/utils/format'
import ConsoleNotice from '@/components/console/ConsoleNotice.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'

const props = defineProps<{
  tournamentId: string
  config: IcpcConfigView
  rooms: readonly IcpcTeamRoomView[]
  problems: readonly IcpcProblemView[]
  canMatch: boolean
}>()

const emit = defineEmits<{
  recorded: []
}>()

const { t: tr } = useI18n()

const submitting = ref(false)

interface EntryDraft {
  entrantId: number | null
  problemId: number | null
  playerOsuUserId: number | null
  score: number | null
  accuracy: number | null
  maxCombo: number | null
  playedMods: string
  passedMap: boolean
  attemptedAt: string | null
  simultaneousPlayerCount: number
  notes: string
}

function blankDraft(): EntryDraft {
  return {
    entrantId: null,
    problemId: null,
    playerOsuUserId: null,
    score: null,
    accuracy: null,
    maxCombo: null,
    playedMods: '',
    passedMap: true,
    attemptedAt: null,
    simultaneousPlayerCount: 1,
    notes: '',
  }
}

const draft = reactive<EntryDraft>(blankDraft())

function resetAll() {
  Object.assign(draft, blankDraft())
}

function resetScoreFields() {
  draft.score = null
  draft.accuracy = null
  draft.maxCombo = null
  draft.playedMods = ''
  draft.passedMap = true
  draft.attemptedAt = null
  draft.simultaneousPlayerCount = 1
  draft.notes = ''
}

// Strict entity isolation: switching tournament wipes everything.
watch(() => props.tournamentId, resetAll)

// Switching team clears player AND all score fields (zero cross-team draft leakage).
watch(
  () => draft.entrantId,
  () => {
    draft.playerOsuUserId = null
    resetScoreFields()
  },
)

const isEnabled = computed(() => props.canMatch && props.config.status === 'LIVE')

const selectedRoom = computed(
  () => props.rooms.find((r) => r.entrantId === draft.entrantId) ?? null,
)
const teamMembers = computed(() => selectedRoom.value?.members ?? [])

const simulWarning = computed(
  () => draft.simultaneousPlayerCount > props.config.maxSimultaneousPlayers,
)

const now = ref(Date.now())
usePolling(() => { now.value = Date.now() }, 1000)
const attemptedAtError = computed(() => {
  if (!draft.attemptedAt) return ''
  const ts = parseShanghai(draft.attemptedAt)
  if (!ts) return tr('console.icpc.entryInvalidTime')
  if (ts.getTime() > now.value) return tr('errors.codes.FUTURE_ATTEMPT')
  const start = parseShanghai(props.config.contestStartAt)
  const end = parseShanghai(props.config.contestEndAt)
  if (start && ts.getTime() < start.getTime()) return tr('errors.codes.OUT_OF_CONTEST_WINDOW')
  if (end && ts.getTime() > end.getTime()) return tr('errors.codes.OUT_OF_CONTEST_WINDOW')
  return ''
})

// Live draft outcome hint (explicit null vs 0 distinction).
const scorePreview = computed<{ kind: string; label: string } | null>(() => {
  if (draft.score === null || !Number.isFinite(draft.score)) return null
  if (simulWarning.value) {
    return { kind: 'danger', label: tr('labels.icpcOutcome.VIOLATION_MULTI_PLAYER') }
  }
  if (draft.score >= props.config.passScoreThreshold) {
    return { kind: 'success', label: 'PASS' }
  }
  if (draft.score >= props.config.penaltyScoreThreshold) {
    return { kind: 'neutral', label: 'SAFE ~' }
  }
  return { kind: 'danger', label: `+${props.config.wrongAttemptPenaltyMinutes}m` }
})

const isValid = computed(() => {
  if (!isEnabled.value) return false
  if (draft.entrantId == null || draft.problemId == null || draft.playerOsuUserId == null) return false
  if (draft.score === null || !Number.isSafeInteger(draft.score) || draft.score < 0) return false
  if (draft.simultaneousPlayerCount < 1 || draft.simultaneousPlayerCount > 16) return false
  if (draft.accuracy != null && (!Number.isFinite(draft.accuracy) || draft.accuracy < 0 || draft.accuracy > 100)) return false
  if (draft.maxCombo != null && (!Number.isSafeInteger(draft.maxCombo) || draft.maxCombo < 0)) return false
  if (attemptedAtError.value) return false
  return true
})

async function submit() {
  if (!isValid.value || submitting.value) return
  submitting.value = true
  try {
    await icpcApi.recordAttempt(props.tournamentId, {
      entrantId: draft.entrantId!,
      problemId: draft.problemId!,
      playerOsuUserId: draft.playerOsuUserId!,
      score: draft.score!,
      accuracy: draft.accuracy,
      maxCombo: draft.maxCombo,
      playedMods: draft.playedMods.trim().toUpperCase() || null,
      passedMap: draft.passedMap,
      attemptedAt: draft.attemptedAt || null,
      simultaneousPlayerCount: draft.simultaneousPlayerCount,
      notes: draft.notes.trim() || null,
    })
    ElMessage.success(tr('console.icpc.recordSuccess'))
    // Keep team + problem for fast entry; keep player only if still a member; reset score fields.
    const stillMember = teamMembers.value.some((m) => m.osuUserId === draft.playerOsuUserId)
    if (!stillMember) draft.playerOsuUserId = null
    resetScoreFields()
    emit('recorded')
  } catch (e) {
    toastError(e)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="panel panel--pad ae">
    <div class="ae__head">
      <h4 class="tm-h4 ae__title">{{ tr('console.icpc.entryHeading') }}</h4>
      <StatusStamp
        v-if="scorePreview"
        :kind="scorePreview.kind"
        :label="scorePreview.label"
        size="sm"
      />
    </div>

    <ConsoleNotice v-if="!isEnabled" tone="lock">
      {{ tr('console.icpc.entryLocked') }}
    </ConsoleNotice>

    <div class="ae__grid">
      <div class="ae__field">
        <label class="tm-eyebrow">{{ tr('console.icpc.colTeam') }}</label>
        <el-select
          v-model="draft.entrantId"
          filterable
          clearable
          :disabled="!isEnabled || submitting"
          :placeholder="tr('console.icpc.selectTeam')"
          class="ae__full"
        >
          <el-option
            v-for="r in rooms"
            :key="r.entrantId"
            :value="r.entrantId"
            :label="r.teamTag ? `[${r.teamTag}] ${r.teamName}` : r.teamName"
          />
        </el-select>
      </div>

      <div class="ae__field">
        <label class="tm-eyebrow">{{ tr('console.icpc.colProblem') }}</label>
        <el-select
          v-model="draft.problemId"
          filterable
          clearable
          :disabled="!isEnabled || submitting"
          :placeholder="tr('console.icpc.selectProblem')"
          class="ae__full"
        >
          <el-option
            v-for="p in problems"
            :key="p.id"
            :value="p.id"
            :label="`${p.code} · ${p.title || `#${p.beatmapId}`}`"
          />
        </el-select>
      </div>

      <div class="ae__field">
        <label class="tm-eyebrow">{{ tr('console.icpc.colPlayer') }}</label>
        <el-select
          v-model="draft.playerOsuUserId"
          filterable
          clearable
          :disabled="!isEnabled || submitting || draft.entrantId == null"
          :placeholder="tr('console.icpc.selectPlayer')"
          class="ae__full"
        >
          <el-option
            v-for="m in teamMembers"
            :key="m.osuUserId"
            :value="m.osuUserId"
            :label="m.role === 'CAPTAIN' ? `${m.username} (C)` : m.username"
          />
        </el-select>
      </div>

      <div class="ae__field">
        <label class="tm-eyebrow">{{ tr('console.icpc.colScore') }}</label>
        <el-input-number
          v-model="draft.score"
          :controls="false"
          :min="0"
          :precision="0"
          :value-on-clear="null"
          :disabled="!isEnabled || submitting"
          :placeholder="tr('console.icpc.scorePh')"
          class="ae__full"
        />
      </div>

      <div class="ae__field">
        <label class="tm-eyebrow">{{ tr('console.icpc.colAcc') }}</label>
        <el-input-number
          v-model="draft.accuracy"
          :controls="false"
          :min="0"
          :max="100"
          :precision="2"
          :value-on-clear="null"
          :disabled="!isEnabled || submitting"
          placeholder="0–100"
          class="ae__full"
        />
      </div>

      <div class="ae__field">
        <label class="tm-eyebrow">{{ tr('console.icpc.colCombo') }}</label>
        <el-input-number
          v-model="draft.maxCombo"
          :controls="false"
          :min="0"
          :precision="0"
          :value-on-clear="null"
          :disabled="!isEnabled || submitting"
          class="ae__full"
        />
      </div>

      <div class="ae__field">
        <label class="tm-eyebrow">{{ tr('console.icpc.colMods') }}</label>
        <el-input
          v-model="draft.playedMods"
          :disabled="!isEnabled || submitting"
          placeholder="NM / HDHR"
          @blur="draft.playedMods = draft.playedMods.trim().toUpperCase()"
        />
      </div>

      <div class="ae__field">
        <label class="tm-eyebrow">{{ tr('console.icpc.fieldAttemptedAt') }}</label>
        <el-date-picker
          v-model="draft.attemptedAt"
          type="datetime"
          value-format="YYYY-MM-DDTHH:mm:ss"
          format="YYYY-MM-DD HH:mm"
          clearable
          :disabled="!isEnabled || submitting"
          :placeholder="tr('console.icpc.attemptedAtNowPh')"
          class="ae__full"
        />
        <span v-if="attemptedAtError" class="tm-xs ae__err">{{ attemptedAtError }}</span>
      </div>

      <div class="ae__field">
        <label class="tm-eyebrow">{{ tr('console.icpc.fieldSimulPlayers') }}</label>
        <el-input-number
          v-model="draft.simultaneousPlayerCount"
          :min="1"
          :max="16"
          :disabled="!isEnabled || submitting"
          class="ae__full"
        />
      </div>

      <div class="ae__field ae__switch-field">
        <label class="tm-eyebrow">{{ tr('console.icpc.fieldPassedMap') }}</label>
        <el-switch v-model="draft.passedMap" :disabled="!isEnabled || submitting" />
      </div>
    </div>

    <ConsoleNotice v-if="simulWarning" tone="warn">
      {{ tr('console.icpc.simulWarn') }}
    </ConsoleNotice>

    <div class="ae__field">
      <label class="tm-eyebrow">{{ tr('console.icpc.fieldNotes') }}</label>
      <el-input
        v-model="draft.notes"
        type="textarea"
        :rows="2"
        :maxlength="500"
        show-word-limit
        :disabled="!isEnabled || submitting"
        :placeholder="tr('console.icpc.entryNotesPh')"
      />
    </div>

    <div class="ae__actions">
      <TmButton
        variant="primary"
        size="sm"
        icon-left="plus"
        :loading="submitting"
        :disabled="!isValid || submitting"
        @click="submit"
      >
        {{ tr('console.icpc.record') }}
      </TmButton>
    </div>
  </div>
</template>

<style scoped>
.ae {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.ae__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.ae__title {
  margin: 0;
}

.ae__grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(180px, 1fr));
  gap: 12px;
}

.ae__field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.ae__switch-field {
  justify-content: space-between;
}

.ae__full {
  width: 100%;
}

.ae__err {
  color: var(--danger-text);
}

.ae__actions {
  display: flex;
  justify-content: flex-end;
}
</style>
