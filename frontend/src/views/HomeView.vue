<script setup lang="ts">
import type { LocationQueryRaw } from 'vue-router'
import type { TournamentDetail } from '@/api/types'
import type { Query } from '@/api/client'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { tournaments as tournamentsApi } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { useIsMobile } from '@/composables/useMediaQuery'
import { useAuthStore } from '@/stores/auth'
import {
  RULESET_LABELS,
  formatLabel,
  tournamentStatusLabel,
} from '@/utils/labels'
import TournamentCard from '@/components/TournamentCard.vue'
import TournamentFormDialog from '@/components/TournamentFormDialog.vue'
import SectionHeading from '@/components/SectionHeading.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import CoverPattern from '@/components/CoverPattern.vue'

const PAGE_SIZE = 12
const PUBLIC_STATUSES = ['REGISTRATION', 'QUALIFIERS', 'BRACKET', 'COMPLETED', 'ARCHIVED']

const { t } = useI18n()
const SORTS = computed(() => [
  { value: 'createdAt,desc', label: t('home.sortNewest') },
  { value: 'startDate,asc', label: t('home.sortStartAsc') },
  { value: 'startDate,desc', label: t('home.sortStartDesc') },
  { value: 'name,asc', label: t('home.sortNameAsc') },
])

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const isMobile = useIsMobile()

const str = (v: unknown) => (typeof v === 'string' ? v : '')
const filters = computed(() => ({
  q: str(route.query.q),
  status: str(route.query.status),
  ruleset: str(route.query.ruleset),
  format: str(route.query.format),
  sort: SORTS.value.some((s) => s.value === route.query.sort) ? route.query.sort : 'createdAt,desc',
  mine: route.query.mine === 'true',
  page: Math.max(1, Number.parseInt(str(route.query.page), 10) || 1),
}))

const search = ref(filters.value.q)
let debounce: ReturnType<typeof setTimeout> | undefined

const list = useAsync((params: Query, signal: AbortSignal) => tournamentsApi.list(params, { signal }))

function load() {
  const f = filters.value
  return list.run({
    page: f.page,
    size: PAGE_SIZE,
    q: f.q || undefined,
    status: f.status || undefined,
    ruleset: f.ruleset || undefined,
    format: f.format || undefined,
    sort: f.sort,
    mine: f.mine && auth.isAuthenticated ? 'true' : undefined,
  })
}

function update(patch: LocationQueryRaw) {
  const next: LocationQueryRaw = { ...route.query, ...patch }
  if (!('page' in patch)) delete next.page
  for (const k of Object.keys(next)) {
    if (next[k] === '' || next[k] === undefined || next[k] === null) delete next[k]
  }
  if (next.sort === 'createdAt,desc') delete next.sort
  if (next.page === '1' || next.page === 1) delete next.page
  router.replace({ query: next }).catch(() => {})
}

watch(
  () => (route.name === 'home' ? `${JSON.stringify(route.query)}|${filters.value.mine ? auth.isAuthenticated : ""}` : null),
  (key) => {
    if (key === null) return
    if (search.value !== filters.value.q) search.value = filters.value.q
    load()
  },
  { immediate: true },
)

watch(search, (v) => {
  clearTimeout(debounce)
  debounce = setTimeout(() => {
    if (v.trim() !== filters.value.q) update({ q: v.trim() })
  }, 300)
})

onBeforeUnmount(() => clearTimeout(debounce))

const items = computed(() => list.data.value?.items || [])
const total = computed(() => list.data.value?.total ?? 0)
const activeFilterCount = computed(() => {
  const f = filters.value
  return [f.q, f.status, f.ruleset, f.format, f.mine].filter(Boolean).length
})

function clearFilters() {
  search.value = ''
  router.replace({ query: {} }).catch(() => {})
}

function changePage(p: number) {
  update({ page: String(p) })
  scrollToLobby()
}

const showCreate = ref(false)
function openCreate() {
  if (!auth.isAuthenticated) {
    router.push({ name: 'login', query: { redirect: '/' } })
    return
  }
  showCreate.value = true
}

function onCreated(t: TournamentDetail) {
  if (t && t.id) router.push({ name: 'tournament-overview', params: { id: String(t.id) } })
  else load()
}

const filtersOpen = ref(false)

function scrollToLobby() {
  const el = document.getElementById('lobby')
  if (el) window.scrollTo({ top: el.offsetTop - 72, behavior: 'smooth' })
}
</script>

<template>
  <div class="home">
    <section class="hero">
      <div class="hero__inner container container--wide">
        <div class="hero__copy">
          <p class="tm-eyebrow hero__eyebrow"><span class="hero__live" aria-hidden="true" /> {{ t('home.eyebrow') }}</p>
          <h1 class="tm-display-xl hero__title">
            {{ t('home.heroTitleLine1') }}<br />{{ t('home.heroTitleLine2Prefix') }}<span class="tm-mark">{{ t('home.heroTitleMark') }}</span>{{ t('home.heroTitleLine2Suffix') }}<br class="only-desktop" />{{ t('home.heroTitleLine3') }}
          </h1>
          <p class="tm-lead">
            {{ t('home.heroLead') }}
          </p>
          <div class="cluster hero__ctas">
            <TmButton variant="primary" size="lg" icon-left="plus" @click="openCreate">{{ t('home.createTournament') }}</TmButton>
            <TmButton variant="secondary" size="lg" icon-right="arrowRight" @click="scrollToLobby">{{ t('home.browseTournaments') }}</TmButton>
          </div>
        </div>
        <div class="hero__art ticket-lg" aria-hidden="true">
          <CoverPattern :seed="2" />
          <div class="hero__plate">
            <span class="tm-num">BO7 · GRAND FINAL</span>
            <span class="hero__score tm-num">4<span>–</span>3</span>
          </div>
          <dl class="hero__legend">
            <div><dt class="tm-num">01</dt><dd>{{ t('home.legend01') }}</dd></div>
            <div><dt class="tm-num">02</dt><dd>{{ t('home.legend02') }}</dd></div>
            <div><dt class="tm-num">03</dt><dd>{{ t('home.legend03') }}</dd></div>
          </dl>
        </div>
      </div>
    </section>

    <section id="lobby" class="container container--wide page-section">
      <SectionHeading index="01" :eyebrow="t('home.sectionEyebrow')" :title="t('home.sectionTitle')">
        <template #description>
          <span v-if="list.loaded.value">{{ t('common.totalTournaments', { count: total }) }}</span>
          <span v-else>{{ t('home.draftHiddenHint') }}</span>
        </template>
        <template #actions>
          <TmButton
            v-if="isMobile"
            variant="secondary"
            icon-left="filter"
            :aria-expanded="filtersOpen"
            @click="filtersOpen = !filtersOpen"
          >
            {{ t('common.filter') }}{{ activeFilterCount ? ` (${activeFilterCount})` : '' }}
          </TmButton>
        </template>
      </SectionHeading>

      <form v-show="!isMobile || filtersOpen" class="filters panel" role="search" @submit.prevent>
        <label class="filters__search">
          <span class="sr-only">{{ t('home.searchLabel') }}</span>
          <el-input v-model="search" clearable :placeholder="t('home.searchPlaceholder')" size="large">
            <template #prefix><TmIcon name="search" :size="16" /></template>
          </el-input>
        </label>
        <el-select
          :model-value="filters.status"
          :placeholder="t('home.allStatuses')"
          clearable
          :aria-label="t('home.filterByStatus')"
          @update:model-value="update({ status: $event || '' })"
        >
          <el-option v-for="s in PUBLIC_STATUSES" :key="s" :label="tournamentStatusLabel(s, t)" :value="s" />
        </el-select>
        <el-select
          :model-value="filters.ruleset"
          :placeholder="t('home.allRulesets')"
          clearable
          :aria-label="t('home.filterByRuleset')"
          @update:model-value="update({ ruleset: $event || '' })"
        >
          <el-option v-for="(label, key) in RULESET_LABELS" :key="key" :label="label" :value="key" />
        </el-select>
        <el-select
          :model-value="filters.format"
          :placeholder="t('home.allFormats')"
          clearable
          :aria-label="t('home.filterByFormat')"
          @update:model-value="update({ format: $event || '' })"
        >
          <el-option :label="formatLabel('SOLO_1V1', t)" value="SOLO_1V1" />
          <el-option :label="formatLabel('TEAM_PREMADE', t)" value="TEAM_PREMADE" />
          <el-option :label="formatLabel('TEAM_DRAFT', t)" value="TEAM_DRAFT" />
        </el-select>
        <el-select
          :model-value="filters.sort"
          :aria-label="t('home.sortLabel')"
          @update:model-value="update({ sort: $event })"
        >
          <el-option v-for="s in SORTS" :key="s.value" :label="s.label" :value="s.value" />
        </el-select>
        <div class="filters__tail">
          <el-checkbox
            v-if="auth.isAuthenticated"
            :model-value="filters.mine"
            @update:model-value="update({ mine: $event ? 'true' : '' })"
          >
            {{ t('home.onlyMine') }}
          </el-checkbox>
          <button v-if="activeFilterCount" type="button" class="filters__clear" @click="clearFilters">{{ t('home.clearFilters') }}</button>
        </div>
      </form>

      <div class="lobby__body">
        <LoadingSkeleton v-if="list.loading.value && !list.loaded.value" variant="cards" :count="6" :label="t('home.loadingList')" />
        <ErrorState
          v-else-if="list.error.value && !items.length"
          :title="t('home.loadError')"
          :error="list.error.value"
          @retry="load"
        />
        <EmptyState
          v-else-if="!items.length && activeFilterCount"
          icon="search"
          :title="t('home.noMatchTitle')"
          :description="t('home.noMatchDesc')"
        >
          <TmButton variant="secondary" @click="clearFilters">{{ t('home.clearFilters') }}</TmButton>
        </EmptyState>
        <EmptyState
          v-else-if="!items.length"
          icon="trophy"
          :title="t('home.emptyTitle')"
          :description="t('home.emptyDesc')"
        >
          <TmButton variant="primary" icon-left="plus" @click="openCreate">{{ t('home.createTournament') }}</TmButton>
        </EmptyState>
        <template v-else>
          <div class="grid" :class="{ 'is-refreshing': list.loading.value }" :aria-busy="list.loading.value">
            <TournamentCard v-for="t in items" :key="t.id" :tournament="t" />
          </div>
          <div v-if="total > PAGE_SIZE" class="pager">
            <el-pagination
              background
              :layout="isMobile ? 'prev, pager, next' : 'total, prev, pager, next'"
              :pager-count="isMobile ? 5 : 7"
              :total="total"
              :page-size="PAGE_SIZE"
              :current-page="filters.page"
              @current-change="changePage"
            />
          </div>
        </template>
      </div>
    </section>

    <TournamentFormDialog v-model="showCreate" mode="create" @saved="onCreated" />
  </div>
</template>

<style scoped>
.hero {
  border-bottom: 1px solid var(--border);
  background-image: linear-gradient(var(--border) 1px, transparent 1px);
  background-size: 100% 48px;
  background-position: 0 -1px;
}

.hero__inner {
  display: grid;
  grid-template-columns: minmax(0, 1.25fr) minmax(0, 1fr);
  gap: 48px;
  align-items: center;
  padding-block: 56px 64px;
}

.hero__copy {
  display: flex;
  flex-direction: column;
  gap: 20px;
  min-width: 0;
}

.hero__eyebrow {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--text-secondary);
}

.hero__live {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--live);
  animation: tm-pulse 1.6s ease-in-out infinite;
}

.hero__title {
  font-stretch: 120%;
  line-height: 1.06;
}

/* Break Chinese headlines at punctuation, not mid-phrase, so narrow screens never strand
   a lone character; overflow-wrap: anywhere (base h1) still prevents overflow. */
.hero__title:lang(zh) {
  word-break: keep-all;
}

.hero__ctas {
  --cluster-gap: 12px;
  margin-top: 4px;
}

.hero__art {
  position: relative;
  aspect-ratio: 4 / 3;
  background: var(--cover-bg);
  box-shadow: var(--shadow-pop);
  overflow: hidden;
  min-width: 0;
}

.hero__plate {
  position: absolute;
  left: 20px;
  top: 20px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px 16px;
  background: var(--obs-plate);
  color: var(--obs-text);
  border: 1px solid var(--obs-line);
  font-size: 0.75rem;
  letter-spacing: 0.08em;
}

.hero__score {
  font-size: 2.5rem;
  font-weight: 700;
  line-height: 1;
  color: var(--obs-side-a);
  letter-spacing: 0;
}

.hero__score span {
  color: var(--obs-muted);
  margin: 0 6px;
}

.hero__legend {
  position: absolute;
  right: 20px;
  bottom: 20px;
  left: 20px;
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
  margin: 0;
}

.hero__legend div {
  padding: 10px 12px;
  background: var(--obs-plate);
  border-top: 3px solid var(--obs-side-b);
  color: var(--obs-text);
  min-width: 0;
}

.hero__legend div:first-child {
  border-top-color: var(--obs-side-a);
}

.hero__legend dt {
  font-size: 0.75rem;
  color: var(--obs-muted);
}

.hero__legend dd {
  margin: 2px 0 0;
  font-size: 0.8125rem;
  font-weight: 600;
  overflow-wrap: anywhere;
}

.filters {
  display: grid;
  grid-template-columns: minmax(220px, 2fr) repeat(4, minmax(0, 1fr));
  gap: 10px;
  align-items: center;
  padding: 12px;
  margin-bottom: 24px;
}

.filters__search :deep(.el-input__wrapper) {
  height: 40px;
}

.filters :deep(.el-select__wrapper) {
  min-height: 40px;
}

.filters__tail {
  grid-column: 1 / -1;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  min-height: 0;
}

.filters__tail:empty {
  display: none;
}

.filters__clear {
  margin-left: auto;
  border: 0;
  background: transparent;
  color: var(--accent-text);
  font-weight: 600;
  font-size: 0.875rem;
  padding: 4px 0;
}

@media (pointer: coarse) {
  .filters__clear {
    min-height: 44px;
    padding: 8px 4px;
  }
}

.grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 20px;
  transition: opacity var(--dur-2) var(--ease-out);
}

.grid.is-refreshing {
  opacity: 0.6;
}

.pager {
  display: flex;
  justify-content: center;
  margin-top: 32px;
}

@media (max-width: 1279px) {
  .grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .filters {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .filters__search {
    grid-column: 1 / -1;
  }
}

@media (max-width: 1023px) {
  .hero__inner {
    grid-template-columns: 1fr;
    gap: 32px;
    padding-block: 36px 44px;
  }

  .hero__art {
    aspect-ratio: 16 / 7;
  }
}

@media (max-width: 767px) {
  .grid {
    grid-template-columns: 1fr;
  }

  .filters {
    grid-template-columns: 1fr;
  }

  .hero__art {
    aspect-ratio: 4 / 3;
  }

  .hero__legend {
    grid-template-columns: 1fr;
  }

  .hero__legend div:not(:first-child) {
    display: none;
  }
}
</style>
