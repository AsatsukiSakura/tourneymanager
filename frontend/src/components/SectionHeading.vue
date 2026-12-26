<script setup lang="ts">
/**
 * Editorial numbered section heading: mono eyebrow '01 / 总览 OVERVIEW' + hairline + tick ruler.
 */
defineProps({
  index: { type: String, default: '' },
  eyebrow: { type: String, default: '' },
  title: { type: String, required: true },
  description: { type: String, default: '' },
  level: { type: Number, default: 2 },
  id: { type: String, default: undefined },
})
</script>

<template>
  <header class="sh">
    <div class="sh__rule">
      <span v-if="index || eyebrow" class="tm-eyebrow sh__eyebrow">
        <span v-if="index" class="sh__index">{{ index }}</span>
        <span v-if="index && eyebrow" aria-hidden="true"> / </span>
        <span v-if="eyebrow">{{ eyebrow }}</span>
      </span>
      <span class="sh__line" aria-hidden="true" />
      <span class="tick-ruler sh__ticks" aria-hidden="true" />
    </div>
    <div class="sh__row">
      <div class="sh__text">
        <component :is="`h${level}`" :id="id" class="sh__title" :class="level <= 1 ? 'tm-h1' : level === 2 ? 'tm-h2' : 'tm-h3'">
          {{ title }}
        </component>
        <p v-if="description || $slots.description" class="sh__desc">
          <slot name="description">{{ description }}</slot>
        </p>
      </div>
      <div v-if="$slots.actions" class="sh__actions">
        <slot name="actions" />
      </div>
    </div>
  </header>
</template>

<style scoped>
.sh {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-bottom: 18px;
  min-width: 0;
}

.sh__rule {
  display: flex;
  align-items: center;
  gap: 12px;
}

.sh__eyebrow {
  white-space: nowrap;
}

.sh__index {
  color: var(--accent-text);
}

.sh__line {
  flex: 1;
  height: 1px;
  background: var(--border);
}

.sh__ticks {
  width: 48px;
  flex: none;
}

.sh__row {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: 12px 20px;
}

.sh__text {
  min-width: 0;
  flex: 1 1 280px;
}

.sh__desc {
  margin-top: 6px;
  color: var(--text-secondary);
  font-size: 0.875rem;
  max-width: 68ch;
}

.sh__actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}
</style>
