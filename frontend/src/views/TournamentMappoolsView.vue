<script setup lang="ts">
import type { StageView } from '@/api/types'
import type { ApiId } from '@/api'
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { stages as stagesApi } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { useTournamentContext } from '@/composables/tournamentContext'
import { formatDateTime } from '@/utils/format'
import { SLOT_NAMES, STAGE_TYPES, groupSlotsByCategory, slotNameLocal, stageTypeLabel } from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import BeatmapCard from '@/components/BeatmapCard.vue'
import SlotTicket from '@/components/SlotTicket.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import TmIcon from '@/components/TmIcon.vue'

const { t: tr } = useI18n()
const ctx = useTournamentContext()
const route = useRoute()
const router = useRouter()
const t = computed(() => ctx?.detail.value || null)
const canSeeDrafts = computed(() => (ctx?.myPermissions.value || []).includes('mappool'))

const stageList = useAsync((id: ApiId, signal: AbortSignal) => stagesApi.list(id, { signal }))
const pool = useAsync((stageId: ApiId, signal: AbortSignal) => stagesApi.mappool(stageId, { signal }))

function loadStages() {
  if (t.value) stageList.run(t.value.id)
}
onMounted(loadStages)

const stages = computed(() => {
  const list = Array.isArray(stageList.data.value) ? stageList.data.value : []
  const order = (s: StageView) => STAGE_TYPES.indexOf(s.type)
  return [...list].sort((a, b) => (a.sortOrder ?? 0) - (b.sortOrder ?? 0) || order(a) - order(b) || a.id - b.id)
})

const selectedId = computed(() => {
  const q = Number(route.query.stage)
  if (q && stages.value.some((s) => s.id === q)) return q
  const firstPublished = stages.value.find((s) => s.mappool?.published)
  return (firstPublished || stages.value[0])?.id ?? null
})
const selected = computed(() => stages.value.find((s) => s.id === selectedId.value) || null)

const locked = computed(() => {
  const s = selected.value
  if (!s) return false
  if (!s.mappool) return false
  return !s.mappool.published && !canSeeDrafts.value
})

watch(
  () => `${selected.value?.id ?? ""}|${!!selected.value?.mappool}|${!!selected.value?.mappool?.published}|${canSeeDrafts.value}`,
  () => {
    const s = selected.value
    pool.reset()
    if (!s || !s.mappool || locked.value) return
    pool.run(s.id)
  },
  { immediate: true },
)

function selectStage(id: ApiId) {
  router.replace({ query: { ...route.query, stage: String(id) } }).catch(() => {})
}

const groups = computed(() => groupSlotsByCategory(pool.data.value?.slots || []))
const forbidden = computed(() => pool.error.value?.status === 403)
</script>

<template>
  <div class="mp">
    <SectionHeading index="01" :eyebrow="tr('tournament.mappools.eyebrow')" :title="tr('tournament.mappools.title')" :description="tr('tournament.mappools.desc')" />

    <LoadingSkeleton v-if="stageList.loading.value && !stageList.loaded.value" variant="lines" :count="4" />
    <ErrorState v-else-if="stageList.error.value" :title="tr('tournament.mappools.loadStagesError')" :error="stageList.error.value" @retry="loadStages" />
    <EmptyState v-else-if="!stages.length" icon="music" :title="tr('tournament.mappools.noStagesTitle')" :description="tr('tournament.mappools.noStagesDesc')" />

    <template v-else>
      <div class="mp__tabs scroll-tabs" role="tablist" :aria-label="tr('tournament.mappools.selectStageAria')">
        <button
          v-for="s in stages"
          :key="s.id"
          type="button"
          role="tab"
          class="mp__tab"
          :class="{ 'is-active': s.id === selectedId }"
          :aria-selected="s.id === selectedId"
          @click="selectStage(s.id)"
        >
          <span class="mp__tabname">{{ s.name || stageTypeLabel(s.type, tr) }}</span>
          <span class="mp__tabmeta tm-num">
            <TmIcon v-if="!s.mappool?.published" name="lock" :size="12" />
            {{ s.mappool?.published ? tr('tournament.mappools.mapsCount', { count: s.mappool.slotCount ?? 0 }) : tr('tournament.mappools.locked') }}
          </span>
        </button>
      </div>

      <section v-if="selected" class="mp__panel" role="tabpanel">
        <div v-if="locked || forbidden" class="mp__locked">
          <div class="mp__lockicon"><TmIcon name="lock" :size="28" :stroke="1.5" /></div>
          <p class="tm-eyebrow">{{ tr('tournament.mappools.revealSoon', { stage: stageTypeLabel(selected.type, tr) }) }}</p>
          <h3 class="tm-h2">{{ tr('tournament.mappools.lockedTitle') }}</h3>
          <p class="tm-muted tm-sm">{{ tr('tournament.mappools.lockedDesc') }}</p>
        </div>
        <EmptyState v-else-if="!selected.mappool" icon="music" :title="tr('tournament.mappools.noPoolTitle')" />
        <LoadingSkeleton v-else-if="pool.loading.value && !pool.loaded.value" variant="lines" :count="6" />
        <ErrorState v-else-if="pool.error.value" :title="tr('tournament.mappools.loadPoolError')" :error="pool.error.value" @retry="pool.run(selected.id)" />
        <template v-else-if="pool.data.value">
          <header class="mp__head">
            <div>
              <h3 class="tm-h2">{{ pool.data.value.name || selected.name }}</h3>
              <p v-if="pool.data.value.description" class="mp__desc">{{ pool.data.value.description }}</p>
            </div>
            <div class="mp__headmeta">
              <StatusStamp v-if="pool.data.value.published" kind="success" :label="tr('tournament.mappools.published')" />
              <StatusStamp v-else kind="warning" :label="tr('tournament.mappools.draftOnly')" />
              <span v-if="pool.data.value.publishedAt" class="tm-xs tm-muted tm-num">{{ formatDateTime(pool.data.value.publishedAt) }} UTC+8</span>
            </div>
          </header>
          <EmptyState v-if="!groups.length" compact icon="music" :title="tr('tournament.mappools.emptySlots')" />
          <div v-for="g in groups" :key="g.category" class="mp__group">
            <div class="mp__grouphead">
              <SlotTicket :category="g.category" :show-index="false" size="lg" />
              <span class="mp__groupname">{{ SLOT_NAMES[g.category] }}</span>
              <span v-if="slotNameLocal(g.category, tr) !== SLOT_NAMES[g.category]" class="tm-muted tm-sm">{{ slotNameLocal(g.category, tr) }}</span>
              <span class="mp__count tm-num">× {{ g.slots.length }}</span>
            </div>
            <div class="mp__grid">
              <BeatmapCard v-for="s in g.slots" :key="s.id" :beatmap="s" />
            </div>
          </div>
        </template>
      </section>
    </template>
  </div>
</template>

<style scoped>
.mp__tabs {
  margin-bottom: 20px;
  padding-bottom: 2px;
  border-bottom: 1px solid var(--border);
}

.mp__tab {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 2px;
  padding: 10px 14px 12px;
  border: 0;
  background: transparent;
  color: var(--text-secondary);
  white-space: nowrap;
  position: relative;
}

.mp__tab:hover {
  color: var(--text);
}

.mp__tab.is-active {
  color: var(--text);
}

.mp__tab.is-active::after {
  content: '';
  position: absolute;
  left: 10px;
  right: 10px;
  bottom: -3px;
  height: 3px;
  background: var(--signal-strong);
  box-shadow: 0 1px 0 var(--text);
}

.mp__tabname {
  font-weight: 700;
}

.mp__tabmeta {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 0.75rem;
  letter-spacing: 0.06em;
  color: var(--text-muted);
}

.mp__locked {
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  gap: 10px;
  padding: 56px 20px;
  border-radius: var(--radius-panel);
  background-color: var(--surface-inverse);
  background-image: repeating-linear-gradient(-45deg, transparent 0 14px, color-mix(in srgb, var(--text-inverse) 6%, transparent) 14px 16px);
  color: var(--text-inverse);
}

.mp__locked .tm-eyebrow,
.mp__locked .tm-muted {
  color: color-mix(in srgb, var(--text-inverse) 70%, transparent);
}

.mp__lockicon {
  display: grid;
  place-items: center;
  width: 64px;
  height: 64px;
  border: 1px solid color-mix(in srgb, var(--text-inverse) 30%, transparent);
  border-radius: 50%;
}

.mp__head {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  margin-bottom: 20px;
}

.mp__desc {
  margin-top: 6px;
  color: var(--text-secondary);
  font-size: 0.875rem;
  white-space: pre-line;
}

.mp__headmeta {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 6px;
}

.mp__group + .mp__group {
  margin-top: 28px;
}

.mp__grouphead {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
  padding-bottom: 8px;
  border-bottom: 1px solid var(--border);
}

.mp__groupname {
  font-weight: 700;
}

.mp__count {
  margin-left: auto;
  font-size: 0.8125rem;
  color: var(--text-muted);
}

.mp__grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

@media (max-width: 900px) {
  .mp__grid {
    grid-template-columns: 1fr;
  }

  .mp__headmeta {
    align-items: flex-start;
  }
}
</style>
