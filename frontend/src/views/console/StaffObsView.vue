<script setup lang="ts">
import type { MatchStatus } from '@/api/types'
import type { ApiId } from '@/api'
import type { Query } from '@/api/client'
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { bracket as bracketApi, obs as obsApi } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { useConsole } from '@/components/console/consoleContext'
import { LOCALE_OPTIONS } from '@/i18n'
import { matchStatusLabel } from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import ErrorState from '@/components/ErrorState.vue'
import CopyField from '@/components/console/CopyField.vue'
import ConsoleNotice from '@/components/console/ConsoleNotice.vue'

const { t: tr } = useI18n()
const c = useConsole()
const tid = computed(() => c.id.value)
const t = computed(() => c.tournament.value)

/* -------------------------------------------------------------- options */
const matchId = ref('')
const obsLang = ref('')
const opaqueBg = ref(false)
const debug = ref(false)
const backdrop = ref('checker')

const matchesReq = useAsync((id: ApiId, signal: AbortSignal) => bracketApi.matches(id, {}, { signal }))
const matchList = computed(() => (Array.isArray(matchesReq.data.value) ? matchesReq.data.value : []))
const matchOptions = computed(() =>
  [...matchList.value]
    .filter((m) => !(m.slot1Bye || m.slot2Bye))
    .sort((a, b) => {
      const rank = (s: MatchStatus) => ({ LIVE: 0, SCHEDULED: 1, COMPLETED: 2, FORFEIT: 3 })[s] ?? 4
      return rank(a.status) - rank(b.status) || (a.matchNumber ?? a.id) - (b.matchNumber ?? b.id)
    })
    .map((m) => ({
      value: String(m.id),
      status: m.status,
      label: `M${m.matchNumber ?? m.id} · ${m.entrant1?.displayName || 'TBD'} vs ${m.entrant2?.displayName || 'TBD'}`,
    })),
)

const snapReq = useAsync((id: ApiId, params: Query, signal: AbortSignal) => obsApi.snapshot(id, params, { signal }))
const snapMatch = computed(() => snapReq.data.value?.match || null)

function loadSnapshot() {
  if (!tid.value) return
  snapReq.run(tid.value, matchId.value ? { matchId: matchId.value } : {})
}

function load() {
  if (!tid.value) return
  matchesReq.run(tid.value)
  loadSnapshot()
}
watch(tid, load, { immediate: true })
watch(matchId, loadSnapshot)

/* ------------------------------------------------------------------ urls */
const origin = typeof window !== 'undefined' ? window.location.origin : ''
const path = computed(() => `/obs/${tid.value}`)

function buildQuery(extra: { bg?: string } = {}) {
  const q = new URLSearchParams()
  if (matchId.value) q.set('match', matchId.value)
  if (obsLang.value) q.set('lang', obsLang.value)
  if (opaqueBg.value || extra.bg) q.set('bg', '1')
  if (debug.value) q.set('debug', '1')
  const s = q.toString()
  return s ? `?${s}` : ''
}

const obsUrl = computed(() => `${origin}${path.value}${buildQuery()}`)
const previewSrc = computed(() => `${path.value}${buildQuery()}`)

/* -------------------------------------------------------------- preview */
const frameBox = ref<HTMLElement | null>(null)
const scale = ref(0.4)
const frameKey = ref(0)
let ro: ResizeObserver | null = null

function measure() {
  const el = frameBox.value
  if (!el) return
  const w = el.clientWidth
  if (w > 0) scale.value = w / 1920
}

onMounted(() => {
  measure()
  if (typeof ResizeObserver !== 'undefined' && frameBox.value) {
    ro = new ResizeObserver(() => measure())
    ro.observe(frameBox.value)
  } else {
    window.addEventListener('resize', measure)
  }
})
onBeforeUnmount(() => {
  if (ro) ro.disconnect()
  else window.removeEventListener('resize', measure)
})

function reloadPreview() {
  frameKey.value += 1
  loadSnapshot()
}

function openPreview() {
  window.open(`${path.value}${buildQuery()}`, '_blank', 'noopener')
}

const steps = computed(() => [
  { n: '01', title: tr('console.obs.step1Title'), text: tr('console.obs.step1Desc') },
  { n: '02', title: tr('console.obs.step2Title'), text: tr('console.obs.step2Desc') },
  { n: '03', title: tr('console.obs.step3Title'), text: tr('console.obs.step3Desc') },
  { n: '04', title: tr('console.obs.step4Title'), text: tr('console.obs.step4Desc') },
])
</script>

<template>
  <div class="ob">
    <SectionHeading :index="c.sectionIndex('console-obs', '08')" :eyebrow="tr('console.obs.eyebrow')" :title="tr('console.obs.title')" :description="tr('console.obs.desc')">
      <template #actions>
        <TmButton size="sm" icon-left="refresh" :loading="matchesReq.loading.value || snapReq.loading.value" @click="load">{{ tr('common.refresh') }}</TmButton>
      </template>
    </SectionHeading>

    <ConsoleNotice v-if="t && t.status === 'DRAFT'" tone="warn" :title="tr('console.obs.draftTitle')">
      {{ tr('console.obs.draftDesc') }}
    </ConsoleNotice>

    <div class="ob__grid">
      <section class="ob__controls panel panel--pad">
        <CopyField :value="obsUrl" :label="tr('console.obs.urlLabel')" />

        <div class="ob__opts">
          <label class="ob__field">
            <span class="tm-eyebrow">{{ tr('console.obs.matchLabel') }}</span>
            <el-select v-model="matchId" style="width: 100%" :loading="matchesReq.loading.value" :teleported="true" :placeholder="tr('console.obs.autoFollowPlaceholder')">
              <el-option value="" :label="tr('console.obs.autoFollow')" />
              <el-option v-for="o in matchOptions" :key="o.value" :value="o.value" :label="o.label">
                <span class="ob__opt">
                  <span class="break-anywhere">{{ o.label }}</span>
                  <span class="tm-xs tm-muted">{{ matchStatusLabel(o.status, tr) }}</span>
                </span>
              </el-option>
            </el-select>
          </label>
          <label class="ob__field">
            <span class="tm-eyebrow">{{ tr('console.obs.langLabel') }}</span>
            <el-select v-model="obsLang" style="width: 100%" :teleported="true" :placeholder="tr('console.obs.langFollowBrowser')">
              <el-option value="" :label="tr('console.obs.langFollowBrowser')" />
              <el-option v-for="opt in LOCALE_OPTIONS" :key="opt.code" :value="opt.code" :label="opt.label" />
            </el-select>
          </label>
          <el-checkbox v-model="opaqueBg">{{ tr('console.obs.opaqueOpt') }}</el-checkbox>
          <el-checkbox v-model="debug">{{ tr('console.obs.debugOpt') }}</el-checkbox>
        </div>

        <div class="ob__now">
          <p class="tm-eyebrow">{{ tr('console.obs.nowShowing') }}</p>
          <ErrorState v-if="snapReq.error.value" compact :title="tr('console.obs.snapError')" :error="snapReq.error.value" @retry="loadSnapshot" />
          <p v-else-if="snapReq.loading.value && !snapReq.loaded.value" class="tm-sm tm-muted">{{ tr('console.obs.reading') }}</p>
          <div v-else-if="snapMatch" class="ob__now-match">
            <StatusStamp type="match" :status="snapMatch.status" size="sm" />
            <span class="tm-num"><strong>M{{ snapMatch.matchNumber ?? snapMatch.id }}</strong></span>
            <span class="break-anywhere">
              {{ snapMatch.entrant1?.displayName || 'TBD' }}
              <span class="tm-num">{{ snapMatch.entrant1Score ?? 0 }} – {{ snapMatch.entrant2Score ?? 0 }}</span>
              {{ snapMatch.entrant2?.displayName || 'TBD' }}
            </span>
          </div>
          <p v-else class="tm-sm tm-muted">{{ tr('console.obs.standby') }}</p>
        </div>

        <div class="ob__actions">
          <TmButton variant="primary" icon-right="external" @click="openPreview">{{ tr('console.obs.openWindow') }}</TmButton>
          <TmButton variant="secondary" icon-left="refresh" @click="reloadPreview">{{ tr('console.obs.reloadPreview') }}</TmButton>
        </div>
      </section>

      <section class="ob__preview">
        <div class="ob__preview-head">
          <p class="tm-eyebrow">{{ tr('console.obs.previewEyebrow') }}</p>
          <div class="ob__backdrop" role="radiogroup" :aria-label="tr('console.obs.backdropAria')">
            <button type="button" role="radio" :aria-checked="backdrop === 'checker'" :class="{ 'is-active': backdrop === 'checker' }" @click="backdrop = 'checker'">{{ tr('console.obs.backdropChecker') }}</button>
            <button type="button" role="radio" :aria-checked="backdrop === 'ink'" :class="{ 'is-active': backdrop === 'ink' }" @click="backdrop = 'ink'">{{ tr('console.obs.backdropInk') }}</button>
            <button type="button" role="radio" :aria-checked="backdrop === 'paper'" :class="{ 'is-active': backdrop === 'paper' }" @click="backdrop = 'paper'">{{ tr('console.obs.backdropPaper') }}</button>
          </div>
        </div>
        <div ref="frameBox" class="ob__frame" :class="`is-${backdrop}`">
          <iframe
            :key="`${frameKey}-${previewSrc}`"
            :src="previewSrc"
            :title="tr('console.obs.iframeTitle')"
            class="ob__iframe"
            :style="{ transform: `scale(${scale})` }"
            loading="lazy"
            tabindex="-1"
          />
        </div>
        <p class="tm-xs tm-muted">{{ tr('console.obs.previewNote') }}</p>
      </section>
    </div>

    <section class="ob__steps">
      <p class="tm-eyebrow">{{ tr('console.obs.setupEyebrow') }}</p>
      <ol>
        <li v-for="s in steps" :key="s.n" class="panel">
          <span class="ob__n tm-num">{{ s.n }}</span>
          <div>
            <strong>{{ s.title }}</strong>
            <p class="tm-sm tm-secondary">{{ s.text }}</p>
          </div>
        </li>
      </ol>
    </section>
  </div>
</template>

<style scoped>
.ob {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.ob__grid {
  display: grid;
  grid-template-columns: minmax(300px, 380px) minmax(0, 1fr);
  gap: 20px;
  align-items: start;
}

.ob__controls {
  display: flex;
  flex-direction: column;
  gap: 18px;
  min-width: 0;
}

.ob__opts {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.ob__opts :deep(.el-checkbox) {
  height: auto;
  white-space: normal;
  align-items: flex-start;
}

.ob__opts :deep(.el-checkbox__label) {
  line-height: 1.45;
  font-size: 0.8125rem;
}

.ob__field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.ob__opt {
  display: flex;
  justify-content: space-between;
  gap: 12px;
}

.ob__now {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 12px 14px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
  border: 1px solid var(--border);
}

.ob__now-match {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 10px;
  font-size: 0.875rem;
}

.ob__actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.ob__preview {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
}

.ob__preview-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.ob__backdrop {
  display: inline-flex;
  border: 1px solid var(--border-strong);
  border-radius: var(--radius-control);
  overflow: hidden;
}

.ob__backdrop button {
  padding: 4px 10px;
  border: 0;
  background: var(--surface);
  color: var(--text-secondary);
  font-size: 0.75rem;
  font-weight: 600;
}

.ob__backdrop button + button {
  border-left: 1px solid var(--border-strong);
}

.ob__backdrop button.is-active {
  background: var(--surface-inverse);
  color: var(--text-inverse);
}

.ob__frame {
  position: relative;
  width: 100%;
  aspect-ratio: 16 / 9;
  overflow: hidden;
  border-radius: var(--radius-panel);
  border: 1px solid var(--border-strong);
  clip-path: polygon(0 0, calc(100% - var(--chamfer-lg)) 0, 100% var(--chamfer-lg), 100% 100%, 0 100%);
}

.ob__frame.is-ink {
  background: #0b0e13;
}

.ob__frame.is-paper {
  background: #f4f1e8;
}

.ob__frame.is-checker {
  background-color: #1e2430;
  background-image: linear-gradient(45deg, #2a3140 25%, transparent 25%), linear-gradient(-45deg, #2a3140 25%, transparent 25%),
    linear-gradient(45deg, transparent 75%, #2a3140 75%), linear-gradient(-45deg, transparent 75%, #2a3140 75%);
  background-size: 24px 24px;
  background-position: 0 0, 0 12px, 12px -12px, -12px 0;
}

.ob__iframe {
  position: absolute;
  top: 0;
  left: 0;
  width: 1920px;
  height: 1080px;
  border: 0;
  transform-origin: 0 0;
  background: transparent;
  color-scheme: normal;
  pointer-events: none;
}

.ob__steps ol {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 10px;
  margin-top: 10px;
}

.ob__steps li {
  display: flex;
  gap: 12px;
  padding: 14px 16px;
}

.ob__n {
  font-weight: 700;
  color: var(--accent-text);
}

@media (max-width: 1023px) {
  .ob__grid {
    grid-template-columns: minmax(0, 1fr);
  }

  .ob__preview {
    order: -1;
  }
}
</style>
