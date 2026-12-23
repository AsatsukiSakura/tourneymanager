<script setup>
import { computed, ref, watch } from 'vue'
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
  targetStatus: { type: String, default: '' },
  loading: { type: Boolean, default: false },
  error: { type: String, default: '' },
  warning: { type: String, default: '' },
})
const emit = defineEmits(['update:modelValue', 'confirm'])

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

const COPY = {
  APPROVED: { title: '通过审核', verb: '确认通过', hint: '通过后将创建/激活参赛实体，出现在公开名单中。', variant: 'primary' },
  WAITLISTED: { title: '列入候补', verb: '列入候补', hint: '候补可在之后改为通过或拒绝。', variant: 'primary' },
  REJECTED: { title: '拒绝', verb: '确认拒绝', hint: '拒绝需要填写原因，选手/队长可以看到该备注。', variant: 'danger' },
  WITHDRAWN: { title: '撤销参赛', verb: '确认撤销', hint: '撤销后对应参赛实体将变为 WITHDRAWN，已生成的对阵不会自动调整。', variant: 'danger' },
}
const copy = computed(() => COPY[props.targetStatus] || { title: '审核', verb: '确认', hint: '', variant: 'primary' })
const noteRequired = computed(() => props.targetStatus === 'REJECTED')

function close() {
  emit('update:modelValue', false)
}

function submit() {
  localError.value = ''
  const value = note.value.trim()
  if (noteRequired.value && !value) {
    localError.value = '拒绝时请填写审核备注'
    return
  }
  if (value.length > 500) {
    localError.value = '审核备注不超过 500 字'
    return
  }
  emit('confirm', { status: props.targetStatus, note: value || null })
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
        <el-form-item :label="noteRequired ? '审核备注（必填）' : '审核备注（可选）'" :error="localError" :required="noteRequired">
          <el-input
            v-model="note"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            :placeholder="noteRequired ? '例如：排名不符合要求' : '可留空'"
          />
        </el-form-item>
      </el-form>
      <el-alert v-if="error" type="error" :title="error" :closable="false" show-icon />
    </div>
    <template #footer>
      <div class="rd__footer">
        <TmButton variant="ghost" @click="close">取消</TmButton>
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
