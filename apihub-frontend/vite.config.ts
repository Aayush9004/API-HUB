import { defineConfig } from 'vite'

const backend = process.env.APIHUB_BACKEND || 'http://127.0.0.1:8081'
const proxy = { '/api': backend, '/gateway': backend }
export default defineConfig({ server: { proxy }, preview: { proxy } })
