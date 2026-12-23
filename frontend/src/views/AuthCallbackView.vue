<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { safeRedirect } from '@/utils/format'
import { consumeRedirect, rememberRedirect } from '@/utils/redirect'
import TmButton from '@/components/TmButton.vue'
import ErrorState from '@/components/ErrorState.vue'
import BrandMark from '@/components/BrandMark.vue'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

const state = ref('working') // working | error
const error = ref(null)
let stashed = null

const ERROR_TEXT = {
  OAUTH_DENIED: 'osu! 授权被取消或失败。',
  INVALID_OAUTH_STATE: '登录请求已过期或与当前浏览器不匹配，请重新登录。',
  OSU_API_NOT_CONFIGURED: 'osu! 登录尚未配置。',
}

const loginRoute = computed(() => ({ name: 'login', query: stashed && stashed !== '/me' ? { redirect: stashed } : {} }))

async function run() {
  state.value = 'working'
  error.value = null
  if (stashed === null) stashed = safeRedirect(consumeRedirect() || '', '/me')

  if (route.query.status === 'error') {
    const code = typeof route.query.code === 'string' ? route.query.code.slice(0, 64) : ''
    const msg = typeof route.query.message === 'string' ? route.query.message.slice(0, 200) : ''
    error.value = { code, message: ERROR_TEXT[code] || msg || 'osu! 登录失败，请稍后重试。' }
    state.value = 'error'
    rememberRedirect(stashed)
    return
  }

  await auth.refresh()
  if (auth.isAuthenticated) {
    router.replace(stashed)
  } else {
    error.value = { code: 'NOT_AUTHENTICATED', message: '没有检测到有效的登录状态，可能是 Cookie 被浏览器拦截。' }
    state.value = 'error'
    rememberRedirect(stashed)
  }
}

onMounted(run)
</script>

<template>
  <section class="cb container page-section">
    <div class="cb__card panel panel--pad">
      <BrandMark :size="36" :wordmark="false" />
      <template v-if="state === 'working'">
        <p class="tm-eyebrow">AUTH / CALLBACK</p>
        <h1 class="tm-h2">正在完成登录…</h1>
        <div class="cb__bar" role="progressbar" aria-label="正在完成登录" />
      </template>
      <template v-else>
        <p class="tm-eyebrow">AUTH / ERROR</p>
        <ErrorState title="登录未完成" :error="error" :retryable="false">
          <TmButton variant="primary" size="sm" :to="loginRoute">重新登录</TmButton>
          <TmButton variant="ghost" size="sm" :to="{ name: 'home' }">返回大厅</TmButton>
        </ErrorState>
      </template>
    </div>
  </section>
</template>

<style scoped>
.cb {
  display: flex;
  justify-content: center;
  padding-block: 80px;
}

.cb__card {
  display: flex;
  flex-direction: column;
  gap: 14px;
  width: 100%;
  max-width: 520px;
}

.cb__bar {
  height: 4px;
  border-radius: 2px;
  background: linear-gradient(90deg, var(--accent) 0 30%, var(--surface-3) 30% 100%);
  background-size: 200% 100%;
  animation: tm-shimmer 1.2s linear infinite;
}
</style>
