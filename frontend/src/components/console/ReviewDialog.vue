<script setup lang="ts">
import type { PropType } from 'vue'
import type { ReviewTarget, ReviewDecision } from '@/components/console/consoleContext'
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useIsMobile } from '@/composables/useMediaQuery'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'

/**
 * Review decision dialog shared by solo registrations and team review queues.
 * The parent performs the API call in `@confirm` and closes the dialog on success.
 */
const props = defineProps({
  modelValue: { type: Boolean, default: false },
  type: { type: String, default: 'registration' }, // StatusStamp type: registration | team
  subject: { type: String, default: '' },
  currentStatus: { type: String, default: '' },
  targetStatus: { type: String as PropType<ReviewTarget | ''>, default: '' },
  loading: { type: Boolean, default: false },
  error: { type: String, default: '' },
  warning: { type: String, default: '' },
})
const emit = defineEmits<{ 'update:modelValue': [open: boolean]; confirm: [decision: ReviewDecision] }>()

const { t } = useI18n()
const isMobile = useIsMobile()
const note = ref('')
const localError = ref('')

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      note.value = ''
      localError.value = ''
    }
  },
)

const COPY = computed(() => ({
  APPROVED: {
    title: t('console.reviewDialog.approvedTitle'),
    verb: t('console.reviewDialog.approvedVerb'),
    hint: t('console.reviewDialog.approvedHint'),
    variant: 'primary',
  },
  WAITLISTED: {
    title: t('console.reviewDialog.waitlistedTitle'),
    verb: t('console.reviewDialog.waitlistedVerb'),
    hint: t('console.reviewDialog.waitlistedHint'),
    variant: 'primary',
  },
  REJECTED: {
    title: t('console.reviewDialog.rejectedTitle'),
    verb: t('console.reviewDialog.rejectedVerb'),
    hint: t('console.reviewDialog.rejectedHint'),
    variant: 'danger',
  },
  WITHDRAWN: {
    title: t('console.reviewDialog.withdrawnTitle'),
    verb: t('console.reviewDialog.withdrawnVerb'),
    hint: t('console.reviewDialog.withdrawnHint'),
    variant: 'danger',
  },
}))
const copy = computed(
  () =>
    (props.targetStatus && COPY.value[props.targetStatus]) || {
      title: t('console.reviewDialog.defaultTitle'),
      verb: t('common.confirm'),
      hint: '',
      variant: 'primary',
    },
)
const noteRequired = computed(() => props.targetStatus === 'REJECTED')

function close() {
  emit('update:modelValue', false)
}

function submit() {
  localError.value = ''
  const value = note.value.trim()
  if (noteRequired.value && !value) {
    localError.value = t('console.reviewDialog.noteRequiredError')
    return
  }
  if (value.length > 500) {
    localError.value = t('console.reviewDialog.noteMaxError')
    return
  }
  if (props.targetStatus) emit('confirm', { status: props.targetStatus, note: value || null })
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="copy.title"
    :width="isMobile ? '94%' : '480px'"
    append-to-body
    destroy-on-close
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div class="rd">
      <div class="rd__flow">
        <span class="rd__subject break-anywhere">{{ subject || '—' }}</span>
        <span class="rd__arrow" aria-hidden="true">
          <StatusStamp :type="type" :status="currentStatus" size="sm" />
          <span class="tm-num">→</span>
          <StatusStamp :type="type" :status="targetStatus" size="sm" />
        </span>
      </div>
      <p v-if="copy.hint" class="rd__hint">{{ copy.hint }}</p>
      <el-alert v-if="warning" type="warning" :title="warning" :closable="false" show-icon />
      <el-form label-position="top" @submit.prevent="submit">
        <el-form-item
          :label="noteRequired ? t('console.reviewDialog.noteRequiredLabel') : t('console.reviewDialog.noteOptionalLabel')"
          :error="localError"
          :required="noteRequired"
        >
          <el-input
            v-model="note"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            :placeholder="noteRequired ? t('console.reviewDialog.noteRequiredPlaceholder') : t('console.reviewDialog.noteOptionalPlaceholder')"
          />
        </el-form-item>
      </el-form>
      <el-alert v-if="error" type="error" :title="error" :closable="false" show-icon />
    </div>
    <template #footer>
      <div class="rd__footer">
        <TmButton variant="ghost" @click="close">{{ t('common.cancel') }}</TmButton>
        <TmButton :variant="copy.variant" :loading="loading" @click="submit">{{ copy.verb }}</TmButton>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.rd {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.rd__flow {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 12px 14px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
  border: 1px solid var(--border);
}

.rd__subject {
  font-weight: 700;
}

.rd__arrow {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  color: var(--text-muted);
}

.rd__hint {
  font-size: 0.8125rem;
  color: var(--text-secondary);
}

.rd__footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  flex-wrap: wrap;
}
</style>
