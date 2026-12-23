<script setup>
import { computed } from 'vue'
import { SEEDING_METHOD_LABELS } from '@/utils/labels'

/** Plain-language definition of the configured seeding method. Never recomputes client-side. */
const props = defineProps({
  method: { type: String, default: 'Z_SCORE' },
  showAll: { type: Boolean, default: false },
})

const METHODS = {
  Z_SCORE: {
    formula: 'z = (score − mean) / σ   →   平均 z 降序',
    text: '每张图以全部参赛者（缺失记 0）计算均值与总体标准差，把分数换算为标准分。平均标准分越高越靠前，能抵消不同谱面分数量级差异。',
    tie: '同分时总分高者优先，其次名称、ID。',
  },
  AVG_RANK: {
    formula: 'rank(map) 并列排名 1,2,2,4…   →   平均排名升序',
    text: '每张图按分数降序排名，取所有图的平均名次。平均名次越小越靠前，单张图的极端高分影响有限。',
    tie: '同分时总分高者优先，其次名称、ID。',
  },
  TOTAL_SCORE: {
    formula: 'Σ max(score) on each map   →   总分降序',
    text: '取每张图在所有有效场次中的最高分求和，总分越高越靠前。简单直观，但高分值谱面权重更大。',
    tie: '同分按名称、ID 排序。',
  },
}

const list = computed(() => {
  const keys = props.showAll ? Object.keys(METHODS) : [props.method in METHODS ? props.method : 'Z_SCORE']
  return keys.map((k) => ({ key: k, name: SEEDING_METHOD_LABELS[k] || k, ...METHODS[k], current: k === props.method }))
})
</script>

<template>
  <div class="se">
    <div v-for="m in list" :key="m.key" class="se__item" :class="{ 'is-current': m.current }">
      <div class="se__head">
        <span class="tm-eyebrow">{{ m.current ? '当前方法' : '方法' }}</span>
        <strong class="se__name">{{ m.name }}</strong>
      </div>
      <code class="se__formula tm-num">{{ m.formula }}</code>
      <p class="se__text">{{ m.text }}</p>
      <p class="se__tie">{{ m.tie }}</p>
    </div>
    <p class="se__foot">
      计入资格赛图池中除 TB 外的全部槽位；每个槽位取所有非作废场次中的最高分，缺失记 0；完全没有成绩的参赛者不进入榜单。
    </p>
  </div>
</template>

<style scoped>
.se {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.se__item {
  padding: 14px 16px;
  border: 1px solid var(--border);
  border-radius: var(--radius-panel);
  background: var(--surface-2);
}

.se__item.is-current {
  border-color: var(--accent-border);
  background: var(--accent-subtle);
}

.se__head {
  display: flex;
  align-items: baseline;
  gap: 10px;
  flex-wrap: wrap;
}

.se__name {
  font-weight: 700;
}

.se__formula {
  display: block;
  margin: 8px 0;
  padding: 8px 10px;
  border-radius: var(--radius-control);
  background: var(--surface);
  border: 1px solid var(--border);
  font-size: 0.8125rem;
  overflow-x: auto;
  white-space: nowrap;
}

.se__text {
  font-size: 0.875rem;
  color: var(--text-secondary);
}

.se__tie {
  margin-top: 4px;
  font-size: 0.8125rem;
  color: var(--text-muted);
}

.se__foot {
  font-size: 0.8125rem;
  color: var(--text-muted);
}
</style>
