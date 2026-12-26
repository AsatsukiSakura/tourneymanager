<script setup lang="ts">
import type { PropType } from 'vue'
import type { TournamentSummary } from '@/api/types'
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import CoverPattern from './CoverPattern.vue'
import RulesetChip from './RulesetChip.vue'
import StatusStamp from './StatusStamp.vue'
import TmIcon from './TmIcon.vue'
import { formatDate, formatNumber, hasCjk } from '@/utils/format'

const props = defineProps({
  tournament: { type: Object as PropType<TournamentSummary>, required: true },
  featured: { type: Boolean, default: false },
})

const { t: tr } = useI18n()
const t = computed(() => props.tournament)
const isTeam = computed(() => t.value.format === 'TEAM_PREMADE' || t.value.format === 'TEAM_DRAFT')
const isDraftFormat = computed(() => t.value.format === 'TEAM_DRAFT')
const countLabel = computed(() => {
  if (isDraftFormat.value && !(t.value.approvedTeamCount > 0)) {
    return t.value.entrantCount > 0 ? tr('common.playersCount') : tr('common.entriesCount')
  }
  return isTeam.value ? tr('common.teamsCount') : tr('common.playersCount')
})
const count = computed(() => {
  if (isDraftFormat.value && !(t.value.approvedTeamCount > 0)) {
    return t.value.entrantCount > 0 ? t.value.entrantCount : t.value.registrationCount ?? 0
  }
  if (isTeam.value) return t.value.approvedTeamCount ?? t.value.entrantCount ?? 0
  return t.value.entrantCount ?? 0
})
const to = computed(() => ({ name: 'tournament-overview', params: { id: String(t.value.id) } }))
</script>

<template>
  <RouterLink :to="to" class="tc" :class="{ 'tc--featured': featured }" :aria-label="tr('home.cardAria', { name: t.name })">
    <div class="tc__cover">
      <CoverPattern :seed="t.id" />
      <div class="tc__stamp">
        <StatusStamp type="tournament" :status="t.status" />
      </div>
      <span class="tc__id tm-num" aria-hidden="true">#{{ String(t.id).padStart(3, '0') }}</span>
    </div>
    <div class="tc__body">
      <RulesetChip :ruleset="t.ruleset" :format="t.format" size="sm" />
      <h3 class="tc__name" :class="{ 'has-cjk': hasCjk(t.name) }">{{ t.name }}</h3>
      <p v-if="t.description" class="tc__desc">{{ t.description }}</p>
      <div class="tc__meta">
        <span class="tc__meta-item">
          <TmIcon name="calendar" :size="14" />
          <span class="tm-num">{{ t.startDate ? formatDate(t.startDate) : tr('home.dateTbd') }}</span>
        </span>
        <span class="tc__meta-item">
          <TmIcon :name="isTeam ? 'users' : 'user'" :size="14" />
          <span><span class="tm-num">{{ formatNumber(count, '0') }}</span> {{ countLabel }}</span>
        </span>
        <span v-if="t.creatorName" class="tc__meta-item tc__host">by {{ t.creatorName }}</span>
      </div>
    </div>
  </RouterLink>
</template>

<style scoped>
.tc {
  display: flex;
  flex-direction: column;
  min-width: 0;
  border: 1px solid var(--border);
  border-radius: var(--radius-panel);
  background: var(--surface);
  color: var(--text);
  overflow: hidden;
  box-shadow: var(--shadow-xs);
  transition: transform var(--dur-2) var(--ease-out), box-shadow var(--dur-2) var(--ease-out),
    border-color var(--dur-2) var(--ease-out);
}

.tc:hover {
  text-decoration: none;
  transform: translateY(-2px);
  box-shadow: var(--shadow-pop);
  border-color: var(--border-strong);
}

.tc:focus-visible {
  outline: 2px solid var(--focus);
  outline-offset: 3px;
}

.tc--featured {
  box-shadow: var(--shadow-pop);
}

.tc__cover {
  position: relative;
  height: 112px;
  background: var(--cover-bg);
}

.tc__stamp {
  position: absolute;
  left: 12px;
  bottom: 12px;
}

.tc__id {
  position: absolute;
  top: 10px;
  right: 12px;
  font-size: 0.75rem;
  font-weight: 600;
  color: var(--cover-ink);
  opacity: 0.8;
}

.tc__body {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 16px 16px 18px;
  flex: 1;
  min-width: 0;
}

.tc__name {
  font-size: 1.125rem;
  font-weight: 700;
  line-height: 1.3;
  letter-spacing: -0.01em;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  overflow-wrap: anywhere;
}

.tc__name.has-cjk {
  letter-spacing: normal;
}

.tc__desc {
  font-size: 0.8125rem;
  color: var(--text-muted);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  overflow-wrap: anywhere;
}

.tc__meta {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 14px;
  margin-top: auto;
  padding-top: 10px;
  border-top: 1px solid var(--border);
  font-size: 0.8125rem;
  color: var(--text-secondary);
}

.tc__meta-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.tc__host {
  color: var(--text-muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 100%;
}
</style>
