<script setup lang="ts">
import type { DraftMember, DraftPlayer, DraftCaptain } from '@/api/types'
import type { ApiId } from '@/api'
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { draft as draftApi } from '@/api'
import { errorMessage, toApiError } from '@/api/client'
import { useAsync } from '@/composables/useAsync'
import { usePolling } from '@/composables/usePolling'
import { useTournamentContext } from '@/composables/tournamentContext'
import { useIsMobile } from '@/composables/useMediaQuery'
import { useAuthStore } from '@/stores/auth'
import { confirmAction, toastError } from '@/components/console/consoleContext'
import { formatDateTime, formatDecimal, formatNumber, formatSeed, hasCjk } from '@/utils/format'
import { OSU_USER_URL, draftModeLabel, draftTimingLabel } from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import UserAvatar from '@/components/UserAvatar.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'

const { t: tr } = useI18n()
const ctx = useTournamentContext()
const auth = useAuthStore()
const route = useRoute()
const isMobile = useIsMobile()

const t = computed(() => ctx?.detail.value || null)
const tid = computed(() => (t.value ? String(t.value.id) : String(route.params.id || '')))
const isDraftFormat = computed(() => t.value?.format === 'TEAM_DRAFT')

const req = useAsync((id: ApiId, signal: AbortSignal) => draftApi.board(id, { signal }))
const board = computed(() => req.data.value)

function load(silent = false) {
  if (!t.value || !isDraftFormat.value) return Promise.resolve()
  if (silent && req.loading.value) return Promise.resolve()
  return req.run(t.value.id)
}

watch(
  () => `${t.value?.id ?? ''}|${t.value?.format ?? ''}|${auth.isAuthenticated}|${auth.user?.osuUserId ?? ''}`,
  () => {
    if (isDraftFormat.value) load()
  },
  { immediate: true },
)

// Poll every 5s only while the draft is LIVE (usePolling pauses when the tab is hidden).
usePolling(() => {
  if (isDraftFormat.value && board.value?.status === 'LIVE') {
    return load(true)
  }
  return undefined
}, 5000, { immediate: false })

const isLive = computed(() => board.value?.status === 'LIVE')
const canPickNow = computed(() => !!board.value?.canPickNow && isLive.value)
const currentTurn = computed(() => board.value?.currentTurn || null)
const captains = computed(() => (Array.isArray(board.value?.captains) ? board.value.captains : []))
const picks = computed(() => (Array.isArray(board.value?.picks) ? board.value.picks : []))
const available = computed(() => (Array.isArray(board.value?.availablePlayers) ? board.value.availablePlayers : []))
const schedule = computed(() => (Array.isArray(board.value?.schedule) ? board.value.schedule : []))
const canSeeNotes = computed(() => !!(board.value?.canManage || board.value?.isCaptain))
const isAfterQualifiers = computed(() => board.value?.draftTiming === 'AFTER_QUALIFIERS')
const isCoachDraft = computed(() => board.value?.draftMode === 'COACH')

const scheduleRounds = computed(() => {
  const map = new Map()
  for (const s of schedule.value) {
    if (!map.has(s.roundNumber)) {
      map.set(s.roundNumber, { roundNumber: s.roundNumber, reversed: s.reversedRound, slots: [] })
    }
    map.get(s.roundNumber).slots.push(s)
  }
  return [...map.values()]
})

/* ----------------------------------------------------------- pool filter */
const search = ref('')
const sortBy = ref('rank')

watch(isAfterQualifiers, (after) => {
  if (after && sortBy.value === 'rank') sortBy.value = 'seed'
}, { immediate: true })

const filteredPool = computed(() => {
  const q = search.value.trim().toLowerCase()
  let list = available.value
  if (q) {
    list = list.filter((p) =>
      String(p.username || '').toLowerCase().includes(q) || String(p.osuUserId || '').includes(q),
    )
  }
  const sorted = [...list]
  if (sortBy.value === 'seed') {
    sorted.sort((a, b) => (a.qualifierSeed ?? Infinity) - (b.qualifierSeed ?? Infinity) || (a.rank ?? Infinity) - (b.rank ?? Infinity))
  } else if (sortBy.value === 'bws') {
    sorted.sort((a, b) => Number(a.bwsScore ?? Infinity) - Number(b.bwsScore ?? Infinity))
  } else if (sortBy.value === 'name') {
    sorted.sort((a, b) => String(a.username || '').localeCompare(String(b.username || '')))
  } else {
    sorted.sort((a, b) => (a.rank ?? Infinity) - (b.rank ?? Infinity))
  }
  return sorted
})

const isOverridePick = computed(() => {
  if (!board.value || !currentTurn.value) return false
  return board.value.canManage && board.value.myCaptainId !== currentTurn.value.captainId
})

/* ----------------------------------------------------------------- pick */
const pickingId = ref<number | null>(null)

async function pickPlayer(player: DraftPlayer) {
  const tournament = t.value
  if (!tournament) return
  if (!canPickNow.value || !currentTurn.value || pickingId.value != null) return
  const msg = isOverridePick.value
    ? tr('draft.pickConfirmOverride', {
        team: currentTurn.value.teamName,
        captain: currentTurn.value.captainUsername,
        name: player.username,
      })
    : tr('draft.pickConfirm', { team: currentTurn.value.teamName, name: player.username })
  const sessionId = board.value?.sessionId
  if (!sessionId) return
  const { pickNumber, captainId } = currentTurn.value
  const ok = await confirmAction(msg, tr('draft.pickConfirmTitle'), {
    confirmText: tr('draft.pickBtn'),
    type: 'info',
  })
  if (!ok || pickingId.value != null) return
  if (board.value?.sessionId !== sessionId || currentTurn.value?.pickNumber !== pickNumber || currentTurn.value.captainId !== captainId) {
    ElMessage.warning(tr('audit.changed'))
    return
  }
  req.invalidate()
  pickingId.value = player.registrationId
  try {
    const res = await draftApi.pick(tournament.id, player.registrationId, { sessionId, pickNumber, captainId })
    req.commit(res)
    ElMessage.success(tr('draft.pickedToast', { name: player.username }))
    if (res?.status === 'COMPLETED' || res?.status === 'FINALIZED') ctx?.reload()
  } catch (error) {
    toastError(error, tr('common.operationFailed'))
    load()
  } finally {
    pickingId.value = null
  }
}

/* -------------------------------------------------------- edit own team */
const editDlg = reactive({ open: false, captain: null as DraftCaptain | null, saving: false, error: '', fieldErrors: {} as Record<string, string> })
const editForm = reactive({ teamName: '', teamTag: '', teamDescription: '' })

function canEditCaptain(cap: DraftCaptain) {
  if (!board.value || board.value.status === 'FINALIZED') return false
  if (board.value.canManage) return true
  return board.value.myCaptainId === cap.id
}

function openEditTeam(cap: DraftCaptain) {
  editDlg.captain = cap
  editDlg.error = ''
  editDlg.fieldErrors = {}
  editForm.teamName = cap.teamName || ''
  editForm.teamTag = cap.teamTag || ''
  editForm.teamDescription = cap.teamDescription || ''
  editDlg.open = true
}

async function saveTeam() {
  if (!t.value) return
  if (!editDlg.captain) return
  editDlg.error = ''
  editDlg.fieldErrors = {}
  if (!editForm.teamName.trim()) {
    editDlg.fieldErrors = { teamName: tr('draft.teamName') }
    return
  }
  editDlg.saving = true
  try {
    const res = await draftApi.updateCaptain(t.value.id, editDlg.captain.id, {
      teamName: editForm.teamName.trim(),
      teamTag: editForm.teamTag.trim() || null,
      teamDescription: editForm.teamDescription.trim() || '',
    })
    req.commit(res)
    editDlg.open = false
    ElMessage.success(tr('draft.teamSaved'))
  } catch (error) {
    const err = toApiError(error)
    editDlg.fieldErrors = err.fieldErrors || {}
    editDlg.error = errorMessage(err, tr('common.operationFailed'))
  } finally {
    editDlg.saving = false
  }
}

/* --------------------------------------------------- playing captain */
const settingCapKey = ref('')

async function setPlayingCaptain(cap: DraftCaptain, member: DraftMember) {
  const tournament = t.value
  if (!tournament || !isCoachDraft.value || !canEditCaptain(cap) || settingCapKey.value) return
  const ok = await confirmAction(
    tr('draft.setPlayingCaptainConfirm', { name: member.username, team: cap.teamName }),
    tr('draft.setPlayingCaptainTitle'),
    { confirmText: tr('draft.setPlayingCaptain'), type: 'info' },
  )
  if (!ok) return
  settingCapKey.value = `${cap.id}-${member.osuUserId}`
  try {
    const res = await draftApi.setPlayingCaptain(tournament.id, cap.id, member.osuUserId)
    req.commit(res)
    ElMessage.success(tr('draft.setPlayingCaptainSuccess', { name: member.username }))
  } catch (error) {
    toastError(error, tr('common.operationFailed'))
    load()
  } finally {
    settingCapKey.value = ''
  }
}

function openSlotsCount(cap: DraftCaptain) {
  const target = board.value?.rosterSize ?? 2
  const defaultCurrent = isCoachDraft.value ? 0 : 1
  const current = Array.isArray(cap.members) ? cap.members.length : defaultCurrent
  return Math.max(0, target - current)
}
</script>

<template>
  <div v-if="t" class="dr">
    <template v-if="!isDraftFormat">
      <SectionHeading index="01" :eyebrow="tr('draft.eyebrow')" :title="tr('draft.title')" />
      <EmptyState icon="users" :title="tr('draft.notDraftTitle')" :description="tr('draft.notDraftDesc')">
        <TmButton variant="primary" :to="{ name: 'tournament-overview', params: { id: tid } }">{{ tr('draft.goToOverview') }}</TmButton>
      </EmptyState>
    </template>

    <template v-else>
      <LoadingSkeleton v-if="req.loading.value && !board" variant="block" :height="220" />
      <ErrorState v-else-if="req.error.value && !board" :title="tr('draft.loadError')" :error="req.error.value" @retry="load()" />

      <template v-else-if="board">
        <!-- Broadcast Header Plate -->
        <section class="dr__hero ticket-lg">
          <div class="dr__hero-top">
            <div class="cluster">
              <StatusStamp type="draft" :status="board.status" size="lg" />
              <span class="dr__mode tm-num">{{ draftModeLabel(board.draftMode, tr) }}</span>
              <span class="dr__timing tm-num">{{ draftTimingLabel(board.draftTiming, tr) }}</span>
              <span v-if="isLive" class="dr__poll tm-xs">
                <span class="dr__poll-dot" aria-hidden="true" />
                {{ tr('draft.livePolling') }}
              </span>
            </div>
            <div class="cluster">
              <TmButton
                v-if="board.canManage"
                variant="signal"
                size="sm"
                :to="{ name: 'console-draft', params: { id: tid } }"
                icon-left="console"
              >
                {{ tr('console.layout.navDraft') }}
              </TmButton>
              <TmButton variant="ghost" size="sm" icon-left="refresh" :loading="req.loading.value" class="dr__hero-btn" @click="load()">
                {{ tr('common.refresh') }}
              </TmButton>
            </div>
          </div>

          <div class="dr__hero-body">
            <template v-if="isLive && currentTurn">
              <div class="dr__clock">
                <p class="tm-eyebrow dr__hero-eyebrow">{{ tr('draft.onTheClock') }}</p>
                <div class="dr__clock-team">
                  <span v-if="currentTurn.teamTag" class="dr__clock-tag tm-num">{{ currentTurn.teamTag }}</span>
                  <h2 class="dr__clock-name break-anywhere" :class="{ 'has-cjk': hasCjk(currentTurn.teamName) }">{{ currentTurn.teamName }}</h2>
                </div>
                <p class="dr__clock-sub">
                  <span>{{ isCoachDraft ? tr('common.coach') : tr('common.captain') }} <strong>{{ currentTurn.captainUsername }}</strong></span>
                  <span class="dr__clock-sep" aria-hidden="true">·</span>
                  <span class="tm-num">{{ tr('draft.roundPick', { round: currentTurn.roundNumber, pickInRound: currentTurn.pickInRound }) }}</span>
                  <span class="dr__clock-sep" aria-hidden="true">·</span>
                  <span class="dr__dir tm-num">{{ currentTurn.reversedRound ? tr('draft.dirReverse') : tr('draft.dirForward') }}</span>
                </p>
              </div>
              <div class="dr__score">
                <span class="tm-eyebrow dr__hero-eyebrow">{{ tr('draft.overallPick', { current: currentTurn.pickNumber, total: board.totalPicks }) }}</span>
                <span class="dr__score-big tm-num">P{{ String(currentTurn.pickNumber).padStart(2, '0') }}<span>/ {{ board.totalPicks }}</span></span>
              </div>
            </template>

            <template v-else-if="board.status === 'SETUP'">
              <div class="dr__clock">
                <p class="tm-eyebrow dr__hero-eyebrow">SETUP</p>
                <h2 class="dr__clock-name" :class="{ 'has-cjk': hasCjk(tr('draft.waitingStartTitle')) }">{{ tr('draft.waitingStartTitle') }}</h2>
                <p class="dr__clock-sub">{{ tr('draft.waitingStartDesc') }}</p>
                <p class="dr__clock-mode tm-xs">{{ isCoachDraft ? tr('draft.draftModeCoachDesc') : tr('draft.draftModeCaptainDesc') }}</p>
              </div>
            </template>

            <template v-else-if="board.status === 'COMPLETED'">
              <div class="dr__clock">
                <p class="tm-eyebrow dr__hero-eyebrow">COMPLETED</p>
                <h2 class="dr__clock-name" :class="{ 'has-cjk': hasCjk(tr('draft.completedTitle')) }">{{ tr('draft.completedTitle') }}</h2>
                <p class="dr__clock-sub">{{ tr('draft.completedDesc') }}</p>
              </div>
            </template>

            <template v-else>
              <div class="dr__clock">
                <p class="tm-eyebrow dr__hero-eyebrow">FINALIZED</p>
                <h2 class="dr__clock-name" :class="{ 'has-cjk': hasCjk(tr('draft.finalizedTitle')) }">{{ tr('draft.finalizedTitle') }}</h2>
                <p class="dr__clock-sub">{{ tr('draft.finalizedDesc') }}</p>
              </div>
            </template>
          </div>

          <dl class="dr__stats">
            <div><dt>{{ tr('draft.progress') }}</dt><dd class="tm-num">{{ board.picksMade }} / {{ board.totalPicks }}</dd></div>
            <div><dt>{{ tr('draft.rosterTarget') }}</dt><dd class="tm-num">{{ tr('draft.rosterUnit', { n: board.rosterSize }) }}</dd></div>
            <div><dt>{{ isCoachDraft ? tr('draft.console.coachCount') : tr('draft.captainsCount') }}</dt><dd class="tm-num">{{ captains.length }}</dd></div>
            <div><dt>{{ tr('draft.poolRemaining') }}</dt><dd class="tm-num">{{ board.availablePoolCount }}</dd></div>
          </dl>
        </section>

        <!-- Turn highlight banner -->
        <div v-if="canPickNow && currentTurn" class="dr__banner" :class="{ 'is-override': isOverridePick }" role="status">
          <TmIcon :name="isOverridePick ? 'shield' : 'star'" :size="18" />
          <div class="dr__banner-body">
            <div class="dr__banner-head">
              <strong>{{ isOverridePick ? tr('draft.staffTurnTitle') : tr('draft.yourTurnTitle') }}</strong>
              <StatusStamp
                :kind="isOverridePick ? 'warning' : 'signal'"
                :label="isOverridePick ? tr('draft.overrideBadge') : tr('draft.slotCurrent')"
                size="sm"
              />
            </div>
            <p class="tm-sm" :class="{ 'tm-secondary': !isOverridePick }">
              {{ isOverridePick
                ? tr('draft.staffTurnDesc', { team: currentTurn.teamName, captain: currentTurn.captainUsername })
                : tr('draft.yourTurnDesc', { team: currentTurn.teamName }) }}
            </p>
          </div>
        </div>

        <!-- 01 Snake Order Schedule -->
        <section>
          <SectionHeading
            index="01"
            :eyebrow="tr('draft.sectionScheduleEyebrow')"
            :title="tr('draft.sectionSchedule')"
            :description="tr('draft.sectionScheduleDesc')"
          />
          <EmptyState v-if="!scheduleRounds.length" icon="list" :title="tr('draft.scheduleEmpty')" compact />
          <div v-else class="dr__rounds">
            <div v-for="round in scheduleRounds" :key="round.roundNumber" class="dr__round panel">
              <div class="dr__round-head">
                <span class="dr__round-no tm-num">{{ tr('draft.roundLabel', { n: round.roundNumber }) }}</span>
                <span class="tm-xs tm-muted tm-num">{{ round.reversed ? tr('draft.dirReverse') : tr('draft.dirForward') }}</span>
              </div>
              <ol class="dr__slots">
                <li
                  v-for="s in round.slots"
                  :key="s.pickNumber"
                  class="dr__slot"
                  :class="[`is-${s.state.toLowerCase()}`, { ticket: s.state === 'CURRENT' }]"
                >
                  <span class="dr__slot-p tm-num">P{{ s.pickNumber }}</span>
                  <span class="dr__slot-team break-anywhere">
                    <span v-if="s.teamTag" class="dr__slot-tag tm-num">[{{ s.teamTag }}]</span>
                    {{ s.teamName }}
                  </span>
                  <span v-if="s.pickedUsername" class="dr__slot-pick break-anywhere">{{ s.pickedUsername }}</span>
                  <span v-else class="dr__slot-state tm-xs">
                    {{ s.state === 'CURRENT' ? tr('draft.slotCurrent') : s.state === 'SKIPPED' ? tr('draft.slotSkipped') : tr('draft.slotUpcoming') }}
                  </span>
                </li>
              </ol>
            </div>
          </div>
        </section>

        <!-- 02 Draft Teams Grid -->
        <section>
          <SectionHeading index="02" :eyebrow="tr('draft.sectionTeamsEyebrow')" :title="tr('draft.sectionTeams')" />
          <EmptyState v-if="!captains.length" icon="users" :title="tr('draft.teamsEmpty')" compact />
          <ul v-else class="dr__teams">
            <li
              v-for="cap in captains"
              :key="cap.id"
              class="dr__team panel"
              :class="{ 'is-on-clock': isLive && currentTurn?.captainId === cap.id }"
            >
              <div class="dr__team-head">
                <div class="dr__team-id">
                  <span class="dr__order tm-num">#{{ cap.draftOrder }}</span>
                  <span v-if="cap.teamTag" class="dr__tag tm-num">{{ cap.teamTag }}</span>
                  <h3 class="dr__team-name break-anywhere">{{ cap.teamName }}</h3>
                </div>
                <div class="cluster">
                  <StatusStamp v-if="cap.teamSeed != null" kind="signal" :label="tr('draft.seedPrefix', { seed: formatSeed(cap.teamSeed)?.replace(/^S/, '') ?? '' })" size="sm" />
                  <StatusStamp v-if="isLive && currentTurn?.captainId === cap.id" kind="live" :label="tr('draft.slotCurrent')" size="sm" />
                  <TmButton v-if="canEditCaptain(cap)" variant="ghost" size="sm" icon-left="pencil" @click="openEditTeam(cap)">
                    {{ tr('draft.editTeam') }}
                  </TmButton>
                </div>
              </div>
              <p v-if="cap.teamDescription" class="tm-xs tm-secondary dr__team-desc">{{ cap.teamDescription }}</p>

              <div v-if="isCoachDraft" class="dr__coach-row">
                <UserAvatar :name="cap.username" :size="24" />
                <div class="dr__member-info">
                  <a
                    v-if="OSU_USER_URL(cap.osuUserId)"
                    :href="OSU_USER_URL(cap.osuUserId) ?? undefined"
                    target="_blank"
                    rel="noopener noreferrer"
                    class="dr__member-name dr__coach-link"
                  >{{ cap.username }}</a>
                  <span v-else class="dr__member-name">{{ cap.username }}</span>
                  <span v-if="cap.rank != null" class="tm-xs tm-muted tm-num">#{{ formatNumber(cap.rank) }}</span>
                </div>
                <StatusStamp kind="accent" :label="tr('draft.coachBadge')" size="sm" />
              </div>

              <ul class="dr__members">
                <li v-for="m in cap.members" :key="m.osuUserId" class="dr__member" :class="{ 'is-cap': m.role === 'CAPTAIN' }">
                  <UserAvatar :name="m.username" :size="26" />
                  <div class="dr__member-info">
                    <span class="dr__member-name">{{ m.username }}</span>
                    <span class="tm-xs tm-muted tm-num">
                      {{ m.rank != null ? `#${formatNumber(m.rank)}` : '—' }}
                      <template v-if="m.qualifierSeed != null"> · Q#{{ m.qualifierSeed }}</template>
                    </span>
                  </div>
                  <div class="dr__member-tags">
                    <StatusStamp
                      v-if="m.role === 'CAPTAIN'"
                      kind="accent"
                      :label="isCoachDraft ? tr('draft.playingCaptainBadge') : tr('draft.captainBadge')"
                      size="sm"
                    />
                    <template v-else>
                      <span v-if="m.pickNumber != null" class="dr__pbadge tm-num">P{{ m.pickNumber }}</span>
                      <StatusStamp v-if="m.staffOverride" kind="warning" :label="tr('draft.overrideBadge')" size="sm" />
                      <TmButton
                        v-if="isCoachDraft && canEditCaptain(cap)"
                        size="sm"
                        variant="ghost"
                        :loading="settingCapKey === `${cap.id}-${m.osuUserId}`"
                        :disabled="!!settingCapKey"
                        @click="setPlayingCaptain(cap, m)"
                      >
                        {{ tr('draft.setPlayingCaptain') }}
                      </TmButton>
                    </template>
                  </div>
                </li>
                <li v-for="n in openSlotsCount(cap)" :key="`open-${cap.id}-${n}`" class="dr__member is-empty">
                  <span class="dr__empty-dot" aria-hidden="true" />
                  <span class="tm-xs tm-muted">{{ tr('draft.emptySlot') }}</span>
                </li>
              </ul>
              <p v-if="isCoachDraft && cap.members.length && !cap.members.some((m) => m.role === 'CAPTAIN')" class="tm-xs tm-muted">
                {{ tr('draft.noPlayingCaptainYet') }}
              </p>
            </li>
          </ul>
        </section>

        <!-- 03 Available Player Pool -->
        <section>
          <SectionHeading index="03" :eyebrow="tr('draft.sectionPoolEyebrow')" :title="tr('draft.sectionPool')">
            <template #actions>
              <el-input v-model="search" clearable :placeholder="tr('draft.searchPlaceholder')" class="dr__search">
                <template #prefix><TmIcon name="search" :size="15" /></template>
              </el-input>
              <el-select v-model="sortBy" class="dr__sort">
                <el-option v-if="isAfterQualifiers" :label="tr('draft.sortSeed')" value="seed" />
                <el-option :label="tr('draft.sortRank')" value="rank" />
                <el-option :label="tr('draft.sortBws')" value="bws" />
                <el-option :label="tr('draft.sortName')" value="name" />
              </el-select>
            </template>
          </SectionHeading>

          <EmptyState v-if="!filteredPool.length" icon="users" :title="tr('draft.poolEmpty')" compact />

          <div v-else-if="!isMobile" class="panel data-table-wrap">
            <table class="tm-table">
              <thead>
                <tr>
                  <th v-if="isAfterQualifiers" class="align-right">{{ tr('draft.colSeed') }}</th>
                  <th>{{ tr('draft.colPlayer') }}</th>
                  <th class="align-right">{{ tr('draft.colRank') }}</th>
                  <th class="align-right">{{ tr('draft.colBws') }}</th>
                  <th v-if="canSeeNotes">{{ tr('draft.colNote') }}</th>
                  <th v-if="canPickNow" class="align-right">{{ tr('draft.colAction') }}</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="p in filteredPool" :key="p.registrationId">
                  <td v-if="isAfterQualifiers" class="align-right tm-num">
                    <strong>{{ p.qualifierSeed != null ? formatSeed(p.qualifierSeed) : '—' }}</strong>
                  </td>
                  <td>
                    <div class="dr__player-cell">
                      <a v-if="OSU_USER_URL(p.osuUserId)" :href="OSU_USER_URL(p.osuUserId) ?? undefined" target="_blank" rel="noopener noreferrer" class="dr__pname">{{ p.username }}</a>
                      <span v-else class="dr__pname">{{ p.username }}</span>
                      <StatusStamp v-if="p.captainVolunteer" kind="signal" :label="tr('tournament.registration.captainVolunteerBadge')" size="sm" />
                      <span class="tm-xs tm-muted tm-num">#{{ p.osuUserId }}</span>
                    </div>
                  </td>
                  <td class="align-right tm-num">#{{ formatNumber(p.rank) }}</td>
                  <td class="align-right tm-num">{{ formatDecimal(p.bwsScore) }}</td>
                  <td v-if="canSeeNotes" class="dr__note-cell">{{ p.playerNote || '—' }}</td>
                  <td v-if="canPickNow" class="align-right">
                    <TmButton
                      size="sm"
                      variant="signal"
                      :loading="pickingId === p.registrationId"
                      :disabled="pickingId != null"
                      @click="pickPlayer(p)"
                    >
                      {{ tr('draft.pickBtn') }}
                    </TmButton>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>

          <ul v-else class="dr__pool-cards">
            <li v-for="p in filteredPool" :key="p.registrationId" class="panel dr__pool-card">
              <div class="dr__pool-card-head">
                <div>
                  <p class="dr__pname">{{ p.username }}</p>
                  <p class="tm-xs tm-muted tm-num">
                    #{{ formatNumber(p.rank) }} · BWS {{ formatDecimal(p.bwsScore) }}
                    <template v-if="p.qualifierSeed != null"> · {{ formatSeed(p.qualifierSeed) }}</template>
                  </p>
                </div>
                <StatusStamp v-if="p.captainVolunteer" kind="signal" :label="tr('tournament.registration.captainVolunteerBadge')" size="sm" />
              </div>
              <p v-if="canSeeNotes && p.playerNote" class="tm-xs tm-secondary break-anywhere">{{ p.playerNote }}</p>
              <TmButton
                v-if="canPickNow"
                size="sm"
                variant="signal"
                block
                :loading="pickingId === p.registrationId"
                :disabled="pickingId != null"
                @click="pickPlayer(p)"
              >
                {{ tr('draft.pickBtn') }}
              </TmButton>
            </li>
          </ul>
        </section>

        <!-- 04 Pick Log -->
        <section>
          <SectionHeading index="04" :eyebrow="tr('draft.sectionLogEyebrow')" :title="tr('draft.sectionLog')" />
          <EmptyState v-if="!picks.length" icon="clock" :title="tr('draft.logEmpty')" compact />
          <div v-else class="panel data-table-wrap">
            <table class="tm-table">
              <thead>
                <tr>
                  <th>{{ tr('draft.colPickNo') }}</th>
                  <th>{{ tr('draft.colTeam') }}</th>
                  <th>{{ tr('draft.colPicked') }}</th>
                  <th>{{ tr('draft.colSource') }}</th>
                  <th class="align-right">{{ tr('draft.colTime') }}</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="pk in picks" :key="pk.id">
                  <td class="tm-num">
                    <strong>P{{ pk.pickNumber }}</strong>
                    <span class="tm-xs tm-muted"> · R{{ pk.roundNumber }}.{{ pk.pickInRound }}</span>
                  </td>
                  <td>
                    <span v-if="pk.teamTag" class="dr__slot-tag tm-num">[{{ pk.teamTag }}]</span>
                    <strong>{{ pk.teamName }}</strong>
                  </td>
                  <td>
                    <span class="dr__pname">{{ pk.pickedUsername }}</span>
                    <span v-if="pk.pickedRank != null" class="tm-xs tm-muted tm-num"> #{{ formatNumber(pk.pickedRank) }}</span>
                  </td>
                  <td>
                    <StatusStamp
                      :kind="pk.staffOverride ? 'warning' : 'accent'"
                      :label="pk.staffOverride ? tr('draft.overrideBadge') : (isCoachDraft ? tr('draft.coachPick') : tr('draft.selfPick'))"
                      size="sm"
                    />
                  </td>
                  <td class="align-right tm-num tm-xs">{{ formatDateTime(pk.createdAt) }} UTC+8</td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>
      </template>
    </template>

    <!-- Edit Team Dialog -->
    <el-dialog v-model="editDlg.open" :title="tr('draft.editTeamTitle')" :width="isMobile ? '94%' : '460px'" append-to-body>
      <el-form label-position="top" @submit.prevent="saveTeam">
        <el-form-item :label="tr('draft.teamName')" required :error="editDlg.fieldErrors.teamName">
          <el-input v-model="editForm.teamName" maxlength="80" show-word-limit />
        </el-form-item>
        <el-form-item :label="tr('draft.teamTag')" :error="editDlg.fieldErrors.teamTag">
          <el-input v-model="editForm.teamTag" maxlength="12" show-word-limit />
        </el-form-item>
        <el-form-item :label="tr('draft.teamDesc')" :error="editDlg.fieldErrors.teamDescription">
          <el-input v-model="editForm.teamDescription" type="textarea" :rows="3" maxlength="500" show-word-limit />
        </el-form-item>
        <el-alert v-if="editDlg.error" type="error" :title="editDlg.error" :closable="false" show-icon />
      </el-form>
      <template #footer>
        <div class="cluster" style="justify-content: flex-end">
          <TmButton variant="ghost" @click="editDlg.open = false">{{ tr('common.cancel') }}</TmButton>
          <TmButton variant="primary" :loading="editDlg.saving" @click="saveTeam">{{ tr('common.save') }}</TmButton>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.dr {
  display: flex;
  flex-direction: column;
  gap: 32px;
}

.dr__hero {
  padding: 24px 28px;
  background: var(--obs-surface);
  color: var(--obs-text);
  border: 1px solid var(--obs-line);
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.dr__hero-top {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.dr__mode {
  font-size: 0.75rem;
  font-weight: 600;
  padding: 4px 8px;
  border-radius: var(--radius-stamp);
  background: rgba(243, 241, 234, 0.08);
  border: 1px solid var(--obs-line);
  color: var(--obs-text);
}

.dr__timing {
  font-size: 0.75rem;
  font-weight: 600;
  padding: 4px 8px;
  border-radius: var(--radius-stamp);
  border: 1px solid var(--obs-line);
  color: var(--obs-text);
}

.dr__poll {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--obs-muted);
}

.dr__poll-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--obs-side-a);
  animation: tm-pulse 1.6s ease-in-out infinite;
}

.dr__hero-btn {
  --btn-fg: var(--obs-text);
  --btn-bg: transparent;
  --btn-bg-hover: rgba(243, 241, 234, 0.14);
  --btn-line: var(--obs-line);
}

.dr__hero-body {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px 24px;
}

.dr__hero-eyebrow {
  color: var(--obs-muted);
}

.dr__clock {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
  flex: 1 1 320px;
}

.dr__clock-team {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.dr__clock-tag {
  padding: 3px 8px;
  border-radius: var(--radius-stamp);
  background: var(--obs-side-a);
  color: var(--obs-side-a-ink);
  font-weight: 700;
  font-size: 0.875rem;
}

.dr__clock-name {
  font-family: var(--font-sans);
  font-size: clamp(1.5rem, 1.1rem + 1.8vw, 2.5rem);
  font-weight: 800;
  letter-spacing: -0.02em;
  line-height: 1.08;
}

.dr__clock-name.has-cjk {
  letter-spacing: normal;
}

.dr__clock-sub {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 6px;
  font-size: 0.9375rem;
  color: var(--obs-text);
  opacity: 0.86;
}

.dr__clock-mode {
  color: var(--obs-muted);
}

.dr__clock-sep {
  color: var(--obs-muted);
}

.dr__dir {
  color: var(--obs-side-a);
  font-weight: 600;
}

.dr__score {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 4px;
}

.dr__score-big {
  font-size: clamp(2rem, 1.4rem + 2vw, 3rem);
  font-weight: 700;
  line-height: 1;
  color: var(--obs-side-a);
}

.dr__score-big span {
  font-size: 1.125rem;
  margin-left: 6px;
  color: var(--obs-muted);
}

.dr__stats {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  padding-top: 16px;
  border-top: 1px solid var(--obs-line);
  margin: 0;
}

.dr__stats dt {
  font-family: var(--font-mono);
  font-size: 0.75rem;
  text-transform: uppercase;
  letter-spacing: 0.06em;
  color: var(--obs-muted);
}

.dr__stats dd {
  margin: 4px 0 0;
  font-size: 1.125rem;
  font-weight: 700;
}

.dr__banner {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  padding: 14px 18px 14px 20px;
  border-radius: var(--radius-panel);
  background: var(--signal-soft);
  color: var(--text);
  border: 1px solid var(--border-strong);
  border-left: 4px solid var(--signal-strong);
}

.dr__banner > .tm-icon {
  color: var(--signal-text);
  margin-top: 2px;
}

.dr__banner-body {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.dr__banner-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.dr__banner.is-override {
  background: var(--warning-bg);
  color: var(--warning-text);
  border-color: var(--warning-border);
  border-left: 4px solid var(--warning);
}

.dr__banner.is-override > .tm-icon {
  color: var(--warning-text);
}

/* Snake Order Rail */
.dr__rounds {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.dr__round {
  display: grid;
  grid-template-columns: 96px minmax(0, 1fr);
  gap: 14px;
  align-items: center;
  padding: 12px 16px;
}

.dr__round-head {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.dr__round-no {
  font-size: 1rem;
  font-weight: 700;
  color: var(--accent-text);
}

.dr__slots {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(150px, 1fr));
  gap: 8px;
}

.dr__slot {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 8px 10px;
  border-radius: var(--radius-control);
  border: 1px dashed var(--border-strong);
  background: var(--surface-2);
  min-width: 0;
}

.dr__slot.is-picked {
  border-style: solid;
  border-color: var(--border-strong);
  background: var(--surface);
}

.dr__slot.is-current {
  border: 1px solid var(--text-on-signal);
  border-radius: 0;
  background: var(--signal);
  color: var(--text-on-signal);
}

:global([data-theme='dark']) .dr__slot.is-current,
:global(html.dark) .dr__slot.is-current {
  border-color: var(--signal-strong);
}

.dr__slot.is-current .dr__slot-p,
.dr__slot.is-current .dr__slot-state {
  color: var(--text-on-signal);
}

.dr__slot.is-skipped {
  opacity: 0.55;
}

.dr__slot-p {
  font-size: 0.75rem;
  font-weight: 700;
  color: var(--text-muted);
}

.dr__slot-team {
  font-weight: 700;
  font-size: 0.875rem;
}

.dr__slot-tag {
  margin-right: 4px;
  font-size: 0.75rem;
  color: var(--text-muted);
}

.dr__slot.is-current .dr__slot-tag {
  color: var(--text-on-signal);
}

.dr__slot-pick {
  font-size: 0.8125rem;
  color: var(--accent-text);
  font-weight: 600;
}

/* Teams grid */
.dr__teams {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(300px, 1fr));
  gap: 14px;
}

.dr__team {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 16px 18px;
}

.dr__team.is-on-clock {
  border-color: var(--text);
  box-shadow: var(--shadow-pop);
}

.dr__team.is-on-clock::before {
  content: '';
  position: absolute;
  inset: 0 0 auto 0;
  height: 3px;
  background: var(--signal-strong);
}

.dr__team-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}

.dr__team-id {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  min-width: 0;
}

.dr__order {
  font-size: 0.75rem;
  font-weight: 700;
  color: var(--accent-text);
}

.dr__tag {
  padding: 1px 6px;
  border-radius: var(--radius-stamp);
  background: var(--surface-inverse);
  color: var(--text-inverse);
  font-size: 0.75rem;
  font-weight: 700;
}

.dr__team-name {
  font-size: 1.0625rem;
  font-weight: 700;
}

.dr__team-desc {
  overflow-wrap: anywhere;
}

.dr__coach-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  border-radius: var(--radius-control);
  background: var(--surface);
  border: 1px solid var(--border-strong);
}

.dr__coach-link {
  color: var(--text);
}

.dr__coach-link:hover {
  color: var(--accent-text);
}

.dr__members {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.dr__member {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px 10px;
  padding: 7px 10px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
  border: 1px solid var(--border);
}

.dr__member.is-cap {
  background: var(--accent-subtle);
  border-color: var(--accent-border);
}

.dr__member.is-empty {
  background: transparent;
  border-style: dashed;
  border-color: var(--border-strong);
  min-height: 40px;
}

.dr__empty-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  border: 1.5px solid var(--border-strong);
  flex: none;
}

.dr__member-info {
  display: flex;
  flex-direction: column;
  min-width: 0;
  flex: 1;
}

.dr__member-name {
  font-weight: 600;
  font-size: 0.875rem;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.dr__member-tags {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px;
  flex: none;
}

.dr__pbadge {
  padding: 2px 6px;
  border-radius: var(--radius-stamp);
  background: var(--surface);
  border: 1px solid var(--border-strong);
  font-size: 0.75rem;
  font-weight: 600;
}

/* Player Pool */
.dr__search {
  width: 240px;
}

.dr__sort {
  width: 150px;
}

.dr__player-cell {
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.dr__pname {
  font-weight: 600;
  color: var(--text);
}

a.dr__pname:hover {
  color: var(--accent-text);
}

.dr__note-cell {
  max-width: 220px;
  font-size: 0.8125rem;
  color: var(--text-secondary);
  overflow-wrap: anywhere;
}

.dr__pool-cards {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.dr__pool-card {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 12px 14px;
}

.dr__pool-card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
}

@media (max-width: 767px) {
  .dr__hero {
    padding: 18px;
  }

  .dr__stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .dr__score {
    align-items: flex-start;
  }

  .dr__round {
    grid-template-columns: 1fr;
    gap: 8px;
  }

  .dr__search,
  .dr__sort {
    width: 100%;
  }
}
</style>
