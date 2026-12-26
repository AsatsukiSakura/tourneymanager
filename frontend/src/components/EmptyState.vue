<script setup lang="ts">
import TmIcon from './TmIcon.vue'

defineProps({
  icon: { type: String, default: 'list' },
  title: { type: String, required: true },
  description: { type: String, default: '' },
  compact: { type: Boolean, default: false },
})
</script>

<template>
  <div class="empty" :class="{ 'empty--compact': compact }" role="status">
    <div class="empty__glyph" aria-hidden="true">
      <TmIcon :name="icon" :size="compact ? 20 : 26" :stroke="1.5" />
    </div>
    <p class="empty__title">{{ title }}</p>
    <p v-if="description" class="empty__desc">{{ description }}</p>
    <div v-if="$slots.default" class="empty__actions"><slot /></div>
  </div>
</template>

<style scoped>
.empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  gap: 8px;
  padding: 48px 20px;
  border: 1px dashed var(--border-strong);
  border-radius: var(--radius-panel);
  background: var(--surface-2);
}

.empty--compact {
  padding: 24px 16px;
}

.empty__glyph {
  display: grid;
  place-items: center;
  width: 52px;
  height: 52px;
  margin-bottom: 4px;
  border-radius: 50%;
  border: 1px solid var(--border-strong);
  color: var(--text-muted);
  background: var(--surface);
}

.empty--compact .empty__glyph {
  width: 40px;
  height: 40px;
}

.empty__title {
  font-weight: 600;
  color: var(--text);
}

.empty__desc {
  max-width: 46ch;
  color: var(--text-muted);
  font-size: 0.875rem;
}

.empty__actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 8px;
  margin-top: 8px;
}
</style>
