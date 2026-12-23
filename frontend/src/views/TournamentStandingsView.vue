<script setup>
import { computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { seeding as seedingApi, stages as stagesApi } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { useTournamentContext } from '@/composables/tournamentContext'
import { useAuthStore } from '@/stores/auth'
import { formatDecimal, formatScore, formatSeed, formatSigned } from '@/utils/format'
import { SEEDING_METHOD_LABELS, SEEDING_METHODS } from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import SeedingExplainer from '@/components/SeedingExplainer.vue'
import SlotTicket from '@/components/SlotTicket.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import TmButton from '@/components/TmButton.vue'

const ctx = useTournamentContext()
const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const t = computed(() => ctx?.detail.value || null)

const stageList = useAsync((id, signal) => stagesApi.list(id, { signal }))
const standings = useAsync((id, params, signal) => seedingApi.standings(id, params, { signal }))

function loadStages() {
  if (t.value) stageList.run(t.value.id)
}
onMounted(loadStages)

const qualifierStages = computed(() =>
  (Array.isArray(stageList.data.value) ? stageList.data.value : []).filter((s) => s.type === 'QUALIFIERS'),
)
const stageId = computed(() => {
  const q = Number(route.query.stage)
  if (q && qualifierStages.value.some((s) => s.id === q)) return q
  return qualifierStages.value[0]?.id ?? null
})
const configured = computed(() => t.value?.seedingMethod || 'Z_SCORE')
const method = computed(() => (SEEDING_METHODS.includes(route.query.method) ? route.query.method : configured.value))

function loadStandings() {
  if (!t.value || !stageId.value) return
  standings.run(t.value.id, { stageId: stageId.value, method: method.value })
}

watch(() => `${stageId.value}|${method.value}`, loadStandings)

function setQuery(patch) {
  const next = { ...route.query, ...patch }
  if (next.method === configured.value) delete next.method
  router.replace({ query: next }).catch(() => {})
}

const data = computed(() => standings.data.value)
const slots = computed(() => (Array.isArray(data.value?.slots) ? data.value.slots : []))
const rows = computed(() => (Array.isArray(data.value?.standings) ? data.value.standings : []))
const myId = computed(() => auth.user?.osuUserId ?? null)
const highlight = computed(() => (route.query.entrant ? String(route.query.entrant) : null))

function metric(r) {
  if (method.value === 'Z_SCORE') return formatSigned(r.averageZ, 3)
  if (method.value === 'AVG_RANK') return formatDecimal(r.averageRank, 2)
  return formatScore(r.totalScore)
}
const metricLabel = computed(() => ({ Z_SCORE: '平均 Z', AVG_RANK: '平均排名', TOTAL_SCORE: '总分' })[method.value])

function scoreFor(r, slotId) {
  const s = r.scores ? r.scores[String(slotId)] ?? r.scores[slotId] : null
  return s == null ? null : s
}

const best = computed(() => {
  const out = {}
  for (const s of slots.value) {
    let max = 0
    for (const r of rows.value) max = Math.max(max, Number(scoreFor(r, s.id) || 0))
    out[s.id] = max
  }
  return out
})
</script>

<template>
  <div class="st">
    <SectionHeading index="01" eyebrow="榜单 STANDINGS" title="资格赛榜单">
      <template #description>实时计算的种子排名，最终种子以工作人员生成结果为准。</template>
      <template #actions>
        <el-select
          v-if="qualifierStages.length > 1"
          :model-value="stageId"
          aria-label="选择资格赛赛段"
          style="width: 180px"
          @update:model-value="setQuery({ stage: String($event) })"
        >
          <el-option v-for="s in qualifierStages" :key="s.id" :label="s.name" :value="s.id" />
        </el-select>
        <el-radio-group
          :model-value="method"
          class="tm-segmented"
          size="default"
          aria-label="种子计算方法"
          @update:model-value="setQuery({ method: $event })"
        >
          <el-radio-button v-for="m in SEEDING_METHODS" :key="m" :value="m">{{ SEEDING_METHOD_LABELS[m] }}</el-radio-button>
        </el-radio-group>
      </template>
    </SectionHeading>

    <div class="st__layout">
      <div class="st__main">
        <LoadingSkeleton v-if="stageList.loading.value && !stageList.loaded.value" variant="table" :count="8" />
        <ErrorState v-else-if="stageList.error.value" title="无法加载赛段" :error="stageList.error.value" @retry="loadStages" />
        <EmptyState
          v-else-if="!qualifierStages.length"
          icon="target"
          title="本赛事没有资格赛阶段"
          description="种子可能按报名顺序或工作人员手动设定。"
        >
          <TmButton variant="secondary" :to="{ name: 'tournament-roster', params: { id: String(t?.id) } }">查看名单</TmButton>
        </EmptyState>
        <LoadingSkeleton v-else-if="standings.loading.value && !standings.loaded.value" variant="table" :count="8" />
        <ErrorState v-else-if="standings.error.value" title="无法计算榜单" :error="standings.error.value" @retry="loadStandings" />
        <EmptyState
          v-else-if="!rows.length"
          icon="target"
          title="还没有资格赛成绩"
          description="裁判录入或导入成绩后，榜单会实时更新。"
        >
          <TmButton variant="secondary" :to="{ name: 'tournament-mappools', params: { id: String(t?.id) } }">查看图池</TmButton>
        </EmptyState>

        <template v-else>
          <div class="st__bar">
            <StatusStamp v-if="data.generated" kind="success" label="种子已生成" />
            <StatusStamp v-else kind="warning" label="暂定 PROVISIONAL" />
            <span class="tm-sm tm-muted">{{ rows.length }} 位参赛者 · {{ slots.length }} 张计分图</span>
          </div>
          <div class="st__table panel">
            <table class="tm-table st__t">
              <thead>
                <tr>
                  <th class="st__sticky st__c-seed align-right" scope="col">#</th>
                  <th class="st__sticky st__c-name" scope="col">参赛者</th>
                  <th class="align-right" scope="col">{{ metricLabel }}</th>
                  <th v-for="s in slots" :key="s.id" class="align-right st__slot" scope="col">
                    <SlotTicket :label="s.label" :category="s.category" size="sm" />
                  </th>
                  <th class="align-right" scope="col">图数</th>
                  <th v-if="method !== 'TOTAL_SCORE'" class="align-right" scope="col">总分</th>
                </tr>
              </thead>
              <tbody>
                <tr
                  v-for="r in rows"
                  :key="r.entrantId"
                  :class="{
                    'is-highlighted': (myId != null && r.osuUserId === myId) || highlight === String(r.entrantId),
                  }"
                >
                  <td class="st__sticky st__c-seed align-right tm-num">
                    <span :class="{ 'st__top': r.seed <= 4 }">{{ formatSeed(r.seed) }}</span>
                  </td>
                  <td class="st__sticky st__c-name">
                    <span class="st__name" :title="r.displayName">{{ r.displayName || '—' }}</span>
                  </td>
                  <td class="align-right tm-num st__metric">{{ metric(r) }}</td>
                  <td v-for="s in slots" :key="s.id" class="align-right tm-num st__score" :class="{ 'is-best': scoreFor(r, s.id) && Number(scoreFor(r, s.id)) === best[s.id] }">
                    {{ scoreFor(r, s.id) == null ? '—' : formatScore(scoreFor(r, s.id)) }}
                  </td>
                  <td class="align-right tm-num">{{ r.mapsPlayed ?? 0 }}/{{ slots.length }}</td>
                  <td v-if="method !== 'TOTAL_SCORE'" class="align-right tm-num">{{ formatScore(r.totalScore) }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <p class="tm-xs tm-muted st__foot">表格可横向滚动查看每张图成绩；高亮为单图最高分。</p>
        </template>
      </div>

      <aside class="st__side">
        <p class="tm-eyebrow">计算方法 METHOD</p>
        <SeedingExplainer :method="method" />
        <p v-if="method !== configured" class="tm-xs tm-muted">
          你正在预览「{{ SEEDING_METHOD_LABELS[method] }}」，本赛事配置为「{{ SEEDING_METHOD_LABELS[configured] }}」。
        </p>
      </aside>
    </div>
  </div>
</template>

<style scoped>
.st :deep(.tm-segmented) {
  max-width: 100%;
  overflow-x: auto;
  flex-wrap: nowrap;
  scrollbar-width: none;
}

.st__layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 300px;
  gap: 24px;
  align-items: start;
}

.st__main {
  min-width: 0;
}

.st__bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 12px;
}

.st__table {
  overflow-x: auto;
  max-width: 100%;
}

.st__t td,
.st__t th {
  white-space: nowrap;
}

.st__sticky {
  position: sticky;
  z-index: 1;
  background: var(--surface);
}

.st__t thead .st__sticky {
  background: var(--surface-2);
  z-index: 2;
}

.st__t tr.is-highlighted .st__sticky {
  background: var(--signal-soft);
}

.st__c-seed {
  left: 0;
  width: 64px;
  min-width: 64px;
}

.st__c-name {
  left: 64px;
  min-width: 150px;
  max-width: 220px;
  box-shadow: inset -1px 0 0 var(--border);
}

.st__name {
  display: block;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 200px;
}

.st__top {
  background: var(--signal);
  color: var(--text-on-signal);
  padding: 2px 5px;
  border-radius: 2px;
  font-weight: 700;
}

.st__metric {
  font-weight: 700;
}

.st__slot {
  text-align: right;
}

.st__score {
  color: var(--text-secondary);
  font-size: 0.8125rem;
}

.st__score.is-best {
  color: var(--text);
  font-weight: 700;
  box-shadow: inset 0 -2px 0 var(--accent);
}

.st__foot {
  margin-top: 10px;
}

.st__side {
  display: flex;
  flex-direction: column;
  gap: 10px;
  position: sticky;
  top: calc(var(--header-h) + 64px);
}

@media (max-width: 1100px) {
  .st__layout {
    grid-template-columns: 1fr;
  }

  .st__side {
    position: static;
  }
}

@media (max-width: 767px) {
  .st__c-name {
    min-width: 120px;
  }

  .st__name {
    max-width: 130px;
  }
}
</style>
