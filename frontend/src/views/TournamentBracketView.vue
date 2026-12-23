<script setup>
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { bracket as bracketApi, toApiError } from '@/api'
import { useTournamentContext } from '@/composables/tournamentContext'
import { usePolling } from '@/composables/usePolling'
import { useAuthStore } from '@/stores/auth'
import { BRACKET_TYPE_LABELS } from '@/utils/labels'
import { formatSeed } from '@/utils/format'
import SectionHeading from '@/components/SectionHeading.vue'
import BracketCanvas from '@/components/BracketCanvas.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmIcon from '@/components/TmIcon.vue'

const ctx = useTournamentContext()
const auth = useAuthStore()
const router = useRouter()
const t = computed(() => ctx?.detail.value || null)

const BRACKET_PHASES = ['BRACKET', 'COMPLETED', 'ARCHIVED']
const eligible = computed(() => t.value && BRACKET_PHASES.includes(t.value.status))

const data = ref(null)
const loading = ref(false)
const loaded = ref(false)
const error = ref(null)
const notGenerated = ref(false)

async function load() {
  if (!eligible.value) return
  if (!loaded.value) loading.value = true
  try {
    data.value = await bracketApi.get(t.value.id)
    notGenerated.value = !data.value || !Array.isArray(data.value.rounds) || !data.value.rounds.length
    error.value = null
  } catch (e) {
    const err = toApiError(e)
    if (err.code === 'ABORTED') return
    if (err.status === 404 || err.status === 409) {
      notGenerated.value = true
      error.value = null
    } else if (!loaded.value) {
      error.value = err
    }
  } finally {
    loading.value = false
    loaded.value = true
  }
}

usePolling(load, 30000)

const rounds = computed(() => (Array.isArray(data.value?.rounds) ? data.value.rounds : []))
const entrants = computed(() => (Array.isArray(data.value?.entrants) ? data.value.entrants : []))
const champion = computed(() => {
  const id = data.value?.championEntrantId
  if (id == null) return null
  return entrants.value.find((e) => e.entrantId === id) || null
})
const mine = computed(() => {
  const me = auth.user?.osuUserId
  if (me == null) return null
  return entrants.value.find((e) => e.osuUserId === me)?.entrantId ?? null
})
const progress = computed(() => {
  const total = data.value?.totalMatches ?? 0
  const done = data.value?.completedMatches ?? 0
  return { total, done, pct: total ? Math.round((done / total) * 100) : 0 }
})
const liveCount = computed(() => rounds.value.reduce((n, r) => n + (r.matches || []).filter((m) => m.status === 'LIVE').length, 0))

function openMatch(m) {
  router.push({ name: 'match-detail', params: { id: String(t.value.id), matchId: String(m.id) } })
}
</script>

<template>
  <div class="br">
    <SectionHeading index="01" eyebrow="对阵 BRACKET" title="淘汰赛对阵">
      <template #description>
        <span v-if="data">{{ BRACKET_TYPE_LABELS[data.bracketType] || '' }} · 点击任意比赛查看详情。</span>
        <span v-else>对阵在种子确定后生成。</span>
      </template>
    </SectionHeading>

    <EmptyState
      v-if="!eligible"
      icon="bracket"
      title="对阵尚未生成"
      description="资格赛结束、种子确定后，工作人员会生成淘汰赛对阵。"
    />
    <LoadingSkeleton v-else-if="loading && !loaded" variant="block" :height="360" />
    <ErrorState v-else-if="error" title="无法加载对阵" :error="error" @retry="load" />
    <EmptyState
      v-else-if="notGenerated || !rounds.length"
      icon="bracket"
      title="对阵尚未生成"
      description="种子发布后对阵会出现在这里。"
    />

    <template v-else>
      <div class="br__summary">
        <div v-if="champion" class="br__champ ticket-lg">
          <TmIcon name="trophy" :size="26" />
          <div>
            <p class="tm-eyebrow">冠军 CHAMPION</p>
            <p class="br__champname">{{ champion.displayName }}</p>
          </div>
          <span v-if="champion.seed" class="tm-num br__champseed">{{ formatSeed(champion.seed) }}</span>
        </div>
        <div class="br__progress panel">
          <div class="br__progresstop">
            <span class="tm-eyebrow">进度</span>
            <span class="tm-num br__progressv">{{ progress.done }}/{{ progress.total }}</span>
            <StatusStamp v-if="liveCount" kind="live" :label="`${liveCount} LIVE`" pulse size="sm" />
          </div>
          <div class="br__track" role="progressbar" :aria-valuenow="progress.pct" aria-valuemin="0" aria-valuemax="100" :aria-label="`已完成 ${progress.pct}%`">
            <span :style="{ width: `${progress.pct}%` }" />
          </div>
        </div>
        <div class="br__legend" aria-hidden="true">
          <span><i class="lg lg--done" /> 已晋级路径</span>
          <span v-if="mine"><i class="lg lg--mine" /> 我的路径</span>
          <span><i class="lg lg--live" /> 进行中</span>
        </div>
      </div>

      <BracketCanvas
        :rounds="rounds"
        :bracket-type="data.bracketType"
        :highlight-entrant-id="mine"
        @select="openMatch"
      />
    </template>
  </div>
</template>

<style scoped>
.br__summary {
  display: flex;
  flex-wrap: wrap;
  align-items: stretch;
  gap: 12px;
  margin-bottom: 16px;
}

.br__champ {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 14px 22px 14px 18px;
  background: var(--signal);
  color: var(--text-on-signal);
  min-width: 0;
}

.br__champ .tm-eyebrow {
  color: var(--text-on-signal);
  opacity: 0.75;
}

.br__champname {
  font-size: 1.375rem;
  font-weight: 800;
  font-stretch: 115%;
  line-height: 1.1;
  overflow-wrap: anywhere;
}

.br__champseed {
  font-weight: 700;
}

.br__progress {
  flex: 1 1 260px;
  display: flex;
  flex-direction: column;
  justify-content: center;
  gap: 10px;
  padding: 14px 18px;
}

.br__progresstop {
  display: flex;
  align-items: center;
  gap: 10px;
}

.br__progressv {
  font-weight: 700;
}

.br__track {
  height: 6px;
  border-radius: 3px;
  background: var(--surface-3);
  overflow: hidden;
}

.br__track span {
  display: block;
  height: 100%;
  background: var(--accent);
}

.br__legend {
  display: flex;
  flex-direction: column;
  justify-content: center;
  gap: 4px;
  font-size: 0.75rem;
  color: var(--text-muted);
}

.br__legend span {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.lg {
  display: inline-block;
  width: 18px;
  height: 3px;
  background: var(--bracket-line-active);
}

.lg--mine {
  background: var(--signal-strong);
}

.lg--live {
  background: var(--live);
}
</style>
