<script setup lang="ts">
import type { ApiError } from '@/api/client'
import type { MatchDetail, TournamentDetail } from '@/api/types'
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'
import { matches as matchesApi, tournaments as tournamentsApi, toApiError } from '@/api'
import { usePolling } from '@/composables/usePolling'
import { useAuthStore } from '@/stores/auth'
import { groupSlotsByCategory } from '@/utils/labels'
import MatchSummaryHeader from '@/components/MatchSummaryHeader.vue'
import GameResultList from '@/components/GameResultList.vue'
import BanPickLog from '@/components/BanPickLog.vue'
import BeatmapCard from '@/components/BeatmapCard.vue'
import SectionHeading from '@/components/SectionHeading.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'

const { t, locale } = useI18n()
const route = useRoute()
const auth = useAuthStore()
const tid = ref(String(route.params.id))
const mid = ref(String(route.params.matchId))

const match = ref<MatchDetail | null>(null)
const tournament = ref<TournamentDetail | null>(null)
const loading = ref(true)
const error = ref<Pick<ApiError, 'status' | 'code' | 'message'> | null>(null)
const lastUpdated = ref<Date | null>(null)

let loadVersion = 0
async function load({ silent = false } = {}) {
  const version = ++loadVersion
  if (!silent) loading.value = true
  try {
    const m = await matchesApi.get(mid.value)
    if (version !== loadVersion) return
    if (String(m?.id) !== mid.value || String(m.tournamentId) !== tid.value) {
      error.value = { status: 404, code: 'NOT_FOUND', message: t('match.notInTournament') }
      match.value = null
    } else {
      match.value = m
      error.value = null
      lastUpdated.value = new Date()
    }
  } catch (e) {
    if (version !== loadVersion) return
    const err = toApiError(e)
    if (err.code === 'ABORTED') return
    if (!silent || !match.value) error.value = err
  } finally {
    if (version === loadVersion) loading.value = false
  }
}

async function loadTournament() {
  try {
    tournament.value = await tournamentsApi.get(tid.value)
  } catch {
    tournament.value = null
  }
}

load()
loadTournament()

usePolling(
  () => {
    if (match.value && match.value.status === 'LIVE') return load({ silent: true })
  },
  15000,
  { immediate: false },
)

const pool = computed(() => (match.value?.mappool && match.value.mappool.published !== false ? match.value.mappool : null))
const poolGroups = computed(() => groupSlotsByCategory(pool.value?.slots || []))
const playedSlotIds = computed(() => new Set((match.value?.games || []).filter((g) => g.status === 'ACTIVE').map((g) => g.slotId)))
const canReferee = computed(() => {
  const perms = tournament.value?.myPermissions || []
  return perms.includes('match') || auth.hasRole(tid.value, ['HOST', 'ADMIN', 'REFEREE'])
})
const clock = computed(() => {
  const d = lastUpdated.value
  if (!d) return ''
  return d.toLocaleTimeString(locale.value, { hour12: false })
})
</script>

<template>
  <div class="md container container--wide page-section">
    <nav class="md__crumbs" :aria-label="t('common.breadcrumb')">
      <RouterLink :to="{ name: 'tournament-bracket', params: { id: tid } }" class="md__back">
        <TmIcon name="arrowLeft" :size="16" />
        <span>{{ tournament?.name || t('match.backToBracket') }}</span>
      </RouterLink>
      <span class="tm-muted" aria-hidden="true">/</span>
      <span class="tm-num tm-muted">MATCH {{ match?.matchNumber ?? mid }}</span>
    </nav>

    <LoadingSkeleton v-if="loading && !match" variant="block" :height="220" />
    <template v-else-if="error && !match">
      <EmptyState
        v-if="error.status === 404"
        icon="search"
        :title="t('match.notFoundTitle')"
        :description="t('match.notFoundDesc')"
      >
        <TmButton variant="primary" :to="{ name: 'tournament-bracket', params: { id: tid } }">{{ t('match.backToBracket') }}</TmButton>
      </EmptyState>
      <ErrorState v-else :title="t('match.loadError')" :error="error" @retry="load()" />
    </template>

    <template v-else-if="match">
      <div class="md__toolbar">
        <span v-if="match.status === 'LIVE'" class="tm-xs tm-muted tm-num">{{ t('match.autoRefresh', { time: clock }) }}</span>
        <TmButton
          v-if="canReferee"
          variant="secondary"
          size="sm"
          icon-left="console"
          :to="{ name: 'console-referee', params: { id: tid, matchId: mid } }"
        >
          {{ t('match.refereeDesk') }}
        </TmButton>
      </div>

      <MatchSummaryHeader :match="match" />

      <p v-if="match.notes" class="md__notes panel panel--pad panel--quiet">{{ match.notes }}</p>

      <div class="md__grid">
        <section class="md__games">
          <SectionHeading index="01" :eyebrow="t('match.gamesEyebrow')" :title="t('match.gamesTitle')" :level="2" />
          <GameResultList :games="match.games || []" :entrant1="match.entrant1" :entrant2="match.entrant2" />
        </section>
        <section class="md__bp">
          <SectionHeading index="02" :eyebrow="t('match.bpEyebrow')" :title="t('match.bpTitle')" :level="2" />
          <BanPickLog :ban-picks="match.banPicks || []" :entrant1="match.entrant1" :entrant2="match.entrant2" />
        </section>
      </div>

      <section class="md__pool">
        <SectionHeading index="03" :eyebrow="t('match.poolEyebrow')" :title="pool?.name || t('match.poolFallback')" :level="2" />
        <div v-if="!pool" class="md__locked">
          <TmIcon name="lock" :size="20" />
          <span>{{ t('match.poolUnpublished') }}</span>
        </div>
        <EmptyState v-else-if="!poolGroups.length" compact icon="music" :title="t('match.poolEmpty')" />
        <div v-else class="md__poolgrid">
          <BeatmapCard
            v-for="s in poolGroups.flatMap((g) => g.slots)"
            :key="s.id"
            :beatmap="s"
            density="compact"
            :highlighted="playedSlotIds.has(s.id)"
          />
        </div>
      </section>
    </template>
  </div>
</template>

<style scoped>
.md {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.md__crumbs {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  font-size: 0.875rem;
}

.md__back {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-weight: 600;
  min-width: 0;
  overflow-wrap: anywhere;
}

.md__toolbar {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 12px;
  flex-wrap: wrap;
  min-height: 0;
}

.md__toolbar:empty {
  display: none;
}

.md__notes {
  white-space: pre-line;
  font-size: 0.875rem;
  color: var(--text-secondary);
}

.md__grid {
  display: grid;
  grid-template-columns: minmax(0, 1.5fr) minmax(0, 1fr);
  gap: 24px;
  align-items: start;
}

.md__games,
.md__bp,
.md__pool {
  min-width: 0;
}

.md__locked {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 18px;
  border: 1px dashed var(--border-strong);
  border-radius: var(--radius-panel);
  color: var(--text-muted);
}

.md__poolgrid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}

@media (max-width: 1023px) {
  .md__grid,
  .md__poolgrid {
    grid-template-columns: 1fr;
  }
}
</style>
