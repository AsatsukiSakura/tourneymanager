<script setup lang="ts">
import type { PropType } from 'vue'
import type { BracketRound } from '@/api/types'
import type { BracketSection, MatchSummary } from '@/api/types'
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import BracketMatchCard from './BracketMatchCard.vue'
import TmIcon from './TmIcon.vue'
import { useIsMobile } from '@/composables/useMediaQuery'
import { bracketSectionLabel } from '@/utils/labels'

/**
 * Visual single / double elimination bracket.
 * - Desktop/tablet: positioned BracketMatchCards per round column with SVG orthogonal connectors,
 *   zoom controls and panel-internal horizontal scroll (never page-level overflow).
 * - Mobile (<768px): stacked round list with a round selector.
 *
 * Props follow BracketResponse.rounds: [{ section, roundNumber, roundName, stageId, matches: MatchSummary[] }]
 */
const props = defineProps({
  rounds: { type: Array as PropType<BracketRound[]>, default: () => [] },
  bracketType: { type: String, default: 'SINGLE_ELIMINATION' },
  focusMatchId: { type: [Number, String, null], default: null },
  highlightEntrantId: { type: [Number, String, null], default: null },
  mode: { type: String, default: 'public' },
})
const emit = defineEmits<{ select: [match: MatchSummary] }>()

const COL_W = 236
const GAP = 56
const CARD_H = 88
const PITCH = 104
const HEAD = 34

const { t } = useI18n()
const isMobile = useIsMobile()
const zoom = ref(1)
const viewport = ref<HTMLElement | null>(null)

const SECTION_ORDER = ['WINNERS', 'LOSERS', 'GRAND_FINAL'] as const
const sectionKey = (s: BracketSection) => (s === 'GRAND_FINAL_RESET' ? 'GRAND_FINAL' : s || 'WINNERS')

function roundTitle(r: BracketRound) {
  if (r.roundName) return r.roundName
  if (r.section === 'GRAND_FINAL') return t('tournament.bracket.grandFinal')
  if (r.section === 'GRAND_FINAL_RESET') return t('tournament.bracket.grandFinalReset')
  return t('tournament.bracket.roundFallback', { n: r.roundNumber ?? '' }).trim()
}

const sections = computed(() => {
  const bySection = new Map<ReturnType<typeof sectionKey>, BracketRound[]>()
  for (const r of props.rounds || []) {
    if (!r) continue
    const key = sectionKey(r.section)
    const list = bySection.get(key)
    if (list) list.push(r)
    else bySection.set(key, [r])
  }
  const out = []
  for (const key of SECTION_ORDER) {
    const list = bySection.get(key)
    if (!list || !list.length) continue
    const sorted = [...list].sort((a, b) => {
      const ra = a.section === 'GRAND_FINAL_RESET' ? 1 : 0
      const rb = b.section === 'GRAND_FINAL_RESET' ? 1 : 0
      if (ra !== rb) return ra - rb
      return (a.roundNumber ?? 0) - (b.roundNumber ?? 0)
    })
    const columns = sorted.map((r, ci) => ({
      key: `${r.section}-${r.roundNumber}-${ci}`,
      title: roundTitle(r),
      section: r.section,
      matches: [...(r.matches || [])].sort((a, b) => (a.matchNumber ?? a.id) - (b.matchNumber ?? b.id)),
    }))
    out.push({ key, label: bracketSectionLabel(key, t) || key, columns, layout: layoutSection(columns) })
  }
  return out
})

function layoutSection(columns: { matches: MatchSummary[] }[]) {
  const pos = new Map<number, { x: number; y: number; col: number }>()
  columns.forEach((col, ci) => {
    const x = ci * (COL_W + GAP)
    const prev = ci > 0 ? columns[ci - 1].matches : []
    const placed = col.matches.map((m, i) => {
      let y = null
      if (ci === 0) y = i * PITCH
      else {
        const feeders = prev.filter((f) => f.nextMatchId === m.id && pos.has(f.id))
        if (feeders.length) y = feeders.reduce((sum, f) => sum + (pos.get(f.id)?.y ?? 0), 0) / feeders.length
      }
      return { m, y }
    })
    placed.sort((a, b) => {
      if (a.y === null && b.y === null) return 0
      if (a.y === null) return 1
      if (b.y === null) return -1
      return a.y - b.y
    })
    let last = -Infinity
    for (const p of placed) {
      let y = p.y === null ? (last === -Infinity ? 0 : last + PITCH) : p.y
      if (y < last + PITCH) y = last + PITCH
      pos.set(p.m.id, { x, y, col: ci })
      last = y
    }
  })

  let maxY = 0
  for (const p of pos.values()) maxY = Math.max(maxY, p.y)
  const width = Math.max(COL_W, columns.length * COL_W + (columns.length - 1) * GAP)
  const height = HEAD + maxY + CARD_H + 8

  const lines = []
  for (const col of columns) {
    for (const m of col.matches) {
      if (!m.nextMatchId || !pos.has(m.nextMatchId)) continue
      const a = pos.get(m.id)
      const b = pos.get(m.nextMatchId)
      if (!a || !b || b.col <= a.col) continue
      const x1 = a.x + COL_W
      const y1 = HEAD + a.y + CARD_H / 2
      const x2 = b.x
      const y2 = HEAD + b.y + CARD_H / 2
      const mx = x1 + GAP / 2
      const dy = y2 - y1
      let d
      if (Math.abs(dy) < 1) d = `M${x1} ${y1}H${x2}`
      else {
        const s = dy > 0 ? 1 : -1
        const r = Math.min(6, Math.abs(dy) / 2)
        d = `M${x1} ${y1}H${mx - r}Q${mx} ${y1} ${mx} ${y1 + s * r}V${y2 - s * r}Q${mx} ${y2} ${mx + r} ${y2}H${x2}`
      }
      const done = (m.status === 'COMPLETED' || m.status === 'FORFEIT') && m.winnerEntrantId != null
      const mine =
        props.highlightEntrantId != null &&
        done &&
        String(m.winnerEntrantId) === String(props.highlightEntrantId)
      lines.push({ key: `${m.id}-${m.nextMatchId}`, d, done, mine })
    }
  }
  return { pos, width, height, lines }
}

const contentWidth = computed(() => Math.max(0, ...sections.value.map((s) => s.layout.width)))

function setZoom(z: number) {
  zoom.value = Math.min(1.4, Math.max(0.5, Math.round(z * 100) / 100))
}
function fit() {
  const el = viewport.value
  if (!el || !contentWidth.value) return
  const available = el.clientWidth - 32
  setZoom(Math.min(1, available / contentWidth.value))
}

/* Mobile round list */
const flatColumns = computed(() =>
  sections.value.flatMap((s) =>
    s.columns.map((c) => ({ ...c, id: `${s.key}|${c.key}`, label: sections.value.length > 1 ? `${s.label} · ${c.title}` : c.title })),
  ),
)
const activeColumn = ref('')
watch(
  flatColumns,
  (cols) => {
    if (!cols.length) {
      activeColumn.value = ''
      return
    }
    if (cols.some((c) => c.id === activeColumn.value)) return
    // Prefer the column holding the focused or first live/scheduled match.
    const focus = props.focusMatchId != null ? String(props.focusMatchId) : null
    const byFocus = focus && cols.find((c) => c.matches.some((m) => String(m.id) === focus))
    const byLive = cols.find((c) => c.matches.some((m) => m.status === 'LIVE'))
    const byPending = cols.find((c) => c.matches.some((m) => m.status === 'SCHEDULED' && (m.entrant1 || m.entrant2)))
    activeColumn.value = (byFocus || byLive || byPending || cols[0]).id
  },
  { immediate: true },
)
const mobileColumn = computed(() => flatColumns.value.find((c) => c.id === activeColumn.value) || null)

function select(m: MatchSummary) {
  emit('select', m)
}

onMounted(() => {
  nextTick(() => {
    if (!isMobile.value) fit()
  })
})
</script>

<template>
  <div class="bc" :class="{ 'bc--mobile': isMobile }">
    <template v-if="isMobile">
      <label class="bc__select">
        <span class="tm-eyebrow">{{ t('tournament.bracket.roundLabel') }}</span>
        <el-select v-model="activeColumn" size="large" :aria-label="t('tournament.bracket.selectRoundAria')" :teleported="true">
          <el-option v-for="c in flatColumns" :key="c.id" :label="c.label" :value="c.id" />
        </el-select>
      </label>
      <ol v-if="mobileColumn" class="bc__list">
        <li v-for="m in mobileColumn.matches" :key="m.id">
          <BracketMatchCard
            :match="m"
            :round-label="mobileColumn.title"
            :active="focusMatchId != null && String(focusMatchId) === String(m.id)"
            :highlight-entrant-id="highlightEntrantId"
            @select="select"
          />
        </li>
      </ol>
    </template>

    <template v-else>
      <div class="bc__toolbar" role="toolbar" :aria-label="t('tournament.bracket.zoomToolbarAria')">
        <button type="button" class="bc__tool" :aria-label="t('tournament.bracket.zoomOut')" :disabled="zoom <= 0.5" @click="setZoom(zoom - 0.1)">
          <TmIcon name="zoomOut" :size="16" />
        </button>
        <span class="bc__zoom tm-num" aria-live="polite">{{ Math.round(zoom * 100) }}%</span>
        <button type="button" class="bc__tool" :aria-label="t('tournament.bracket.zoomIn')" :disabled="zoom >= 1.4" @click="setZoom(zoom + 0.1)">
          <TmIcon name="zoomIn" :size="16" />
        </button>
        <button type="button" class="bc__tool bc__tool--text" @click="setZoom(1)">100%</button>
        <button type="button" class="bc__tool bc__tool--text" @click="fit">
          <TmIcon name="fit" :size="15" /> {{ t('tournament.bracket.fitWidth') }}
        </button>
      </div>

      <div ref="viewport" class="bc__viewport" tabindex="0" :aria-label="t('tournament.bracket.canvasAria')">
        <section v-for="s in sections" :key="s.key" class="bc__section" :aria-label="s.label">
          <h3 v-if="sections.length > 1" class="bc__section-title tm-eyebrow">
            <span class="bc__section-dot" :class="`is-${s.key.toLowerCase()}`" aria-hidden="true" />
            {{ s.label }}
          </h3>
          <div class="bc__frame" :style="{ width: `${s.layout.width * zoom}px`, height: `${s.layout.height * zoom}px` }">
            <div
              class="bc__canvas"
              :style="{ width: `${s.layout.width}px`, height: `${s.layout.height}px`, transform: `scale(${zoom})` }"
            >
              <svg class="bc__lines" :width="s.layout.width" :height="s.layout.height" aria-hidden="true">
                <path
                  v-for="l in s.layout.lines"
                  :key="l.key"
                  :d="l.d"
                  class="bc__line"
                  :class="{ 'is-done': l.done, 'is-mine': l.mine }"
                />
              </svg>
              <div
                v-for="(c, ci) in s.columns"
                :key="c.key"
                class="bc__colhead"
                :style="{ left: `${ci * (COL_W + GAP)}px`, width: `${COL_W}px` }"
              >
                <span class="tm-num">R{{ ci + 1 }}</span>
                <span class="bc__coltitle">{{ c.title }}</span>
              </div>
              <template v-for="c in s.columns" :key="`m-${c.key}`">
                <div
                  v-for="m in c.matches"
                  :key="m.id"
                  class="bc__node"
                  :style="{
                    left: `${s.layout.pos.get(m.id)?.x ?? 0}px`,
                    top: `${HEAD + (s.layout.pos.get(m.id)?.y ?? 0)}px`,
                    width: `${COL_W}px`,
                  }"
                >
                  <BracketMatchCard
                    :match="m"
                    :round-label="c.title"
                    :active="focusMatchId != null && String(focusMatchId) === String(m.id)"
                    :highlight-entrant-id="highlightEntrantId"
                    @select="select"
                  />
                </div>
              </template>
            </div>
          </div>
        </section>
      </div>
    </template>
  </div>
</template>

<style scoped>
.bc {
  min-width: 0;
  max-width: 100%;
}

.bc__toolbar {
  display: flex;
  align-items: center;
  gap: 4px;
  margin-bottom: 10px;
  flex-wrap: wrap;
}

.bc__tool {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  min-width: 32px;
  padding: 0 8px;
  justify-content: center;
  border: 1px solid var(--border-strong);
  border-radius: var(--radius-control);
  background: var(--surface);
  color: var(--text);
  font-size: 0.8125rem;
  font-weight: 600;
}

.bc__tool:hover:not(:disabled) {
  border-color: var(--border-control);
  background: var(--surface-2);
}

.bc__tool:disabled {
  opacity: 0.5;
}

.bc__zoom {
  min-width: 48px;
  text-align: center;
  font-size: 0.8125rem;
  font-weight: 600;
  color: var(--text-secondary);
}

.bc__viewport {
  overflow: auto;
  max-width: 100%;
  padding: 16px;
  border: 1px solid var(--border);
  border-radius: var(--radius-panel);
  background-color: var(--surface);
  background-image: radial-gradient(var(--bracket-grid) 1px, transparent 1px);
  background-size: 16px 16px;
  overscroll-behavior-x: contain;
}

.bc__section + .bc__section {
  margin-top: 28px;
  padding-top: 20px;
  border-top: 1px dashed var(--border-strong);
}

.bc__section-title {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
  color: var(--text);
  position: sticky;
  left: 0;
}

.bc__section-dot {
  width: 10px;
  height: 10px;
  border-radius: 2px;
  background: var(--accent);
}

.bc__section-dot.is-losers {
  background: var(--border-control);
}

.bc__section-dot.is-grand_final {
  background: var(--signal);
  box-shadow: inset 0 0 0 1px var(--text);
}

.bc__frame {
  position: relative;
}

.bc__canvas {
  position: absolute;
  top: 0;
  left: 0;
  transform-origin: 0 0;
}

.bc__lines {
  position: absolute;
  inset: 0;
  overflow: visible;
  pointer-events: none;
}

.bc__line {
  fill: none;
  stroke: var(--bracket-line);
  stroke-width: 1.25;
}

.bc__line.is-done {
  stroke: var(--bracket-line-active);
  stroke-width: 1.75;
}

.bc__line.is-mine {
  stroke: var(--signal-strong);
  stroke-width: 3;
}

.bc__colhead {
  position: absolute;
  top: 0;
  display: flex;
  align-items: baseline;
  gap: 8px;
  height: 24px;
  padding-bottom: 4px;
  border-bottom: 1px solid var(--border);
  font-family: var(--font-mono);
  font-size: 0.75rem;
  font-weight: 600;
  letter-spacing: 0.06em;
  text-transform: uppercase;
  color: var(--text-muted);
}

.bc__colhead .tm-num {
  color: var(--accent-text);
}

.bc__coltitle {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.bc__node {
  position: absolute;
}

.bc__select {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-bottom: 14px;
}

.bc__list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
</style>
