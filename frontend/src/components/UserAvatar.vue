<script setup lang="ts">
import type { PropType } from 'vue'
import { computed, ref, watch } from 'vue'
import { monogram } from '@/utils/format'

const props = defineProps({
  url: { type: String as PropType<string | null>, default: '' },
  name: { type: String, default: '' },
  size: { type: Number, default: 32 },
})

const failed = ref(false)
watch(
  () => props.url,
  () => {
    failed.value = false
  },
)
const showImg = computed(() => !!props.url && !failed.value && /^https:\/\//.test(props.url))
</script>

<template>
  <span class="avatar" :style="{ width: `${size}px`, height: `${size}px`, fontSize: `${Math.max(12, size * 0.38)}px` }">
    <img v-if="showImg" :src="url ?? undefined" :alt="''" loading="lazy" referrerpolicy="no-referrer" @error="failed = true" />
    <span v-else aria-hidden="true">{{ monogram(name) }}</span>
  </span>
</template>

<style scoped>
.avatar {
  display: inline-grid;
  place-items: center;
  flex: none;
  overflow: hidden;
  border-radius: var(--radius-control);
  background: var(--surface-inverse);
  color: var(--text-inverse);
  font-family: var(--font-mono);
  font-weight: 700;
  letter-spacing: 0;
  line-height: 1;
}

.avatar img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
</style>
