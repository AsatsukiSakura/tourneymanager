<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { mappools as mappoolsApi, stages as stagesApi } from '@/api'
import { errorMessage, toApiError } from '@/api/client'
import { useAsync } from '@/composables/useAsync'
import { useIsMobile } from '@/composables/useMediaQuery'
import { confirmAction, toastError, useConsole } from '@/components/console/consoleContext'
import { formatDateTime } from '@/utils/format'
import { STAGE_TYPES, STAGE_TYPE_LABELS } from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import ConsoleNotice from '@/components/console/ConsoleNotice.vue'

const c = useConsole()
const isMobile = useIsMobile()
const tid = computed(() => c.id.value)
const canEdit = computed(() => c.can('mappool') && !c.isArchived.value)

const STAGE_EN = {
  QUALIFIERS: 'Qualifiers',
  RO256: 'Round of 256',
  RO128: 'Round of 128',
  RO64: 'Round of 64',
  RO32: 'Round of 32',
  RO16: 'Round of 16',
  QF: 'Quarterfinals',
  SF: 'Semifinals',
  FINALS: 'Finals',
  GF: 'Grand Finals',
}

const req = useAsync((id, signal) => stagesApi.list(id, { signal }))
const stageList = computed(() => {
  const list = Array.isArray(req.data.value) ? [...req.data.value] : []
  return list.sort((a, b) => (a.sortOrder ?? 0) - (b.sortOrder ?? 0) || a.id - b.id)
})
const usedTypes = computed(() => new Set(stageList.value.map((s) => s.type)))

function load() {
  if (tid.value) req.run(tid.value)
}
watch(tid, load, { immediate: true })

/* ---------------------------------------------------------- stage dialog */
const dialog = reactive({ open: false, mode: 'create', stage: null, saving: false, error: '', fieldErrors: {} })
const form = reactive({ type: 'QUALIFIERS', name: '', sortOrder: 0 })
let nameTouched = false
function markNameTouched() {
  nameTouched = true
}

function nextSortOrder() {
  return stageList.value.reduce((m, s) => Math.max(m, s.sortOrder ?? 0), -1) + 1
}

function openCreate() {
  const firstFree = STAGE_TYPES.find((tp) => !usedTypes.value.has(tp)) || 'QUALIFIERS'
  Object.assign(form, { type: firstFree, name: STAGE_EN[firstFree] || firstFree, sortOrder: Math.max(0, nextSortOrder()) })
  nameTouched = false
  Object.assign(dialog, { open: true, mode: 'create', stage: null, error: '', fieldErrors: {} })
}

function openEdit(stage) {
  Object.assign(form, { type: stage.type, name: stage.name, sortOrder: stage.sortOrder ?? 0 })
  nameTouched = true
  Object.assign(dialog, { open: true, mode: 'edit', stage, error: '', fieldErrors: {} })
}

watch(
  () => form.type,
  (tp) => {
    if (dialog.mode === 'create' && !nameTouched) form.name = STAGE_EN[tp] || tp
  },
)

async function saveStage() {
  dialog.error = ''
  dialog.fieldErrors = {}
  const name = form.name.trim()
  if (!name) {
    dialog.fieldErrors = { name: '请填写赛段名称' }
    return
  }
  if (name.length > 64) {
    dialog.fieldErrors = { name: '赛段名称不超过 64 个字符' }
    return
  }
  const sortOrder = Number.isInteger(form.sortOrder) && form.sortOrder >= 0 ? form.sortOrder : 0
  dialog.saving = true
  try {
    if (dialog.mode === 'create') {
      await stagesApi.create(tid.value, { name, type: form.type, sortOrder })
      ElMessage.success('赛段已创建，并自动生成未发布的空图池')
    } else {
      await stagesApi.update(dialog.stage.id, { name, sortOrder })
      ElMessage.success('赛段已更新')
    }
    dialog.open = false
    load()
  } catch (error) {
    const err = toApiError(error)
    dialog.fieldErrors = err.fieldErrors || {}
    dialog.error = errorMessage(err, '保存失败')
  } finally {
    dialog.saving = false
  }
}

/* -------------------------------------------------------- stage actions */
const busy = ref('')

async function removeStage(stage) {
  const ok = await confirmAction(
    `删除赛段「${stage.name}」将一并删除其图池与槽位。若已被对阵或资格赛场次引用，后端会拒绝删除。`,
    '删除赛段',
    { confirmText: '删除', type: 'warning' },
  )
  if (!ok) return
  busy.value = `del-${stage.id}`
  try {
    await stagesApi.remove(stage.id)
    ElMessage.success('赛段已删除')
  } catch (error) {
    toastError(error, '删除失败')
  } finally {
    busy.value = ''
    load()
  }
}

async function move(stage, dir) {
  const list = stageList.value
  const i = list.findIndex((s) => s.id === stage.id)
  const j = i + dir
  if (i < 0 || j < 0 || j >= list.length) return
  const other = list[j]
  busy.value = `move-${stage.id}`
  try {
    const a = stage.sortOrder ?? i
    let b = other.sortOrder ?? j
    if (a === b) b = a + dir
    await stagesApi.update(stage.id, { sortOrder: Math.max(0, b) })
    await stagesApi.update(other.id, { sortOrder: Math.max(0, a) })
  } catch (error) {
    toastError(error, '调整顺序失败')
  } finally {
    busy.value = ''
    load()
  }
}

async function togglePublish(stage) {
  const pool = stage.mappool
  if (!pool) return
  const publishing = !pool.published
  const ok = await confirmAction(
    publishing
      ? `发布后「${stage.name}」图池将对所有人公开（公开页面、选手与 OBS 叠加层）。`
      : `撤回发布后，公开页面与 OBS 将不再显示「${stage.name}」图池。`,
    publishing ? '发布图池' : '撤回发布',
    { confirmText: publishing ? '发布' : '撤回', type: publishing ? 'info' : 'warning' },
  )
  if (!ok) return
  busy.value = `pub-${stage.id}`
  try {
    if (publishing) await mappoolsApi.publish(pool.id)
    else await mappoolsApi.unpublish(pool.id)
    ElMessage.success(publishing ? '图池已发布' : '已撤回发布')
  } catch (error) {
    toastError(error, publishing ? '发布失败' : '撤回失败')
  } finally {
    busy.value = ''
    load()
  }
}

function editorTo(stage) {
  return stage.mappool ? { name: 'console-mappool-editor', params: { id: tid.value, mappoolId: String(stage.mappool.id) } } : null
}
</script>

<template>
  <div class="sv">
    <SectionHeading index="04" eyebrow="赛段与图池 STAGES" title="赛段与图池" description="每个赛段自动附带一个图池。编辑槽位后发布，公开页面与 OBS 才会显示。">
      <template #actions>
        <TmButton size="sm" icon-left="refresh" :loading="req.loading.value" @click="load">刷新</TmButton>
        <TmButton v-if="canEdit" size="sm" variant="primary" icon-left="plus" @click="openCreate">添加赛段</TmButton>
      </template>
    </SectionHeading>

    <ConsoleNotice v-if="!c.can('mappool')" tone="lock" title="只读模式">
      赛段与图池管理需要主办、管理员或图池负责人（MAPPOOLER）角色。
    </ConsoleNotice>

    <LoadingSkeleton v-if="req.loading.value && !req.loaded.value" variant="table" :count="4" />
    <ErrorState v-else-if="req.error.value && !req.loaded.value" title="无法加载赛段" :error="req.error.value" @retry="load" />
    <EmptyState v-else-if="!stageList.length" icon="music" title="还没有赛段" description="先创建资格赛赛段；淘汰赛赛段也会在生成对阵时自动创建。">
      <TmButton v-if="canEdit" variant="primary" icon-left="plus" @click="openCreate">添加赛段</TmButton>
    </EmptyState>

    <ol v-else class="sv__list" :class="{ 'is-busy': req.loading.value }">
      <li v-for="(s, i) in stageList" :key="s.id" class="sv__stage panel">
        <div class="sv__order">
          <span class="tm-num sv__idx">{{ String(i + 1).padStart(2, '0') }}</span>
          <div v-if="canEdit && stageList.length > 1" class="sv__move">
            <button type="button" :disabled="i === 0 || !!busy" aria-label="上移" @click="move(s, -1)">
              <TmIcon name="chevronDown" :size="14" style="transform: rotate(180deg)" />
            </button>
            <button type="button" :disabled="i === stageList.length - 1 || !!busy" aria-label="下移" @click="move(s, 1)">
              <TmIcon name="chevronDown" :size="14" />
            </button>
          </div>
        </div>

        <div class="sv__info">
          <div class="sv__title-row">
            <span class="sv__type tm-num">{{ s.type }}</span>
            <h3 class="sv__name break-anywhere">{{ s.name }}</h3>
            <span class="tm-xs tm-muted">{{ STAGE_TYPE_LABELS[s.type] || s.type }}</span>
          </div>

          <div v-if="s.mappool" class="sv__pool">
            <StatusStamp :kind="s.mappool.published ? 'success' : 'muted'" :label="s.mappool.published ? '已发布' : '未发布'" size="sm" />
            <span class="sv__pool-name break-anywhere">{{ s.mappool.name || '未命名图池' }}</span>
            <span class="tm-num tm-xs">{{ s.mappool.slotCount ?? 0 }} 个槽位</span>
            <span v-if="s.mappool.published && s.mappool.publishedAt" class="tm-xs tm-muted tm-num">发布于 {{ formatDateTime(s.mappool.publishedAt) }}</span>
            <span v-else-if="s.mappool.updatedAt" class="tm-xs tm-muted tm-num">更新于 {{ formatDateTime(s.mappool.updatedAt) }}</span>
          </div>
          <p v-else class="tm-xs tm-muted">该赛段暂无图池。</p>
        </div>

        <div class="sv__actions">
          <TmButton v-if="editorTo(s) && c.can('mappool')" size="sm" variant="secondary" icon-left="pencil" :to="editorTo(s)">
            {{ s.mappool && s.mappool.slotCount ? '编辑图池' : '添加槽位' }}
          </TmButton>
          <el-tooltip
            v-if="s.mappool && canEdit"
            :disabled="s.mappool.published || (s.mappool.slotCount ?? 0) > 0"
            content="空图池无法发布，请先添加槽位"
            placement="top"
          >
            <span>
              <TmButton
                size="sm"
                :variant="s.mappool.published ? 'ghost' : 'primary'"
                :icon-left="s.mappool.published ? 'lock' : 'broadcast'"
                :disabled="(!s.mappool.published && !(s.mappool.slotCount > 0)) || !!busy"
                :loading="busy === `pub-${s.id}`"
                @click="togglePublish(s)"
              >
                {{ s.mappool.published ? '撤回发布' : '发布' }}
              </TmButton>
            </span>
          </el-tooltip>
          <el-dropdown v-if="canEdit" trigger="click" :teleported="true">
            <TmButton size="sm" variant="ghost" aria-label="更多操作" icon-left="menu" />
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item @click="openEdit(s)">重命名 / 排序</el-dropdown-item>
                <el-dropdown-item divided @click="removeStage(s)">
                  <span class="sv__danger">删除赛段</span>
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </li>
    </ol>

    <ConsoleNotice v-if="stageList.length" tone="info" title="提示">
      生成对阵时会按轮数自动创建淘汰赛赛段与空图池；双败的败者组复用胜者组对应赛段的图池。资格赛图池中 TB 以外的槽位计入种子计算。
    </ConsoleNotice>

    <el-dialog
      v-model="dialog.open"
      :title="dialog.mode === 'create' ? '添加赛段' : '编辑赛段'"
      :width="isMobile ? '94%' : '460px'"
      append-to-body
    >
      <el-form label-position="top" @submit.prevent="saveStage">
        <el-form-item label="赛段类型" required>
          <el-select v-model="form.type" :disabled="dialog.mode === 'edit'" style="width: 100%" :teleported="true">
            <el-option
              v-for="tp in STAGE_TYPES"
              :key="tp"
              :value="tp"
              :label="`${tp} · ${STAGE_TYPE_LABELS[tp]}`"
              :disabled="dialog.mode === 'create' && usedTypes.has(tp)"
            />
          </el-select>
          <p v-if="dialog.mode === 'edit'" class="tm-xs tm-muted sv__hint">赛段类型创建后不可修改。</p>
        </el-form-item>
        <el-form-item label="名称" required :error="dialog.fieldErrors.name">
          <el-input v-model="form.name" maxlength="64" show-word-limit @input="markNameTouched" />
        </el-form-item>
        <el-form-item label="排序（越小越靠前）" :error="dialog.fieldErrors.sortOrder">
          <el-input-number v-model="form.sortOrder" :min="0" :max="999" :step="1" step-strictly controls-position="right" style="width: 100%" />
        </el-form-item>
        <el-alert v-if="dialog.error" type="error" :title="dialog.error" :closable="false" show-icon />
      </el-form>
      <template #footer>
        <div class="sv__footer">
          <TmButton variant="ghost" @click="dialog.open = false">取消</TmButton>
          <TmButton variant="primary" :loading="dialog.saving" @click="saveStage">{{ dialog.mode === 'create' ? '创建赛段' : '保存' }}</TmButton>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.sv {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.is-busy {
  opacity: 0.7;
}

.sv__list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.sv__stage {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: center;
  gap: 14px 18px;
  padding: 14px 18px;
}

.sv__order {
  display: flex;
  align-items: center;
  gap: 6px;
}

.sv__idx {
  font-size: 1.25rem;
  font-weight: 700;
  color: var(--accent-text);
  min-width: 2ch;
}

.sv__move {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.sv__move button {
  display: grid;
  place-items: center;
  width: 24px;
  height: 20px;
  border: 1px solid var(--border-strong);
  border-radius: 4px;
  background: var(--surface);
  color: var(--text-secondary);
}

.sv__move button:disabled {
  opacity: 0.4;
}

.sv__info {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
}

.sv__title-row {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 4px 10px;
}

.sv__type {
  padding: 2px 6px;
  border-radius: var(--radius-stamp);
  background: var(--surface-inverse);
  color: var(--text-inverse);
  font-size: 0.6875rem;
  font-weight: 700;
  letter-spacing: 0.04em;
}

.sv__name {
  font-size: 1.0625rem;
  font-weight: 700;
}

.sv__pool {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 12px;
  font-size: 0.8125rem;
  color: var(--text-secondary);
}

.sv__pool-name {
  font-weight: 600;
  color: var(--text);
}

.sv__actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  align-items: center;
  gap: 6px;
}

.sv__danger {
  color: var(--danger-text);
}

.sv__hint {
  margin-top: 4px;
}

.sv__footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}

@media (max-width: 767px) {
  .sv__stage {
    grid-template-columns: auto minmax(0, 1fr);
  }

  .sv__actions {
    grid-column: 1 / -1;
    justify-content: flex-start;
  }
}
</style>
