<script setup lang="ts">
import type { IcpcAttemptView } from '@/api/types'
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { icpc as icpcApi } from '@/api'
import { useIsMobile } from '@/composables/useMediaQuery'
import { toastError } from '@/components/console/consoleContext'
import { formatDateTime, formatScore } from '@/utils/format'
import ConsoleNotice from '@/components/console/ConsoleNotice.vue'
import TmButton from '@/components/TmButton.vue'

const props = defineProps<{
  modelValue: boolean
  tournamentId: string
  attempt: IcpcAttemptView | null
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  voided: []
  refresh: []
}>()

const { t: tr } = useI18n()
const isMobile = useIsMobile()

const reason = ref('')
const submitting = ref(false)
const fieldError = ref('')

watch(
  () => [props.modelValue, props.attempt?.id],
  () => {
    reason.value = ''
    fieldError.value = ''
  },
  { immediate: true },
)

async function submit() {
  if (submitting.value || !props.attempt) return
  const trimmed = reason.value.trim()
  if (!trimmed) {
    fieldError.value = tr('console.icpc.voidReasonRequired')
    return
  }
  fieldError.value = ''
  submitting.value = true
  try {
    await icpcApi.voidAttempt(props.tournamentId, props.attempt.id, { notes: trimmed })
    ElMessage.success(tr('console.icpc.voidSuccess'))
    emit('update:modelValue', false)
    emit('voided')
  } catch (e) {
    const err = toastError(e)
    if (err.code === 'ATTEMPT_ALREADY_VOID') {
      emit('update:modelValue', false)
      emit('refresh')
    }
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="tr('console.icpc.voidDialogTitle')"
    :width="isMobile ? '92vw' : '480px'"
    append-to-body
    :close-on-click-modal="!submitting"
    @update:model-value="!submitting && emit('update:modelValue', $event)"
  >
    <div v-if="attempt" class="vd">
      <dl class="vd__meta">
        <div class="vd__item">
          <dt class="tm-eyebrow">{{ tr('console.icpc.colTeam') }}</dt>
          <dd class="break-anywhere">{{ attempt.teamName }}</dd>
        </div>
        <div class="vd__item">
          <dt class="tm-eyebrow">{{ tr('console.icpc.colProblem') }}</dt>
          <dd class="tm-num">{{ attempt.problemCode }}</dd>
        </div>
        <div class="vd__item">
          <dt class="tm-eyebrow">{{ tr('console.icpc.colPlayer') }}</dt>
          <dd class="break-anywhere">{{ attempt.playerUsername }}</dd>
        </div>
        <div class="vd__item">
          <dt class="tm-eyebrow">{{ tr('console.icpc.colScore') }}</dt>
          <dd class="tm-num">{{ attempt.masked ? '?' : formatScore(attempt.score) }}</dd>
        </div>
        <div class="vd__item vd__item--wide">
          <dt class="tm-eyebrow">{{ tr('console.icpc.colTime') }}</dt>
          <dd class="tm-num">
            +{{ attempt.elapsedMinutes }}' · {{ formatDateTime(attempt.attemptedAt) }} UTC+8
          </dd>
        </div>
      </dl>

      <ConsoleNotice tone="danger">
        {{ tr('console.icpc.voidIrreversible') }}
      </ConsoleNotice>

      <div class="vd__field">
        <label class="tm-eyebrow">{{ tr('console.icpc.voidReasonLabel') }}</label>
        <el-input
          v-model="reason"
          type="textarea"
          :rows="3"
          :maxlength="500"
          show-word-limit
          :disabled="submitting"
          :placeholder="tr('console.icpc.voidReasonPh')"
          @input="fieldError = ''"
        />
        <span v-if="fieldError" class="tm-xs vd__err">{{ fieldError }}</span>
      </div>
    </div>

    <template #footer>
      <div class="vd__footer">
        <TmButton variant="secondary" size="sm" :disabled="submitting" @click="emit('update:modelValue', false)">
          {{ tr('common.cancel') }}
        </TmButton>
        <button
          type="button"
          class="vd__danger-solid"
          :disabled="submitting || !reason.trim()"
          :aria-busy="submitting || undefined"
          @click="submit"
        >
          {{ tr('console.icpc.voidConfirm') }}
        </button>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.vd {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.vd__meta {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px 14px;
  padding: 12px;
  border: 1px solid var(--border);
  border-radius: var(--radius-control);
  background: var(--surface-2);
  margin: 0;
}

.vd__item {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.vd__item dd {
  margin: 0;
  font-size: 0.875rem;
  font-weight: 600;
  color: var(--text);
}

.vd__item--wide {
  grid-column: 1 / -1;
}

.vd__field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.vd__err {
  color: var(--danger-text);
}

.vd__footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}

.vd__danger-solid {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  height: var(--h-control-sm);
  padding: 0 14px;
  border: 1px solid var(--danger);
  border-radius: var(--radius-control);
  background: var(--danger);
  color: var(--text-on-accent);
  font-size: 0.8125rem;
  font-weight: 700;
  cursor: pointer;
  transition: opacity var(--dur-1) var(--ease-out);
}

.vd__danger-solid:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.vd__danger-solid:focus-visible {
  outline: 2px solid var(--focus);
  outline-offset: 2px;
}
</style>
