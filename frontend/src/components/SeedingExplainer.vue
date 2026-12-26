<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { seedingMethodLabel } from '@/utils/labels'

/** Plain-language definition of the configured seeding method. Never recomputes client-side. */
const props = defineProps({
  method: { type: String, default: 'Z_SCORE' },
  showAll: { type: Boolean, default: false },
})

const { t } = useI18n()

const METHOD_KEYS: Record<string, { formula: string; text: string; tie: string }> = {
  Z_SCORE: {
    formula: 'tournament.seeding.zFormula',
    text: 'tournament.seeding.zText',
    tie: 'tournament.seeding.zTie',
  },
  AVG_RANK: {
    formula: 'tournament.seeding.avgRankFormula',
    text: 'tournament.seeding.avgRankText',
    tie: 'tournament.seeding.avgRankTie',
  },
  TOTAL_SCORE: {
    formula: 'tournament.seeding.totalFormula',
    text: 'tournament.seeding.totalText',
    tie: 'tournament.seeding.totalTie',
  },
}

const list = computed(() => {
  const keys = props.showAll ? Object.keys(METHOD_KEYS) : [props.method in METHOD_KEYS ? props.method : 'Z_SCORE']
  return keys.map((k) => ({
    key: k,
    name: seedingMethodLabel(k, t) || k,
    formula: t(METHOD_KEYS[k].formula),
    text: t(METHOD_KEYS[k].text),
    tie: t(METHOD_KEYS[k].tie),
    current: k === props.method,
  }))
})
</script>

<template>
  <div class="se">
    <div v-for="m in list" :key="m.key" class="se__item" :class="{ 'is-current': m.current }">
      <div class="se__head">
        <span class="tm-eyebrow">{{ m.current ? t('tournament.seeding.currentMethod') : t('tournament.seeding.method') }}</span>
        <strong class="se__name">{{ m.name }}</strong>
      </div>
      <code class="se__formula tm-num">{{ m.formula }}</code>
      <p class="se__text">{{ m.text }}</p>
      <p class="se__tie">{{ m.tie }}</p>
    </div>
    <p class="se__foot">{{ t('tournament.seeding.foot') }}</p>
  </div>
</template>

<style scoped>
.se {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.se__item {
  padding: 14px 16px;
  border: 1px solid var(--border);
  border-radius: var(--radius-panel);
  background: var(--surface-2);
}

.se__item.is-current {
  border-color: var(--accent-border);
  background: var(--accent-subtle);
}

.se__head {
  display: flex;
  align-items: baseline;
  gap: 10px;
  flex-wrap: wrap;
}

.se__name {
  font-weight: 700;
}

.se__formula {
  display: block;
  margin: 8px 0;
  padding: 8px 10px;
  border-radius: var(--radius-control);
  background: var(--surface);
  border: 1px solid var(--border);
  font-size: 0.8125rem;
  overflow-x: auto;
  white-space: nowrap;
}

.se__text {
  font-size: 0.875rem;
  color: var(--text-secondary);
}

.se__tie {
  margin-top: 4px;
  font-size: 0.8125rem;
  color: var(--text-muted);
}

.se__foot {
  font-size: 0.8125rem;
  color: var(--text-muted);
}
</style>
