<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { useThemeStore } from '@/stores/theme'
import TmIcon from './TmIcon.vue'

const { t } = useI18n()
const theme = useThemeStore()
const label = computed(() => (theme.isDark ? t('nav.switchToLight') : t('nav.switchToDark')))
</script>

<template>
  <button type="button" class="theme-toggle" :aria-label="label" :title="label" @click="theme.toggle()">
    <TmIcon :name="theme.isDark ? 'sun' : 'moon'" :size="18" />
  </button>
</template>

<style scoped>
.theme-toggle {
  display: inline-grid;
  place-items: center;
  width: 40px;
  height: 40px;
  border-radius: var(--radius-control);
  border: 1px solid var(--border);
  background: var(--surface);
  color: var(--text);
  transition: border-color var(--dur-1) var(--ease-out), background-color var(--dur-1) var(--ease-out);
}

.theme-toggle:hover {
  border-color: var(--border-control);
  background: var(--surface-2);
}

@media (pointer: coarse) {
  .theme-toggle {
    width: 44px;
    height: 44px;
  }
}
</style>
