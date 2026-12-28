<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { useI18n } from 'vue-i18n'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import zhTw from 'element-plus/es/locale/lang/zh-tw'
import en from 'element-plus/es/locale/lang/en'
import ja from 'element-plus/es/locale/lang/ja'
import { isLocale } from '@/i18n'
import { useAuthStore } from '@/stores/auth'
import AppHeader from '@/layouts/AppHeader.vue'
import AppFooter from '@/layouts/AppFooter.vue'

const EP_LOCALES = {
  'zh-CN': zhCn,
  'zh-TW': zhTw,
  en,
  ja,
}

const route = useRoute()
const auth = useAuthStore()
const router = useRouter()
// Message boxes live outside RouterView and must not outlive their target.
watch([() => route.path, () => auth.identityVersion], () => ElMessageBox.close())
watch(() => auth.isAuthenticated, (authenticated) => {
  if (!authenticated && route.meta.requiresAuth) {
    void router.replace({ name: 'login', query: { redirect: route.fullPath } })
  }
})
// Scope private state to the viewer, and standalone editors to one route entity.
const viewKey = computed(() => {
  if (!route.params.id && !route.meta.requiresAuth) return undefined
  const entity = route.params.matchId || route.params.mappoolId || route.params.sessionId
  return [auth.identityVersion, route.params.id, entity && route.name, entity].join('/')
})
const { t, locale } = useI18n()
const bare = computed(() => route.meta.layout === 'bare')
const epLocale = computed(() => isLocale(locale.value) ? EP_LOCALES[locale.value] : zhCn)
const announcement = ref('')

watch(
  () => route.fullPath,
  () => {
    const titleKey = typeof route.meta.titleKey === 'string' ? route.meta.titleKey : ''
    const title = titleKey ? t(titleKey) : ''
    announcement.value = title ? t('a11y.pageOpened', { title }) : ''
  },
)
</script>

<template>
  <el-config-provider :locale="epLocale">
    <RouterView v-if="bare" />
    <div v-else class="app-shell">
      <a class="skip-link" href="#main">{{ t('a11y.skipToMain') }}</a>
      <AppHeader />
      <main id="main" class="app-main" tabindex="-1">
        <RouterView v-if="!route.meta.requiresAuth || auth.isAuthenticated" :key="viewKey" />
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
