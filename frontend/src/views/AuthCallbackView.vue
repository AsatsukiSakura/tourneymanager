<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { safeRedirect } from '@/utils/format'
import { consumeRedirect, rememberRedirect } from '@/utils/redirect'
import TmButton from '@/components/TmButton.vue'
import ErrorState from '@/components/ErrorState.vue'
import BrandMark from '@/components/BrandMark.vue'

const { t } = useI18n()
const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

const state = ref('working') // working | error
const error = ref<{ code: string; message: string } | null>(null)
let stashed: string | null = null

const ERROR_TEXT = computed<Record<string, string>>(() => ({
  OAUTH_DENIED: t('auth.oauthDenied'),
  INVALID_OAUTH_STATE: t('auth.invalidOauthState'),
  OSU_API_NOT_CONFIGURED: t('auth.osuNotConfigured'),
}))

const loginRoute = computed(() => ({ name: 'login', query: stashed && stashed !== '/me' ? { redirect: stashed } : {} }))

async function run() {
  state.value = 'working'
  error.value = null
  if (stashed === null) stashed = safeRedirect(consumeRedirect() || '', '/me')

  if (route.query.status === 'error') {
    const code = typeof route.query.code === 'string' ? route.query.code.slice(0, 64) : ''
    const msg = typeof route.query.message === 'string' ? route.query.message.slice(0, 200) : ''
    error.value = { code, message: ERROR_TEXT.value[code] || msg || t('auth.callbackFailed') }
    state.value = 'error'
    rememberRedirect(stashed)
    return
  }

  await auth.refresh()
  if (auth.isAuthenticated) {
    router.replace(stashed)
  } else {
    error.value = { code: 'NOT_AUTHENTICATED', message: t('auth.notAuthenticated') }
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
        <h1 class="tm-h2">{{ t('auth.completing') }}</h1>
        <div class="cb__bar" role="progressbar" :aria-label="t('auth.completingAria')" />
      </template>
      <template v-else>
        <p class="tm-eyebrow">AUTH / ERROR</p>
        <ErrorState :title="t('auth.incompleteTitle')" :error="error" :retryable="false">
          <TmButton variant="primary" size="sm" :to="loginRoute">{{ t('auth.relogin') }}</TmButton>
          <TmButton variant="ghost" size="sm" :to="{ name: 'home' }">{{ t('auth.backToLobby') }}</TmButton>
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
