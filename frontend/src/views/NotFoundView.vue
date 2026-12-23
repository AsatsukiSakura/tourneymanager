<script setup>
import TmButton from '@/components/TmButton.vue'
</script>

<template>
  <section class="nf container page-section">
    <p class="tm-eyebrow">ERROR / 404</p>
    <p class="nf__code tm-num" aria-hidden="true">404</p>
    <h1 class="tm-h1">这一页不在赛程表上</h1>
    <p class="tm-lead">链接可能已失效，或者赛事仍处于草稿阶段、尚未公开。</p>
    <div class="cluster">
      <TmButton variant="primary" :to="{ name: 'home' }" icon-left="arrowLeft">返回赛事大厅</TmButton>
      <TmButton variant="ghost" :to="{ name: 'me' }">我的主页</TmButton>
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
