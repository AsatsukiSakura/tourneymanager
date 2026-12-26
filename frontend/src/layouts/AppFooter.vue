<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import BrandMark from '@/components/BrandMark.vue'

const { t } = useI18n()
</script>

<template>
  <footer class="ftr">
    <div class="ftr__inner container container--wide">
      <div class="ftr__brand">
        <BrandMark :size="24" :wordmark="false" />
        <span class="ftr__name">Tourney Manager</span>
        <span class="ftr__tag tm-eyebrow">{{ t('footer.tagline') }}</span>
      </div>
      <p class="ftr__note tm-num">{{ t('footer.timezoneNote') }}</p>
    </div>
  </footer>
</template>

<style scoped>
.ftr {
  margin-top: 48px;
  border-top: 1px solid var(--border);
  background: var(--surface-2);
}

.ftr__inner {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px 24px;
  padding-block: 20px;
}

.ftr__brand {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.ftr__name {
  font-weight: 700;
  font-size: 0.875rem;
}

.ftr__note {
  font-size: 0.75rem;
  color: var(--text-muted);
}
</style>
