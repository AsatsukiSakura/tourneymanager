<script setup lang="ts">
import type { StaffRole, StaffView } from '@/api/types'
import type { ApiId } from '@/api'
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { tournaments as tournamentsApi } from '@/api'
import { errorMessage, toApiError } from '@/api/client'
import { useAsync } from '@/composables/useAsync'
import { useAuthStore } from '@/stores/auth'
import { confirmAction, toastError, useConsole } from '@/components/console/consoleContext'
import { formatDateTime } from '@/utils/format'
import { OSU_USER_URL, STAFF_ROLES, staffRoleLabel } from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import ConsoleNotice from '@/components/console/ConsoleNotice.vue'

const { t } = useI18n()
const c = useConsole()
const auth = useAuthStore()
const tid = computed(() => c.id.value)
const canManage = computed(() => c.can('staff') && !c.isArchived.value)
const canHost = computed(() => c.canGrantHost.value)

const ROLE_HINTS = computed(() => ({
  HOST: t('console.roles.hintHOST'),
  ADMIN: t('console.roles.hintADMIN'),
  MAPPOOLER: t('console.roles.hintMAPPOOLER'),
  REFEREE: t('console.roles.hintREFEREE'),
  STREAMER: t('console.roles.hintSTREAMER'),
  COMMENTATOR: t('console.roles.hintCOMMENTATOR'),
}))

const req = useAsync((id: ApiId, signal: AbortSignal) => tournamentsApi.staff(id, { signal }))
const records = computed(() => (Array.isArray(req.data.value) ? req.data.value : []))
const hostCount = computed(() => records.value.filter((r) => r.role === 'HOST').length)

interface StaffPerson {
  osuUserId: number | null
  username: string
  roles: StaffView[]
  since: string
}

const people = computed(() => {
  const map = new Map<number | string, StaffPerson>()
  for (const r of records.value) {
    const key = r.osuUserId ?? `u-${r.username}`
    if (!map.has(key)) map.set(key, { osuUserId: r.osuUserId, username: r.username, roles: [], since: r.createdAt })
    const person = map.get(key)
    if (person) {
      person.roles.push(r)
      if (r.createdAt && (!person.since || r.createdAt < person.since)) person.since = r.createdAt
    }
  }
  const order = (role?: StaffRole) => role ? STAFF_ROLES.indexOf(role) : -1
  return [...map.values()]
    .map((p) => ({ ...p, roles: p.roles.sort((a, b) => order(a.role) - order(b.role)) }))
    .sort((a, b) => order(a.roles[0]?.role) - order(b.roles[0]?.role) || String(a.username).localeCompare(String(b.username)))
})

function load() {
  if (tid.value) req.run(tid.value)
}
watch(tid, load, { immediate: true })

/* ---------------------------------------------------------------- add */
const form = reactive({ osuUserId: null as number | null, username: '', role: 'REFEREE' as StaffRole })
const adding = ref(false)
const addError = ref('')
const fieldErrors = ref<Record<string, string>>({})

async function add() {
  addError.value = ''
  fieldErrors.value = {}
  const osuUserId = Number(form.osuUserId)
  if (!Number.isInteger(osuUserId) || osuUserId <= 0) {
    fieldErrors.value = { osuUserId: t('console.roles.idInvalid') }
    return
  }
  if (form.role === 'HOST' && !canHost.value) {
    fieldErrors.value = { role: t('console.roles.hostOnlyGrant') }
    return
  }
  const exists = records.value.some((r) => Number(r.osuUserId) === osuUserId && r.role === form.role)
  if (exists) {
    fieldErrors.value = { role: t('console.roles.alreadyHasRole') }
    return
  }
  adding.value = true
  try {
    await tournamentsApi.addStaff(tid.value, {
      osuUserId,
      username: form.username.trim() || null,
      role: form.role,
    })
    ElMessage.success(t('console.roles.addedToast', { role: staffRoleLabel(form.role, t) }))
    form.osuUserId = null
    form.username = ''
    load()
  } catch (error) {
    const err = toApiError(error)
    fieldErrors.value = err.fieldErrors || {}
    addError.value = errorMessage(err, t('console.roles.addFailed'))
  } finally {
    adding.value = false
  }
}

/* -------------------------------------------------------------- remove */
const removing = ref<number | null>(null)

function removeBlock(r: StaffView) {
  if (!canManage.value) return t('console.roles.noManagePerm')
  if (r.role === 'HOST' && !canHost.value) return t('console.roles.hostOnlyRemove')
  if (r.role === 'HOST' && hostCount.value <= 1) return t('console.roles.lastHostBlock')
  return ''
}

async function remove(person: StaffPerson, r: StaffView) {
  if (removeBlock(r)) return
  const self = auth.user && Number(auth.user.osuUserId) === Number(person.osuUserId)
  const roleName = staffRoleLabel(r.role, t)
  const ok = await confirmAction(
    self
      ? t('console.roles.removeSelfConfirm', { role: roleName })
      : t('console.roles.removeOtherConfirm', { name: person.username, role: roleName }),
    t('console.roles.removeTitle'),
    { confirmText: t('team.panel.remove'), type: 'warning' },
  )
  if (!ok) return
  removing.value = r.id
  try {
    await tournamentsApi.removeStaff(tid.value, r.id)
    ElMessage.success(t('console.roles.removedToast'))
    if (self) c.reload()
  } catch (error) {
    toastError(error, t('console.roles.removeFailed'))
  } finally {
    removing.value = null
    load()
  }
}
</script>

<template>
  <div class="sr">
    <SectionHeading :index="c.sectionIndex('console-roles', '07')" :eyebrow="t('console.roles.eyebrow')" :title="t('console.roles.title')" :description="t('console.roles.desc')">
      <template #actions>
        <TmButton size="sm" icon-left="refresh" :loading="req.loading.value" @click="load">{{ t('common.refresh') }}</TmButton>
      </template>
    </SectionHeading>

    <div class="sr__grid">
      <section class="sr__list">
        <LoadingSkeleton v-if="req.loading.value && !req.loaded.value" variant="table" :count="4" />
        <ErrorState v-else-if="req.error.value && !req.loaded.value" :title="t('console.roles.loadError')" :error="req.error.value" @retry="load" />
        <EmptyState v-else-if="!people.length" icon="shield" :title="t('console.roles.emptyTitle')" />
        <ul v-else class="sr__people">
          <li v-for="p in people" :key="p.osuUserId ?? p.username" class="sr__person panel">
            <div class="sr__who">
              <span class="sr__mono tm-num" aria-hidden="true">{{ String(p.username || '?').slice(0, 2).toUpperCase() }}</span>
              <div class="sr__id">
                <a v-if="OSU_USER_URL(p.osuUserId)" :href="OSU_USER_URL(p.osuUserId) ?? undefined" target="_blank" rel="noopener noreferrer" class="sr__name break-anywhere">
                  {{ p.username || '—' }}
                </a>
                <span v-else class="sr__name">{{ p.username || '—' }}</span>
                <span class="tm-xs tm-muted tm-num">#{{ p.osuUserId }} · {{ t('console.roles.since', { time: formatDateTime(p.since) }) }}</span>
              </div>
              <span v-if="auth.user && Number(auth.user.osuUserId) === Number(p.osuUserId)" class="sr__you">{{ t('common.you') }}</span>
            </div>
            <ul class="sr__roles">
              <li v-for="r in p.roles" :key="r.id" class="sr__role" :class="`is-${r.role.toLowerCase()}`">
                <span>{{ staffRoleLabel(r.role, t) }}</span>
                <el-tooltip v-if="canManage" :content="removeBlock(r) || t('console.roles.removeRoleTip')" placement="top">
                  <span class="sr__xwrap">
                    <button
                      type="button"
                      class="sr__x"
                      :disabled="!!removeBlock(r) || removing === r.id"
                      :aria-label="removeBlock(r) || t('console.roles.removeRoleAria', { name: p.username, role: staffRoleLabel(r.role, t) })"
                      @click="remove(p, r)"
                    >
                      <TmIcon :name="removeBlock(r) ? 'lock' : 'close'" :size="12" :stroke="2.25" />
                    </button>
                  </span>
                </el-tooltip>
              </li>
            </ul>
          </li>
        </ul>
      </section>

      <aside class="sr__side">
        <section v-if="canManage" class="panel panel--pad sr__add">
          <p class="tm-eyebrow">{{ t('console.roles.addEyebrow') }}</p>
          <el-form label-position="top" @submit.prevent="add">
            <el-form-item :label="t('common.playerId')" required :error="fieldErrors.osuUserId">
              <el-input-number v-model="form.osuUserId" :min="1" :step="1" step-strictly :controls="false" :placeholder="t('console.roles.idPlaceholder')" style="width: 100%" />
            </el-form-item>
            <el-form-item :label="t('console.roles.usernameHint')" :error="fieldErrors.username">
              <el-input v-model="form.username" maxlength="64" :placeholder="t('console.roles.usernamePlaceholder')" />
            </el-form-item>
            <el-form-item :label="t('console.roles.roleLabel')" required :error="fieldErrors.role">
              <el-select v-model="form.role" style="width: 100%" :teleported="true">
                <el-option v-for="r in STAFF_ROLES" :key="r" :value="r" :label="staffRoleLabel(r, t)" :disabled="r === 'HOST' && !canHost">
                  <div class="sr__opt">
                    <span>{{ staffRoleLabel(r, t) }} <span class="tm-num tm-xs tm-muted">{{ r }}</span></span>
                  </div>
                </el-option>
              </el-select>
              <p class="tm-xs tm-muted sr__hint">{{ ROLE_HINTS[form.role] }}</p>
            </el-form-item>
            <el-alert v-if="addError" type="error" :title="addError" :closable="false" show-icon class="sr__err" />
            <TmButton type="submit" variant="primary" block icon-left="plus" :loading="adding">{{ t('console.roles.addBtn') }}</TmButton>
          </el-form>
        </section>
        <ConsoleNotice v-else tone="lock" :title="t('common.readonly')">
          {{ c.isArchived.value ? t('console.roles.archivedReadonly') : t('console.roles.needManageReadonly') }}
        </ConsoleNotice>

        <section class="panel panel--pad">
          <p class="tm-eyebrow">{{ t('console.roles.permsEyebrow') }}</p>
          <dl class="sr__matrix">
            <div v-for="r in STAFF_ROLES" :key="r">
              <dt><span class="sr__role sr__role--static" :class="`is-${r.toLowerCase()}`">{{ staffRoleLabel(r, t) }}</span></dt>
              <dd>{{ ROLE_HINTS[r] }}</dd>
            </div>
          </dl>
          <p class="tm-xs tm-muted">{{ t('console.roles.lastHostNote') }}</p>
        </section>
      </aside>
    </div>
  </div>
</template>

<style scoped>
.sr {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.sr__grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 340px;
  gap: 20px;
  align-items: start;
}

.sr__people {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.sr__person {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px 16px;
  padding: 12px 16px;
}

.sr__who {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
  flex: 1 1 220px;
}

.sr__mono {
  display: grid;
  place-items: center;
  flex: none;
  width: 36px;
  height: 36px;
  border-radius: 8px;
  background: var(--surface-3);
  color: var(--text-secondary);
  font-weight: 700;
  font-size: 0.8125rem;
}

.sr__id {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.sr__name {
  font-weight: 700;
  color: var(--text);
}

a.sr__name:hover {
  color: var(--accent-text);
}

.sr__you {
  flex: none;
  padding: 1px 6px;
  border-radius: var(--radius-stamp);
  background: var(--signal);
  color: var(--text-on-signal);
  font-size: 0.75rem;
  font-weight: 700;
}

.sr__roles {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.sr__role {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 26px;
  padding: 0 4px 0 10px;
  border-radius: var(--radius-stamp);
  border: 1px solid var(--border-strong);
  background: var(--surface-2);
  font-size: 0.75rem;
  font-weight: 600;
}

.sr__role--static {
  padding-right: 10px;
}

.sr__role.is-host {
  background: var(--surface-inverse);
  border-color: var(--surface-inverse);
  color: var(--text-inverse);
}

.sr__role.is-admin {
  background: var(--accent-subtle);
  border-color: var(--accent-border);
  color: var(--accent-text);
}

.sr__xwrap {
  display: inline-flex;
}

.sr__x {
  display: grid;
  place-items: center;
  width: 20px;
  height: 20px;
  border: 0;
  border-radius: 3px;
  background: transparent;
  color: inherit;
  opacity: 0.75;
}

.sr__x:hover:not(:disabled) {
  opacity: 1;
  background: var(--danger-bg);
  color: var(--danger-text);
}

.sr__x:disabled {
  opacity: 0.45;
}

.sr__side {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.sr__add :deep(.el-form) {
  margin-top: 12px;
}

.sr__hint {
  margin-top: 4px;
  line-height: 1.5;
}

.sr__err {
  margin-bottom: 12px;
}

.sr__matrix {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin: 12px 0;
}

.sr__matrix div {
  display: grid;
  grid-template-columns: 96px minmax(0, 1fr);
  gap: 10px;
  align-items: baseline;
}

.sr__matrix dd {
  margin: 0;
  font-size: 0.8125rem;
  color: var(--text-secondary);
}

@media (max-width: 1100px) {
  .sr__grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
