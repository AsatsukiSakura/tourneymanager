<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'

/**
 * Skeleton blocks that mirror final layouts.
 * variant: lines | cards | table | header | block
 */
const props = defineProps({
  variant: { type: String, default: 'lines' },
  count: { type: Number, default: 3 },
  height: { type: [Number, String], default: 120 },
  label: { type: String, default: '' },
})

const { t } = useI18n()
const resolvedLabel = computed(() => props.label || t('common.loading'))
</script>

<template>
  <div class="sk" :class="`sk--${variant}`" role="status" aria-busy="true" :aria-label="resolvedLabel">
    <template v-if="variant === 'cards'">
      <div v-for="i in count" :key="i" class="sk-card">
        <div class="sk-bar sk-card__cover" />
        <div class="sk-card__body">
          <div class="sk-bar" style="width: 40%; height: 12px" />
          <div class="sk-bar" style="width: 82%; height: 20px" />
          <div class="sk-bar" style="width: 64%; height: 12px" />
          <div class="sk-bar" style="width: 50%; height: 12px" />
        </div>
      </div>
    </template>
    <template v-else-if="variant === 'table'">
      <div class="sk-row sk-row--head"><div class="sk-bar" style="width: 100%; height: 12px" /></div>
      <div v-for="i in count" :key="i" class="sk-row">
        <div class="sk-bar" style="width: 28px; height: 14px" />
        <div class="sk-bar" :style="{ width: `${40 + ((i * 17) % 30)}%`, height: '14px' }" />
        <div class="sk-bar" style="width: 64px; height: 14px; margin-left: auto" />
      </div>
    </template>
    <template v-else-if="variant === 'header'">
      <div class="sk-bar" style="width: 120px; height: 12px" />
      <div class="sk-bar" style="width: min(560px, 90%); height: 40px" />
      <div class="sk-bar" style="width: 240px; height: 14px" />
    </template>
    <template v-else-if="variant === 'block'">
      <div class="sk-bar" :style="{ width: '100%', height: typeof height === 'number' ? `${height}px` : height }" />
    </template>
    <template v-else>
      <div v-for="i in count" :key="i" class="sk-bar" :style="{ width: `${96 - ((i * 23) % 40)}%`, height: '14px' }" />
    </template>
    <span class="sr-only">{{ resolvedLabel }}…</span>
  </div>
</template>

<style scoped>
.sk {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.sk-bar {
  border-radius: 4px;
  background: linear-gradient(90deg, var(--surface-3) 0%, var(--surface-2) 50%, var(--surface-3) 100%);
  background-size: 200% 100%;
  animation: tm-shimmer 1.4s linear infinite;
}

.sk--cards {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(300px, 100%), 1fr));
  gap: 20px;
}

.sk-card {
  border: 1px solid var(--border);
  border-radius: var(--radius-panel);
  background: var(--surface);
  overflow: hidden;
}

.sk-card__cover {
  height: 120px;
  border-radius: 0;
}

.sk-card__body {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 16px;
}

.sk--table {
  gap: 0;
  border: 1px solid var(--border);
  border-radius: var(--radius-panel);
  background: var(--surface);
  overflow: hidden;
}

.sk-row {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 14px 16px;
  border-bottom: 1px solid var(--border);
}

.sk-row:last-child {
  border-bottom: 0;
}

.sk-row--head {
  background: var(--surface-2);
  padding: 10px 16px;
}
</style>
