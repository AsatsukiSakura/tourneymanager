<script setup lang="ts">
import type { StageView, StageType } from '@/api/types'
import type { ApiId } from '@/api'
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { mappools as mappoolsApi, stages as stagesApi } from '@/api'
import { errorMessage, toApiError } from '@/api/client'
import { useAsync } from '@/composables/useAsync'
import { useIsMobile } from '@/composables/useMediaQuery'
import { confirmAction, toastError, useConsole } from '@/components/console/consoleContext'
import { formatDateTime } from '@/utils/format'
import { STAGE_TYPES, stageTypeLabel } from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import ConsoleNotice from '@/components/console/ConsoleNotice.vue'

const { t } = useI18n()
const c = useConsole()
const isMobile = useIsMobile()
const tid = computed(() => c.id.value)
const canEdit = computed(() => c.can('mappool') && !c.isArchived.value)

const STAGE_EN: Record<StageType, string> = {
  QUALIFIERS: 'Qualifiers',
  GROUP_1: 'Group Pool 1',
  GROUP_2: 'Group Pool 2',
  SWISS_1: 'Swiss Pool 1',
  SWISS_2: 'Swiss Pool 2',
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

const req = useAsync((id: ApiId, signal: AbortSignal) => stagesApi.list(id, { signal }))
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
const dialog = reactive({ open: false, mode: 'create', stage: null as StageView | null, saving: false, error: '', fieldErrors: {} as Record<string, string> })
const form = reactive({ type: 'QUALIFIERS' as StageType, name: '', sortOrder: 0 })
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
  Object.assign(dialog, { open: true, mode: 'create', stage: null, error: '', fieldErrors: {} as Record<string, string> })
}

function openEdit(stage: StageView) {
  Object.assign(form, { type: stage.type, name: stage.name, sortOrder: stage.sortOrder ?? 0 })
  nameTouched = true
  Object.assign(dialog, { open: true, mode: 'edit', stage, error: '', fieldErrors: {} as Record<string, string> })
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
    dialog.fieldErrors = { name: t('console.stages.nameRequired') }
    return
  }
  if (name.length > 64) {
    dialog.fieldErrors = { name: t('console.stages.nameMax') }
    return
  }
  const sortOrder = Number.isInteger(form.sortOrder) && form.sortOrder >= 0 ? form.sortOrder : 0
  dialog.saving = true
  try {
    if (dialog.mode === 'create') {
      await stagesApi.create(tid.value, { name, type: form.type, sortOrder })
      ElMessage.success(t('console.stages.createdToast'))
    } else if (dialog.stage) {
      await stagesApi.update(dialog.stage.id, { name, sortOrder })
      ElMessage.success(t('console.stages.updatedToast'))
    }
    dialog.open = false
    load()
  } catch (error) {
    const err = toApiError(error)
    dialog.fieldErrors = err.fieldErrors || {}
    dialog.error = errorMessage(err, t('console.stages.saveFailed'))
  } finally {
    dialog.saving = false
  }
}

/* -------------------------------------------------------- stage actions */
const busy = ref('')

async function removeStage(stage: StageView) {
  const ok = await confirmAction(
    t('console.stages.deleteConfirm', { name: stage.name }),
    t('console.stages.deleteStage'),
    { confirmText: t('common.delete'), type: 'warning' },
  )
  if (!ok) return
  busy.value = `del-${stage.id}`
  try {
    await stagesApi.remove(stage.id)
    ElMessage.success(t('console.stages.deletedToast'))
  } catch (error) {
    toastError(error, t('console.stages.deleteFailed'))
  } finally {
    busy.value = ''
    load()
  }
}

async function move(stage: StageView, dir: number) {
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
    toastError(error, t('console.stages.moveFailed'))
  } finally {
    busy.value = ''
    load()
  }
}

async function togglePublish(stage: StageView) {
  const pool = stage.mappool
  if (!pool) return
  const publishing = !pool.published
  const ok = await confirmAction(
    publishing
      ? t('console.stages.publishConfirm', { name: stage.name })
      : t('console.stages.unpublishConfirm', { name: stage.name }),
    publishing ? t('console.stages.publishTitle') : t('console.stages.unpublish'),
    { confirmText: publishing ? t('console.stages.publish') : t('team.panel.withdraw'), type: publishing ? 'info' : 'warning' },
  )
  if (!ok) return
  busy.value = `pub-${stage.id}`
  try {
    if (publishing) await mappoolsApi.publish(pool.id)
    else await mappoolsApi.unpublish(pool.id)
    ElMessage.success(publishing ? t('console.stages.publishedToast') : t('console.stages.unpublishedToast'))
  } catch (error) {
    toastError(error, publishing ? t('console.stages.publishFailed') : t('console.stages.unpublishFailed'))
  } finally {
    busy.value = ''
    load()
  }
}

function editorTo(stage: StageView) {
  return stage.mappool ? { name: 'console-mappool-editor', params: { id: tid.value, mappoolId: String(stage.mappool.id) } } : null
}
</script>

<template>
  <div class="sv">
    <SectionHeading :index="c.sectionIndex('console-stages', '04')" :eyebrow="t('console.stages.eyebrow')" :title="t('console.stages.title')" :description="t('console.stages.desc')">
      <template #actions>
        <TmButton size="sm" icon-left="refresh" :loading="req.loading.value" @click="load">{{ t('common.refresh') }}</TmButton>
        <TmButton v-if="canEdit" size="sm" variant="primary" icon-left="plus" @click="openCreate">{{ t('console.stages.addStage') }}</TmButton>
      </template>
    </SectionHeading>

    <ConsoleNotice v-if="!c.can('mappool')" tone="lock" :title="t('common.readonlyMode')">
      {{ t('console.stages.readonlyDesc') }}
    </ConsoleNotice>

    <LoadingSkeleton v-if="req.loading.value && !req.loaded.value" variant="table" :count="4" />
    <ErrorState v-else-if="req.error.value && !req.loaded.value" :title="t('console.stages.loadError')" :error="req.error.value" @retry="load" />
    <EmptyState v-else-if="!stageList.length" icon="music" :title="t('console.stages.emptyTitle')" :description="t('console.stages.emptyDesc')">
      <TmButton v-if="canEdit" variant="primary" icon-left="plus" @click="openCreate">{{ t('console.stages.addStage') }}</TmButton>
    </EmptyState>

    <ol v-else class="sv__list" :class="{ 'is-busy': req.loading.value }">
      <li v-for="(s, i) in stageList" :key="s.id" class="sv__stage panel">
        <div class="sv__order">
          <span class="tm-num sv__idx">{{ String(i + 1).padStart(2, '0') }}</span>
          <div v-if="canEdit && stageList.length > 1" class="sv__move">
            <button type="button" :disabled="i === 0 || !!busy" :aria-label="t('common.moveUp')" @click="move(s, -1)">
              <TmIcon name="chevronDown" :size="14" style="transform: rotate(180deg)" />
            </button>
            <button type="button" :disabled="i === stageList.length - 1 || !!busy" :aria-label="t('common.moveDown')" @click="move(s, 1)">
              <TmIcon name="chevronDown" :size="14" />
            </button>
          </div>
        </div>

        <div class="sv__info">
          <div class="sv__title-row">
            <span class="sv__type tm-num">{{ s.type }}</span>
            <h3 class="sv__name break-anywhere">{{ s.name }}</h3>
            <span class="tm-xs tm-muted">{{ stageTypeLabel(s.type, t) }}</span>
          </div>

          <div v-if="s.mappool" class="sv__pool">
            <StatusStamp :kind="s.mappool.published ? 'success' : 'muted'" :label="s.mappool.published ? t('tournament.mappools.published') : t('mappool.unpublished')" size="sm" />
            <span class="sv__pool-name break-anywhere">{{ s.mappool.name || t('console.stages.unnamedPool') }}</span>
            <span class="tm-num tm-xs">{{ t('console.stages.slotsCount', { count: s.mappool.slotCount ?? 0 }) }}</span>
            <span v-if="s.mappool.published && s.mappool.publishedAt" class="tm-xs tm-muted tm-num">{{ t('common.publishedAt', { time: formatDateTime(s.mappool.publishedAt) }) }}</span>
            <span v-else-if="s.mappool.updatedAt" class="tm-xs tm-muted tm-num">{{ t('common.updatedAt', { time: formatDateTime(s.mappool.updatedAt) }) }}</span>
          </div>
          <p v-else class="tm-xs tm-muted">{{ t('console.stages.noPool') }}</p>
        </div>

        <div class="sv__actions">
          <TmButton v-if="editorTo(s) && c.can('mappool')" size="sm" variant="secondary" icon-left="pencil" :to="editorTo(s)">
            {{ s.mappool && s.mappool.slotCount ? t('console.stages.editPool') : t('console.stages.addSlot') }}
          </TmButton>
          <el-tooltip
            v-if="s.mappool && canEdit"
            :disabled="s.mappool.published || (s.mappool.slotCount ?? 0) > 0"
            :content="t('console.stages.emptyPoolTip')"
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
                {{ s.mappool.published ? t('console.stages.unpublish') : t('console.stages.publish') }}
              </TmButton>
            </span>
          </el-tooltip>
          <el-dropdown v-if="canEdit" trigger="click" :teleported="true">
            <TmButton size="sm" variant="ghost" :aria-label="t('common.moreActions')" icon-left="menu" />
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item @click="openEdit(s)">{{ t('console.stages.renameOrOrder') }}</el-dropdown-item>
                <el-dropdown-item divided @click="removeStage(s)">
                  <span class="sv__danger">{{ t('console.stages.deleteStage') }}</span>
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </li>
    </ol>

    <ConsoleNotice v-if="stageList.length" tone="info" :title="t('console.stages.hintTitle')">
      {{ t('console.stages.hintDesc') }}
    </ConsoleNotice>

    <el-dialog
      v-model="dialog.open"
      :title="dialog.mode === 'create' ? t('console.stages.addStage') : t('console.stages.editStage')"
      :width="isMobile ? '94%' : '460px'"
      append-to-body
    >
      <el-form label-position="top" @submit.prevent="saveStage">
        <el-form-item :label="t('console.stages.typeLabel')" required>
          <el-select v-model="form.type" :disabled="dialog.mode === 'edit'" style="width: 100%" :teleported="true">
            <el-option
              v-for="tp in STAGE_TYPES"
              :key="tp"
              :value="tp"
              :label="`${tp} · ${stageTypeLabel(tp, t)}`"
              :disabled="dialog.mode === 'create' && usedTypes.has(tp)"
            />
          </el-select>
          <p v-if="dialog.mode === 'edit'" class="tm-xs tm-muted sv__hint">{{ t('console.stages.typeImmutable') }}</p>
        </el-form-item>
        <el-form-item :label="t('console.stages.nameLabel')" required :error="dialog.fieldErrors.name">
          <el-input v-model="form.name" maxlength="64" show-word-limit @input="markNameTouched" />
        </el-form-item>
        <el-form-item :label="t('console.stages.sortLabel')" :error="dialog.fieldErrors.sortOrder">
          <el-input-number v-model="form.sortOrder" :min="0" :max="999" :step="1" step-strictly controls-position="right" style="width: 100%" />
        </el-form-item>
        <el-alert v-if="dialog.error" type="error" :title="dialog.error" :closable="false" show-icon />
      </el-form>
      <template #footer>
        <div class="sv__footer">
          <TmButton variant="ghost" @click="dialog.open = false">{{ t('common.cancel') }}</TmButton>
          <TmButton variant="primary" :loading="dialog.saving" @click="saveStage">{{ dialog.mode === 'create' ? t('console.stages.createStageBtn') : t('common.save') }}</TmButton>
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
  font-size: 0.75rem;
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
