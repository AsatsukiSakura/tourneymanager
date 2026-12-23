<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import AppHeader from '@/layouts/AppHeader.vue'
import AppFooter from '@/layouts/AppFooter.vue'

const route = useRoute()
const bare = computed(() => route.meta.layout === 'bare')
const announcement = ref('')

watch(
  () => route.fullPath,
  () => {
    const title = typeof route.meta.title === 'string' ? route.meta.title : ''
    announcement.value = title ? `已打开：${title}` : ''
  },
)
</script>

<template>
  <el-config-provider :locale="zhCn">
    <RouterView v-if="bare" />
    <div v-else class="app-shell">
      <a class="skip-link" href="#main">跳到主要内容</a>
      <AppHeader />
      <main id="main" class="app-main" tabindex="-1">
        <RouterView />
      </main>
      <AppFooter />
      <p class="sr-only" aria-live="polite">{{ announcement }}</p>
    </div>
  </el-config-provider>
</template>

<style scoped>
.app-shell {
  min-height: 100dvh;
  display: flex;
  flex-direction: column;
}

.app-main {
  flex: 1 0 auto;
  min-width: 0;
  outline: none;
}
</style>
