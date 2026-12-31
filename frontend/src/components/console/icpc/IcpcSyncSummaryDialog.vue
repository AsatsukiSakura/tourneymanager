<script setup lang="ts">
import type { IcpcBatchImportSummary } from '@/api/types'
import { useI18n } from 'vue-i18n'
import { useIsMobile } from '@/composables/useMediaQuery'
import { OSU_MATCH_URL } from '@/utils/labels'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import EmptyState from '@/components/EmptyState.vue'

defineProps<{
  modelValue: boolean
  summary: IcpcBatchImportSummary | null
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
}>()

const { t: tr } = useI18n()
const isMobile = useIsMobile()
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="tr('console.icpc.syncSummaryTitle')"
    :width="isMobile ? '92vw' : '760px'"
    append-to-body
    @update:model-value="emit('update:modelValue', $event)"
  >
    <template v-if="summary">
      <div class="ss__figs">
        <div class="ss__fig">
          <span class="tm-eyebrow">{{ tr('console.icpc.syncAttempted') }}</span>
          <strong class="tm-num">{{ summary.roomsAttempted }}</strong>
        </div>
        <div class="ss__fig">
          <span class="tm-eyebrow">{{ tr('console.icpc.syncSucceeded') }}</span>
          <strong class="tm-num ss__ok">{{ summary.roomsSucceeded }}</strong>
        </div>
        <div class="ss__fig">
          <span class="tm-eyebrow">{{ tr('console.icpc.syncFailed') }}</span>
          <strong class="tm-num" :class="{ 'ss__err': summary.roomsFailed > 0 }">
            {{ summary.roomsFailed }}
          </strong>
        </div>
      </div>

      <div v-if="summary.results.length" class="data-table-wrap ss__table-wrap">
        <table class="tm-table">
          <thead>
            <tr>
              <th>{{ tr('console.icpc.colTeam') }}</th>
              <th>{{ tr('console.icpc.colMpRoom') }}</th>
              <th class="align-right">{{ tr('console.icpc.syncColGames') }}</th>
              <th class="align-right">{{ tr('console.icpc.syncColPool') }}</th>
              <th class="align-right">{{ tr('console.icpc.syncColValid') }}</th>
              <th class="align-right">{{ tr('console.icpc.syncColViol') }}</th>
              <th class="align-right">{{ tr('console.icpc.syncColOow') }}</th>
              <th class="align-right">{{ tr('console.icpc.syncColSkipped') }}</th>
              <th>{{ tr('console.icpc.syncColTime') }}</th>
              <th>{{ tr('console.icpc.syncColError') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="r in summary.results"
              :key="r.entrantId"
              :class="{ 'is-error': Boolean(r.error) }"
            >
              <td><strong class="break-anywhere">{{ r.teamName }}</strong></td>
              <td class="tm-num tm-xs">
                <a
                  v-if="r.mpMatchId"
                  class="ss__mp-link"
                  :href="OSU_MATCH_URL(r.mpMatchId) || undefined"
                  target="_blank"
                  rel="noopener noreferrer"
                >
                  #{{ r.mpMatchId }}
                  <TmIcon name="external" :size="12" />
                </a>
                <span v-else class="tm-muted">—</span>
              </td>
              <td class="align-right tm-num">{{ r.gamesFetched }}</td>
              <td class="align-right tm-num">{{ r.poolGamesMatched }}</td>
              <td class="align-right tm-num ss__ok">{{ r.importedValid }}</td>
              <td class="align-right tm-num" :class="{ 'ss__err': r.importedViolations > 0 }">
                {{ r.importedViolations }}
              </td>
              <td class="align-right tm-num tm-muted">{{ r.importedOutOfWindow }}</td>
              <td
                class="align-right tm-num tm-xs tm-muted"
                :title="tr('console.icpc.syncSkippedHint')"
              >
                {{ r.skippedExisting }}/{{ r.skippedNonPool }}/{{ r.skippedUnknownPlayer }}
              </td>
              <td class="tm-num" :class="{ 'ss__err': r.skippedUnverifiedTime > 0 }">{{ r.skippedUnverifiedTime }}</td>
              <td class="tm-xs">
                <span v-if="r.error" class="ss__err break-anywhere">{{ r.error }}</span>
                <span v-else class="tm-muted">—</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <EmptyState v-else compact icon="list" :title="tr('console.icpc.syncNoResults')" />
    </template>

    <template #footer>
      <TmButton variant="secondary" size="sm" @click="emit('update:modelValue', false)">
        {{ tr('common.close') }}
      </TmButton>
    </template>
  </el-dialog>
</template>

<style scoped>
.ss__figs {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
  margin-bottom: 14px;
}

.ss__fig {
  padding: 10px 12px;
  border: 1px solid var(--border);
  border-radius: var(--radius-control);
  background: var(--surface-2);
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.ss__fig strong {
  font-size: 1.125rem;
}

.ss__table-wrap {
  border: 1px solid var(--border);
  border-radius: var(--radius-control);
}

.ss__ok {
  color: var(--success-text);
}

.ss__err {
  color: var(--danger-text);
}

.ss__mp-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--accent-text);
}

tr.is-error td:first-child {
  box-shadow: inset 3px 0 0 var(--danger);
}
</style>
