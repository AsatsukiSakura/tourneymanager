<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import StatusStamp from '@/components/StatusStamp.vue'

export type IcpcPublicView = 'matrix' | 'problems' | 'feed'

const props = defineProps<{
  view: IcpcPublicView
  query: string
  canViewProblems: boolean
  problemRange: string
  myEntrantId: number | null
  highlightMine: boolean
  isLive: boolean
  updatedAt: string
  refreshFailed: boolean
  loading: boolean
  canConsole: boolean
  tournamentId: string
}>()

const emit = defineEmits<{
  'update:view': [value: IcpcPublicView]
  'update:query': [value: string]
  'update:highlightMine': [value: boolean]
  'jump-mine': []
  refresh: []
}>()

const { t: tr } = useI18n()

const localQuery = ref(props.query)
let debounceTimer: ReturnType<typeof setTimeout> | null = null

watch(
  () => props.query,
  (val) => {
    if (val !== localQuery.value) localQuery.value = val
  },
)

function onQueryInput(val: string) {
  localQuery.value = val
  if (debounceTimer) clearTimeout(debounceTimer)
  debounceTimer = setTimeout(() => {
    emit('update:query', val)
  }, 200)
}

onBeforeUnmount(() => {
  if (debounceTimer) clearTimeout(debounceTimer)
})

function onToggleHighlight(v: string | number | boolean) {
  emit('update:highlightMine', Boolean(v))
}

function selectView(next: IcpcPublicView) {
  if (!props.canViewProblems && next !== 'matrix') return
  emit('update:view', next)
}
</script>

<template>
  <div class="icpc-tb">
    <!-- Left: View switcher tabs -->
    <div class="icpc-tb__tabs" role="tablist" :aria-label="tr('icpc.viewSwitchAria')">
      <button
        type="button"
        role="tab"
        class="icpc-tb__tab"
        :class="{ 'is-active ticket': view === 'matrix' }"
        :aria-selected="view === 'matrix'"
        @click="selectView('matrix')"
      >
        <TmIcon name="grid" :size="16" />
        <span class="icpc-tb__tab-full">{{ tr('icpc.viewMatrix') }}</span>
        <span class="icpc-tb__tab-short">{{ tr('icpc.viewMatrixShort') }}</span>
      </button>

      <button
        type="button"
        role="tab"
        class="icpc-tb__tab"
        :class="{ 'is-active ticket': view === 'problems', 'is-locked': !canViewProblems }"
        :aria-selected="view === 'problems'"
        :disabled="!canViewProblems"
        @click="selectView('problems')"
      >
        <TmIcon :name="canViewProblems ? 'music' : 'lock'" :size="16" />
        <span class="icpc-tb__tab-full">
          {{ problemRange ? tr('icpc.viewProblemsRange', { range: problemRange }) : tr('icpc.viewProblems') }}
        </span>
        <span class="icpc-tb__tab-short">{{ tr('icpc.viewProblemsShort') }}</span>
      </button>

      <button
        type="button"
        role="tab"
        class="icpc-tb__tab"
        :class="{ 'is-active ticket': view === 'feed', 'is-locked': !canViewProblems }"
        :aria-selected="view === 'feed'"
        :disabled="!canViewProblems"
        @click="selectView('feed')"
      >
        <TmIcon :name="canViewProblems ? 'list' : 'lock'" :size="16" />
        <span class="icpc-tb__tab-full">{{ tr('icpc.viewFeed') }}</span>
        <span class="icpc-tb__tab-short">{{ tr('icpc.viewFeedShort') }}</span>
      </button>
    </div>

    <!-- Right: Search, My Team, Freshness, Refresh, Console CTA -->
    <div class="icpc-tb__right">
      <el-input
        v-if="view !== 'problems'"
        :model-value="localQuery"
        clearable
        class="icpc-tb__search"
        :placeholder="tr('icpc.searchPh')"
        @update:model-value="onQueryInput"
      >
        <template #prefix>
          <TmIcon name="search" :size="16" />
        </template>
      </el-input>

      <div v-if="myEntrantId !== null && view === 'matrix'" class="icpc-tb__mine">
        <label class="icpc-tb__switch">
          <el-switch
            :model-value="highlightMine"
            size="small"
            @update:model-value="onToggleHighlight"
          />
          <span class="tm-xs tm-secondary">{{ tr('icpc.highlightMine') }}</span>
        </label>
        <TmButton variant="ghost" size="sm" icon-left="target" @click="emit('jump-mine')">
          {{ tr('icpc.jumpToMine') }}
        </TmButton>
      </div>

      <div class="icpc-tb__meta-row">
        <div class="icpc-tb__fresh">
          <span v-if="isLive" class="icpc-tb__live-dot" aria-hidden="true" />
          <span v-if="updatedAt" class="tm-xs tm-num tm-muted">
            {{ tr('icpc.updatedAt', { time: updatedAt }) }}
          </span>
          <span v-if="isLive" class="tm-xs tm-num tm-muted">· {{ tr('icpc.autoRefresh') }}</span>
          <StatusStamp v-if="refreshFailed" kind="warning" size="sm" :label="tr('icpc.refreshFailed')" />
        </div>

        <div class="icpc-tb__actions">
          <TmButton variant="ghost" size="sm" icon-left="refresh" :loading="loading" @click="emit('refresh')">
            {{ tr('common.refresh') }}
          </TmButton>
          <TmButton
            v-if="canConsole"
            variant="signal"
            size="sm"
            icon-left="console"
            :to="{ name: 'console-icpc', params: { id: tournamentId } }"
          >
            {{ tr('console.layout.navIcpc') }}
          </TmButton>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.icpc-tb {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  align-items: center;
  justify-content: space-between;
}

.icpc-tb__tabs {
  display: inline-flex;
  gap: 8px;
  align-items: center;
}

.icpc-tb__tab {
  flex: none;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  height: var(--h-control-md);
  padding: 0 14px;
  border: 1px solid var(--border-strong);
  border-radius: var(--radius-control);
  background: var(--surface);
  color: var(--text-secondary);
  font-size: 0.875rem;
  font-weight: 600;
  white-space: nowrap;
  transition: border-color var(--dur-1) var(--ease-out), background-color var(--dur-1) var(--ease-out),
    color var(--dur-1) var(--ease-out);
}

.icpc-tb__tab:hover:not(:disabled) {
  border-color: var(--accent-border);
  color: var(--text);
}

.icpc-tb__tab.is-active {
  border-radius: 0;
  background: var(--surface-2);
  border-color: var(--border-strong);
  box-shadow: inset 0 -3px 0 var(--signal-strong);
  color: var(--text);
  font-weight: 700;
}

.icpc-tb__tab.is-locked {
  opacity: 0.55;
}

.icpc-tb__tab-short {
  display: none;
}

.icpc-tb__right {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
}

.icpc-tb__search {
  width: 240px;
}

.icpc-tb__mine {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.icpc-tb__switch {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  cursor: pointer;
}

.icpc-tb__meta-row {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
}

.icpc-tb__fresh {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.icpc-tb__live-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--live);
  flex: none;
  animation: tm-pulse 1.6s ease-in-out infinite;
}

.icpc-tb__actions {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

@media (max-width: 767px) {
  .icpc-tb {
    flex-direction: column;
    align-items: stretch;
  }

  .icpc-tb__tabs {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    width: 100%;
    gap: 6px;
  }

  .icpc-tb__tab {
    padding: 0 8px;
  }

  .icpc-tb__tab-full {
    display: none;
  }

  .icpc-tb__tab-short {
    display: inline;
  }

  .icpc-tb__right {
    flex-direction: column;
    align-items: stretch;
  }

  .icpc-tb__search {
    width: 100%;
  }

  .icpc-tb__mine {
    justify-content: space-between;
  }

  .icpc-tb__meta-row {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    width: 100%;
  }

  .icpc-tb__actions {
    flex: none;
  }
}

@media (pointer: coarse) {
  .icpc-tb__tab {
    min-height: 44px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .icpc-tb__live-dot {
    animation: none;
  }
}
</style>
