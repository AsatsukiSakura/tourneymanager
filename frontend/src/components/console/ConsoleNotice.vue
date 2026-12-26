<script setup lang="ts">
import TmIcon from '@/components/TmIcon.vue'

/** Inline notice (info | warn | danger | success | lock) used inside console pages. */
defineProps({
  tone: { type: String, default: 'info' },
  title: { type: String, default: '' },
  icon: { type: String, default: '' },
})

const ICONS: Record<string, string> = { info: 'info', warn: 'alert', danger: 'alert', success: 'check', lock: 'lock' }
</script>

<template>
  <div class="cn" :class="`cn--${tone}`" role="note">
    <TmIcon :name="icon || ICONS[tone] || 'info'" :size="17" class="cn__icon" />
    <div class="cn__body">
      <p v-if="title" class="cn__title">{{ title }}</p>
      <div class="cn__text"><slot /></div>
    </div>
    <div v-if="$slots.actions" class="cn__actions"><slot name="actions" /></div>
  </div>
</template>

<style scoped>
.cn {
  display: flex;
  align-items: flex-start;
  flex-wrap: wrap;
  gap: 10px 12px;
  padding: 12px 14px;
  border-radius: var(--radius-control);
  border: 1px solid var(--border);
  background: var(--surface-2);
  color: var(--text-secondary);
  font-size: 0.8125rem;
  line-height: 1.55;
}

.cn__icon {
  flex: none;
  margin-top: 2px;
}

.cn__body {
  flex: 1 1 220px;
  min-width: 0;
}

.cn__title {
  font-weight: 700;
  color: var(--text);
  font-size: 0.875rem;
}

.cn__actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}

.cn--info .cn__icon {
  color: var(--accent-text);
}

.cn--warn {
  background: var(--warning-bg);
  border-color: var(--warning-border);
  color: var(--warning-text);
}

.cn--warn .cn__title {
  color: var(--warning-text);
}

.cn--danger {
  background: var(--danger-bg);
  border-color: var(--danger-border);
  color: var(--danger-text);
}

.cn--danger .cn__title {
  color: var(--danger-text);
}

.cn--success {
  background: var(--success-bg);
  border-color: var(--success-border);
  color: var(--success-text);
}

.cn--success .cn__title {
  color: var(--success-text);
}

.cn--lock .cn__icon {
  color: var(--text-muted);
}
</style>
