<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { RULESET_LABELS, formatShortLabel } from '@/utils/labels'

const props = defineProps({
  ruleset: { type: String, default: '' },
  format: { type: String, default: '' },
  size: { type: String, default: 'md' },
})

const { t } = useI18n()
const key = computed(() => (props.ruleset || 'OSU').toLowerCase())
const label = computed(() => RULESET_LABELS[props.ruleset] || props.ruleset || '—')
const formatLabel = computed(() => (props.format ? formatShortLabel(props.format, t) || props.format : ''))
</script>

<template>
  <span class="chips">
    <span class="chip" :class="[`chip--${key}`, `chip--${size}`]">
      <span class="chip__dot" aria-hidden="true" />
      <span>{{ label }}</span>
    </span>
    <span v-if="formatLabel" class="chip chip--format" :class="`chip--${size}`">{{ formatLabel }}</span>
  </span>
</template>

<style scoped>
.chips {
  display: inline-flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
}

.chip {
  --chip-dot: var(--ruleset-osu);
  --chip-bg: var(--ruleset-osu-soft);
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 24px;
  padding: 0 9px 0 7px;
  border-radius: var(--radius-stamp);
  background: var(--chip-bg);
  color: var(--text);
  font-size: 0.75rem;
  font-weight: 600;
  line-height: 1;
  white-space: nowrap;
}

.chip--sm {
  height: 20px;
  font-size: 0.75rem;
}

.chip__dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--chip-dot);
  box-shadow: 0 0 0 2px color-mix(in srgb, var(--chip-dot) 25%, transparent);
}

.chip--osu { --chip-dot: var(--ruleset-osu); --chip-bg: var(--ruleset-osu-soft); }
.chip--taiko { --chip-dot: var(--ruleset-taiko); --chip-bg: var(--ruleset-taiko-soft); }
.chip--catch { --chip-dot: var(--ruleset-catch); --chip-bg: var(--ruleset-catch-soft); }
.chip--mania { --chip-dot: var(--ruleset-mania); --chip-bg: var(--ruleset-mania-soft); }

.chip--format {
  background: transparent;
  border: 1px solid var(--border-strong);
  color: var(--text-secondary);
  padding: 0 8px;
}
</style>
