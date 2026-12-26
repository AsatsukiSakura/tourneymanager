<script setup lang="ts">
import type { StaffRole, TournamentDetail } from '@/api/types'
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { tournaments as tournamentsApi } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { useAuthStore } from '@/stores/auth'
import { formatDecimal, formatNumber, hasCjk } from '@/utils/format'
import { STAFF_ROLES, roleLabel, staffRoleLabel } from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import RulesetChip from '@/components/RulesetChip.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import UserAvatar from '@/components/UserAvatar.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import TournamentFormDialog from '@/components/TournamentFormDialog.vue'

const { t } = useI18n()
const auth = useAuthStore()
const router = useRouter()
const user = computed(() => auth.user)

const mine = useAsync((signal: AbortSignal) => tournamentsApi.list({ mine: 'true', size: 50, sort: 'createdAt,desc' }, { signal }))
function load() {
  mine.run()
}
onMounted(() => {
  auth.refresh()
  load()
})

const list = computed(() => mine.data.value?.items || [])
const byId = computed(() => new Map(list.value.map((t) => [Number(t.id), t])))

const assignments = computed(() => {
  const map = new Map<number, StaffRole[]>()
  for (const r of auth.staffRoles) {
    const id = Number(r.tournamentId)
    const roles = map.get(id)
    if (roles) roles.push(r.role)
    else map.set(id, [r.role])
  }
  return [...map.entries()]
    .map(([id, roles]) => ({
      id,
      roles: roles.sort((a, b) => STAFF_ROLES.indexOf(a) - STAFF_ROLES.indexOf(b)),
      t: byId.value.get(id) || null,
    }))
    .sort((a, b) => b.id - a.id)
})

const otherTournaments = computed(() => list.value.filter((t) => !assignments.value.some((a) => a.id === Number(t.id))))

const profile = computed(() => [
  { k: 'osu! ID', v: user.value?.osuUserId ?? '—' },
  { k: t('player.globalRank'), v: user.value?.globalRank != null ? `#${formatNumber(user.value?.globalRank)}` : '—' },
  { k: 'PP', v: user.value?.pp != null ? formatDecimal(user.value?.pp, 0) : '—' },
  { k: t('player.region'), v: user.value?.countryCode || '—' },
])

const showCreate = ref(false)
function onCreated(t: TournamentDetail) {
  auth.refresh()
  if (t?.id) router.push({ name: 'console-overview', params: { id: String(t.id) } })
}
</script>

<template>
  <div class="hub container container--wide page-section">
    <section class="hub__profile">
      <div class="hub__card ticket-lg">
        <UserAvatar :url="user?.avatarUrl || ''" :name="user?.username" :size="72" />
        <div class="hub__who">
          <p class="tm-eyebrow hub__eyebrow">{{ t('player.eyebrow') }}</p>
          <h1 class="hub__name" :class="{ 'has-cjk': hasCjk(user?.username) }">{{ user?.username || '—' }}</h1>
          <div class="cluster">
            <StatusStamp v-if="auth.superAdmin" kind="signal" :label="roleLabel('SUPER_ADMIN', t)" />
            <StatusStamp v-if="assignments.length" kind="accent" :label="t('player.assignmentsCount', { count: assignments.length })" />
          </div>
        </div>
        <dl class="hub__stats">
          <div v-for="p in profile" :key="p.k">
            <dt>{{ p.k }}</dt>
            <dd class="tm-num">{{ p.v }}</dd>
          </div>
        </dl>
      </div>
    </section>

    <div class="hub__grid">
      <section id="staff" class="hub__section">
        <SectionHeading index="01" :eyebrow="t('player.staffEyebrow')" :title="t('player.staffTitle')">
          <template #actions>
            <TmButton variant="primary" icon-left="plus" @click="showCreate = true">{{ t('home.createTournament') }}</TmButton>
          </template>
        </SectionHeading>
        <EmptyState
          v-if="!assignments.length && !auth.superAdmin"
          icon="console"
          :title="t('player.noStaffTitle')"
          :description="t('player.noStaffDesc')"
        />
        <EmptyState
          v-else-if="!assignments.length"
          icon="shield"
          :title="t('player.superAdminTitle')"
          :description="t('player.superAdminDesc')"
        />
        <ul v-else class="hub__assign">
          <li v-for="a in assignments" :key="a.id" class="hub__arow panel">
            <div class="hub__ainfo">
              <div class="cluster">
                <StatusStamp v-if="a.t" type="tournament" :status="a.t.status" size="sm" />
                <span class="tm-num tm-xs tm-muted">#{{ String(a.id).padStart(3, '0') }}</span>
              </div>
              <RouterLink :to="{ name: 'tournament-overview', params: { id: String(a.id) } }" class="hub__tname">
                {{ a.t?.name || t('player.tournamentFallback', { id: a.id }) }}
              </RouterLink>
              <div class="cluster">
                <span v-for="r in a.roles" :key="r" class="hub__role">{{ staffRoleLabel(r, t) }}</span>
              </div>
            </div>
            <TmButton variant="secondary" size="sm" icon-right="arrowRight" :to="{ name: 'console-overview', params: { id: String(a.id) } }">
              {{ t('nav.staffConsole') }}
            </TmButton>
          </li>
        </ul>
      </section>

      <section class="hub__section">
        <SectionHeading index="02" :eyebrow="t('player.entriesEyebrow')" :title="t('player.entriesTitle')" />
        <LoadingSkeleton v-if="mine.loading.value && !mine.loaded.value" variant="lines" :count="4" />
        <ErrorState v-else-if="mine.error.value" compact :title="t('player.loadError')" :error="mine.error.value" @retry="load" />
        <EmptyState
          v-else-if="!otherTournaments.length"
          compact
          icon="trophy"
          :title="t('player.noEntriesTitle')"
          :description="t('player.noEntriesDesc')"
        >
          <TmButton variant="secondary" size="sm" :to="{ name: 'home' }">{{ t('player.browseLobby') }}</TmButton>
        </EmptyState>
        <ul v-else class="hub__list">
          <li v-for="t in otherTournaments" :key="t.id">
            <RouterLink :to="{ name: 'tournament-overview', params: { id: String(t.id) } }" class="hub__item">
              <span class="hub__itemname">{{ t.name }}</span>
              <RulesetChip :ruleset="t.ruleset" size="sm" />
              <StatusStamp type="tournament" :status="t.status" size="sm" />
            </RouterLink>
          </li>
        </ul>

        <div class="hub__guide panel panel--pad panel--quiet">
          <p class="tm-eyebrow">{{ t('player.howToEyebrow') }}</p>
          <ol>
            <li><TmIcon name="ticket" :size="16" /><span><strong>{{ t('player.guideSoloTitle') }}</strong>{{ t('player.guideSoloBody') }}</span></li>
            <li><TmIcon name="users" :size="16" /><span><strong>{{ t('player.guideTeamTitle') }}</strong>{{ t('player.guideTeamBody') }}</span></li>
            <li><TmIcon name="broadcast" :size="16" /><span><strong>{{ t('player.guideObsTitle') }}</strong>{{ t('player.guideObsBody') }}</span></li>
          </ol>
        </div>
      </section>
    </div>

    <TournamentFormDialog v-model="showCreate" mode="create" @saved="onCreated" />
  </div>
</template>

<style scoped>
.hub {
  display: flex;
  flex-direction: column;
  gap: 32px;
}

.hub__card {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  gap: 24px;
  align-items: center;
  padding: 28px;
  background: var(--surface-inverse);
  color: var(--text-inverse);
}

.hub__eyebrow {
  color: color-mix(in srgb, var(--text-inverse) 65%, transparent);
}

.hub__who {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
}

.hub__name {
  font-size: clamp(1.75rem, 1.2rem + 2vw, 2.75rem);
  font-weight: 800;
  font-stretch: 120%;
  letter-spacing: -0.03em;
  line-height: 1;
  overflow-wrap: anywhere;
}

.hub__name.has-cjk {
  letter-spacing: normal;
}

.hub__stats {
  display: grid;
  grid-template-columns: repeat(4, minmax(80px, auto));
  gap: 0;
  margin: 0;
}

.hub__stats div {
  padding: 4px 16px;
  border-left: 1px solid color-mix(in srgb, var(--text-inverse) 20%, transparent);
}

.hub__stats dt {
  font-family: var(--font-mono);
  font-size: 0.75rem;
  letter-spacing: 0.06em;
  opacity: 0.65;
}

.hub__stats dd {
  margin: 4px 0 0;
  font-size: 1.125rem;
  font-weight: 700;
}

.hub__grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  gap: 32px;
  align-items: start;
}

.hub__section {
  min-width: 0;
  scroll-margin-top: 96px;
}

.hub__assign {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.hub__arow {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 14px 16px;
}

.hub__ainfo {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}

.hub__tname {
  font-weight: 700;
  font-size: 1.0625rem;
  color: var(--text);
  overflow-wrap: anywhere;
}

.hub__role {
  font-size: 0.75rem;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: var(--radius-stamp);
  background: var(--accent-subtle);
  color: var(--accent-text);
}

.hub__list {
  display: flex;
  flex-direction: column;
  border: 1px solid var(--border);
  border-radius: var(--radius-panel);
  background: var(--surface);
  overflow: hidden;
}

.hub__item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 16px;
  border-bottom: 1px solid var(--border);
  color: var(--text);
}

.hub__list li:last-child .hub__item {
  border-bottom: 0;
}

.hub__item:hover {
  background: var(--surface-2);
  text-decoration: none;
}

.hub__itemname {
  flex: 1;
  min-width: 0;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.hub__guide {
  margin-top: 20px;
}

.hub__guide ol {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-top: 10px;
  font-size: 0.875rem;
  color: var(--text-secondary);
}

.hub__guide li {
  display: grid;
  grid-template-columns: 20px 1fr;
  gap: 8px;
}

.hub__guide li > svg {
  margin-top: 3px;
  color: var(--accent-text);
}

@media (max-width: 1023px) {
  .hub__grid {
    grid-template-columns: 1fr;
  }

  .hub__card {
    grid-template-columns: auto minmax(0, 1fr);
  }

  .hub__stats {
    grid-column: 1 / -1;
    grid-template-columns: repeat(4, minmax(0, 1fr));
  }

  .hub__stats div:first-child {
    border-left: 0;
    padding-left: 0;
  }
}

@media (max-width: 560px) {
  .hub__card {
    padding: 20px;
    gap: 16px;
  }

  .hub__stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    row-gap: 12px;
  }

  .hub__stats div {
    border-left: 0;
    padding-left: 0;
  }

  .hub__arow {
    flex-direction: column;
    align-items: stretch;
  }

  .hub__item {
    flex-wrap: wrap;
  }
}
</style>
