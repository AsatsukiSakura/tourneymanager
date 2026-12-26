<script setup lang="ts">
import type { PropType } from 'vue'
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import TmIcon from './TmIcon.vue'
import TmButton from './TmButton.vue'

type ErrorStateDetails = { message?: string; status?: number; code?: string }

const props = defineProps({
  title: { type: String, default: '' },
  error: { type: [Object, String, null] as PropType<string | ErrorStateDetails | null>, default: null },
  retryable: { type: Boolean, default: true },
  compact: { type: Boolean, default: false },
})
defineEmits<{ retry: [] }>()

const { t } = useI18n()
const resolvedTitle = computed(() => props.title || t('common.loadFailed'))
const message = computed(() => {
  if (!props.error) return t('common.retryLater')
  if (typeof props.error === 'string') return props.error
  return props.error.message || t('common.retryLater')
})
const code = computed(() => {
  const e = props.error
  if (!e || typeof e !== 'object') return ''
  const parts = []
  if (e.status) parts.push(String(e.status))
  if (e.code && !/^HTTP_/.test(e.code)) parts.push(e.code)
  return parts.join(' · ')
})
</script>

<template>
  <div class="err" :class="{ 'err--compact': compact }" role="alert">
    <div class="err__icon" aria-hidden="true"><TmIcon name="alert" :size="20" /></div>
    <div class="err__body">
      <p class="err__title">{{ resolvedTitle }}</p>
      <p class="err__msg">{{ message }}</p>
      <p v-if="code" class="err__code tm-num">{{ code }}</p>
    </div>
    <div v-if="retryable || $slots.default" class="err__actions">
      <slot />
      <TmButton v-if="retryable" size="sm" icon-left="refresh" @click="$emit('retry')">{{ t('common.retry') }}</TmButton>
    </div>
  </div>
</template>

<style scoped>
.err {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  gap: 14px;
  padding: 18px 20px;
  border: 1px solid var(--danger-border);
  border-radius: var(--radius-panel);
  background: var(--danger-bg);
  color: var(--text);
}

.err--compact {
  padding: 12px 14px;
}

.err__icon {
  color: var(--danger-text);
  padding-top: 2px;
}

.err__body {
  flex: 1 1 220px;
  min-width: 0;
}

.err__title {
  font-weight: 700;
  color: var(--danger-text);
}

.err__msg {
  margin-top: 2px;
  font-size: 0.875rem;
  color: var(--text-secondary);
  overflow-wrap: anywhere;
}

.err__code {
  margin-top: 4px;
  font-size: 0.75rem;
  color: var(--text-muted);
}

.err__actions {
  display: flex;
  gap: 8px;
  align-items: center;
}
</style>
