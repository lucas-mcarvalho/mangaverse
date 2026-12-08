import { defineConfig, loadEnv, type Plugin } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'
import pkg from './package.json'

const version = pkg.version
// muda a cada build: a página aberta compara com /version.json para saber se o servidor foi atualizado
const build = `${version}-${Date.now().toString(36)}`

/** Publica /version.json junto com o site (ver AppUpdateBanner). */
function versionFile(): Plugin {
  return {
    name: 'mangaverse-version',
    apply: 'build',
    generateBundle() {
      this.emitFile({ type: 'asset', fileName: 'version.json', source: JSON.stringify({ version, build }) })
    },
  }
}

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, '.', '')
  return {
    plugins: [react(), tailwindcss(), versionFile()],
    define: {
      __APP_VERSION__: JSON.stringify(version),
      __APP_BUILD__: JSON.stringify(build),
    },
    server: {
      host: true,
      port: 5180,
      proxy: {
        '/api': { target: env.API_URL || 'http://localhost:8090', changeOrigin: false },
      },
    },
  }
})
