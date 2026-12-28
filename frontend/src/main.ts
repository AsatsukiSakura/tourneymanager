import { createApp } from 'vue'
import { createPinia } from 'pinia'
import {
  ElAlert, ElButton, ElCheckbox, ElConfigProvider, ElDatePicker, ElDialog, ElDrawer, ElDropdown,
  ElForm, ElInput, ElInputNumber, ElPagination, ElRadio, ElSelect, ElSwitch, ElTooltip,
} from 'element-plus'

import 'element-plus/dist/index.css'
import 'element-plus/theme-chalk/dark/css-vars.css'
import '@fontsource-variable/archivo/wdth.css'
import '@fontsource-variable/archivo/wdth-italic.css'
import '@fontsource/chivo-mono/latin-500.css'
import '@fontsource/chivo-mono/latin-600.css'
import '@fontsource/chivo-mono/latin-700.css'
import './styles/tokens.css'
import './styles/base.css'
import './styles/element.css'

import App from './App.vue'
import router from './router'
import { i18n } from './i18n'
import { useThemeStore } from './stores/theme'
import { useLocaleStore } from './stores/locale'
import { toApiError } from './api/client'

const app = createApp(App)
const pinia = createPinia()

app.use(pinia)
app.use(i18n)
for (const component of [
  ElAlert, ElButton, ElCheckbox, ElConfigProvider, ElDatePicker, ElDialog, ElDrawer, ElDropdown,
  ElForm, ElInput, ElInputNumber, ElPagination, ElRadio, ElSelect, ElSwitch, ElTooltip,
]) app.use(component)
const localeReady = useLocaleStore(pinia).init()
useThemeStore(pinia).init()

// Last-resort safety nets: API errors are always handled in views, but never let
// a stray rejection surface as an uncaught console error.
app.config.errorHandler = (err, _instance, info) => {
  if (import.meta.env.DEV) console.warn('[app] unhandled component error:', info, err)
}

if (typeof window !== 'undefined') {
  window.addEventListener('unhandledrejection', (event) => {
    const reason = event.reason
    if (reason && (reason.name === 'ApiError' || reason.name === 'AbortError')) {
      event.preventDefault()
      if (import.meta.env.DEV) {
        const e = toApiError(reason)
        if (e.code !== 'ABORTED') console.warn('[api] unhandled rejection:', e.code, e.message)
      }
    }
  })
}

localeReady.then(() => {
  app.use(router)
  return router.isReady()
})
  .catch(() => {})
  .finally(() => app.mount('#app'))
