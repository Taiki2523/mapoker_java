/// <reference types="vitest/config" />
import { defineConfig, loadEnv } from 'vite'
import react from '@vitejs/plugin-react'

// https://vite.dev/config/
export default defineConfig(({ mode }) => {
  const { BACKEND_URL } = loadEnv(mode, process.cwd(), 'BACKEND_URL')

  return {
    plugins: [react()],
    envPrefix: ['VITE_', 'APPLICATION_'],
    build: {
      // フォントは data: URL に埋め込まず、ファイルとして配信する。
      assetsInlineLimit: (filePath: string) => (/\.woff2?$/.test(filePath) ? false : undefined),
    },
    test: {
      environment: 'node',
      include: ['src/**/*.test.ts'],
    },
    server: {
      allowedHosts: ['mapoker.marciadesign.org', 'localhost', '127.0.0.1'],
      proxy: {
        '/api': {
          target: BACKEND_URL || 'http://localhost:8080',
          changeOrigin: true,
          rewrite: (path) => path.replace(/^\/api/, ''),
        },
        '/ws': {
          target: BACKEND_URL || 'http://localhost:8080',
          changeOrigin: true,
          ws: true,
        },
      },
    },
  }
})
