<script setup lang="ts">
import type { IcpcProblemView } from '@/api/types'
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { icpc as icpcApi } from '@/api'
import { useIsMobile } from '@/composables/useMediaQuery'
import { toastError } from '@/components/console/consoleContext'
import { modCategory, modTicketLabel, parseBatchProblemLines } from './icpcStaffHelpers'
import SlotTicket from '@/components/SlotTicket.vue'
import TmButton from '@/components/TmButton.vue'

const props = defineProps<{
  modelValue: boolean
  tournamentId: string
  existingProblems: readonly IcpcProblemView[]
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  saved: []
}>()

const { t: tr } = useI18n()
const isMobile = useIsMobile()

const rawText = ref('')
const submitting = ref(false)

watch(
  () => [props.modelValue, props.tournamentId],
  ([open]) => {
    if (open) rawText.value = ''
  },
)

const remaining = computed(() => Math.max(0, 26 - props.existingProblems.length))
const parsedRows = computed(() => parseBatchProblemLines(rawText.value, props.existingProblems))
const hasErrors = computed(() => parsedRows.value.some((r) => r.errorKey != null))
const exceedsCapacity = computed(() => parsedRows.value.length > remaining.value)
const canSubmit = computed(
  () =>
    !submitting.value &&
    parsedRows.value.length > 0 &&
    !hasErrors.value &&
    !exceedsCapacity.value,
)

async function submit() {
  if (!canSubmit.value) return
  submitting.value = true
  try {
    await icpcApi.batchAddProblems(props.tournamentId, {
      problems: parsedRows.value.map((r) => ({
        code: r.code,
        sortOrder: r.sortOrder,
        beatmapId: r.beatmapId!,
        modSpec: r.modSpec,
        balloonColor: r.balloonColor,
      })),
    })
    ElMessage.success(tr('console.icpc.batchSuccess', { n: parsedRows.value.length }))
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
  <el-dialog
    :model-value="modelValue"
    :title="tr('console.icpc.batchDialogTitle')"
    :width="isMobile ? '92vw' : '720px'"
    append-to-body
    :close-on-click-modal="!submitting"
    @update:model-value="!submitting && emit('update:modelValue', $event)"
  >
    <div class="bp">
      <p class="tm-sm tm-muted bp__hint">
        {{ tr('console.icpc.batchHint', { remaining }) }}
      </p>

      <el-input
        v-model="rawText"
        type="textarea"
        :rows="6"
        :disabled="submitting"
        :placeholder="tr('console.icpc.batchPh')"
      />

      <p v-if="exceedsCapacity" class="tm-xs bp__err">
        {{ tr('console.icpc.batchOverCapacity', { remaining }) }}
      </p>

      <div v-if="parsedRows.length" class="data-table-wrap bp__preview">
        <table class="tm-table">
          <thead>
            <tr>
              <th>#</th>
              <th>{{ tr('console.icpc.colCode') }}</th>
              <th>{{ tr('console.icpc.fieldBeatmap') }}</th>
              <th>{{ tr('console.icpc.colMod') }}</th>
              <th>{{ tr('console.icpc.colBalloon') }}</th>
              <th>{{ tr('common.status') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="r in parsedRows" :key="r.lineNumber" :class="{ 'is-err': r.errorKey != null }">
              <td class="tm-num tm-xs tm-muted">{{ r.lineNumber }}</td>
              <td class="tm-num">
                <strong>{{ r.code }}</strong>
                <span class="tm-xs tm-muted"> #{{ r.sortOrder || '—' }}</span>
              </td>
              <td class="tm-num">{{ r.beatmapId ?? '—' }}</td>
              <td>
                <SlotTicket
                  size="sm"
                  :category="modCategory(r.modSpec)"
                  :label="modTicketLabel(r.modSpec)"
                />
              </td>
              <td>
                <span class="bp__balloon">
                  <span
                    class="bp__swatch"
                    :style="{ '--balloon': r.balloonColor }"
                    aria-hidden="true"
                  />
                  <span class="tm-num tm-xs tm-muted">{{ r.balloonColor }}</span>
                </span>
              </td>
              <td class="tm-xs">
                <span v-if="r.errorKey" class="bp__err">{{ tr(r.errorKey) }}</span>
                <span v-else class="bp__ok">{{ tr('console.icpc.batchRowOk') }}</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>

    <template #footer>
      <div class="bp__footer">
        <TmButton variant="secondary" size="sm" :disabled="submitting" @click="emit('update:modelValue', false)">
          {{ tr('common.cancel') }}
        </TmButton>
        <TmButton variant="primary" size="sm" :loading="submitting" :disabled="!canSubmit" @click="submit">
          {{ tr('console.icpc.batchSubmit', { n: parsedRows.length }) }}
        </TmButton>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.bp {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.bp__hint {
  margin: 0;
}

.bp__preview {
  border: 1px solid var(--border);
  border-radius: var(--radius-control);
  max-height: 280px;
  overflow: auto;
}

.bp__balloon {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.bp__swatch {
  width: 14px;
  height: 14px;
  border-radius: var(--radius-stamp);
  border: 1px solid var(--border-strong);
  background: var(--balloon);
}

.bp__err {
  color: var(--danger-text);
  margin: 0;
}

.bp__ok {
  color: var(--success-text);
}

tr.is-err td:first-child {
  box-shadow: inset 3px 0 0 var(--danger);
}

.bp__footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
</style>
