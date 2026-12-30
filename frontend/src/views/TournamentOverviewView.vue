<script setup lang="ts">
import { useRegistrationWindow } from '@/composables/useRegistrationWindow'
import type { ApiId } from '@/api'
import { computed, onMounted } from 'vue'
import { useI18n } from 'vue-i18n'
import { icpc as icpcApi, tournaments as tournamentsApi } from '@/api'
import { useAsync } from '@/composables/useAsync'
import { useTournamentContext } from '@/composables/tournamentContext'
import { formatDate, formatDateTime, formatDecimal, formatNumber } from '@/utils/format'
import {
  RULESET_LABELS,
  STAFF_ROLES,
  bracketTypeLabel,
  draftModeLabel,
  draftTimingLabel,
  formatLabel,
  prelimFormatLabel,
  seedingMethodLabel,
  staffRoleLabel,
} from '@/utils/labels'
import SectionHeading from '@/components/SectionHeading.vue'
import LifecycleStepper from '@/components/LifecycleStepper.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import EmptyState from '@/components/EmptyState.vue'
import ErrorState from '@/components/ErrorState.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import UserAvatar from '@/components/UserAvatar.vue'
import Countdown from '@/components/Countdown.vue'

const { t: tr } = useI18n()
const ctx = useTournamentContext()
const t = computed(() => ctx?.detail.value || null)
const isTeam = computed(() => !!ctx?.isTeam.value)
const isPremade = computed(() => !!ctx?.isPremade.value)
const isDraftFormat = computed(() => !!ctx?.isDraftFormat.value)
const isIcpc = computed(() => !!ctx?.isIcpc.value)

const staff = useAsync((id: ApiId, signal: AbortSignal) => tournamentsApi.staff(id, { signal }))
const icpcBoard = useAsync((id: ApiId, signal: AbortSignal) => icpcApi.board(id, false, { signal }))
function loadStaff() {
  if (!t.value) return
  staff.run(t.value.id)
  if (isIcpc.value) icpcBoard.run(t.value.id)
}
onMounted(loadStaff)

const staffGroups = computed(() => {
  const list = Array.isArray(staff.data.value) ? staff.data.value : []
  return STAFF_ROLES.map((role) => ({
    role,
    label: staffRoleLabel(role, tr),
    people: list.filter((s) => s.role === role),
  })).filter((g) => g.people.length)
})

function range(min: number | null, max: number | null, fmt: (value: number) => string = formatNumber) {
  if (min != null && max != null) return `${fmt(min)} – ${fmt(max)}`
  if (min != null) return `≥ ${fmt(min)}`
  if (max != null) return `≤ ${fmt(max)}`
  return tr('common.unlimited')
}

const facts = computed(() => {
  const d = t.value
  if (!d) return []
  const list: { k: string; v: string; mono?: boolean }[] = [
    { k: tr('tournament.overview.factRuleset'), v: RULESET_LABELS[d.ruleset] || d.ruleset || '—' },
    { k: tr('tournament.overview.factFormat'), v: formatLabel(d.format, tr) },
  ]
  if (isDraftFormat.value) {
    list.push(
      { k: tr('tournament.overview.factDraftMode'), v: draftModeLabel(d.draftMode || 'CAPTAIN', tr) },
      { k: tr('tournament.overview.factDraftTiming'), v: draftTimingLabel(d.draftTiming || 'BEFORE_QUALIFIERS', tr) },
    )
  } else if (isPremade.value) {
    list.push({
      k: tr('tournament.overview.factCoachEnabled'),
      v: d.coachEnabled ? tr('tournament.overview.factCoachOn') : tr('tournament.overview.factCoachOff'),
    })
  }
  list.push(
    { k: tr('tournament.overview.factStartDate'), v: d.startDate ? formatDate(d.startDate) : tr('common.tbd'), mono: true },
  )
  if (isIcpc.value) {
    const cfg = icpcBoard.data.value?.config
    if (cfg) {
      list.push(
        {
          k: tr('tournament.overview.factIcpcWindow'),
          v: cfg.contestStartAt && cfg.contestEndAt
            ? `${formatDateTime(cfg.contestStartAt)} → ${formatDateTime(cfg.contestEndAt)}`
            : tr('tournament.overview.factIcpcDuration', { min: cfg.durationMinutes }),
          mono: true,
        },
        {
          k: tr('tournament.overview.factIcpcRules'),
          v: tr('tournament.overview.factIcpcRulesVal', {
            pass: formatNumber(cfg.passScoreThreshold),
            solvers: cfg.solversRequired,
            penalty: formatNumber(cfg.penaltyScoreThreshold),
            penaltyMin: cfg.wrongAttemptPenaltyMinutes,
            freeze: cfg.freezeMinutesBeforeEnd,
            simul: cfg.maxSimultaneousPlayers,
          }),
          mono: true,
        },
      )
    }
  } else if (d.format !== 'BATTLE_ROYALE') {
    list.push({ k: tr('tournament.overview.factSeeding'), v: seedingMethodLabel(d.seedingMethod, tr) })
    if (d.prelimFormat && d.prelimFormat !== 'NONE') {
      list.push({ k: tr('tournament.overview.factPrelim'), v: prelimFormatLabel(d.prelimFormat, tr) })
    }
    list.push({ k: tr('tournament.overview.factBracket'), v: bracketTypeLabel(d.bracketType, tr) })
  }
  return list
})

const eligibility = computed(() => {
  const d = t.value
  if (!d) return []
  const list = [
    { k: tr('tournament.overview.eligRank'), v: range(d.minRank, d.maxRank, (v) => `#${formatNumber(v)}`), mono: true },
    { k: tr('tournament.overview.eligBws'), v: range(d.minBws, d.maxBws, (v) => formatDecimal(v, 2)), mono: true },
  ]
  if (isTeam.value) {
    list.push({
      k: tr('tournament.overview.eligTeamSize'),
      v: range(d.teamMinSize, d.teamMaxSize, (v) => tr('tournament.overview.eligTeamUnit', { n: v })),
      mono: true,
    })
  }
  list.push({
    k: tr('tournament.overview.eligWindow'),
    v:
      d.registrationOpensAt || d.registrationClosesAt
        ? `${d.registrationOpensAt ? formatDateTime(d.registrationOpensAt) : tr('tournament.overview.windowImmediate')} → ${
            d.registrationClosesAt ? formatDateTime(d.registrationClosesAt) : tr('tournament.overview.windowStageEnd')
          }`
        : tr('tournament.overview.windowFollowStage'),
    mono: true,
  })
  return list
})

const windowState = useRegistrationWindow(t)
const stats = computed(() => {
  const d = t.value
  if (!d) return []
  if (isDraftFormat.value) {
    return [
      { k: tr('tournament.overview.statDraftTeams'), v: d.approvedTeamCount ?? 0 },
      { k: tr('tournament.overview.statTotalRegs'), v: d.registrationCount ?? 0 },
      { k: tr('tournament.overview.statStaff'), v: Array.isArray(staff.data.value) ? staff.data.value.length : '—' },
    ]
  }
  return [
    { k: isTeam.value ? tr('tournament.overview.statApprovedTeams') : tr('tournament.overview.statPlayers'), v: isTeam.value ? d.approvedTeamCount ?? 0 : d.entrantCount ?? 0 },
    { k: isTeam.value ? tr('tournament.overview.statActiveEntrants') : tr('tournament.overview.statTotalRegs'), v: isTeam.value ? d.entrantCount ?? 0 : d.registrationCount ?? 0 },
    { k: tr('tournament.overview.statStaff'), v: Array.isArray(staff.data.value) ? staff.data.value.length : '—' },
  ]
})

const next = computed(() => {
  const d = t.value
  if (!d) return null
  const p = { id: String(d.id) }
  switch (d.status) {
    case 'DRAFT':
      return { title: tr('tournament.overview.nextDraftTitle'), text: tr('tournament.overview.nextDraftText'), to: null }
    case 'REGISTRATION':
      if (windowState.value === 'upcoming') {
        return {
          title: tr('tournament.overview.nextUpcomingTitle'),
          text: tr('tournament.overview.nextUpcomingText'),
          countdown: d.registrationOpensAt,
          to: { name: isPremade.value || isIcpc.value ? 'tournament-teams' : 'tournament-registration', params: p },
          label: tr('tournament.overview.nextUpcomingLabel'),
        }
      }
      if (windowState.value === 'closed') {
        return {
          title: tr('tournament.overview.nextClosedTitle'),
          text: tr('tournament.overview.nextClosedText'),
          to: { name: isDraftFormat.value ? 'tournament-draft' : 'tournament-roster', params: p },
          label: isDraftFormat.value ? tr('tournament.layout.ctaDraftBoard') : tr('tournament.overview.nextClosedLabel'),
        }
      }
      return {
        title: tr('tournament.overview.nextOpenTitle'),
        text: isPremade.value || isIcpc.value
          ? tr('tournament.overview.nextOpenTeamText')
          : isDraftFormat.value
            ? tr('tournament.overview.nextOpenDraftText')
            : tr('tournament.overview.nextOpenSoloText'),
        countdown: d.registrationClosesAt,
        countdownLabel: tr('tournament.overview.countdownClose'),
        to: { name: isPremade.value || isIcpc.value ? 'tournament-teams' : 'tournament-registration', params: p },
        label: isPremade.value || isIcpc.value
          ? tr('tournament.overview.nextOpenTeamLabel')
          : isDraftFormat.value
            ? tr('tournament.overview.nextOpenDraftLabel')
            : tr('tournament.overview.nextOpenSoloLabel'),
      }
    case 'QUALIFIERS':
      if (isIcpc.value) {
        return { title: tr('tournament.overview.nextIcpcLiveTitle'), text: tr('tournament.overview.nextIcpcLiveText'), to: { name: 'tournament-icpc', params: p }, label: tr('tournament.layout.ctaIcpc') }
      }
      if (isDraftFormat.value && !(d.approvedTeamCount > 0)) {
        return { title: tr('draft.title'), text: tr('tournament.overview.nextDraftQualText'), to: { name: 'tournament-draft', params: p }, label: tr('tournament.layout.ctaDraftBoard') }
      }
      return { title: tr('tournament.overview.nextQualTitle'), text: tr('tournament.overview.nextQualText'), to: { name: 'tournament-standings', params: p }, label: tr('tournament.overview.nextQualLabel') }
    case 'BRACKET':
      if (isIcpc.value) {
        return { title: tr('tournament.overview.nextIcpcLiveTitle'), text: tr('tournament.overview.nextIcpcLiveText'), to: { name: 'tournament-icpc', params: p }, label: tr('tournament.layout.ctaIcpc') }
      }
      return { title: tr('tournament.overview.nextBracketTitle'), text: tr('tournament.overview.nextBracketText'), to: { name: 'tournament-bracket', params: p }, label: tr('tournament.overview.nextBracketLabel') }
    case 'COMPLETED':
      if (isIcpc.value) {
        return { title: tr('tournament.overview.nextDoneTitle'), text: tr('tournament.overview.nextIcpcDoneText'), to: { name: 'tournament-icpc', params: p }, label: tr('tournament.layout.ctaIcpc') }
      }
      return { title: tr('tournament.overview.nextDoneTitle'), text: tr('tournament.overview.nextDoneText'), to: { name: 'tournament-bracket', params: p }, label: tr('tournament.overview.nextDoneLabel') }
    default:
      if (isIcpc.value) {
        return { title: tr('tournament.overview.nextArchTitle'), text: tr('tournament.overview.nextArchText'), to: { name: 'tournament-icpc', params: p }, label: tr('tournament.layout.ctaIcpc') }
      }
      return { title: tr('tournament.overview.nextArchTitle'), text: tr('tournament.overview.nextArchText'), to: { name: 'tournament-bracket', params: p }, label: tr('tournament.overview.nextArchLabel') }
  }
})
</script>

<template>
  <div v-if="t" class="ov">
    <div class="ov__main">
      <section class="panel panel--pad">
        <SectionHeading index="01" :eyebrow="tr('tournament.overview.lifecycleEyebrow')" :title="tr('tournament.overview.lifecycleTitle')" />
        <LifecycleStepper :status="t.status" />
      </section>

      <section class="panel panel--pad">
        <SectionHeading index="02" :eyebrow="tr('tournament.overview.aboutEyebrow')" :title="tr('tournament.overview.aboutTitle')" />
        <p v-if="t.description" class="ov__desc">{{ t.description }}</p>
        <p v-else class="tm-muted">{{ tr('tournament.overview.noDesc') }}</p>
      </section>

      <section class="panel panel--pad">
        <SectionHeading index="03" :eyebrow="tr('tournament.overview.rulesEyebrow')" :title="tr('tournament.overview.rulesTitle')" />
        <div class="ov__dl-grid">
          <dl class="ov__dl">
            <div v-for="f in facts" :key="f.k">
              <dt>{{ f.k }}</dt>
              <dd :class="{ 'tm-num': f.mono }">{{ f.v }}</dd>
            </div>
          </dl>
          <dl class="ov__dl">
            <div v-for="f in eligibility" :key="f.k">
              <dt>{{ f.k }}</dt>
              <dd :class="{ 'tm-num': f.mono }">{{ f.v }}</dd>
            </div>
          </dl>
        </div>
        <p class="ov__note tm-sm tm-muted">
          {{ tr('tournament.overview.bwsNote') }}
        </p>
      </section>

      <section class="panel panel--pad">
        <SectionHeading index="04" :eyebrow="tr('tournament.overview.staffEyebrow')" :title="tr('tournament.overview.staffTitle')" />
        <LoadingSkeleton v-if="staff.loading.value && !staff.loaded.value" variant="lines" :count="3" />
        <ErrorState v-else-if="staff.error.value" compact :title="tr('tournament.overview.staffError')" :error="staff.error.value" @retry="loadStaff" />
        <EmptyState v-else-if="!staffGroups.length" compact icon="users" :title="tr('tournament.overview.staffEmpty')" />
        <div v-else class="ov__staff">
          <div v-for="g in staffGroups" :key="g.role" class="ov__staffgroup">
            <p class="tm-eyebrow">{{ g.label }} · {{ g.role }}</p>
            <ul>
              <li v-for="p in g.people" :key="p.id" class="ov__person">
                <UserAvatar :name="p.username || String(p.osuUserId || '')" :size="28" />
                <span class="ov__pname">{{ p.username || (p.osuUserId ? `osu! #${p.osuUserId}` : '—') }}</span>
              </li>
            </ul>
          </div>
        </div>
      </section>
    </div>

    <aside class="ov__side">
      <section v-if="next" class="ov__next ticket-lg">
        <p class="tm-eyebrow ov__next-eyebrow">{{ tr('tournament.overview.nextEyebrow') }}</p>
        <h2 class="tm-h2">{{ next.title }}</h2>
        <p class="ov__next-text">{{ next.text }}</p>
        <Countdown v-if="next.countdown" :target="next.countdown" :label="next.countdownLabel || tr('tournament.overview.countdownOpen')" />
        <TmButton v-if="next.to" variant="signal" size="lg" block :to="next.to" icon-right="arrowRight">{{ next.label }}</TmButton>
      </section>

      <section class="ov__stats">
        <div v-for="s in stats" :key="s.k" class="ov__stat">
          <span class="ov__statv tm-num">{{ s.v }}</span>
          <span class="ov__statk">{{ s.k }}</span>
        </div>
      </section>

      <section class="panel panel--pad ov__status">
        <p class="tm-eyebrow">{{ tr('tournament.overview.currentStatus') }}</p>
        <StatusStamp type="tournament" :status="t.status" size="lg" />
        <p v-if="t.updatedAt" class="tm-xs tm-muted tm-num">{{ tr('common.updatedAt', { time: formatDateTime(t.updatedAt) }) }} UTC+8</p>
      </section>
    </aside>
  </div>
</template>

<style scoped>
.ov {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 340px;
  gap: 24px;
  align-items: start;
}

.ov__main {
  display: flex;
  flex-direction: column;
  gap: 20px;
  min-width: 0;
}

.ov__desc {
  white-space: pre-line;
  line-height: 1.75;
  color: var(--text-secondary);
  max-width: 72ch;
  overflow-wrap: anywhere;
}

.ov__dl-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 32px;
}

.ov__dl {
  margin: 0;
}

.ov__dl div {
  display: flex;
  justify-content: space-between;
  gap: 16px;
  padding: 10px 0;
  border-bottom: 1px solid var(--border);
}

.ov__dl dt {
  color: var(--text-muted);
  font-size: 0.875rem;
  flex: none;
}

.ov__dl dd {
  margin: 0;
  font-weight: 600;
  font-size: 0.875rem;
  text-align: right;
  overflow-wrap: anywhere;
}

.ov__note {
  margin-top: 14px;
}

.ov__staff {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(200px, 1fr));
  gap: 18px;
}

.ov__staffgroup ul {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 8px;
}

.ov__person {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.ov__pname {
  font-weight: 600;
  font-size: 0.875rem;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ov__side {
  position: sticky;
  top: calc(var(--header-h) + 64px);
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.ov__next {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 22px;
  background: var(--surface-inverse);
  color: var(--text-inverse);
}

.ov__next :deep(.cd__value) {
  color: var(--text-inverse);
}

.ov__next :deep(.cd__abs),
.ov__next :deep(.tm-eyebrow) {
  color: color-mix(in srgb, var(--text-inverse) 70%, transparent);
}

.ov__next-eyebrow {
  color: color-mix(in srgb, var(--text-inverse) 70%, transparent);
}

.ov__next-text {
  font-size: 0.875rem;
  opacity: 0.85;
}

.ov__stats {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  border: 1px solid var(--border);
  border-radius: var(--radius-panel);
  background: var(--surface);
  overflow: hidden;
}

.ov__stat {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 14px 12px;
  border-right: 1px solid var(--border);
  min-width: 0;
}

.ov__stat:last-child {
  border-right: 0;
}

.ov__statv {
  font-size: 1.75rem;
  font-weight: 700;
  line-height: 1;
}

.ov__statk {
  font-size: 0.75rem;
  color: var(--text-muted);
}

.ov__status {
  display: flex;
  flex-direction: column;
  gap: 10px;
  align-items: flex-start;
}

@media (max-width: 1023px) {
  .ov {
    grid-template-columns: 1fr;
  }

  .ov__side {
    position: static;
    order: -1;
  }
}

@media (max-width: 640px) {
  .ov__dl-grid {
    grid-template-columns: 1fr;
  }
}
</style>
