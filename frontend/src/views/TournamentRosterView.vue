<script setup>
import { computed, onMounted, ref } from 'vue'
import { registrations as registrationsApi } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { useTournamentContext } from '@/composables/tournamentContext'
import { useAuthStore } from '@/stores/auth'
import { formatDecimal, formatNumber, formatSeed } from '@/utils/format'
import { OSU_USER_URL } from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import UserAvatar from '@/components/UserAvatar.vue'
import TmIcon from '@/components/TmIcon.vue'

const ctx = useTournamentContext()
const auth = useAuthStore()
const t = computed(() => ctx?.detail.value || null)

const roster = useAsync((id, signal) => registrationsApi.roster(id, { signal }))
function load() {
  if (t.value) roster.run(t.value.id)
}
onMounted(load)

const query = ref('')
const sortBy = ref('seed')
const expanded = ref(new Set())

const entrants = computed(() => (Array.isArray(roster.data.value?.entrants) ? roster.data.value.entrants : []))
const isTeam = computed(() => roster.data.value?.format === 'TEAM_PREMADE' || entrants.value.some((e) => e.kind === 'TEAM'))
const hasSeeds = computed(() => entrants.value.some((e) => e.seed != null))

const rows = computed(() => {
  const q = query.value.trim().toLowerCase()
  let list = entrants.value
  if (q) {
    list = list.filter((e) => {
      const hay = [e.displayName, e.team?.name, e.team?.tag, ...(e.team?.members || []).map((m) => m.username)]
        .filter(Boolean)
        .join(' ')
        .toLowerCase()
      return hay.includes(q)
    })
  }
  const sorted = [...list]
  if (sortBy.value === 'name') sorted.sort((a, b) => String(a.displayName || '').localeCompare(String(b.displayName || '')))
  else if (sortBy.value === 'rank') sorted.sort((a, b) => (a.rank ?? Infinity) - (b.rank ?? Infinity))
  else sorted.sort((a, b) => (a.seed ?? Infinity) - (b.seed ?? Infinity) || a.entrantId - b.entrantId)
  return sorted
})

function toggle(id) {
  const next = new Set(expanded.value)
  if (next.has(id)) next.delete(id)
  else next.add(id)
  expanded.value = next
}

const myId = computed(() => auth.user?.osuUserId ?? null)
function isMine(e) {
  if (myId.value == null) return false
  if (e.osuUserId === myId.value) return true
  return (e.team?.members || []).some((m) => m.osuUserId === myId.value)
}
</script>

<template>
  <div class="ros">
    <SectionHeading index="01" eyebrow="名单 ROSTER" :title="isTeam ? '参赛战队' : '参赛选手'">
      <template #description>
        <span v-if="roster.loaded.value">共 <strong class="tm-num">{{ entrants.length }}</strong> {{ isTeam ? '支队伍' : '名选手' }}通过审核。</span>
        <span v-else>仅展示审核通过的参赛者。</span>
      </template>
      <template #actions>
        <el-input v-model="query" clearable :placeholder="isTeam ? '搜索队伍或队员' : '搜索选手'" class="ros__search" aria-label="搜索名单">
          <template #prefix><TmIcon name="search" :size="15" /></template>
        </el-input>
        <el-select v-model="sortBy" class="ros__sort" aria-label="排序">
          <el-option label="按种子" value="seed" />
          <el-option label="按排名" value="rank" />
          <el-option label="按名称" value="name" />
        </el-select>
      </template>
    </SectionHeading>

    <LoadingSkeleton v-if="roster.loading.value && !roster.loaded.value" variant="table" :count="6" />
    <ErrorState v-else-if="roster.error.value" title="无法加载名单" :error="roster.error.value" @retry="load" />
    <EmptyState
      v-else-if="!entrants.length"
      icon="users"
      title="名单尚未公布"
      description="审核通过的参赛者会出现在这里。"
    />
    <EmptyState v-else-if="!rows.length" icon="search" title="没有匹配的参赛者" compact />

    <div v-else class="ros__table panel">
      <table class="tm-table">
        <thead>
          <tr>
            <th class="align-right" scope="col">种子</th>
            <th scope="col">{{ isTeam ? '战队' : '选手' }}</th>
            <th v-if="isTeam" scope="col" class="align-right">队员</th>
            <th v-else scope="col" class="align-right">排名</th>
            <th v-if="!isTeam" scope="col" class="align-right">BWS</th>
            <th v-if="isTeam" scope="col"><span class="sr-only">展开</span></th>
          </tr>
        </thead>
        <tbody>
          <template v-for="e in rows" :key="e.entrantId">
            <tr :class="{ 'is-highlighted': isMine(e) }">
              <td class="align-right ros__seed tm-num" data-label="种子">
                <span :class="{ 'is-top': e.seed != null && e.seed <= 4 }">{{ formatSeed(e.seed) || '—' }}</span>
              </td>
              <td data-label="名称">
                <div class="ros__who">
                  <UserAvatar :name="e.team?.tag || e.displayName" :size="30" />
                  <div class="ros__names">
                    <span class="ros__name" :title="e.displayName">
                      <a v-if="!isTeam && e.osuUserId" :href="OSU_USER_URL(e.osuUserId)" target="_blank" rel="noopener noreferrer">{{ e.displayName || '—' }}</a>
                      <template v-else>{{ e.displayName || '—' }}</template>
                    </span>
                    <span v-if="e.team?.tag" class="ros__tag tm-num">[{{ e.team.tag }}]</span>
                    <span v-if="isMine(e)" class="ros__you">你</span>
                  </div>
                </div>
              </td>
              <td v-if="isTeam" class="align-right tm-num" data-label="队员">{{ e.team?.members?.length ?? '—' }}</td>
              <td v-else class="align-right tm-num" data-label="排名">{{ e.rank != null ? `#${formatNumber(e.rank)}` : '—' }}</td>
              <td v-if="!isTeam" class="align-right tm-num" data-label="BWS">{{ formatDecimal(e.bwsScore) }}</td>
              <td v-if="isTeam" class="align-right">
                <button
                  type="button"
                  class="ros__expand"
                  :aria-expanded="expanded.has(e.entrantId)"
                  :aria-label="`${expanded.has(e.entrantId) ? '收起' : '展开'} ${e.displayName} 的队员`"
                  @click="toggle(e.entrantId)"
                >
                  <TmIcon name="chevronDown" :size="16" :class="{ 'is-open': expanded.has(e.entrantId) }" />
                </button>
              </td>
            </tr>
            <tr v-if="isTeam && expanded.has(e.entrantId)" class="ros__members-row">
              <td :colspan="4">
                <p v-if="e.team?.description" class="ros__desc">{{ e.team.description }}</p>
                <ul class="ros__members">
                  <li v-for="m in e.team?.members || []" :key="m.osuUserId" class="ros__member">
                    <span class="ros__mname">{{ m.username || `#${m.osuUserId}` }}</span>
                    <span v-if="m.role === 'CAPTAIN'" class="ros__cap">队长</span>
                    <span class="tm-num tm-muted">{{ m.rank != null ? `#${formatNumber(m.rank)}` : '—' }}</span>
                    <span class="tm-num tm-muted">BWS {{ formatDecimal(m.bwsScore) }}</span>
                  </li>
                </ul>
              </td>
            </tr>
          </template>
        </tbody>
      </table>
    </div>
    <p v-if="entrants.length && !hasSeeds" class="ros__hint tm-sm tm-muted">种子将在资格赛结束、生成种子后显示。</p>
  </div>
</template>

<style scoped>
.ros__search {
  width: 220px;
}

.ros__sort {
  width: 120px;
}

.ros__table {
  overflow-x: auto;
}

.ros__seed {
  width: 72px;
  font-weight: 600;
}

.ros__seed .is-top {
  background: var(--signal);
  color: var(--text-on-signal);
  padding: 2px 5px;
  border-radius: 2px;
}

.ros__who {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.ros__names {
  display: flex;
  align-items: baseline;
  gap: 8px;
  min-width: 0;
  flex-wrap: wrap;
}

.ros__name {
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 320px;
}

.ros__name a {
  color: var(--text);
}

.ros__tag {
  font-size: 0.75rem;
  color: var(--text-muted);
}

.ros__you {
  font-size: 0.6875rem;
  font-weight: 700;
  padding: 1px 6px;
  border-radius: 2px;
  background: var(--signal);
  color: var(--text-on-signal);
}

.ros__expand {
  display: inline-grid;
  place-items: center;
  width: 32px;
  height: 32px;
  border: 1px solid var(--border);
  border-radius: var(--radius-control);
  background: var(--surface);
  color: var(--text);
}

.ros__expand .is-open {
  transform: rotate(180deg);
}

.ros__members-row td {
  background: var(--surface-2);
}

.ros__desc {
  font-size: 0.8125rem;
  color: var(--text-secondary);
  margin-bottom: 8px;
}

.ros__members {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(240px, 1fr));
  gap: 6px 20px;
}

.ros__member {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 0.8125rem;
  min-width: 0;
}

.ros__mname {
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ros__cap {
  font-size: 0.6875rem;
  font-weight: 700;
  color: var(--accent-text);
}

.ros__hint {
  margin-top: 12px;
}

@media (max-width: 767px) {
  .ros__search,
  .ros__sort {
    width: 100%;
  }

  .ros__name {
    max-width: 52vw;
  }

  .tm-table th:nth-child(4),
  .tm-table td[data-label='BWS'] {
    display: none;
  }
}
</style>
