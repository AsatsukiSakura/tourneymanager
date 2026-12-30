<script setup lang="ts">
import type { IcpcCellResult } from '@/api/types'
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { icpcCellStatusLabel } from '@/utils/labels'
import { cellLines } from './icpcUi'

const props = withDefaults(
  defineProps<{
    cell: IcpcCellResult
    solversRequired: number
    interactive: boolean
    teamName: string
    problemCode: string
    changed?: boolean
  }>(),
  {
    changed: false,
  },
)

const emit = defineEmits<{ select: [] }>()

const { t: tr } = useI18n()

const display = computed(() => cellLines(props.cell, props.solversRequired))

const stateClass = computed(() => {
  switch (props.cell.cellStatus) {
    case 'FIRST_BLOOD':
      return 'icpc-cell--fb ticket'
    case 'SOLVED':
      return 'icpc-cell--solved'
    case 'PARTIAL':
      return 'icpc-cell--partial'
    case 'FROZEN_PENDING':
      return 'icpc-cell--frozen'
    case 'ATTEMPTED':
      return display.value.isSafeMissOnly ? 'icpc-cell--safe' : 'icpc-cell--wrong'
    case 'UNATTEMPTED':
    default:
      return 'icpc-cell--empty'
  }
})

const ariaLabel = computed(() => {
  const base = `${props.teamName} · ${props.problemCode} · ${icpcCellStatusLabel(props.cell.cellStatus, tr)}`
  const c = props.cell
  if (c.cellStatus === 'FIRST_BLOOD' || c.cellStatus === 'SOLVED') {
    return tr('icpc.cellAriaSolved', {
      base,
      min: c.solveMinute ?? 0,
      wrong: c.wrongAttempts,
    })
  }
  if (c.cellStatus === 'FROZEN_PENDING') {
    return tr('icpc.cellAriaFrozen', {
      base,
      pending: c.pendingFrozenCount,
    })
  }
  if (c.cellStatus === 'PARTIAL') {
    return tr('icpc.cellAriaPartial', {
      base,
      pass: c.passCount,
      req: props.solversRequired,
    })
  }
  if (c.cellStatus === 'ATTEMPTED') {
    return tr('icpc.cellAriaAttempted', {
      base,
      wrong: c.wrongAttempts,
      near: c.nearMissAttempts,
    })
  }
  return base
})

const cellStyle = computed(() =>
  props.cell.cellStatus === 'PARTIAL' ? { '--pct': display.value.progressPct } : undefined,
)
</script>

<template>
  <button
    v-if="interactive"
    type="button"
    class="icpc-cell-btn"
    :class="{ 'is-fb': cell.cellStatus === 'FIRST_BLOOD', 'is-empty': cell.cellStatus === 'UNATTEMPTED' }"
    :aria-label="ariaLabel"
    @click="emit('select')"
  >
    <span class="icpc-cell" :class="[stateClass, { 'is-changed': changed }]" :style="cellStyle">
      <span v-if="cell.cellStatus === 'FIRST_BLOOD'" class="sr-only">{{ tr('icpc.firstBlood') }}</span>
      <span class="icpc-cell__l1 tm-num">{{ display.line1 || '\u00A0' }}</span>
      <span class="icpc-cell__l2 tm-num">{{ display.line2 || '\u00A0' }}</span>
    </span>
  </button>

  <span v-else class="icpc-cell-static" :aria-label="ariaLabel">
    <span class="icpc-cell" :class="[stateClass, { 'is-changed': changed }]" :style="cellStyle">
      <span class="icpc-cell__l1 tm-num">{{ display.line1 || '\u00A0' }}</span>
      <span class="icpc-cell__l2 tm-num">{{ display.line2 || '\u00A0' }}</span>
    </span>
  </span>
</template>

<style scoped>
.icpc-cell-btn,
.icpc-cell-static {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  padding: 0;
  border: 0;
  background: transparent;
  width: 100%;
  height: 100%;
}

.icpc-cell-btn {
  cursor: pointer;
}

.icpc-cell-btn:focus-visible {
  outline: none;
}

.icpc-cell-btn:focus-visible .icpc-cell {
  outline: 2px solid var(--focus);
  outline-offset: 1px;
}

.icpc-cell-btn.is-fb:focus-visible .icpc-cell {
  outline: none;
  box-shadow: inset 0 0 0 2px var(--focus-offset), inset 0 0 0 4px var(--focus);
}

.icpc-cell {
  position: relative;
  width: 56px;
  height: 40px;
  margin: 0 auto;
  display: grid;
  place-content: center;
  gap: 3px;
  border-radius: var(--radius-stamp);
  border: 1px solid transparent;
  text-align: center;
  overflow: hidden;
  transition: opacity var(--dur-2) var(--ease-out), border-color var(--dur-1) var(--ease-out),
    background-color var(--dur-1) var(--ease-out);
}

.icpc-cell__l1 {
  font-size: 0.875rem;
  font-weight: 700;
  line-height: 1;
}

.icpc-cell__l2 {
  font-size: 0.75rem;
  font-weight: 500;
  line-height: 1;
}

/* 1. FIRST_BLOOD */
.icpc-cell--fb {
  border-radius: 0;
  background: var(--signal);
  border-color: var(--signal-strong);
  color: var(--text-on-signal);
}

/* 2. SOLVED */
.icpc-cell--solved {
  background: var(--success-bg);
  border-color: var(--success-border);
  color: var(--success-text);
}

/* 3. PARTIAL (osu! ICPC partial distinct solvers passed) */
.icpc-cell--partial {
  background: var(--accent-subtle);
  border-color: var(--accent-border);
  color: var(--accent-text);
}

.icpc-cell--partial::after {
  content: '';
  position: absolute;
  left: 0;
  bottom: 0;
  height: 3px;
  width: calc(var(--pct, 0) * 1%);
  background: var(--accent);
  transition: width var(--dur-2) var(--ease-out);
}

/* 4. FROZEN_PENDING */
.icpc-cell--frozen {
  background: var(--warning-bg);
  border: 1px dashed var(--warning-border);
  color: var(--warning-text);
}

/* 5a. ATTEMPTED with penalty attempts */
.icpc-cell--wrong {
  background: var(--danger-bg);
  border-color: var(--danger-border);
  color: var(--danger-text);
}

/* 5b. ATTEMPTED safe-miss only (0 penalty) */
.icpc-cell--safe {
  background: var(--surface-2);
  border: 1px dashed var(--border-control);
  color: var(--text-secondary);
}

/* 6. UNATTEMPTED */
.icpc-cell--empty {
  background: transparent;
  border-color: transparent;
  color: var(--text-disabled);
}

.icpc-cell-btn:hover .icpc-cell:not(.icpc-cell--fb) {
  border-color: var(--border-control);
}

.icpc-cell-btn.is-empty:hover .icpc-cell--empty {
  background: var(--surface-2);
  border-color: var(--border-strong);
}

.icpc-cell.is-changed {
  box-shadow: 0 0 0 2px var(--focus);
}

@media (max-width: 767px) {
  .icpc-cell {
    width: 48px;
    height: 38px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .icpc-cell,
  .icpc-cell--partial::after {
    transition: none;
  }
}
</style>
