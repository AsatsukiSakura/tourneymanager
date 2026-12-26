<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import BrandMark from '@/components/BrandMark.vue'
import ThemeToggle from '@/components/ThemeToggle.vue'
import LocaleSwitcher from '@/components/LocaleSwitcher.vue'
import TmIcon from '@/components/TmIcon.vue'
import TmButton from '@/components/TmButton.vue'
import UserAvatar from '@/components/UserAvatar.vue'

const { t } = useI18n()
const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const menuOpen = ref(false)

watch(
  () => route.fullPath,
  () => {
    menuOpen.value = false
  },
)

const consoleTarget = computed(() => {
  const ids = auth.staffTournamentIds
  if (ids.length === 1) return { name: 'console-overview', params: { id: String(ids[0]) } }
  return { name: 'me', hash: '#staff' }
})

const links = computed(() => {
  const out = [
    { key: 'home', label: t('nav.lobby'), en: 'LOBBY', to: { name: 'home' }, active: route.name === 'home' || String(route.path).startsWith('/tournaments') },
    { key: 'me', label: t('nav.me'), en: 'MY HUB', to: { name: 'me' }, active: route.name === 'me' },
  ]
  if (auth.hasAnyConsoleAccess) {
    out.push({ key: 'console', label: t('nav.console'), en: 'CONSOLE', to: consoleTarget.value, active: String(route.path).startsWith('/console') })
  }
  return out
})

const loginTo = computed(() => {
  const here = route.fullPath
  const skip = route.name === 'login' || route.name === 'auth-callback' || route.name === 'not-found'
  return { name: 'login', query: skip || here === '/' ? {} : { redirect: here } }
})

async function onCommand(cmd: unknown) {
  if (cmd === 'me') router.push({ name: 'me' })
  else if (cmd === 'console') router.push(consoleTarget.value)
  else if (cmd === 'logout') await logout()
}

async function logout() {
  await auth.logout()
  ElMessage.success(t('auth.loggedOut'))
  menuOpen.value = false
  if (route.matched.some((r) => r.meta?.requiresAuth)) router.push({ name: 'home' })
}
</script>

<template>
  <header class="hdr">
    <div class="hdr__inner container container--wide">
      <RouterLink to="/" class="hdr__brand" :aria-label="t('nav.homeAria')">
        <BrandMark :size="32" />
      </RouterLink>

      <nav class="hdr__nav" :aria-label="t('nav.primaryNav')">
        <RouterLink
          v-for="l in links"
          :key="l.key"
          :to="l.to"
          class="hdr__link"
          :class="{ 'is-active': l.active }"
          :aria-current="l.active ? 'page' : undefined"
        >
          {{ l.label }}
        </RouterLink>
      </nav>

      <div class="hdr__actions">
        <ThemeToggle />
        <LocaleSwitcher class="hdr__locale" />
        <template v-if="!auth.loaded">
          <span class="hdr__pending" aria-hidden="true" />
        </template>
        <template v-else-if="auth.isAuthenticated && auth.user">
          <el-dropdown trigger="click" placement="bottom-end" class="hdr__account" @command="onCommand">
            <button type="button" class="hdr__user" :aria-label="t('nav.accountMenu', { name: auth.user.username })">
              <UserAvatar :url="auth.user.avatarUrl || ''" :name="auth.user.username" :size="28" />
              <span class="hdr__username">{{ auth.user.username }}</span>
              <TmIcon name="chevronDown" :size="14" />
            </button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="me">{{ t('nav.myProfile') }}</el-dropdown-item>
                <el-dropdown-item v-if="auth.hasAnyConsoleAccess" command="console">{{ t('nav.console') }}</el-dropdown-item>
                <el-dropdown-item command="logout" divided>{{ t('auth.logout') }}</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </template>
        <TmButton v-else variant="primary" size="sm" :to="loginTo" icon-left="login" class="hdr__login">{{ t('auth.login') }}</TmButton>

        <button
          type="button"
          class="hdr__menu"
          :aria-expanded="menuOpen"
          aria-controls="mobile-nav"
          :aria-label="t('nav.openMenu')"
          @click="menuOpen = true"
        >
          <TmIcon name="menu" :size="20" />
        </button>
      </div>
    </div>

    <el-drawer
      id="mobile-nav"
      v-model="menuOpen"
      direction="rtl"
      size="min(320px, 86vw)"
      :with-header="false"
      append-to-body
      class="hdr-drawer"
    >
      <div class="mnav">
        <div class="mnav__top">
          <BrandMark :size="28" />
          <button type="button" class="mnav__close" :aria-label="t('nav.closeMenu')" @click="menuOpen = false">
            <TmIcon name="close" :size="20" />
          </button>
        </div>
        <nav class="mnav__links" :aria-label="t('nav.mobileNav')">
          <RouterLink
            v-for="(l, i) in links"
            :key="l.key"
            :to="l.to"
            class="mnav__link"
            :class="{ 'is-active': l.active }"
          >
            <span class="tm-num mnav__idx">{{ String(i + 1).padStart(2, '0') }}</span>
            <span class="mnav__label">{{ l.label }}</span>
            <span class="mnav__en">{{ l.en }}</span>
          </RouterLink>
        </nav>
        <div class="mnav__locale">
          <p class="tm-eyebrow mnav__locale-label">{{ t('nav.languageSelect') }}</p>
          <LocaleSwitcher mode="grid" />
        </div>
        <div class="mnav__account">
          <template v-if="auth.isAuthenticated && auth.user">
            <div class="mnav__who">
              <UserAvatar :url="auth.user.avatarUrl || ''" :name="auth.user.username" :size="36" />
              <div>
                <p class="mnav__name">{{ auth.user.username }}</p>
                <p class="tm-xs tm-muted tm-num">osu! #{{ auth.user.osuUserId }}</p>
              </div>
            </div>
            <TmButton block variant="secondary" icon-left="logout" @click="logout">{{ t('auth.logout') }}</TmButton>
          </template>
          <TmButton v-else block variant="primary" :to="loginTo" icon-left="login">{{ t('auth.login') }}</TmButton>
        </div>
      </div>
    </el-drawer>
  </header>
</template>

<style scoped>
.hdr {
  position: sticky;
  top: 0;
  z-index: 100;
  background: var(--bg);
  border-bottom: 1px solid var(--border);
}

.hdr__inner {
  display: flex;
  align-items: center;
  gap: 24px;
  height: var(--header-h);
}

.hdr__brand {
  display: inline-flex;
  color: var(--text);
  flex: none;
}

.hdr__brand:hover {
  text-decoration: none;
}

.hdr__nav {
  display: flex;
  align-items: stretch;
  gap: 4px;
  height: 100%;
}

.hdr__link {
  position: relative;
  display: inline-flex;
  align-items: center;
  padding: 0 12px;
  color: var(--text-secondary);
  font-weight: 600;
  font-size: 0.9375rem;
}

.hdr__link:hover {
  color: var(--text);
  text-decoration: none;
}

.hdr__link.is-active {
  color: var(--text);
}

.hdr__link.is-active::after {
  content: '';
  position: absolute;
  left: 12px;
  right: 12px;
  bottom: -1px;
  height: 3px;
  background: var(--signal-strong);
  box-shadow: 0 1px 0 var(--text);
}

.hdr__actions {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 8px;
}

.hdr__pending {
  width: 96px;
  height: 32px;
  border-radius: var(--radius-control);
  background: var(--surface-3);
}

.hdr__user {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 40px;
  padding: 0 10px 0 6px;
  border: 1px solid var(--border);
  border-radius: var(--radius-control);
  background: var(--surface);
  color: var(--text);
  font-weight: 600;
  font-size: 0.875rem;
}

.hdr__user:hover {
  border-color: var(--border-control);
}

.hdr__username {
  max-width: 140px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.hdr__menu {
  display: none;
  place-items: center;
  width: 40px;
  height: 40px;
  border: 1px solid var(--border);
  border-radius: var(--radius-control);
  background: var(--surface);
  color: var(--text);
}

.mnav {
  display: flex;
  flex-direction: column;
  gap: 24px;
  min-height: 100%;
}

.mnav__top {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.mnav__close {
  display: grid;
  place-items: center;
  width: 44px;
  height: 44px;
  border: 0;
  background: transparent;
  color: var(--text);
}

.mnav__links {
  display: flex;
  flex-direction: column;
  border-top: 1px solid var(--border);
}

.mnav__link {
  display: grid;
  grid-template-columns: 32px 1fr auto;
  align-items: baseline;
  gap: 8px;
  padding: 16px 4px;
  border-bottom: 1px solid var(--border);
  color: var(--text);
}

.mnav__link:hover {
  text-decoration: none;
  background: var(--surface-2);
}

.mnav__link.is-active .mnav__label {
  background: var(--signal);
  color: var(--text-on-signal);
  padding: 0 4px;
}

.mnav__idx {
  font-size: 0.75rem;
  color: var(--accent-text);
}

.mnav__label {
  font-size: 1.25rem;
  font-weight: 700;
  justify-self: start;
}

.mnav__en {
  font-family: var(--font-mono);
  font-size: 0.75rem;
  letter-spacing: 0.08em;
  color: var(--text-muted);
}

.mnav__locale {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.mnav__locale-label {
  color: var(--text-muted);
}

.mnav__account {
  margin-top: auto;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.mnav__who {
  display: flex;
  align-items: center;
  gap: 12px;
}

.mnav__name {
  font-weight: 700;
  overflow-wrap: anywhere;
}

@media (max-width: 1023px) {
  .hdr__inner {
    height: 56px;
  }
}

@media (pointer: coarse) {
  .hdr__user,
  .hdr__menu {
    min-height: 44px;
  }

  .hdr__menu {
    width: 44px;
    height: 44px;
  }
}

@media (max-width: 767px) {
  .hdr__nav,
  .hdr__locale,
  .hdr__account,
  .hdr__login,
  .hdr__pending {
    display: none;
  }

  .hdr__menu {
    display: inline-grid;
  }
}
</style>
