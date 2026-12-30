<script setup lang="ts">
import type { BrOverviewView, IcpcBoardView, StageView, QualifierSession, MatchSummary, TournamentStatus } from '@/api/types'
import type { ApiError } from '@/api/client'
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { RouterLink } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  battleRoyale as battleRoyaleApi,
  bracket as bracketApi,
  icpc as icpcApi,
  qualifiers as qualifiersApi,
  registrations as registrationsApi,
  stages as stagesApi,
  teams as teamsApi,
  tournaments as tournamentsApi,
} from '@/api'
import { toApiError } from '@/api/client'
import {
  confirmAction,
  confirmTyped,
  toastError,
  TOURNAMENT_EDGES,
  useConsole,
} from '@/components/console/consoleContext'
import { formatDate, formatDateTime, formatDecimal, formatNumber } from '@/utils/format'
import {
  TOURNAMENT_STATUSES,
  bracketTypeLabel,
  draftModeLabel,
  draftTimingLabel,
  formatLabel,
  icpcStatusLabel,
  prelimFormatLabel,
  seedingMethodLabel,
  tournamentStatusLabel,
} from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import LifecycleStepper from '@/components/LifecycleStepper.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import TournamentFormDialog from '@/components/TournamentFormDialog.vue'
import ConsoleNotice from '@/components/console/ConsoleNotice.vue'

const { t: tr } = useI18n()
const c = useConsole()
const t = computed(() => c.tournament.value)
const tid = computed(() => c.id.value)

/* ----------------------------------------------------------------- stats */
interface StatValues {
  stages: StageView[]
  sessions: QualifierSession[]
  matches: MatchSummary[]
  brOverview: BrOverviewView | null
  icpcBoard: IcpcBoardView | null
  pendingSolo: number
  waitSolo: number
  pendingTeams: number
  waitTeams: number
}

type StatResult<T> = { ok: true; value: T } | { ok: false; error: ApiError }
type StatResults = { [K in keyof StatValues]?: StatResult<StatValues[K]> }

const stats = ref<StatResults>({})
const statsLoading = ref(false)
let statSeq = 0

async function settleStat<T>(job: Promise<T>): Promise<StatResult<T>> {
  try {
    return { ok: true, value: await job }
  } catch (error) {
    return { ok: false, error: toApiError(error) }
  }
}

async function loadStats() {
  if (!t.value) return
  const seq = ++statSeq
  statsLoading.value = true
  const id = tid.value
  const canReview = c.can('review')
  const premade = c.isPremade.value || c.isIcpc.value
  const br = c.isBattleRoyale.value
  const isIcpc = c.isIcpc.value
  const standard = !br && !isIcpc
  const page = { page: 1, size: 1 }
  const [stages, sessions, matches, brOverview, icpcBoard, pendingTeams, waitTeams, pendingSolo, waitSolo] = await Promise.all([
    standard ? settleStat(stagesApi.list(id).then((r) => (Array.isArray(r) ? r : []))) : undefined,
    standard ? settleStat(qualifiersApi.listSessions(id).then((r) => (Array.isArray(r) ? r : []))) : undefined,
    standard ? settleStat(bracketApi.matches(id).then((r) => (Array.isArray(r) ? r : []))) : undefined,
    br ? settleStat(battleRoyaleApi.overview(id)) : undefined,
    isIcpc ? settleStat(icpcApi.board(id, true)) : undefined,
    canReview && premade ? settleStat(teamsApi.list(id, { ...page, all: true, status: 'PENDING' }).then((r) => r?.total ?? 0)) : undefined,
    canReview && premade ? settleStat(teamsApi.list(id, { ...page, all: true, status: 'WAITLISTED' }).then((r) => r?.total ?? 0)) : undefined,
    canReview && !premade ? settleStat(registrationsApi.list(id, { ...page, status: 'PENDING' }).then((r) => r?.total ?? 0)) : undefined,
    canReview && !premade ? settleStat(registrationsApi.list(id, { ...page, status: 'WAITLISTED' }).then((r) => r?.total ?? 0)) : undefined,
  ])
  if (seq !== statSeq) return
  stats.value = { stages, sessions, matches, brOverview, icpcBoard, pendingTeams, waitTeams, pendingSolo, waitSolo }
  statsLoading.value = false
}

function val<K extends keyof StatValues>(key: K): StatValues[K] | null {
  const result: StatResults[K] = stats.value[key]
  return result?.ok ? result.value : null
}
const matchesList = computed(() => val('matches') || [])
const liveMatches = computed(() => matchesList.value.filter((m) => m.status === 'LIVE'))
const reviewMatches = computed(() => matchesList.value.filter((m) => (m.pendingReviewCount || 0) > 0))
const doneMatches = computed(() => matchesList.value.filter((m) => m.status === 'COMPLETED' || m.status === 'FORFEIT'))
const stagesList = computed(() => val('stages') || [])
const unpublishedPools = computed(() => stagesList.value.filter((s) => s.mappool && !s.mappool.published).length)
const sessionsList = computed(() => val('sessions') || [])

const cards = computed(() => {
  const d = t.value
  const usesTeams = c.isPremade.value || c.isIcpc.value
  const list: {
    key: string
    label: string
    en: string
    value?: number | null
    displayValue?: string | null
    hint: string
    to: string | null
    public?: boolean
    error?: boolean
    attention?: boolean
  }[] = [
    {
      key: 'entrants',
      label: c.isTeam.value ? tr('console.overview.statApprovedTeams') : tr('console.overview.statActivePlayers'),
      en: 'ENTRANTS',
      value: c.isTeam.value ? d?.approvedTeamCount ?? d?.entrantCount : d?.entrantCount,
      hint: c.isTeam.value
        ? tr('console.overview.statTeamRegs', { count: formatNumber(d?.registrationCount ?? 0) })
        : tr('console.overview.statSoloRegs', { count: formatNumber(d?.registrationCount ?? 0) }),
      to: 'tournament-roster',
      public: true,
    },
  ]
  if (c.can('review')) {
    const pend = usesTeams ? 'pendingTeams' : 'pendingSolo'
    const wait = usesTeams ? 'waitTeams' : 'waitSolo'
    list.push({
      key: pend,
      label: usesTeams ? tr('console.overview.statPendingTeams') : tr('console.overview.statPendingSolo'),
      en: 'PENDING',
      value: val(pend),
      error: stats.value[pend] && !stats.value[pend].ok,
      hint: val(wait) != null ? tr('console.overview.statWaitlist', { count: val(wait) }) : '',
      to: usesTeams ? 'console-teams' : 'console-registrations',
      attention: (val(pend) || 0) > 0,
    })
  }
  if (c.isIcpc.value) {
    const board = val('icpcBoard')
    const icpcErr = stats.value.icpcBoard && !stats.value.icpcBoard.ok
    const icpcTo = c.can('bracket') || c.can('match') || c.can('mappool') || c.can('view') ? 'console-icpc' : null
    const problemsCount = board ? board.problems.length : null
    const boundRooms = board ? board.rooms.filter((r) => !!r.mpLink || r.mpMatchId != null).length : null
    const totalRooms = board ? board.rooms.length : 0
    const violations = board ? board.standings.reduce((acc, s) => acc + (s.violationCount || 0), 0) : 0
    const attemptsCount = board ? board.recentAttempts.length : null
    list.push(
      {
        key: 'icpcStatus',
        label: tr('console.overview.statIcpcStatus'),
        en: 'ICPC',
        displayValue: board ? icpcStatusLabel(board.config.status, tr) : null,
        error: icpcErr,
        hint: board
          ? (board.config.scoreboardFrozen
              ? tr('console.overview.statIcpcFrozen')
              : tr('console.overview.statIcpcSolversHint', { n: board.config.solversRequired }))
          : '',
        to: icpcTo,
        attention: board?.config.status === 'LIVE',
      },
      {
        key: 'icpcProblems',
        label: tr('console.overview.statIcpcProblems'),
        en: 'PROBLEMS',
        value: problemsCount,
        error: icpcErr,
        hint: board
          ? (board.config.problemsPublished
              ? tr('console.overview.statIcpcPublished')
              : tr('console.overview.statIcpcUnpublished'))
          : '',
        to: icpcTo,
      },
      {
        key: 'icpcRooms',
        label: tr('console.overview.statIcpcRooms'),
        en: 'ROOMS',
        value: boundRooms,
        error: icpcErr,
        hint: board ? tr('console.overview.statIcpcRoomsHint', { total: totalRooms }) : '',
        to: icpcTo,
      },
      {
        key: 'icpcAttempts',
        label: tr('console.overview.statIcpcAttempts'),
        en: 'ATTEMPTS',
        value: attemptsCount,
        error: icpcErr,
        hint: board ? tr('console.overview.statIcpcViolationsHint', { count: violations }) : '',
        to: icpcTo,
        attention: violations > 0,
      },
    )
    return list
  }
  if (c.isBattleRoyale.value) {
    const ov = val('brOverview')
    const rooms = ov?.rooms || []
    const liveRooms = rooms.filter((r) => r.status === 'LIVE').length
    const doneRooms = rooms.filter((r) => r.status === 'COMPLETED').length
    const unassigned = ov?.unassignedEntrants?.length ?? 0
    list.push({
      key: 'brRooms',
      label: tr('console.overview.statBrRooms'),
      en: 'ROOMS',
      value: ov ? rooms.length : null,
      error: stats.value.brOverview && !stats.value.brOverview.ok,
      hint: ov ? tr('console.overview.statBrRoomsHint', { live: liveRooms, done: doneRooms }) : '',
      to: c.can('bracket') || c.can('match') || c.can('view') ? 'console-battle-royale' : null,
      attention: liveRooms > 0,
    })
    if (ov && unassigned > 0) {
      list.push({
        key: 'brUnassigned',
        label: tr('console.overview.statBrUnassigned'),
        en: 'UNASSIGNED',
        value: unassigned,
        hint: tr('console.overview.scBattleRoyale'),
        to: c.can('bracket') || c.can('match') || c.can('view') ? 'console-battle-royale' : null,
        attention: true,
      })
    }
    return list
  }
  list.push(
    {
      key: 'stages',
      label: tr('console.overview.statStages'),
      en: 'STAGES',
      value: val('stages') ? stagesList.value.length : null,
      error: stats.value.stages && !stats.value.stages.ok,
      hint: val('stages')
        ? (unpublishedPools.value
            ? tr('console.overview.statUnpublishedPools', { count: unpublishedPools.value })
            : tr('console.overview.statAllPoolsPublished'))
        : '',
      to: c.can('mappool') ? 'console-stages' : null,
    },
    {
      key: 'sessions',
      label: tr('console.overview.statSessions'),
      en: 'SESSIONS',
      value: val('sessions') ? sessionsList.value.length : null,
      error: stats.value.sessions && !stats.value.sessions.ok,
      hint: val('sessions') ? tr('console.overview.statSessionsDone', { count: sessionsList.value.filter((s) => s.status === 'COMPLETED').length }) : '',
      to: c.can('qualifier') ? 'console-qualifiers' : null,
    },
    {
      key: 'matches',
      label: tr('console.overview.statMatches'),
      en: 'MATCHES',
      value: val('matches') ? matchesList.value.length : null,
      error: stats.value.matches && !stats.value.matches.ok,
      hint: val('matches')
        ? tr('console.overview.statMatchesHint', {
            done: doneMatches.value.length,
            live: liveMatches.value.length,
            review: reviewMatches.value.length ? tr('console.overview.statMatchesReview', { count: reviewMatches.value.length }) : '',
          })
        : '',
      to: c.can('bracket') || c.can('match') ? 'console-bracket' : null,
      attention: reviewMatches.value.length > 0,
    },
  )
  return list
})

/* ------------------------------------------------------------- lifecycle */
const STEP_HINTS = computed(() => ({
  REGISTRATION: tr('console.overview.hintRegistration'),
  QUALIFIERS: tr('console.overview.hintQualifiers'),
  BRACKET: tr('console.overview.hintBracket'),
  COMPLETED: tr('console.overview.hintCompleted'),
  ARCHIVED: tr('console.overview.hintArchived'),
}))

const transitioning = ref('')
const transitions = computed(() => {
  const cur = t.value?.status
  const allowed = cur ? TOURNAMENT_EDGES[cur] : []
  return TOURNAMENT_STATUSES.filter((s): s is Exclude<TournamentStatus, 'DRAFT'> => s !== 'DRAFT' && s !== cur).map((s) => {
    let ok = allowed.includes(s)
    let reason = ''
    if (!ok) {
      if (cur === 'ARCHIVED') reason = tr('console.overview.archivedImmutable')
      else {
        const curIdx = cur ? TOURNAMENT_STATUSES.indexOf(cur) : -1
        const idx = TOURNAMENT_STATUSES.indexOf(s)
        const nextAllowed = allowed.find((x) => x !== 'ARCHIVED')
        reason = idx < curIdx
          ? tr('console.overview.cannotRollback')
          : tr('console.overview.needNextFirst', { label: nextAllowed ? tournamentStatusLabel(nextAllowed, tr) : tr('console.overview.nextStageFallback') })
      }
    }
    if (ok && s === 'BRACKET') {
      if (t.value?.seedingStale) reason = tr('audit.stale')
      else if (t.value?.format === 'TEAM_DRAFT' && t.value.draftTiming !== 'AFTER_QUALIFIERS' && !t.value.draftFinalized) {
        reason = tr('audit.draftPending')
      }
      ok = !reason
    }
    return { status: s, label: tournamentStatusLabel(s, tr), ok, reason, hint: STEP_HINTS.value[s], danger: s === 'ARCHIVED' }
  })
})
const nextStep = computed(() => transitions.value.find((x) => x.ok && !x.danger) || null)
const canManage = computed(() => c.can('manage'))

async function transition(target: Exclude<TournamentStatus, 'DRAFT'>) {
  if (!t.value || transitioning.value) return
  const label = tournamentStatusLabel(target, tr)
  let ok
  if (target === 'ARCHIVED') {
    ok = await confirmTyped(tr('console.overview.archiveConfirm', { name: t.value.name }), t.value.name, tr('console.overview.archiveTitle'))
  } else {
    ok = await confirmAction(
      tr('console.overview.transitionConfirm', { hint: STEP_HINTS.value[target] || '', label }),
      tr('console.overview.transitionTitle'),
      { confirmText: tr('console.overview.changeTo', { label }), type: 'info' },
    )
  }
  if (!ok || !transitions.value.some(x => x.status === target && x.ok)) return
  transitioning.value = target
  try {
    await tournamentsApi.transitionStatus(t.value.id, target)
    ElMessage.success(tr('console.overview.transitionSuccess', { label }))
  } catch (error) {
    toastError(error, tr('console.overview.transitionFailed'))
  } finally {
    transitioning.value = ''
    await c.reload()
    loadStats()
  }
}

/* ------------------------------------------------------------ edit config */
const editOpen = ref(false)
async function onSaved() {
  ElMessage.success(tr('tournament.form.savedToast'))
  await c.reload()
}

/* --------------------------------------------------------------- shortcuts */
const shortcuts = computed(() => {
  const list = []
  if (c.can('review')) {
    list.push(
      c.isPremade.value || c.isIcpc.value
        ? { name: 'console-teams', label: tr('console.layout.navTeams'), icon: 'users', text: tr('console.overview.scTeams') }
        : { name: 'console-registrations', label: tr('console.layout.navRegistrations'), icon: 'user', text: tr('console.overview.scRegs') },
    )
  }
  if (c.isDraftFormat.value && (c.can('manage') || c.can('view'))) {
    list.push({ name: 'console-draft', label: tr('console.layout.navDraft'), icon: 'users', text: tr('console.overview.scDraft') })
  }
  if (c.coachEnabled.value && (c.can('review') || c.can('manage'))) {
    list.push({ name: 'console-coaches', label: tr('console.layout.navCoaches'), icon: 'flag', text: tr('console.overview.scCoaches') })
  }
  if (c.isBattleRoyale.value && (c.can('bracket') || c.can('match') || c.can('view'))) {
    list.push({ name: 'console-battle-royale', label: tr('console.layout.navBattleRoyale'), icon: 'target', text: tr('console.overview.scBattleRoyale') })
  }
  if (c.isIcpc.value && (c.can('bracket') || c.can('match') || c.can('mappool') || c.can('view'))) {
    list.push({ name: 'console-icpc', label: tr('console.layout.navIcpc'), icon: 'grid', text: tr('console.overview.scIcpc') })
  }
  if (!c.isBattleRoyale.value && !c.isIcpc.value && c.can('mappool')) list.push({ name: 'console-stages', label: tr('console.layout.navStages'), icon: 'music', text: tr('console.overview.scStages') })
  if (!c.isBattleRoyale.value && !c.isIcpc.value && c.can('qualifier')) list.push({ name: 'console-qualifiers', label: tr('console.layout.navQualifiers'), icon: 'target', text: tr('console.overview.scQualifiers') })
  if (!c.isBattleRoyale.value && !c.isIcpc.value && c.hasGroups.value && (c.can('bracket') || c.can('match')))
    list.push({ name: 'console-groups', label: tr('console.layout.navGroups'), icon: 'grid', text: tr('console.overview.scGroups') })
  if (!c.isBattleRoyale.value && !c.isIcpc.value && c.hasSwiss.value && (c.can('bracket') || c.can('match')))
    list.push({ name: 'console-swiss', label: tr('console.layout.navSwiss'), icon: 'shuffle', text: tr('console.overview.scSwiss') })
  if (!c.isBattleRoyale.value && !c.isIcpc.value && (c.can('bracket') || c.can('match')))
    list.push({ name: 'console-bracket', label: tr('console.layout.navBracket'), icon: 'bracket', text: tr('console.overview.scBracket') })
  list.push({ name: 'console-roles', label: tr('console.layout.navRoles'), icon: 'shield', text: tr('console.overview.scRoles') })
  if (c.can('obs') || c.can('view')) list.push({ name: 'console-obs', label: tr('console.layout.navObs'), icon: 'broadcast', text: tr('console.overview.scObs') })
  return list
})

const configRows = computed(() => {
  const d = t.value
  if (!d) return []
  const rows = [
    [tr('tournament.overview.factFormat'), formatLabel(d.format, tr)],
    [tr('tournament.overview.factStartDate'), formatDate(d.startDate)],
    [tr('console.overview.configOpensLabel'), d.registrationOpensAt ? `${formatDateTime(d.registrationOpensAt)} UTC+8` : tr('console.overview.configOpensImmediate')],
    [tr('console.overview.configClosesLabel'), d.registrationClosesAt ? `${formatDateTime(d.registrationClosesAt)} UTC+8` : tr('console.overview.configClosesEnd')],
    [tr('tournament.overview.eligRank'), d.minRank != null || d.maxRank != null ? `#${formatNumber(d.minRank ?? 1)} – #${d.maxRank != null ? formatNumber(d.maxRank) : '∞'}` : tr('common.unlimited')],
    [tr('tournament.overview.eligBws'), d.minBws != null || d.maxBws != null ? `${formatDecimal(d.minBws, 2, '0')} – ${formatDecimal(d.maxBws, 2, '∞')}` : tr('common.unlimited')],
  ]
  if (c.isTeam.value) rows.push([tr('tournament.overview.eligTeamSize'), `${d.teamMinSize ?? 2} – ${d.teamMaxSize ?? 4}`])
  if (c.isDraftFormat.value) {
    rows.push([tr('console.overview.configDraftMode'), draftModeLabel(d.draftMode || 'CAPTAIN', tr)])
    rows.push([tr('console.overview.configDraftTiming'), draftTimingLabel(d.draftTiming || 'BEFORE_QUALIFIERS', tr)])
  } else if (c.isPremade.value) {
    rows.push([tr('console.overview.configCoachEnabled'), d.coachEnabled ? tr('tournament.overview.factCoachOn') : tr('tournament.overview.factCoachOff')])
  }
  if (!c.isBattleRoyale.value && !c.isIcpc.value) {
    rows.push([tr('tournament.overview.factSeeding'), seedingMethodLabel(d.seedingMethod, tr)])
    if (d.prelimFormat && d.prelimFormat !== 'NONE') {
      rows.push([tr('tournament.overview.factPrelim'), prelimFormatLabel(d.prelimFormat, tr)])
    }
    rows.push([tr('console.overview.configBracketType'), bracketTypeLabel(d.bracketType, tr)])
  }
  rows.push([tr('console.overview.configLastUpdated'), formatDateTime(d.updatedAt)])
  return rows
})

async function refresh() {
  await c.reload()
  loadStats()
}

onMounted(loadStats)
watch(() => t.value?.status, (s, prev) => {
  if (prev && s !== prev) loadStats()
})
</script>

<template>
  <div v-if="t" class="ov">
    <SectionHeading :index="c.sectionIndex('console-overview', '01')" :eyebrow="tr('console.overview.eyebrow')" :title="tr('console.overview.title')" :description="tr('console.overview.desc')">
      <template #actions>
        <TmButton size="sm" icon-left="refresh" :loading="statsLoading" @click="refresh">{{ tr('common.refresh') }}</TmButton>
      </template>
    </SectionHeading>

    <ul class="ov__stats">
      <li v-for="card in cards" :key="card.key" class="ov__stat panel" :class="{ 'is-attention': card.attention }">
        <component
          :is="card.to ? RouterLink : 'div'"
          :to="card.to ? { name: card.to, params: { id: tid } } : undefined"
          class="ov__stat-inner"
        >
          <span class="tm-eyebrow">{{ card.en }}</span>
          <span class="ov__stat-value tm-num">
            <template v-if="card.displayValue != null">{{ card.displayValue }}</template>
            <template v-else-if="card.value != null">{{ formatNumber(card.value) }}</template>
            <template v-else-if="statsLoading && !card.error">…</template>
            <template v-else>—</template>
          </span>
          <span class="ov__stat-label">{{ card.label }}</span>
          <span v-if="card.hint" class="ov__stat-hint tm-xs">{{ card.hint }}</span>
          <span v-else-if="card.error" class="ov__stat-hint tm-xs">{{ tr('console.overview.unreadable') }}</span>
        </component>
      </li>
    </ul>

    <ConsoleNotice v-if="reviewMatches.length" tone="warn" :title="tr('console.overview.reviewAlertTitle')">
      {{ tr('console.overview.reviewAlertDesc', { count: reviewMatches.length }) }}
      <template #actions>
        <TmButton size="sm" :to="{ name: 'console-bracket', params: { id: tid } }" icon-right="arrowRight">{{ tr('console.overview.reviewAlertAction') }}</TmButton>
      </template>
    </ConsoleNotice>

    <section class="ov__section">
      <SectionHeading index="02" :eyebrow="tr('console.overview.lifeEyebrow')" :title="tr('console.overview.lifeTitle')" :level="3">
        <template #actions>
          <TmButton v-if="canManage && t.status !== 'ARCHIVED'" size="sm" icon-left="pencil" @click="editOpen = true">{{ tr('console.overview.editConfig') }}</TmButton>
        </template>
      </SectionHeading>
      <div class="panel panel--pad ov__life">
        <LifecycleStepper :status="t.status" />

        <ConsoleNotice v-if="!canManage" tone="lock" :title="tr('console.overview.manageOnlyTitle')">
          {{ tr('console.overview.manageOnlyDesc') }}
        </ConsoleNotice>

        <div v-if="nextStep && canManage" class="ov__next">
          <div>
            <p class="tm-eyebrow">{{ tr('console.overview.nextEyebrow') }}</p>
            <p class="ov__next-title">{{ tr('console.overview.enterStage', { label: nextStep.label }) }}</p>
            <p class="tm-sm tm-secondary">{{ nextStep.hint }}</p>
          </div>
          <TmButton
            variant="primary"
            icon-right="arrowRight"
            :loading="transitioning === nextStep.status"
            :disabled="!!transitioning"
            @click="transition(nextStep.status)"
          >
            {{ tr('console.overview.changeTo', { label: nextStep.label }) }}
          </TmButton>
        </div>

        <div class="ov__transitions">
          <p class="tm-eyebrow">{{ tr('console.overview.allStatesEyebrow') }}</p>
          <ul>
            <li v-for="x in transitions" :key="x.status" :class="{ 'is-ok': x.ok, 'is-danger': x.danger }">
              <StatusStamp type="tournament" :status="x.status" size="sm" />
              <span class="ov__tr-text">
                <template v-if="x.ok">{{ x.danger ? tr('console.overview.canArchive') : tr('console.overview.canTransition') }}</template>
                <template v-else>{{ x.reason }}</template>
              </span>
              <TmButton
                v-if="canManage"
                size="sm"
                :variant="x.danger ? 'danger' : 'secondary'"
                :disabled="!x.ok || !!transitioning"
                :loading="transitioning === x.status"
                @click="transition(x.status)"
              >
                {{ x.danger ? tr('console.overview.archive') : tr('console.overview.change') }}
              </TmButton>
            </li>
          </ul>
        </div>
      </div>
    </section>

    <div class="ov__grid">
      <section class="ov__section">
        <SectionHeading index="03" :eyebrow="tr('console.overview.configEyebrow')" :title="tr('console.overview.configTitle')" :level="3" />
        <dl class="panel panel--pad ov__config">
          <div v-for="[k, v] in configRows" :key="k">
            <dt>{{ k }}</dt>
            <dd class="break-anywhere">{{ v }}</dd>
          </div>
        </dl>
      </section>

      <section class="ov__section">
        <SectionHeading index="04" :eyebrow="tr('console.overview.shortcutsEyebrow')" :title="tr('console.overview.shortcutsTitle')" :level="3" />
        <ul class="ov__shortcuts">
          <li v-for="s in shortcuts" :key="s.name">
            <RouterLink :to="{ name: s.name, params: { id: tid } }" class="ov__shortcut panel">
              <TmIcon :name="s.icon" :size="20" />
              <span>
                <strong>{{ s.label }}</strong>
                <span class="tm-xs tm-muted">{{ s.text }}</span>
              </span>
              <TmIcon name="chevronRight" :size="16" class="ov__chev" />
            </RouterLink>
          </li>
        </ul>
      </section>
    </div>

    <TournamentFormDialog v-if="canManage" v-model="editOpen" mode="edit" :tournament="t" @saved="onSaved" />
  </div>
</template>

<style scoped>
.ov {
  display: flex;
  flex-direction: column;
  gap: 28px;
}

.ov__section {
  min-width: 0;
}

.ov__stats {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(170px, 1fr));
  gap: 12px;
  margin-top: -6px;
}

.ov__stat {
  position: relative;
  overflow: hidden;
  transition: transform var(--dur-1) var(--ease-out), box-shadow var(--dur-1) var(--ease-out);
}

.ov__stat:hover {
  transform: translateY(-2px);
  box-shadow: var(--shadow-pop);
}

.ov__stat.is-attention::before {
  content: '';
  position: absolute;
  inset: 0 0 auto 0;
  height: 3px;
  background: var(--signal-strong);
}

.ov__stat-inner {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 16px 18px;
  color: inherit;
  text-decoration: none;
  height: 100%;
}

.ov__stat-inner:hover {
  text-decoration: none;
}

.ov__stat-value {
  font-size: 2rem;
  font-weight: 700;
  line-height: 1.1;
}

.ov__stat-label {
  font-weight: 600;
  font-size: 0.875rem;
}

.ov__stat-hint {
  color: var(--text-muted);
}

.ov__life {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.ov__next {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 14px 20px;
  padding: 16px 18px;
  border-radius: var(--radius-control);
  background: var(--accent-subtle);
  border: 1px solid var(--accent-border);
}

.ov__next > div {
  flex: 1 1 280px;
  min-width: 0;
}

.ov__next-title {
  font-weight: 700;
  font-size: 1.0625rem;
  margin: 2px 0 4px;
}

.ov__transitions ul {
  display: flex;
  flex-direction: column;
  margin-top: 8px;
  border-top: 1px solid var(--border);
}

.ov__transitions li {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 0;
  border-bottom: 1px solid var(--border);
}

.ov__tr-text {
  flex: 1;
  min-width: 0;
  font-size: 0.8125rem;
  color: var(--text-muted);
}

.ov__transitions li.is-ok .ov__tr-text {
  color: var(--text-secondary);
}

.ov__grid {
  display: grid;
  grid-template-columns: minmax(0, 1.1fr) minmax(0, 1fr);
  gap: 28px;
  align-items: start;
}

.ov__config {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px 20px;
  margin: 0;
}

.ov__config dt {
  font-family: var(--font-mono);
  font-size: 0.75rem;
  letter-spacing: 0.06em;
  color: var(--text-muted);
  text-transform: uppercase;
}

.ov__config dd {
  margin: 2px 0 0;
  font-weight: 600;
  font-size: 0.875rem;
}

.ov__shortcuts {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.ov__shortcut {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 14px 16px;
  color: var(--text);
  text-decoration: none;
  transition: border-color var(--dur-1) var(--ease-out), transform var(--dur-1) var(--ease-out);
}

.ov__shortcut:hover {
  text-decoration: none;
  border-color: var(--accent-border);
  transform: translateX(2px);
}

.ov__shortcut > .tm-icon:first-child {
  color: var(--accent-text);
  flex: none;
}

.ov__shortcut > span {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.ov__chev {
  color: var(--text-muted);
  flex: none;
}

@media (max-width: 1100px) {
  .ov__grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (max-width: 560px) {
  .ov__stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .ov__stat-value {
    font-size: 1.5rem;
  }

  .ov__config {
    grid-template-columns: minmax(0, 1fr);
  }

  .ov__transitions li {
    flex-wrap: wrap;
  }
}
</style>
