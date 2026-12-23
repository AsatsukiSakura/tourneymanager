<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { bracket as bracketApi, obs as obsApi } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { useConsole } from '@/components/console/consoleContext'
import { MATCH_STATUS_LABELS } from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import ErrorState from '@/components/ErrorState.vue'
import CopyField from '@/components/console/CopyField.vue'
import ConsoleNotice from '@/components/console/ConsoleNotice.vue'

const c = useConsole()
const tid = computed(() => c.id.value)
const t = computed(() => c.tournament.value)

/* -------------------------------------------------------------- options */
const matchId = ref('')
const opaqueBg = ref(false)
const debug = ref(false)
const backdrop = ref('checker')

const matchesReq = useAsync((id, signal) => bracketApi.matches(id, {}, { signal }))
const matchList = computed(() => (Array.isArray(matchesReq.data.value) ? matchesReq.data.value : []))
const matchOptions = computed(() =>
  [...matchList.value]
    .filter((m) => !(m.slot1Bye || m.slot2Bye))
    .sort((a, b) => {
      const rank = (s) => ({ LIVE: 0, SCHEDULED: 1, COMPLETED: 2, FORFEIT: 3 })[s] ?? 4
      return rank(a.status) - rank(b.status) || (a.matchNumber ?? a.id) - (b.matchNumber ?? b.id)
    })
    .map((m) => ({
      value: String(m.id),
      status: m.status,
      label: `M${m.matchNumber ?? m.id} · ${m.entrant1?.displayName || 'TBD'} vs ${m.entrant2?.displayName || 'TBD'}`,
    })),
)

const snapReq = useAsync((id, params, signal) => obsApi.snapshot(id, params, { signal }))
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

function buildQuery(extra = {}) {
  const q = new URLSearchParams()
  if (matchId.value) q.set('match', matchId.value)
  if (opaqueBg.value || extra.bg) q.set('bg', '1')
  if (debug.value) q.set('debug', '1')
  const s = q.toString()
  return s ? `?${s}` : ''
}

const obsUrl = computed(() => `${origin}${path.value}${buildQuery()}`)
const previewSrc = computed(() => `${path.value}${buildQuery()}`)

/* -------------------------------------------------------------- preview */
const frameBox = ref(null)
const scale = ref(0.4)
const frameKey = ref(0)
let ro = null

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

const steps = [
  { n: '01', title: '添加浏览器源', text: 'OBS → 来源 → 添加 → 浏览器（Browser Source），粘贴上方链接。' },
  { n: '02', title: '尺寸 1920 × 1080', text: '宽 1920、高 1080；不要填写自定义 CSS，页面背景本身透明。' },
  { n: '03', title: '不可见时关闭源', text: '勾选「当不可见时关闭源」与「场景激活时刷新浏览器」，节省资源。' },
  { n: '04', title: '固定比赛（可选）', text: '默认自动跟随：进行中 → 最早未开始 → 最近结束。需要多路直播时为每路固定一场比赛。' },
]
</script>

<template>
  <div class="ob">
    <SectionHeading index="08" eyebrow="直播叠加 OBS" title="OBS 直播叠加层" description="公开只读的 1920×1080 透明叠加页，无需登录；只显示已发布的图池与公开比分。">
      <template #actions>
        <TmButton size="sm" icon-left="refresh" :loading="matchesReq.loading.value || snapReq.loading.value" @click="load">刷新</TmButton>
      </template>
    </SectionHeading>

    <ConsoleNotice v-if="t && t.status === 'DRAFT'" tone="warn" title="草稿赛事不会显示叠加层">
      OBS 页面对草稿赛事返回 404，开放报名后才可使用。
    </ConsoleNotice>

    <div class="ob__grid">
      <section class="ob__controls panel panel--pad">
        <CopyField :value="obsUrl" label="浏览器源链接 BROWSER SOURCE URL" />

        <div class="ob__opts">
          <label class="ob__field">
            <span class="tm-eyebrow">比赛 MATCH</span>
            <el-select v-model="matchId" style="width: 100%" :loading="matchesReq.loading.value" :teleported="true" placeholder="自动跟随">
              <el-option value="" label="自动跟随（推荐）" />
              <el-option v-for="o in matchOptions" :key="o.value" :value="o.value" :label="o.label">
                <span class="ob__opt">
                  <span class="break-anywhere">{{ o.label }}</span>
                  <span class="tm-xs tm-muted">{{ MATCH_STATUS_LABELS[o.status] }}</span>
                </span>
              </el-option>
            </el-select>
          </label>
          <el-checkbox v-model="opaqueBg">不透明背景（?bg=1，便于在浏览器中查看）</el-checkbox>
          <el-checkbox v-model="debug">调试信息（?debug=1，显示安全区与连接状态）</el-checkbox>
        </div>

        <div class="ob__now">
          <p class="tm-eyebrow">当前输出 NOW SHOWING</p>
          <ErrorState v-if="snapReq.error.value" compact title="无法读取叠加数据" :error="snapReq.error.value" @retry="loadSnapshot" />
          <p v-else-if="snapReq.loading.value && !snapReq.loaded.value" class="tm-sm tm-muted">读取中…</p>
          <div v-else-if="snapMatch" class="ob__now-match">
            <StatusStamp type="match" :status="snapMatch.status" size="sm" />
            <span class="tm-num"><strong>M{{ snapMatch.matchNumber ?? snapMatch.id }}</strong></span>
            <span class="break-anywhere">
              {{ snapMatch.entrant1?.displayName || 'TBD' }}
              <span class="tm-num">{{ snapMatch.entrant1Score ?? 0 }} – {{ snapMatch.entrant2Score ?? 0 }}</span>
              {{ snapMatch.entrant2?.displayName || 'TBD' }}
            </span>
          </div>
          <p v-else class="tm-sm tm-muted">暂无对阵，叠加层仅显示待机内容。</p>
        </div>

        <div class="ob__actions">
          <TmButton variant="primary" icon-right="external" @click="openPreview">新窗口打开</TmButton>
          <TmButton variant="secondary" icon-left="refresh" @click="reloadPreview">重新加载预览</TmButton>
        </div>
      </section>

      <section class="ob__preview">
        <div class="ob__preview-head">
          <p class="tm-eyebrow">预览 PREVIEW · 16:9</p>
          <div class="ob__backdrop" role="radiogroup" aria-label="预览背景">
            <button type="button" role="radio" :aria-checked="backdrop === 'checker'" :class="{ 'is-active': backdrop === 'checker' }" @click="backdrop = 'checker'">棋盘</button>
            <button type="button" role="radio" :aria-checked="backdrop === 'ink'" :class="{ 'is-active': backdrop === 'ink' }" @click="backdrop = 'ink'">深色</button>
            <button type="button" role="radio" :aria-checked="backdrop === 'paper'" :class="{ 'is-active': backdrop === 'paper' }" @click="backdrop = 'paper'">浅色</button>
          </div>
        </div>
        <div ref="frameBox" class="ob__frame" :class="`is-${backdrop}`">
          <iframe
            :key="`${frameKey}-${previewSrc}`"
            :src="previewSrc"
            title="OBS 叠加层预览"
            class="ob__iframe"
            :style="{ transform: `scale(${scale})` }"
            loading="lazy"
            tabindex="-1"
          />
        </div>
        <p class="tm-xs tm-muted">预览按容器宽度等比缩放 1920×1080 舞台；实际直播请以 OBS 中显示为准。</p>
      </section>
    </div>

    <section class="ob__steps">
      <p class="tm-eyebrow">设置步骤 SETUP</p>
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
