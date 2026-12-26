<script setup lang="ts">
import { computed } from 'vue'

/**
 * Deterministic generative cover (no stock art). Pattern chosen by seed % 4:
 * 0 seed dot-grid · 1 ticket stripes · 2 bracket zigzag · 3 arc ticks.
 */
const props = defineProps({
  seed: { type: [Number, String], default: 0 },
  label: { type: String, default: '' },
})

const n = computed(() => {
  const num = Number(props.seed)
  if (Number.isFinite(num)) return Math.abs(Math.floor(num))
  return String(props.seed)
    .split('')
    .reduce((a, c) => a + c.charCodeAt(0), 0)
})
const variant = computed(() => n.value % 4)
const uid = computed(() => `cv${n.value}`)

const dots = computed(() => {
  const out = []
  for (let y = 0; y < 8; y++) {
    for (let x = 0; x < 24; x++) {
      const v = (x * 7 + y * 13 + n.value * 3) % 11
      out.push({ x: 12 + x * 17, y: 12 + y * 17, r: v === 0 ? 4 : v < 3 ? 2.6 : 1.4, hot: v === 0 })
    }
  }
  return out
})

const zig = computed(() => {
  const rows = []
  const cols = 5
  for (let c = 0; c < cols; c++) {
    const count = 2 ** (cols - c - 1)
    const pitch = 140 / count
    for (let i = 0; i < count; i++) {
      const y = pitch / 2 + i * pitch
      rows.push({ x: 20 + c * 80, y, w: 46, next: c < cols - 1, pair: i % 2 === 0 ? 1 : -1, pitch })
    }
  }
  return rows
})
</script>

<template>
  <svg
    class="cover"
    viewBox="0 0 420 140"
    preserveAspectRatio="xMidYMid slice"
    :role="label ? 'img' : undefined"
    :aria-label="label || undefined"
    :aria-hidden="label ? undefined : 'true'"
    focusable="false"
  >
    <rect width="420" height="140" class="cover__bg" />
    <g v-if="variant === 0">
      <circle v-for="(d, i) in dots" :key="i" :cx="d.x" :cy="d.y" :r="d.r" :class="d.hot ? 'f-signal' : 'f-ink'" />
      <rect x="292" y="22" width="96" height="96" class="s-accent" fill="none" stroke-width="2" />
    </g>
    <g v-else-if="variant === 1">
      <defs>
        <pattern :id="`${uid}-st`" width="14" height="14" patternUnits="userSpaceOnUse" patternTransform="rotate(-45)">
          <rect width="5" height="14" class="f-ink-soft" />
        </pattern>
      </defs>
      <rect width="420" height="140" :fill="`url(#${uid}-st)`" />
      <path d="M40 34h190l16 16v56H40z" class="f-accent" />
      <path d="M260 34h120l0 72H260z" class="f-bg" />
      <rect x="260" y="34" width="120" height="72" class="s-signal" fill="none" stroke-width="2" stroke-dasharray="6 5" />
      <circle cx="320" cy="70" r="10" class="f-signal" />
    </g>
    <g v-else-if="variant === 2">
      <g v-for="(r, i) in zig" :key="i">
        <rect :x="r.x" :y="r.y - 5" :width="r.w" height="10" rx="2" :class="i % 5 === 0 ? 'f-accent' : 'f-ink-soft'" />
        <path
          v-if="r.next"
          :d="`M${r.x + r.w} ${r.y} h14 v${(r.pair * r.pitch) / 2} h20`"
          fill="none"
          class="s-ink"
          stroke-width="1.5"
        />
      </g>
      <circle cx="398" cy="70" r="7" class="f-signal" />
    </g>
    <g v-else>
      <g v-for="i in 7" :key="i">
        <circle
          cx="420"
          cy="140"
          :r="40 + i * 26"
          fill="none"
          :class="i === 3 ? 's-signal' : i === 5 ? 's-accent' : 's-ink'"
          :stroke-width="i === 3 || i === 5 ? 3 : 1.2"
          :stroke-dasharray="i % 2 ? '2 8' : '1 0'"
        />
      </g>
      <g v-for="i in 18" :key="`t${i}`">
        <rect :x="24 + i * 12" y="104" width="2" :height="i % 4 === 0 ? 18 : 9" class="f-ink" />
      </g>
    </g>
  </svg>
</template>

<style scoped>
.cover {
  display: block;
  width: 100%;
  height: 100%;
}

.cover__bg { fill: var(--cover-bg); }
.f-bg { fill: var(--cover-bg); }
.f-ink { fill: var(--cover-ink); opacity: 0.32; }
.f-ink-soft { fill: var(--cover-ink); opacity: 0.12; }
.f-accent { fill: var(--cover-accent); }
.f-signal { fill: var(--cover-signal); }
.s-ink { stroke: var(--cover-ink); opacity: 0.35; }
.s-accent { stroke: var(--cover-accent); }
.s-signal { stroke: var(--cover-signal); }
</style>
