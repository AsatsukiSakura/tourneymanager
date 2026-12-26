<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  DRAFT_STATUS_KIND,
  DRAFT_STATUS_LABEL_KEYS,
  GAME_STATUS_KIND,
  GAME_STATUS_LABEL_KEYS,
  MATCH_STATUS_KIND,
  MATCH_STATUS_LABEL_KEYS,
  QUALIFIER_SESSION_STATUS_KIND,
  QUALIFIER_SESSION_STATUS_LABEL_KEYS,
  REGISTRATION_STATUS_KIND,
  REGISTRATION_STATUS_LABEL_KEYS,
  TEAM_STATUS_KIND,
  TEAM_STATUS_LABEL_KEYS,
  TOURNAMENT_STATUS_KIND,
  TOURNAMENT_STATUS_LABEL_KEYS,
} from '@/utils/labels'

/**
 * Mono uppercase status stamp. Either pass kind + label directly, or `type` + `status`
 * to resolve them from labels.ts. Text is always present — never colour alone.
 *
 * kind: neutral | accent | signal | live | success | warning | danger | muted
 * type: tournament | registration | team | session | match | game
 */
const props = defineProps({
  kind: { type: String, default: '' },
  label: { type: String, default: '' },
  type: { type: String, default: '' },
  status: { type: String, default: '' },
  pulse: { type: Boolean, default: false },
  dot: { type: Boolean, default: false },
  size: { type: String, default: 'md' },
})

const { t } = useI18n()

const MAPS: Partial<Record<string, [Record<string, string>, Record<string, string>]>> = {
  draft: [DRAFT_STATUS_LABEL_KEYS, DRAFT_STATUS_KIND],
  tournament: [TOURNAMENT_STATUS_LABEL_KEYS, TOURNAMENT_STATUS_KIND],
  registration: [REGISTRATION_STATUS_LABEL_KEYS, REGISTRATION_STATUS_KIND],
  team: [TEAM_STATUS_LABEL_KEYS, TEAM_STATUS_KIND],
  session: [QUALIFIER_SESSION_STATUS_LABEL_KEYS, QUALIFIER_SESSION_STATUS_KIND],
  match: [MATCH_STATUS_LABEL_KEYS, MATCH_STATUS_KIND],
  game: [GAME_STATUS_LABEL_KEYS, GAME_STATUS_KIND],
}

const resolved = computed(() => {
  const map = MAPS[props.type]
  const key = map && props.status ? map[0][props.status] : ''
  const label = props.label || (key ? t(key) : props.status) || '—'
  const kind = props.kind || (map && props.status ? map[1][props.status] : '') || 'neutral'
  return { label, kind }
})

const isLive = computed(() => resolved.value.kind === 'live')
const struck = computed(() => ['WITHDRAWN', 'VOID', 'REPLAYED'].includes(props.status))
</script>

<template>
  <span
    class="stamp"
    :class="[`stamp--${resolved.kind}`, `stamp--${size}`, { 'is-struck': struck }]"
  >
    <span v-if="dot || isLive || pulse" class="stamp__dot" :class="{ 'is-pulse': pulse || isLive }" aria-hidden="true" />
    <span class="stamp__label">{{ resolved.label }}</span>
  </span>
</template>

<style scoped>
.stamp {
  --stamp-fg: var(--text-secondary);
  --stamp-bg: var(--surface-3);
  --stamp-line: var(--border-strong);
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 24px;
  padding: 0 8px;
  border-radius: var(--radius-stamp);
  border: 1px solid var(--stamp-line);
  background: var(--stamp-bg);
  color: var(--stamp-fg);
  font-family: var(--font-mono);
  font-size: 0.75rem;
  font-weight: 600;
  line-height: 1;
  letter-spacing: 0.06em;
  text-transform: uppercase;
  white-space: nowrap;
  vertical-align: middle;
}

.stamp--sm {
  height: 20px;
  padding: 0 6px;
  font-size: 0.75rem;
}

.stamp--lg {
  height: 28px;
  padding: 0 10px;
  font-size: 0.8125rem;
}

.stamp--neutral {
  --stamp-fg: var(--text-secondary);
  --stamp-bg: var(--surface-2);
  --stamp-line: var(--border-strong);
}

.stamp--muted {
  --stamp-fg: var(--text-muted);
  --stamp-bg: transparent;
  --stamp-line: var(--border);
}

.stamp--accent {
  --stamp-fg: var(--accent-text);
  --stamp-bg: var(--accent-subtle);
  --stamp-line: var(--accent-border);
}

.stamp--signal {
  --stamp-fg: var(--text-on-signal);
  --stamp-bg: var(--signal);
  --stamp-line: var(--signal-strong);
}

.stamp--success {
  --stamp-fg: var(--success-text);
  --stamp-bg: var(--success-bg);
  --stamp-line: var(--success-border);
}

.stamp--warning {
  --stamp-fg: var(--warning-text);
  --stamp-bg: var(--warning-bg);
  --stamp-line: var(--warning-border);
}

.stamp--danger {
  --stamp-fg: var(--danger-text);
  --stamp-bg: var(--danger-bg);
  --stamp-line: var(--danger-border);
}

.stamp--live {
  --stamp-fg: var(--live-on-solid);
  --stamp-bg: var(--live-solid);
  --stamp-line: var(--live-solid);
}

.is-struck .stamp__label {
  text-decoration: line-through;
  text-decoration-thickness: 1px;
}

.stamp__dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
  flex: none;
}

.stamp__dot.is-pulse {
  animation: tm-pulse 1.6s ease-in-out infinite;
}
</style>
