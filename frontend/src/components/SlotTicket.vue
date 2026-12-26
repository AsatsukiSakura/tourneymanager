<script setup lang="ts">
import type { PropType } from 'vue'
import { computed } from 'vue'
import { SLOT_NAMES, categoryFromLabel } from '@/utils/labels'

/** Solid two-letter mappool slot ticket (NM/HD/HR/DT/FM/TB), identical in every surface. */
const props = defineProps({
  category: { type: String as PropType<string | null>, default: '' },
  label: { type: String, default: '' },
  orderIndex: { type: [Number, String], default: null },
  size: { type: String, default: 'md' },
  showIndex: { type: Boolean, default: true },
})

const cat = computed(() => (props.category || categoryFromLabel(props.label) || 'NM').toUpperCase())
const text = computed(() => {
  if (props.label) return props.label
  if (cat.value === 'TB' || !props.showIndex || props.orderIndex === null || props.orderIndex === undefined) return cat.value
  return `${cat.value}${props.orderIndex}`
})
const aria = computed(() => {
  const name = SLOT_NAMES[cat.value] || cat.value
  const idx = text.value.replace(/^[A-Z]+/, '')
  return idx ? `${name} ${idx}` : name
})
</script>

<template>
  <span class="slot" :class="[`slot--${cat.toLowerCase()}`, `slot--${size}`]" :aria-label="aria" role="img">
    <span aria-hidden="true">{{ text }}</span>
  </span>
</template>

<style scoped>
.slot {
  display: inline-grid;
  place-items: center;
  min-width: 32px;
  height: 24px;
  padding: 0 6px;
  font-family: var(--font-mono);
  font-weight: 700;
  font-size: 0.75rem;
  line-height: 1;
  letter-spacing: 0.02em;
  font-variant-numeric: tabular-nums;
  border-radius: 2px;
  clip-path: polygon(0 0, calc(100% - 5px) 0, 100% 5px, 100% 100%, 0 100%);
  flex: none;
  white-space: nowrap;
}

.slot--sm {
  min-width: 26px;
  height: 20px;
  padding: 0 4px;
  font-size: 0.75rem;
}

.slot--lg {
  min-width: 44px;
  height: 32px;
  padding: 0 8px;
  font-size: 0.875rem;
  clip-path: polygon(0 0, calc(100% - 7px) 0, 100% 7px, 100% 100%, 0 100%);
}

.slot--nm { background: var(--slot-nm); color: var(--slot-nm-fg); }
.slot--hd { background: var(--slot-hd); color: var(--slot-hd-fg); }
.slot--hr { background: var(--slot-hr); color: var(--slot-hr-fg); }
.slot--dt { background: var(--slot-dt); color: var(--slot-dt-fg); }
.slot--fm { background: var(--slot-fm); color: var(--slot-fm-fg); }
.slot--tb {
  background: var(--slot-tb);
  color: var(--slot-tb-fg);
  box-shadow: inset 0 0 0 1px var(--slot-tb-ring);
}
</style>
