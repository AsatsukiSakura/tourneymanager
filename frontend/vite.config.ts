import { defineConfig } from 'vite'
import { gzipSync } from 'node:zlib'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'

const apiTarget = process.env.VITE_API_PROXY_TARGET || 'http://127.0.0.1:8080'
const proxy = {
  '/api': {
    target: apiTarget,
    changeOrigin: true,
  },
}

export default defineConfig({
  plugins: [vue(), {
    name: 'entry-size-budget',
    generateBundle(_, bundle) {
      for (const asset of Object.values(bundle)) {
        if (asset.type !== 'chunk' || !asset.isEntry) continue
        const bytes = gzipSync(asset.code).length
        if (bytes > 300_000) this.error(asset.fileName + ' exceeds 300 kB gzip (' + bytes + ' bytes)')
      }
    },
  }],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    host: '127.0.0.1',
    port: 5173,
    proxy,
  },
  preview: {
    host: '127.0.0.1',
    port: 4173,
    proxy,
  },
  build: {
    outDir: 'dist',
    emptyOutDir: true,
    chunkSizeWarningLimit: 900,
    // Display-font chunks must stay separate files: unicode-range only saves bytes if each chunk
    // is fetched on demand. Inlining the small ones would put them in every zh-CN page's CSS.
    assetsInlineLimit: (filePath) => (filePath.includes('tm-display-cjk') ? false : undefined),
  },
})
