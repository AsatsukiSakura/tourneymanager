<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import TmButton from '@/components/TmButton.vue'

const { t } = useI18n()
</script>

<template>
  <section class="nf container page-section">
    <p class="tm-eyebrow">ERROR / 404</p>
    <p class="nf__code tm-num" aria-hidden="true">404</p>
    <h1 class="tm-h1">{{ t('notFound.title') }}</h1>
    <p class="tm-lead">{{ t('notFound.desc') }}</p>
    <div class="cluster">
      <TmButton variant="primary" :to="{ name: 'home' }" icon-left="arrowLeft">{{ t('notFound.backToLobby') }}</TmButton>
      <TmButton variant="ghost" :to="{ name: 'me' }">{{ t('notFound.myProfile') }}</TmButton>
    </div>
  </section>
</template>

<style scoped>
.nf {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding-block: 64px;
  min-height: 50vh;
}

.nf__code {
  font-size: clamp(5rem, 3rem + 10vw, 10rem);
  font-weight: 700;
  line-height: 0.9;
  letter-spacing: -0.04em;
  color: transparent;
  -webkit-text-stroke: 2px var(--text);
}
</style>
