<script setup lang="ts">
defineProps({
  size: { type: Number, default: 32 },
  wordmark: { type: Boolean, default: true },
})
</script>

<template>
  <span class="brand" :style="{ '--brand-size': `${size}px` }">
    <svg class="brand__tile" :width="size" :height="size" viewBox="0 0 32 32" aria-hidden="true" focusable="false">
      <path class="brand__fill" d="M0 0h24l8 8v24H0z" />
      <path
        class="brand__glyph"
        d="M7 9.5h6.5v5M7 22.5h6.5v-5M13.5 16H21"
        fill="none"
        stroke-width="2.5"
        stroke-linecap="round"
        stroke-linejoin="round"
      />
      <circle class="brand__node" cx="24" cy="16" r="2.75" />
    </svg>
    <span v-if="wordmark" class="brand__word">
      <span>TOURNEY</span>
      <span class="brand__word-b">MANAGER</span>
    </span>
  </span>
</template>

<style scoped>
.brand {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  color: var(--text);
}

.brand__tile {
  flex: none;
}

.brand__fill {
  fill: var(--accent);
}

.brand__glyph {
  stroke: var(--text-on-accent);
}

.brand__node {
  fill: var(--signal);
}

html.dark .brand__fill {
  fill: var(--signal);
}

html.dark .brand__glyph {
  stroke: var(--text-on-signal);
}

html.dark .brand__node {
  fill: var(--accent);
}

.brand__word {
  display: inline-flex;
  flex-direction: column;
  font-weight: 800;
  font-stretch: 120%;
  text-transform: uppercase;
  letter-spacing: -0.01em;
  font-size: 0.8125rem;
  line-height: 0.95;
}

.brand__word-b {
  color: var(--text-secondary);
}
</style>
