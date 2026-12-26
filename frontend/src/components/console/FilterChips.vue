<script setup lang="ts" generic="T extends string | number">
import { useI18n } from 'vue-i18n'

/**
 * Segmented filter chips (radio-group semantics). v-model holds the selected value ('' = all).
 * options: [{ value, label, count? }]
 */
type FilterOption = { value: T; label: string; count?: number }

const props = withDefaults(defineProps<{
  modelValue?: T
  options?: FilterOption[]
  label?: string
}>(), { options: () => [], label: '' })
const { t } = useI18n()
const emit = defineEmits<{ 'update:modelValue': [value: T]; change: [value: T] }>()

function pick(value: T) {
  emit('update:modelValue', value)
  emit('change', value)
}
</script>

<template>
  <div class="fc scroll-tabs" role="radiogroup" :aria-label="label || t('common.filter')">
    <button
      v-for="o in options"
      :key="String(o.value)"
      type="button"
      role="radio"
      class="fc__chip"
      :class="{ 'is-active': (props.modelValue ?? '') === o.value }"
      :aria-checked="(props.modelValue ?? '') === o.value"
      @click="pick(o.value)"
    >
      <span>{{ o.label }}</span>
      <span v-if="o.count != null" class="fc__count tm-num">{{ o.count }}</span>
    </button>
  </div>
</template>

<style scoped>
.fc {
  gap: 6px;
  padding-bottom: 2px;
}

.fc__chip {
  flex: none;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 12px;
  border-radius: 999px;
  border: 1px solid var(--border-strong);
  background: var(--surface);
  color: var(--text-secondary);
  font-size: 0.8125rem;
  font-weight: 600;
  white-space: nowrap;
  transition: background-color var(--dur-1) var(--ease-out), border-color var(--dur-1) var(--ease-out),
    color var(--dur-1) var(--ease-out);
}

.fc__chip:hover {
  border-color: var(--accent-border);
  color: var(--text);
}

.fc__chip.is-active {
  background: var(--surface-inverse);
  border-color: var(--surface-inverse);
  color: var(--text-inverse);
}

.fc__count {
  font-size: 0.75rem;
  opacity: 0.8;
}
</style>
