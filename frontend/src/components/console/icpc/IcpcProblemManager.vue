<script setup lang="ts">
import type { IcpcProblemView, IcpcStatus } from '@/api/types'
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { icpc as icpcApi } from '@/api'
import { useIsMobile } from '@/composables/useMediaQuery'
import { confirmAction, toastError } from '@/components/console/consoleContext'
import { OSU_BEATMAP_URL } from '@/utils/labels'
import { formatDecimal, formatDuration } from '@/utils/format'
import { modCategory, modTicketLabel } from './icpcStaffHelpers'
import SectionHeading from '@/components/SectionHeading.vue'
import SlotTicket from '@/components/SlotTicket.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import EmptyState from '@/components/EmptyState.vue'

const props = defineProps<{
  tournamentId: string
  status: IcpcStatus
  problems: readonly IcpcProblemView[]
  canManagePool: boolean
}>()

const emit = defineEmits<{
  add: []
  batchAdd: []
  edit: [problem: IcpcProblemView]
  deleted: []
}>()

const { t: tr } = useI18n()
const isMobile = useIsMobile()

const deletingId = ref<number | null>(null)
const isSetup = computed(() => props.status === 'SETUP')
const canAdd = computed(() => props.canManagePool && isSetup.value && props.problems.length < 26)

function canDelete(p: IcpcProblemView): boolean {
  return props.canManagePool && isSetup.value && p.attemptedTeams === 0
}

async function removeProblem(p: IcpcProblemView) {
  if (deletingId.value != null || !canDelete(p)) return
  const ok = await confirmAction(
    tr('console.icpc.deleteConfirm', { code: p.code, title: p.title || `#${p.beatmapId}` }),
    tr('console.icpc.deleteTitle'),
    { type: 'warning' },
  )
  if (!ok) return
  deletingId.value = p.id
  try {
    await icpcApi.deleteProblem(props.tournamentId, p.id)
    ElMessage.success(tr('console.icpc.problemDeleted', { code: p.code }))
    emit('deleted')
  } catch (e) {
    toastError(e)
  } finally {
    deletingId.value = null
  }
}
</script>

<template>
  <section class="pm">
    <SectionHeading
      index="03"
      :eyebrow="tr('console.icpc.s03Eyebrow')"
      :title="tr('console.icpc.s03Title')"
      :description="tr('console.icpc.s03Desc')"
      :level="3"
    >
      <template #actions>
        <span class="tm-xs tm-num tm-muted pm__count">{{ problems.length }} / 26</span>
        <span v-if="problems.length > 13" class="tm-xs tm-muted">
          {{ tr('console.icpc.poolOver13Hint') }}
        </span>
        <template v-if="canManagePool && isSetup">
          <TmButton
            variant="primary"
            size="sm"
            icon-left="plus"
            :disabled="!canAdd"
            @click="emit('add')"
          >
            {{ tr('console.icpc.addProblem') }}
          </TmButton>
          <TmButton
            variant="secondary"
            size="sm"
            icon-left="list"
            :disabled="!canAdd"
            @click="emit('batchAdd')"
          >
            {{ tr('console.icpc.batchAdd') }}
          </TmButton>
        </template>
      </template>
    </SectionHeading>

    <div v-if="!problems.length" class="panel panel--pad">
      <EmptyState
        compact
        icon="music"
        :title="tr('console.icpc.poolEmptyTitle')"
        :description="tr('console.icpc.poolEmptyDesc')"
      >
        <template v-if="canAdd" #actions>
          <TmButton variant="primary" size="sm" icon-left="plus" @click="emit('add')">
            {{ tr('console.icpc.addProblem') }}
          </TmButton>
          <TmButton variant="secondary" size="sm" icon-left="list" @click="emit('batchAdd')">
            {{ tr('console.icpc.batchAdd') }}
          </TmButton>
        </template>
      </EmptyState>
    </div>

    <div v-else-if="!isMobile" class="panel data-table-wrap">
      <table class="tm-table">
        <thead>
          <tr>
            <th>{{ tr('console.icpc.colCode') }}</th>
            <th>{{ tr('console.icpc.colBeatmap') }}</th>
            <th>{{ tr('console.icpc.colMod') }}</th>
            <th class="align-right">{{ tr('console.icpc.colStats') }}</th>
            <th>{{ tr('console.icpc.colMapStatus') }}</th>
            <th>{{ tr('console.icpc.colBalloon') }}</th>
            <th class="align-right">{{ tr('console.icpc.colBoardStats') }}</th>
            <th v-if="canManagePool" class="align-right">{{ tr('common.actions') }}</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="p in problems" :key="p.id">
            <td class="pm__code-cell" :style="{ '--balloon': p.balloonColor || 'var(--accent)' }">
              <strong class="pm__code">{{ p.code }}</strong>
              <span class="tm-num tm-xs tm-muted">#{{ p.sortOrder }}</span>
            </td>
            <td class="pm__map-cell">
              <div class="pm__map-title break-anywhere">
                <strong>{{ p.artist ? `${p.artist} – ${p.title}` : p.title || `#${p.beatmapId}` }}</strong>
              </div>
              <div class="pm__map-sub tm-xs">
                <span v-if="p.version">[{{ p.version }}]</span>
                <span v-if="p.mapper"> · {{ p.mapper }}</span>
                <a
                  class="tm-num pm__bm-link"
                  :href="OSU_BEATMAP_URL(p.beatmapId) || undefined"
                  target="_blank"
                  rel="noopener noreferrer"
                >
                  #{{ p.beatmapId }}
                  <TmIcon name="external" :size="12" />
                </a>
              </div>
            </td>
            <td>
              <SlotTicket
                size="sm"
                :category="modCategory(p.modSpec)"
                :label="modTicketLabel(p.modSpec)"
              />
            </td>
            <td class="align-right tm-num tm-xs">
              {{ formatDecimal(p.starRating, 2) }} · {{ p.bpm != null ? formatDecimal(p.bpm, 0) : '—' }} · {{ formatDuration(p.totalLength) }}
            </td>
            <td>
              <StatusStamp v-if="p.mapStatus" kind="neutral" :label="p.mapStatus" size="sm" />
              <span v-else class="tm-muted">—</span>
            </td>
            <td>
              <div class="pm__balloon-wrap">
                <span
                  class="pm__swatch"
                  :style="{ '--balloon': p.balloonColor || 'var(--accent)' }"
                  aria-hidden="true"
                />
                <span class="tm-num tm-xs tm-muted">{{ p.balloonColor || '—' }}</span>
              </div>
            </td>
            <td class="align-right tm-num">
              <span class="pm__board-stat">
                <span>{{ p.solvedCount }}/{{ p.attemptedTeams }}</span>
                <span
                  v-if="p.firstBloodMinute != null"
                  class="pm__fb"
                  :title="`${p.firstBloodTeamName || ''} · ${p.firstBloodMinute}'`"
                >
                  <TmIcon name="flag" :size="12" />
                  {{ p.firstBloodMinute }}'
                </span>
              </span>
            </td>
            <td v-if="canManagePool" class="align-right">
              <div class="pm__actions">
                <TmButton variant="ghost" size="sm" icon-left="pencil" @click="emit('edit', p)">
                  {{ tr('common.edit') }}
                </TmButton>
                <TmButton
                  v-if="canDelete(p)"
                  variant="danger"
                  size="sm"
                  :loading="deletingId === p.id"
                  :disabled="deletingId != null && deletingId !== p.id"
                  @click="removeProblem(p)"
                >
                  {{ tr('common.delete') }}
                </TmButton>
              </div>
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <!-- Mobile stacked cards -->
    <div v-else class="pm__cards">
      <article
        v-for="p in problems"
        :key="p.id"
        class="panel pm__card"
        :style="{ '--balloon': p.balloonColor || 'var(--accent)' }"
      >
        <div class="pm__card-head">
          <div class="cluster">
            <strong class="pm__code">{{ p.code }}</strong>
            <span class="tm-num tm-xs tm-muted">#{{ p.sortOrder }}</span>
            <SlotTicket
              size="sm"
              :category="modCategory(p.modSpec)"
              :label="modTicketLabel(p.modSpec)"
            />
            <StatusStamp v-if="p.mapStatus" kind="neutral" :label="p.mapStatus" size="sm" />
          </div>
          <span class="tm-num tm-xs">{{ p.solvedCount }}/{{ p.attemptedTeams }}</span>
        </div>

        <div class="pm__map-title break-anywhere">
          <strong>{{ p.artist ? `${p.artist} – ${p.title}` : p.title || `#${p.beatmapId}` }}</strong>
        </div>
        <div class="pm__map-sub tm-xs">
          <span v-if="p.version">[{{ p.version }}]</span>
          <span v-if="p.mapper"> · {{ p.mapper }}</span>
          <a
            class="tm-num pm__bm-link"
            :href="OSU_BEATMAP_URL(p.beatmapId) || undefined"
            target="_blank"
            rel="noopener noreferrer"
          >
            #{{ p.beatmapId }}
            <TmIcon name="external" :size="12" />
          </a>
        </div>

        <div class="pm__card-meta tm-xs tm-num tm-muted">
          <span>SR {{ formatDecimal(p.starRating, 2) }} · BPM {{ p.bpm != null ? formatDecimal(p.bpm, 0) : '—' }} · {{ formatDuration(p.totalLength) }}</span>
          <span class="pm__balloon-wrap">
            <span class="pm__swatch" :style="{ '--balloon': p.balloonColor || 'var(--accent)' }" aria-hidden="true" />
            <span>{{ p.balloonColor || '—' }}</span>
          </span>
        </div>

        <div v-if="canManagePool" class="pm__card-actions">
          <TmButton variant="ghost" size="sm" icon-left="pencil" @click="emit('edit', p)">
            {{ tr('common.edit') }}
          </TmButton>
          <TmButton
            v-if="canDelete(p)"
            variant="danger"
            size="sm"
            :loading="deletingId === p.id"
            :disabled="deletingId != null && deletingId !== p.id"
            @click="removeProblem(p)"
          >
            {{ tr('common.delete') }}
          </TmButton>
        </div>
      </article>
    </div>
  </section>
</template>

<style scoped>
.pm {
  display: flex;
  flex-direction: column;
}

.pm__count {
  padding: 0 8px;
  height: 24px;
  display: inline-flex;
  align-items: center;
  border: 1px solid var(--border);
  border-radius: var(--radius-stamp);
  background: var(--surface-2);
}

.pm__code-cell {
  box-shadow: inset 3px 0 0 var(--balloon);
  white-space: nowrap;
}

.pm__code {
  font-size: 1rem;
  font-weight: 800;
  color: var(--text);
  margin-right: 6px;
}

.pm__map-cell {
  max-width: 320px;
}

.pm__map-title {
  font-weight: 500;
  color: var(--text);
}

.pm__map-sub {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px 8px;
  color: var(--text-secondary);
  margin-top: 2px;
}

.pm__bm-link {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  color: var(--accent-text);
}

.pm__balloon-wrap {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.pm__swatch {
  width: 16px;
  height: 16px;
  border-radius: var(--radius-stamp);
  border: 1px solid var(--border-strong);
  background: var(--balloon);
  flex: none;
}

.pm__board-stat {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.pm__fb {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  color: var(--signal-text);
  font-weight: 700;
}

.pm__actions {
  display: inline-flex;
  align-items: center;
  justify-content: flex-end;
  gap: 6px;
}

.pm__cards {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.pm__card {
  padding: 12px 14px;
  box-shadow: inset 3px 0 0 var(--balloon);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.pm__card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.pm__card-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.pm__card-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  padding-top: 4px;
  border-top: 1px solid var(--border);
}
</style>
