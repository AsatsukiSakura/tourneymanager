<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { bracket as bracketApi } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { useIsMobile } from '@/composables/useMediaQuery'
import { confirmAction, toastError, useConsole } from '@/components/console/consoleContext'
import { formatDateTime, formatSeed } from '@/utils/format'
import {
  BRACKET_SECTION_LABELS,
  BRACKET_TYPES,
  BRACKET_TYPE_LABELS,
  MATCH_STATUS_LABELS,
  OSU_MATCH_URL,
  TOURNAMENT_STATUS_LABELS,
} from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import BracketCanvas from '@/components/BracketCanvas.vue'
import FilterChips from '@/components/console/FilterChips.vue'
import ConsoleNotice from '@/components/console/ConsoleNotice.vue'

const c = useConsole()
const isMobile = useIsMobile()
const t = computed(() => c.tournament.value)
const tid = computed(() => c.id.value)

const canBracket = computed(() => c.can('bracket') && !c.isArchived.value)
const canMatch = computed(() => c.can('match'))

const bracketReq = useAsync((id, signal) => bracketApi.get(id, { signal }))
const matchesReq = useAsync((id, signal) => bracketApi.matches(id, {}, { signal }))
const data = computed(() => bracketReq.data.value)
const rounds = computed(() => (Array.isArray(data.value?.rounds) ? data.value.rounds : []))
const matchList = computed(() => (Array.isArray(matchesReq.data.value) ? matchesReq.data.value : []))
const exists = computed(() => (data.value?.totalMatches ?? 0) > 0 || matchList.value.length > 0)

const isBye = (m) => !!(m.slot1Bye || m.slot2Bye)
const played = computed(
  () => matchList.value.filter((m) => m.status === 'LIVE' || m.status === 'FORFEIT' || (m.status === 'COMPLETED' && !isBye(m))).length,
)
const champion = computed(() => {
  const id = data.value?.championEntrantId
  if (id == null) return null
  const e = (data.value?.entrants || []).find((x) => x.entrantId === id)
  return e ? e.displayName : `#${id}`
})

function load() {
  if (!tid.value) return
  bracketReq.run(tid.value)
  matchesReq.run(tid.value)
}
watch(tid, load, { immediate: true })

/* ------------------------------------------------------------- generate */
const BEST_OFS = [1, 3, 5, 7, 9, 11, 13, 15]
const gen = reactive({ bracketType: 'SINGLE_ELIMINATION', bestOf: 5, force: false })
const generating = ref(false)

watch(
  () => t.value?.bracketType,
  (bt) => {
    if (bt) gen.bracketType = bt
  },
  { immediate: true },
)

const generateBlock = computed(() => {
  if (!c.can('bracket')) return '生成对阵需要主办或管理员角色'
  if (c.isArchived.value) return '赛事已归档'
  if (t.value?.status !== 'BRACKET') return `仅「对阵中」阶段可生成对阵，当前为「${TOURNAMENT_STATUS_LABELS[t.value?.status] || '—'}」`
  if (exists.value && played.value > 0) return `已有 ${played.value} 场比赛开始或结束，不能重建对阵`
  if (exists.value && !gen.force) return '对阵已存在；勾选「清空并重建」后才能重新生成'
  return ''
})

async function generate() {
  if (generateBlock.value) return
  const typeLabel = BRACKET_TYPE_LABELS[gen.bracketType]
  const msg = exists.value
    ? `将清空现有 ${matchList.value.length} 场比赛并按当前种子重建 ${typeLabel}（BO${gen.bestOf}）。该操作不可撤销。`
    : `将按当前种子生成 ${typeLabel}（BO${gen.bestOf}）。没有种子的参赛者按报名顺序排在后面；所需赛段与空图池会自动创建。`
  const ok = await confirmAction(msg, exists.value ? '重建对阵' : '生成对阵', {
    confirmText: exists.value ? '清空并重建' : '生成对阵',
    type: exists.value ? 'warning' : 'info',
  })
  if (!ok) return
  generating.value = true
  try {
    const res = await bracketApi.generate(tid.value, {
      bracketType: gen.bracketType,
      bestOf: gen.bestOf,
      force: exists.value ? true : undefined,
    })
    if (res && Array.isArray(res.rounds)) bracketReq.data.value = res
    gen.force = false
    ElMessage.success(`对阵已生成：共 ${res?.totalMatches ?? '—'} 场`)
    c.reload()
  } catch (error) {
    toastError(error, '生成对阵失败')
  } finally {
    generating.value = false
    load()
  }
}

/* ------------------------------------------------------------ view mode */
const view = ref('canvas')
const viewOptions = [
  { value: 'canvas', label: '对阵图' },
  { value: 'list', label: '比赛列表' },
]

const statusFilter = ref('')
const statusOptions = computed(() => {
  const count = (fn) => matchList.value.filter(fn).length
  return [
    { value: '', label: '全部', count: matchList.value.length },
    { value: 'REVIEW', label: '待复核', count: count((m) => (m.pendingReviewCount || 0) > 0) },
    { value: 'LIVE', label: '进行中', count: count((m) => m.status === 'LIVE') },
    { value: 'SCHEDULED', label: '未开始', count: count((m) => m.status === 'SCHEDULED') },
    { value: 'COMPLETED', label: '已结束', count: count((m) => m.status === 'COMPLETED') },
    { value: 'FORFEIT', label: '弃权', count: count((m) => m.status === 'FORFEIT') },
  ]
})
const sectionFilter = ref('')
const sections = computed(() => [...new Set(matchList.value.map((m) => m.section).filter(Boolean))])

const filtered = computed(() => {
  let list = matchList.value
  if (statusFilter.value === 'REVIEW') list = list.filter((m) => (m.pendingReviewCount || 0) > 0)
  else if (statusFilter.value) list = list.filter((m) => m.status === statusFilter.value)
  if (sectionFilter.value) list = list.filter((m) => m.section === sectionFilter.value)
  return [...list].sort((a, b) => (a.matchNumber ?? a.id) - (b.matchNumber ?? b.id))
})

function side(m, n) {
  const e = n === 1 ? m.entrant1 : m.entrant2
  const bye = n === 1 ? m.slot1Bye : m.slot2Bye
  if (e) return { name: e.displayName || '—', seed: formatSeed(e.seed), id: e.entrantId, empty: false }
  return { name: bye ? 'BYE' : 'TBD', seed: null, id: null, empty: true }
}
const isWinner = (m, n) => {
  const e = n === 1 ? m.entrant1 : m.entrant2
  return e && m.winnerEntrantId != null && m.winnerEntrantId === e.entrantId
}

/* --------------------------------------------------------- match drawer */
const selected = ref(null)
const drawerOpen = computed({
  get: () => !!selected.value,
  set: (v) => {
    if (!v) selected.value = null
  },
})
function select(m) {
  selected.value = matchList.value.find((x) => x.id === m.id) || m
}
const refereeTo = (m) => ({ name: 'console-referee', params: { id: tid.value, matchId: String(m.id) } })
const publicTo = (m) => ({ name: 'match-detail', params: { id: tid.value, matchId: String(m.id) } })
const canOpenReferee = (m) => canMatch.value && !isBye(m)
function matchLabel(id) {
  const m = matchList.value.find((x) => x.id === id)
  return m ? `M${m.matchNumber ?? m.id}${m.roundName ? ` · ${m.roundName}` : ""}` : `#${id}`
}
</script>

<template>
  <div class="bv">
    <SectionHeading index="06" eyebrow="对阵 BRACKET" title="对阵与比赛" description="按当前种子生成对阵；比赛的开始、成绩导入、复核与结束在裁判台完成。">
      <template #actions>
        <TmButton size="sm" icon-left="refresh" :loading="bracketReq.loading.value || matchesReq.loading.value" @click="load">刷新</TmButton>
      </template>
    </SectionHeading>

    <!-- Generator -->
    <section v-if="c.can('bracket')" class="bv__gen panel panel--pad">
      <div class="bv__gen-head">
        <div>
          <p class="tm-eyebrow">{{ exists ? '重建对阵 REGENERATE' : '生成对阵 GENERATE' }}</p>
          <p class="tm-sm tm-secondary">
            对阵规模为不小于参赛数的最小 2 的幂（双败至少 4），轮空自动晋级。最多 256。
          </p>
        </div>
      </div>
      <div class="bv__gen-form">
        <label class="bv__field">
          <span class="tm-eyebrow">类型 TYPE</span>
          <el-radio-group v-model="gen.bracketType" :disabled="!canBracket || played > 0">
            <el-radio-button v-for="bt in BRACKET_TYPES" :key="bt" :value="bt">{{ BRACKET_TYPE_LABELS[bt] }}</el-radio-button>
          </el-radio-group>
        </label>
        <label class="bv__field">
          <span class="tm-eyebrow">默认 BO</span>
          <el-select v-model="gen.bestOf" style="width: 110px" :disabled="!canBracket" :teleported="true">
            <el-option v-for="b in BEST_OFS" :key="b" :value="b" :label="`BO${b}`" />
          </el-select>
        </label>
        <el-checkbox v-if="exists" v-model="gen.force" :disabled="!canBracket || played > 0">清空并重建</el-checkbox>
        <el-tooltip :disabled="!generateBlock" :content="generateBlock" placement="top">
          <span>
            <TmButton
              :variant="exists ? 'danger' : 'primary'"
              :icon-left="exists ? 'refresh' : 'bracket'"
              :loading="generating"
              :disabled="!!generateBlock"
              @click="generate"
            >
              {{ exists ? '重建对阵' : '生成对阵' }}
            </TmButton>
          </span>
        </el-tooltip>
      </div>
      <ConsoleNotice v-if="t && t.status !== 'BRACKET' && !exists" tone="warn">
        赛事需先在「概览」中流转到「对阵中」阶段。建议先在「资格赛与种子」生成种子。
      </ConsoleNotice>
    </section>

    <LoadingSkeleton v-if="bracketReq.loading.value && !bracketReq.loaded.value" variant="block" :height="260" />
    <ErrorState v-else-if="bracketReq.error.value && !bracketReq.loaded.value" title="无法加载对阵" :error="bracketReq.error.value" @retry="load" />
    <EmptyState v-else-if="!exists" icon="bracket" title="尚未生成对阵" description="在「对阵中」阶段由主办或管理员生成；生成后比赛会出现在这里。" />

    <template v-else>
      <div class="bv__summary">
        <div class="bv__fig">
          <span class="tm-eyebrow">类型</span>
          <strong>{{ BRACKET_TYPE_LABELS[data?.bracketType] || data?.bracketType || '—' }}</strong>
        </div>
        <div class="bv__fig">
          <span class="tm-eyebrow">进度</span>
          <strong class="tm-num">{{ data?.completedMatches ?? 0 }} / {{ data?.totalMatches ?? matchList.length }}</strong>
        </div>
        <div class="bv__fig">
          <span class="tm-eyebrow">进行中</span>
          <strong class="tm-num">{{ matchList.filter((m) => m.status === 'LIVE').length }}</strong>
        </div>
        <div class="bv__fig" :class="{ 'is-champ': champion }">
          <span class="tm-eyebrow">冠军</span>
          <strong class="break-anywhere">{{ champion || '待定' }}</strong>
        </div>
        <FilterChips v-model="view" :options="viewOptions" label="视图" class="bv__view" />
      </div>

      <div v-if="view === 'canvas'" class="bv__canvas panel">
        <BracketCanvas :rounds="rounds" :bracket-type="data?.bracketType" mode="console" :focus-match-id="selected?.id ?? null" @select="select" />
      </div>

      <section v-else class="bv__list">
        <div class="bv__filters">
          <FilterChips v-model="statusFilter" :options="statusOptions" label="按状态筛选" />
          <el-select v-if="sections.length > 1" v-model="sectionFilter" placeholder="全部分组" clearable style="width: 160px" :teleported="true">
            <el-option v-for="s in sections" :key="s" :value="s" :label="BRACKET_SECTION_LABELS[s] || s" />
          </el-select>
        </div>

        <ErrorState v-if="matchesReq.error.value" title="无法加载比赛列表" :error="matchesReq.error.value" @retry="load" compact />
        <EmptyState v-else-if="!filtered.length" icon="list" title="没有符合条件的比赛" compact />

        <div v-else-if="!isMobile" class="panel data-table-wrap">
          <table class="tm-table">
            <thead>
              <tr>
                <th>#</th>
                <th>轮次</th>
                <th>对阵</th>
                <th class="align-center">比分</th>
                <th>状态</th>
                <th>时间 UTC+8</th>
                <th class="align-right">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="m in filtered" :key="m.id">
                <td class="tm-num"><strong>M{{ m.matchNumber ?? m.id }}</strong></td>
                <td>
                  <span class="bv__round">{{ m.roundName || `R${m.roundNumber}` }}</span>
                  <span class="tm-xs tm-muted">{{ BRACKET_SECTION_LABELS[m.section] || m.section }} · BO{{ m.bestOf }}</span>
                </td>
                <td class="bv__vs">
                  <span :class="{ 'is-empty': side(m, 1).empty, 'is-win': isWinner(m, 1) }">
                    <span v-if="side(m, 1).seed" class="tm-num tm-xs tm-muted">{{ side(m, 1).seed }}</span>
                    {{ side(m, 1).name }}
                  </span>
                  <span class="tm-xs tm-muted">vs</span>
                  <span :class="{ 'is-empty': side(m, 2).empty, 'is-win': isWinner(m, 2) }">
                    <span v-if="side(m, 2).seed" class="tm-num tm-xs tm-muted">{{ side(m, 2).seed }}</span>
                    {{ side(m, 2).name }}
                  </span>
                </td>
                <td class="align-center tm-num bv__score">
                  <template v-if="m.status !== 'SCHEDULED'">{{ m.entrant1Score ?? 0 }} – {{ m.entrant2Score ?? 0 }}</template>
                  <template v-else>—</template>
                </td>
                <td>
                  <div class="bv__status">
                    <StatusStamp type="match" :status="m.status" size="sm" />
                    <StatusStamp v-if="m.pendingReviewCount" kind="warning" :label="`${m.pendingReviewCount} 待复核`" size="sm" />
                    <span v-if="isBye(m)" class="tm-xs tm-muted">轮空</span>
                  </div>
                </td>
                <td class="tm-num tm-xs">{{ formatDateTime(m.scheduledAt) }}</td>
                <td class="align-right">
                  <div class="bv__row-actions">
                    <a v-if="OSU_MATCH_URL(m.mpLink)" :href="OSU_MATCH_URL(m.mpLink)" target="_blank" rel="noopener noreferrer" class="tm-xs">mp</a>
                    <TmButton v-if="canOpenReferee(m)" size="sm" variant="secondary" :to="refereeTo(m)" icon-left="flag">裁判台</TmButton>
                    <TmButton v-else size="sm" variant="ghost" :to="publicTo(m)">查看</TmButton>
                  </div>
                </td>
              </tr>
            </tbody>
          </table>
        </div>

        <ul v-else class="bv__cards">
          <li v-for="m in filtered" :key="m.id" class="panel bv__card">
            <div class="bv__card-head">
              <span class="tm-num"><strong>M{{ m.matchNumber ?? m.id }}</strong> · {{ m.roundName || `R${m.roundNumber}` }}</span>
              <StatusStamp type="match" :status="m.status" size="sm" />
            </div>
            <div class="bv__card-vs">
              <span :class="{ 'is-empty': side(m, 1).empty, 'is-win': isWinner(m, 1) }">{{ side(m, 1).name }}</span>
              <span class="tm-num bv__score">{{ m.status !== 'SCHEDULED' ? `${m.entrant1Score ?? 0} – ${m.entrant2Score ?? 0}` : 'vs' }}</span>
              <span :class="{ 'is-empty': side(m, 2).empty, 'is-win': isWinner(m, 2) }">{{ side(m, 2).name }}</span>
            </div>
            <div class="bv__card-foot">
              <span class="tm-xs tm-muted tm-num">{{ m.scheduledAt ? formatDateTime(m.scheduledAt) + ' UTC+8' : '时间未定' }}</span>
              <StatusStamp v-if="m.pendingReviewCount" kind="warning" :label="`${m.pendingReviewCount} 待复核`" size="sm" />
              <TmButton v-if="canOpenReferee(m)" size="sm" variant="secondary" :to="refereeTo(m)" icon-left="flag">裁判台</TmButton>
            </div>
          </li>
        </ul>
      </section>
    </template>

    <el-drawer v-model="drawerOpen" :size="isMobile ? '100%' : '420px'" :title="selected ? `M${selected.matchNumber ?? selected.id} · ${selected.roundName || ''}` : ''" append-to-body>
      <div v-if="selected" class="bv__drawer">
        <div class="cluster">
          <StatusStamp type="match" :status="selected.status" />
          <span class="tm-xs tm-muted">{{ BRACKET_SECTION_LABELS[selected.section] || selected.section }} · BO{{ selected.bestOf }}</span>
        </div>
        <div class="bv__d-vs">
          <div v-for="n in [1, 2]" :key="n" class="bv__d-side" :class="[`side-${n}`, { 'is-win': isWinner(selected, n) }]">
            <span class="bv__d-letter tm-num">{{ n === 1 ? 'A' : 'B' }}</span>
            <span class="bv__d-name break-anywhere">
              {{ side(selected, n).name }}
              <span v-if="side(selected, n).seed" class="tm-num tm-xs tm-muted">{{ side(selected, n).seed }}</span>
            </span>
            <span class="bv__d-score tm-num">{{ selected.status === 'SCHEDULED' ? '—' : (n === 1 ? selected.entrant1Score : selected.entrant2Score) ?? 0 }}</span>
          </div>
        </div>
        <dl class="bv__d-meta">
          <div><dt>时间</dt><dd class="tm-num">{{ selected.scheduledAt ? formatDateTime(selected.scheduledAt) + ' UTC+8' : '未定' }}</dd></div>
          <div><dt>对局数</dt><dd class="tm-num">{{ selected.gamesCount ?? 0 }}</dd></div>
          <div><dt>待复核</dt><dd class="tm-num">{{ selected.pendingReviewCount ?? 0 }}</dd></div>
          <div v-if="selected.nextMatchId"><dt>胜者去向</dt><dd class="tm-num">{{ matchLabel(selected.nextMatchId) }} · 位 {{ selected.nextMatchSlot }}</dd></div>
          <div v-if="selected.loserNextMatchId"><dt>败者去向</dt><dd class="tm-num">{{ matchLabel(selected.loserNextMatchId) }} · 位 {{ selected.loserNextMatchSlot }}</dd></div>
        </dl>
        <p v-if="selected.notes" class="bv__d-notes">{{ selected.notes }}</p>
        <ConsoleNotice v-if="isBye(selected)" tone="info">轮空场次在生成时自动完成，无需裁判处理。</ConsoleNotice>
        <div class="bv__d-actions">
          <TmButton v-if="canOpenReferee(selected)" variant="primary" block :to="refereeTo(selected)" icon-left="flag">打开裁判台</TmButton>
          <TmButton variant="secondary" block :to="publicTo(selected)" icon-right="external">公开比赛页</TmButton>
          <TmButton v-if="OSU_MATCH_URL(selected.mpLink)" variant="ghost" block :href="OSU_MATCH_URL(selected.mpLink)" icon-right="external">osu! mp 记录</TmButton>
        </div>
        <p class="tm-xs tm-muted">{{ MATCH_STATUS_LABELS[selected.status] }} · 状态流转：未开始 → 进行中 → 已结束 / 弃权</p>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.bv {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.bv__gen {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.bv__gen-form {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  gap: 14px 20px;
}

.bv__field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.bv__summary {
  display: flex;
  flex-wrap: wrap;
  align-items: stretch;
  gap: 10px;
}

.bv__fig {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 10px 14px;
  min-width: 110px;
  border-radius: var(--radius-control);
  background: var(--surface);
  border: 1px solid var(--border);
}

.bv__fig.is-champ {
  background: var(--signal-soft);
  border-color: var(--signal-strong);
}

.bv__view {
  margin-left: auto;
  align-self: center;
}

.bv__canvas {
  padding: 12px;
  min-width: 0;
  overflow: hidden;
}

.bv__list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.bv__filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.bv__filters > :first-child {
  flex: 1 1 auto;
  min-width: 0;
}

.bv__round {
  display: block;
  font-weight: 600;
}

.bv__vs {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 180px;
}

.is-empty {
  color: var(--text-muted);
  font-style: italic;
}

.is-win {
  font-weight: 700;
}

.bv__score {
  font-weight: 700;
  white-space: nowrap;
}

.bv__status {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  align-items: center;
}

.bv__row-actions {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.bv__cards {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.bv__card {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 12px 14px;
}

.bv__card-head,
.bv__card-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
}

.bv__card-vs {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto minmax(0, 1fr);
  gap: 10px;
  align-items: center;
}

.bv__card-vs > :last-child {
  text-align: right;
}

.bv__drawer {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.bv__d-vs {
  display: flex;
  flex-direction: column;
  border: 1px solid var(--border);
  border-radius: var(--radius-panel);
  overflow: hidden;
}

.bv__d-side {
  display: grid;
  grid-template-columns: 28px minmax(0, 1fr) auto;
  align-items: center;
  gap: 10px;
  padding: 12px 14px;
}

.bv__d-side + .bv__d-side {
  border-top: 1px solid var(--border);
}

.bv__d-letter {
  display: grid;
  place-items: center;
  width: 24px;
  height: 24px;
  border-radius: 4px;
  font-weight: 700;
  font-size: 0.75rem;
}

.side-1 .bv__d-letter {
  background: var(--side-a);
  color: var(--side-a-ink);
}

.side-2 .bv__d-letter {
  background: var(--side-b);
  color: var(--side-b-ink);
}

.bv__d-name {
  font-weight: 600;
}

.bv__d-score {
  font-size: 1.5rem;
  font-weight: 700;
}

.bv__d-side.is-win {
  background: var(--signal-soft);
}

.bv__d-meta {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
  margin: 0;
}

.bv__d-meta dt {
  font-family: var(--font-mono);
  font-size: 0.6875rem;
  color: var(--text-muted);
}

.bv__d-meta dd {
  margin: 2px 0 0;
  font-weight: 600;
  font-size: 0.875rem;
}

.bv__d-notes {
  padding: 10px 12px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
  font-size: 0.8125rem;
  overflow-wrap: anywhere;
}

.bv__d-actions {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.bv__d-actions :deep(.tm-btn + .tm-btn) {
  margin-left: 0;
}

@media (max-width: 767px) {
  .bv__view {
    margin-left: 0;
    width: 100%;
  }
}
</style>
