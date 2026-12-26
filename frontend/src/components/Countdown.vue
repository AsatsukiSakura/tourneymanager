<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { formatDateTime, parseShanghai } from '@/utils/format'

/**
 * Mono tabular countdown to a backend (Asia/Shanghai) datetime.
 * Emits `done` once when the target passes.
 */
const props = defineProps({
  target: { type: [String, Date, null], default: null },
  label: { type: String, default: '' },
  showAbsolute: { type: Boolean, default: true },
  compact: { type: Boolean, default: false },
})
const emit = defineEmits<{ done: [] }>()

const { t } = useI18n()
const now = ref(Date.now())
let timer: ReturnType<typeof setTimeout> | undefined
let fired = false

const targetDate = computed(() => parseShanghai(props.target))
const remaining = computed(() => (targetDate.value ? targetDate.value.getTime() - now.value : null))

const parts = computed(() => {
  const ms = remaining.value
  if (ms === null) return null
  const total = Math.max(0, Math.floor(ms / 1000))
  return {
    d: Math.floor(total / 86400),
    h: Math.floor((total % 86400) / 3600),
    m: Math.floor((total % 3600) / 60),
    s: total % 60,
  }
})

const pad = (n: number) => String(n).padStart(2, '0')
const text = computed(() => {
  const p = parts.value
  if (!p) return '—'
  if (p.d > 0) return `${p.d}d ${pad(p.h)}h ${pad(p.m)}m`
  return `${pad(p.h)}:${pad(p.m)}:${pad(p.s)}`
})
const absolute = computed(() => (props.target ? `${formatDateTime(props.target)} UTC+8` : ''))
const ariaText = computed(() => {
  const p = parts.value
  if (!p) return t('common.countdownUndefined')
  return t('common.countdownAria', { label: props.label ? `${props.label} ` : '', d: p.d, h: p.h, m: p.m })
})

function tick() {
  now.value = Date.now()
  if (!fired && remaining.value !== null && remaining.value <= 0) {
    fired = true
    emit('done')
  }
}

onMounted(() => {
  tick()
  timer = setInterval(tick, 1000)
})
onBeforeUnmount(() => {
  if (timer) clearInterval(timer)
})
watch(
  () => props.target,
  () => {
    fired = false
    tick()
  },
)
</script>

<template>
  <span class="cd" :class="{ 'cd--compact': compact }" :aria-label="ariaText" role="timer">
    <span v-if="label" class="cd__label tm-eyebrow">{{ label }}</span>
    <span class="cd__value tm-num" aria-hidden="true">{{ text }}</span>
    <span v-if="showAbsolute && absolute && !compact" class="cd__abs tm-num" aria-hidden="true">{{ absolute }}</span>
  </span>
</template>

<style scoped>
.cd {
  display: inline-flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.cd--compact {
  flex-direction: row;
  align-items: baseline;
  gap: 8px;
}

.cd__value {
  font-size: 1.25rem;
  font-weight: 700;
  line-height: 1;
  color: var(--text);
  white-space: nowrap;
}

.cd--compact .cd__value {
  font-size: 0.875rem;
}

.cd__abs {
  font-size: 0.75rem;
  color: var(--text-muted);
}
</style>
