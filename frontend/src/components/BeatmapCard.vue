<script setup lang="ts">
import type { PropType } from 'vue'
import type { SlotView } from '@/api/types'
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import SlotTicket from './SlotTicket.vue'
import TmIcon from './TmIcon.vue'
import { formatDecimal, formatDuration } from '@/utils/format'
import { OSU_BEATMAP_URL } from '@/utils/labels'

/** Beatmap card for a SlotView. density: regular | compact */
const props = defineProps({
  beatmap: { type: Object as PropType<SlotView>, required: true },
  density: { type: String, default: 'regular' },
  highlighted: { type: Boolean, default: false },
})

const { t } = useI18n()
const cat = computed(() => (props.beatmap.category || 'NM').toLowerCase())
const title = computed(() => props.beatmap.title || t('common.untitledBeatmap'))
const artist = computed(() => props.beatmap.artist || '—')
const link = computed(() => OSU_BEATMAP_URL(props.beatmap.beatmapId))
const stats = computed(() => [
  { k: 'SR', v: props.beatmap.starRating != null ? `${formatDecimal(props.beatmap.starRating, 2)}★` : '—' },
  { k: 'BPM', v: props.beatmap.bpm != null ? formatDecimal(props.beatmap.bpm, props.beatmap.bpm % 1 ? 1 : 0) : '—' },
  { k: 'LEN', v: formatDuration(props.beatmap.totalLength) },
  { k: 'ID', v: props.beatmap.beatmapId ?? '—' },
])
</script>

<template>
  <article class="bm" :class="[`bm--${cat}`, `bm--${density}`, { 'is-highlighted': highlighted }]">
    <div class="bm__rail" aria-hidden="true" />
    <div class="bm__ticket">
      <SlotTicket :category="beatmap.category" :label="beatmap.label" :order-index="beatmap.orderIndex" :size="density === 'compact' ? 'md' : 'lg'" />
    </div>
    <div class="bm__main">
      <p class="bm__title" :title="`${artist} — ${title}`">
        <span class="bm__artist">{{ artist }}</span>
        <span class="bm__sep" aria-hidden="true"> — </span>
        <span>{{ title }}</span>
      </p>
      <p class="bm__meta">
        <span v-if="beatmap.version" class="bm__version">[{{ beatmap.version }}]</span>
        <span v-if="beatmap.mapper" class="bm__mapper">mapped by {{ beatmap.mapper }}</span>
      </p>
      <dl v-if="density !== 'compact'" class="bm__stats">
        <div v-for="s in stats" :key="s.k" class="bm__stat">
          <dt>{{ s.k }}</dt>
          <dd class="tm-num">{{ s.v }}</dd>
        </div>
      </dl>
      <p v-if="beatmap.customNote && density !== 'compact'" class="bm__note">{{ beatmap.customNote }}</p>
    </div>
    <a
      v-if="link"
      class="bm__link"
      :href="link"
      target="_blank"
      rel="noopener noreferrer"
      :aria-label="t('common.openBeatmapInOsu', { title })"
      :title="t('common.openInOsu')"
    >
      <TmIcon name="external" :size="16" />
    </a>
  </article>
</template>

<style scoped>
.bm {
  --soft: var(--slot-nm-soft);
  --line: var(--slot-nm-soft-line);
  --solid: var(--slot-nm);
  position: relative;
  display: grid;
  grid-template-columns: auto 1fr auto;
  gap: 14px;
  align-items: start;
  padding: 14px 14px 14px 18px;
  border: 1px solid var(--line);
  border-radius: var(--radius-panel);
  background: var(--surface);
  overflow: hidden;
  min-width: 0;
  transition: transform var(--dur-2) var(--ease-out), box-shadow var(--dur-2) var(--ease-out);
}

.bm--compact {
  padding: 10px 12px 10px 16px;
  gap: 12px;
  align-items: center;
}

.bm:hover {
  box-shadow: var(--shadow-sm);
}

.bm.is-highlighted {
  box-shadow: var(--shadow-pop);
}

.bm--nm { --soft: var(--slot-nm-soft); --line: var(--slot-nm-soft-line); --solid: var(--slot-nm); }
.bm--hd { --soft: var(--slot-hd-soft); --line: var(--slot-hd-soft-line); --solid: var(--slot-hd); }
.bm--hr { --soft: var(--slot-hr-soft); --line: var(--slot-hr-soft-line); --solid: var(--slot-hr); }
.bm--dt { --soft: var(--slot-dt-soft); --line: var(--slot-dt-soft-line); --solid: var(--slot-dt); }
.bm--fm { --soft: var(--slot-fm-soft); --line: var(--slot-fm-soft-line); --solid: var(--slot-fm); }
.bm--tb { --soft: var(--slot-tb-soft); --line: var(--slot-tb-soft-line); --solid: var(--slot-tb-ring); }

.bm__rail {
  position: absolute;
  inset: 0 auto 0 0;
  width: 4px;
  background: var(--solid);
}

.bm__ticket {
  padding-top: 2px;
}

.bm--compact .bm__ticket {
  padding-top: 0;
}

.bm__main {
  min-width: 0;
}

.bm__title {
  font-weight: 600;
  line-height: 1.35;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.bm__artist {
  color: var(--text-secondary);
  font-weight: 500;
}

.bm__meta {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 10px;
  margin-top: 2px;
  font-size: 0.8125rem;
  color: var(--text-muted);
  min-width: 0;
}

.bm__version {
  color: var(--text);
  font-weight: 500;
  overflow-wrap: anywhere;
}

.bm__stats {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin: 10px 0 0;
}

.bm__stat {
  display: inline-flex;
  align-items: baseline;
  gap: 5px;
  padding: 3px 7px;
  border-radius: var(--radius-stamp);
  background: var(--soft);
  font-size: 0.75rem;
}

.bm__stat dt {
  font-family: var(--font-mono);
  font-weight: 600;
  letter-spacing: 0.06em;
  color: var(--text-muted);
}

.bm__stat dd {
  margin: 0;
  font-weight: 600;
  color: var(--text);
}

.bm__note {
  margin-top: 8px;
  font-size: 0.8125rem;
  color: var(--text-secondary);
  border-left: 2px solid var(--line);
  padding-left: 8px;
}

.bm__link {
  display: grid;
  place-items: center;
  width: 32px;
  height: 32px;
  border-radius: var(--radius-control);
  color: var(--text-muted);
}

.bm__link:hover {
  color: var(--accent-text);
  background: var(--surface-2);
}
</style>
