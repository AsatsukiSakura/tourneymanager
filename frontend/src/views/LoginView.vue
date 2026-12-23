<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { auth as authApi, errorMessage } from '@/api'
import { safeRedirect } from '@/utils/format'
import { rememberRedirect } from '@/utils/redirect'
import { STAFF_ROLE_LABELS } from '@/utils/labels'
import BrandMark from '@/components/BrandMark.vue'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'
import StatusStamp from '@/components/StatusStamp.vue'
import LoadingSkeleton from '@/components/LoadingSkeleton.vue'
import UserAvatar from '@/components/UserAvatar.vue'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

const target = computed(() => safeRedirect(typeof route.query.redirect === 'string' ? route.query.redirect : '', '/me'))
const queryError = computed(() => {
  const m = route.query.message || route.query.error
  return typeof m === 'string' && m.length < 300 ? m : ''
})

const accounts = ref([])
const accountsLoading = ref(false)
const accountsError = ref('')
const pendingId = ref(null)
const custom = ref({ osuUserId: null, username: '' })
const customLoading = ref(false)

async function loadAccounts() {
  if (!auth.devAuthEnabled) return
  accountsLoading.value = true
  accountsError.value = ''
  try {
    const list = await authApi.devAccounts()
    accounts.value = Array.isArray(list) ? list : []
  } catch (error) {
    accountsError.value = errorMessage(error, '无法获取演示账号')
  } finally {
    accountsLoading.value = false
  }
}

function startOsuLogin() {
  rememberRedirect(target.value)
  window.location.assign(authApi.osuLoginUrl())
}

async function quickLogin(account) {
  pendingId.value = account.osuUserId
  try {
    await auth.devLogin(account.osuUserId, account.username)
    ElMessage.success(`已以 ${account.username} 登录`)
    router.replace(target.value)
  } catch (error) {
    ElMessage.error(errorMessage(error, '登录失败'))
  } finally {
    pendingId.value = null
  }
}

async function customLogin() {
  const id = Number(custom.value.osuUserId)
  if (!Number.isInteger(id) || id <= 0) {
    ElMessage.warning('请输入有效的 osu! 用户 ID')
    return
  }
  customLoading.value = true
  try {
    await auth.devLogin(id, custom.value.username.trim() || undefined)
    ElMessage.success('登录成功')
    router.replace(target.value)
  } catch (error) {
    ElMessage.error(errorMessage(error, '登录失败'))
  } finally {
    customLoading.value = false
  }
}

onMounted(async () => {
  await auth.ensureLoaded()
  if (auth.isAuthenticated && !queryError.value) {
    router.replace(target.value)
    return
  }
  loadAccounts()
})

watch(
  () => auth.devAuthEnabled,
  (v) => {
    if (v && !accounts.value.length && !accountsLoading.value) loadAccounts()
  },
)
</script>

<template>
  <section class="login container page-section">
    <div class="login__card panel">
      <div class="login__intro">
        <BrandMark :size="40" />
        <p class="tm-eyebrow login__eyebrow">01 / 登录 SIGN IN</p>
        <h1 class="tm-display-l login__title">进入<span class="tm-mark">赛场</span></h1>
        <p class="tm-secondary">使用 osu! 账号登录后即可报名赛事、组建战队；工作人员可进入管理台。</p>
        <p v-if="target !== '/me'" class="login__target tm-sm">
          <TmIcon name="arrowRight" :size="14" /> 登录后将返回 <code class="tm-num">{{ target }}</code>
        </p>
      </div>

      <div class="login__body">
        <el-alert v-if="queryError" type="error" :title="queryError" :closable="false" show-icon />

        <div v-if="!auth.loaded" class="login__loading">
          <LoadingSkeleton variant="lines" :count="3" />
        </div>

        <template v-else>
          <div class="login__osu">
            <TmButton
              v-if="auth.osuLoginConfigured"
              variant="primary"
              size="lg"
              block
              icon-right="arrowRight"
              @click="startOsuLogin"
            >
              使用 osu! 账号登录
            </TmButton>
            <div v-else class="login__notice">
              <TmIcon name="info" :size="18" />
              <div>
                <p class="login__notice-title">osu! 登录尚未配置</p>
                <p class="tm-sm tm-muted">
                  管理员需要设置 OSU_CLIENT_ID / OSU_CLIENT_SECRET 后才能使用 osu! OAuth 登录。
                </p>
              </div>
            </div>
          </div>

          <div v-if="auth.devAuthEnabled" class="login__dev">
            <div class="login__dev-head">
              <p class="tm-eyebrow">02 / 开发环境快速登录 DEV</p>
              <StatusStamp kind="warning" label="DEV ONLY" size="sm" />
            </div>
            <p class="tm-sm tm-muted">仅在开发 profile 下可用，生产环境不会显示。</p>

            <LoadingSkeleton v-if="accountsLoading" variant="lines" :count="4" />
            <el-alert v-else-if="accountsError" type="warning" :title="accountsError" :closable="false" />
            <ul v-else class="login__accounts">
              <li v-for="a in accounts" :key="a.osuUserId">
                <button
                  type="button"
                  class="acct"
                  :disabled="pendingId !== null"
                  :aria-busy="pendingId === a.osuUserId || undefined"
                  @click="quickLogin(a)"
                >
                  <UserAvatar :name="a.username" :size="32" />
                  <span class="acct__text">
                    <span class="acct__name">{{ a.username }}</span>
                    <span class="acct__label">{{ a.label || '演示账号' }}</span>
                  </span>
                  <StatusStamp
                    v-if="a.staffRole"
                    kind="accent"
                    :label="STAFF_ROLE_LABELS[a.staffRole] || a.staffRole"
                    size="sm"
                  />
                  <StatusStamp v-else kind="neutral" label="选手" size="sm" />
                  <span v-if="pendingId === a.osuUserId" class="acct__spin" aria-hidden="true" />
                  <TmIcon v-else name="arrowRight" :size="16" class="acct__go" />
                </button>
              </li>
            </ul>

            <form class="login__custom" @submit.prevent="customLogin">
              <p class="tm-eyebrow">自定义身份</p>
              <div class="login__custom-row">
                <el-input-number
                  v-model="custom.osuUserId"
                  :min="1"
                  :step="1"
                  step-strictly
                  :controls="false"
                  placeholder="osu! 用户 ID"
                  aria-label="osu! 用户 ID"
                />
                <el-input v-model="custom.username" maxlength="64" placeholder="用户名（可选）" aria-label="用户名" />
                <TmButton type="submit" variant="secondary" :loading="customLoading">登录</TmButton>
              </div>
            </form>
          </div>
        </template>
      </div>
    </div>
  </section>
</template>

<style scoped>
.login {
  display: flex;
  justify-content: center;
}

.login__card {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1.1fr);
  width: 100%;
  max-width: 980px;
  overflow: hidden;
}

.login__intro {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 36px;
  background-color: var(--surface-2);
  background-image: repeating-linear-gradient(90deg, var(--border) 0 1px, transparent 1px 24px);
  background-size: 100% 10px;
  background-repeat: no-repeat;
  background-position: bottom;
  border-right: 1px solid var(--border);
}

.login__eyebrow {
  margin-top: 18px;
}

.login__target {
  display: flex;
  align-items: center;
  gap: 6px;
  color: var(--text-secondary);
  overflow-wrap: anywhere;
}

.login__body {
  display: flex;
  flex-direction: column;
  gap: 20px;
  padding: 36px;
  min-width: 0;
}

.login__notice {
  display: flex;
  gap: 12px;
  padding: 14px 16px;
  border: 1px solid var(--border-strong);
  border-radius: var(--radius-panel);
  background: var(--surface-2);
  color: var(--text-secondary);
}

.login__notice-title {
  font-weight: 600;
  color: var(--text);
}

.login__dev {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding-top: 18px;
  border-top: 1px dashed var(--border-strong);
}

.login__dev-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
}

.login__accounts {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.acct {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  min-height: 52px;
  padding: 8px 10px;
  border: 1px solid var(--border);
  border-radius: var(--radius-control);
  background: var(--surface);
  color: var(--text);
  text-align: left;
  transition: border-color var(--dur-1) var(--ease-out), background-color var(--dur-1) var(--ease-out);
}

.acct:hover:not(:disabled) {
  border-color: var(--accent);
  background: var(--accent-subtle);
}

.acct:disabled {
  opacity: 0.7;
}

.acct__text {
  display: flex;
  flex-direction: column;
  min-width: 0;
  flex: 1;
}

.acct__name {
  font-weight: 600;
  font-size: 0.875rem;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.acct__label {
  font-size: 0.75rem;
  color: var(--text-muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.acct__go {
  color: var(--text-muted);
}

.acct__spin {
  width: 14px;
  height: 14px;
  border-radius: 50%;
  border: 2px solid var(--accent);
  border-right-color: transparent;
  animation: tm-spin 700ms linear infinite;
}

.login__custom {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 6px;
}

.login__custom-row {
  display: grid;
  grid-template-columns: 150px minmax(0, 1fr) auto;
  gap: 8px;
}

.login__custom-row :deep(.el-input-number) {
  width: 100%;
}

@media (max-width: 860px) {
  .login__card {
    grid-template-columns: 1fr;
  }

  .login__intro {
    border-right: 0;
    border-bottom: 1px solid var(--border);
    padding: 24px;
  }

  .login__body {
    padding: 24px;
  }
}

@media (max-width: 520px) {
  .login__accounts {
    grid-template-columns: 1fr;
  }

  .login__custom-row {
    grid-template-columns: 1fr;
  }
}
</style>
