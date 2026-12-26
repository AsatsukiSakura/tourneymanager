<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import TmIcon from './TmIcon.vue'

const props = defineProps({
  status: { type: String, default: 'DRAFT' },
})

const { t } = useI18n()

const STEP_DEFS = [
  { key: 'DRAFT', labelKey: 'tournament.lifecycle.draft', en: 'DRAFT' },
  { key: 'REGISTRATION', labelKey: 'tournament.lifecycle.registration', en: 'REGISTRATION' },
  { key: 'QUALIFIERS', labelKey: 'tournament.lifecycle.qualifiers', en: 'QUALIFIERS' },
  { key: 'BRACKET', labelKey: 'tournament.lifecycle.bracket', en: 'BRACKET' },
  { key: 'COMPLETED', labelKey: 'tournament.lifecycle.completed', en: 'COMPLETED' },
]

const archived = computed(() => props.status === 'ARCHIVED')
const currentIndex = computed(() => {
  if (archived.value) return STEP_DEFS.length
  const i = STEP_DEFS.findIndex((s) => s.key === props.status)
  return i === -1 ? 0 : i
})
const steps = computed(() =>
  STEP_DEFS.map((s, i) => ({
    ...s,
    label: t(s.labelKey),
    state: i < currentIndex.value ? 'done' : i === currentIndex.value ? 'current' : 'todo',
    n: String(i + 1).padStart(2, '0'),
  })),
)
</script>

<template>
  <div class="ls">
    <ol class="ls__list" :aria-label="t('tournament.lifecycle.aria')">
      <li
        v-for="s in steps"
        :key="s.key"
        class="ls__step"
        :class="`is-${s.state}`"
        :aria-current="s.state === 'current' ? 'step' : undefined"
      >
        <span class="ls__node" aria-hidden="true">
          <TmIcon v-if="s.state === 'done'" name="check" :size="14" :stroke="2.25" />
          <span v-else class="tm-num">{{ s.n }}</span>
        </span>
        <span class="ls__text">
          <span class="ls__label">{{ s.label }}</span>
          <span class="ls__en">{{ s.en }}</span>
        </span>
        <span class="sr-only">{{ s.state === 'done' ? t('tournament.lifecycle.stateDone') : s.state === 'current' ? t('tournament.lifecycle.stateCurrent') : t('tournament.lifecycle.stateTodo') }}</span>
      </li>
    </ol>
    <p v-if="archived" class="ls__archived">{{ t('tournament.lifecycle.archivedNote') }}</p>
  </div>
</template>

<style scoped>
.ls__list {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 0;
  counter-reset: none;
}

.ls__step {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding-right: 8px;
  min-width: 0;
}

.ls__step::after {
  content: '';
  position: absolute;
  top: 15px;
  left: 36px;
  right: 6px;
  height: 2px;
  background: var(--border-strong);
}

.ls__step:last-child::after {
  display: none;
}

.ls__step.is-done::after {
  background: var(--accent);
}

.ls__node {
  position: relative;
  z-index: 1;
  display: grid;
  place-items: center;
  width: 32px;
  height: 32px;
  border-radius: 50%;
  border: 2px solid var(--border-strong);
  background: var(--surface);
  color: var(--text-muted);
  font-size: 0.75rem;
  font-weight: 700;
}

.is-done .ls__node {
  border-color: var(--accent);
  background: var(--accent);
  color: var(--text-on-accent);
}

.is-current .ls__node {
  border-color: var(--text);
  background: var(--signal);
  color: var(--text-on-signal);
}

.ls__text {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.ls__label {
  font-weight: 600;
  font-size: 0.875rem;
}

.is-todo .ls__label {
  color: var(--text-muted);
}

.ls__en {
  font-family: var(--font-mono);
  font-size: 0.75rem;
  letter-spacing: 0.06em;
  color: var(--text-muted);
  overflow: hidden;
  text-overflow: ellipsis;
}

.ls__archived {
  margin-top: 14px;
  font-size: 0.8125rem;
  color: var(--text-muted);
}

@media (max-width: 640px) {
  .ls__list {
    grid-template-columns: 1fr;
    gap: 14px;
  }

  .ls__step {
    flex-direction: row;
    align-items: center;
    gap: 12px;
  }

  .ls__step::after {
    top: 34px;
    left: 15px;
    right: auto;
    width: 2px;
    height: 14px;
  }
}
</style>
