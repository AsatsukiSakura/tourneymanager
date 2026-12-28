<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import type { TiebreakItemInput } from '@/api/inputs'
import TmButton from '../TmButton.vue'

type Standing = TiebreakItemInput & { tieGroup: number | null; displayName: string; zone: string }
const props = defineProps<{ rows: Standing[]; disabled: boolean }>()
const emit = defineEmits<{ save: [items: TiebreakItemInput[]] }>()
const { t } = useI18n()
const order = ref<Record<number, number | null>>({})
const groups = computed(() => {
  const map = new Map<number, Standing[]>()
  for (const row of props.rows) {
    if (row.tieGroup == null) continue
    const group = map.get(row.tieGroup) ?? []
    group.push(row)
    map.set(row.tieGroup, group)
  }
  return [...map.values()]
})
function groupKey(group: Standing[]) {
  return [group[0].tieGroup, ...group.map(row => row.entrantId).sort((a, b) => a - b)].join(':')
}
watch(groups, (list, previous) => {
  // Saving a tie reloads the whole board. Keep other drafts only for unchanged cohorts.
  const existing = new Set(previous?.map(groupKey))
  const next: Record<number, number | null> = {}
  for (const group of list) {
    const keep = existing.has(groupKey(group))
    group.forEach(({ entrantId }, i) => { next[entrantId] = keep ? order.value[entrantId] : i + 1 })
  }
  order.value = next
}, { immediate: true })
function valid(group: Standing[]) {
  const values = group.map(row => order.value[row.entrantId])
  return values.every(v => v != null && Number.isInteger(v) && v >= 1 && v <= group.length)
    && new Set(values).size === values.length
}
</script>

<template>
  <section v-for="group in groups" :key="groupKey(group)" class="panel panel--pad">
    <h3 class="tm-h3">{{ t('audit.tie') }}</h3>
    <p v-if="group.some(r => r.zone !== group[0].zone)">{{ t('audit.boundary') }}</p>
    <div class="cluster">
      <label v-for="row in group" :key="row.entrantId">
        {{ row.displayName }}
        <el-input-number v-model="order[row.entrantId]" :min="1" :max="group.length" :precision="0" :disabled="disabled" />
      </label>
      <TmButton variant="primary" :disabled="disabled || !valid(group)"
        @click="emit('save', group.map(r => ({ entrantId: r.entrantId, tiebreakOrder: order[r.entrantId] })))">
        {{ t('common.save') }}
      </TmButton>
    </div>
    <p v-if="!valid(group)" role="alert">{{ t('audit.duplicate') }}</p>
  </section>
</template>
