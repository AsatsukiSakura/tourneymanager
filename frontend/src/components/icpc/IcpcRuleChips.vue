<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { compactScore } from './icpcUi'
import { formatNumber } from '@/utils/format'

const props = defineProps<{
  pass: number
  penalty: number
  penaltyMinutes: number
  solvers: number
  maxPerRoom: number
}>()

const { t: tr } = useI18n()

const chips = computed(() => {
  const passShort = compactScore(props.pass)
  const penShort = compactScore(props.penalty)
  const passFmt = formatNumber(props.pass)
  const penFmt = formatNumber(props.penalty)
  return [
    {
      key: 'pass',
      dot: 'pass',
      label: `${passShort} PASS`,
      title: tr('icpc.rule.passTip', { score: passFmt }),
    },
    {
      key: 'safe',
      dot: 'safe',
      label: `${penShort}–${passShort} SAFE`,
      title: tr('icpc.rule.safeTip', { low: penFmt, high: passFmt }),
    },
    {
      key: 'penalty',
      dot: 'penalty',
      label: `<${penShort} +${props.penaltyMinutes}m`,
      title: tr('icpc.rule.penaltyTip', { score: penFmt, minutes: props.penaltyMinutes }),
    },
    {
      key: 'solvers',
      dot: 'solvers',
      label: `${props.solvers} SOLVERS`,
      title: tr('icpc.rule.solversTip', { n: props.solvers }),
    },
    {
      key: 'room',
      dot: 'room',
      label: `${props.maxPerRoom}/ROOM`,
      title: tr('icpc.rule.roomTip', { n: props.maxPerRoom }),
    },
  ]
})
</script>

<template>
  <ul class="icpc-rules" :aria-label="tr('icpc.rulesAria')">
    <li v-for="chip in chips" :key="chip.key" class="icpc-rules__chip tm-num" :title="chip.title">
      <span class="icpc-rules__dot" :class="`icpc-rules__dot--${chip.dot}`" aria-hidden="true" />
      <span>{{ chip.label }}</span>
    </li>
  </ul>
</template>

<style scoped>
.icpc-rules {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
}

.icpc-rules__chip {
  flex: none;
  height: 24px;
  padding: 0 8px;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  border: 1px solid var(--border);
  border-radius: var(--radius-stamp);
  background: var(--surface-2);
  color: var(--text-secondary);
  font-family: var(--font-mono);
  font-size: 0.75rem;
  font-weight: 600;
  line-height: 1;
  text-transform: uppercase;
  letter-spacing: 0.06em;
  white-space: nowrap;
}

.icpc-rules__dot {
  width: 6px;
  height: 6px;
  border-radius: 1px;
  flex: none;
}

.icpc-rules__dot--pass {
  background: var(--success);
}

.icpc-rules__dot--safe {
  background: var(--text-muted);
}

.icpc-rules__dot--penalty {
  background: var(--danger);
}

.icpc-rules__dot--solvers {
  background: var(--accent);
}

.icpc-rules__dot--room {
  background: var(--warning);
}
</style>
