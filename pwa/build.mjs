import { build } from 'esbuild'
import postcss from 'postcss'
import tailwind from '@tailwindcss/postcss'
import { mkdir, cp, readFile, writeFile, rm, readdir } from 'node:fs/promises'
import { resolve, relative } from 'node:path'
import { createHash } from 'node:crypto'
import { execFileSync } from 'node:child_process'

const root = process.cwd()
const dist = resolve('pwa/dist')
await rm(dist, { recursive: true, force: true })
await mkdir(dist, { recursive: true })
await cp('pwa/public', dist, { recursive: true })
await cp('public/quran', resolve(dist, 'quran'), { recursive: true })

const fonts = process.env.QIRAAT_FONT_DIR
if (!fonts) throw new Error('Set QIRAAT_FONT_DIR to the native iOS Generated/Fonts directory (604 QCF fonts).')
await mkdir(resolve(dist, 'fonts'), { recursive: true })
for (let i = 1; i <= 604; i++) {
  await cp(resolve(fonts, `p${i}.woff2`), resolve(dist, 'fonts', `p${i}.woff2`))
}
await cp(resolve(fonts, 'KFGQPC Uthmanic Script HAFS Regular.otf'), resolve(dist, 'fonts/hafs.otf'))

if (process.env.QIRAAT_MUTOON_FILE) {
  const mutoon = JSON.parse(await readFile(process.env.QIRAAT_MUTOON_FILE, 'utf8'))
  if (!Array.isArray(mutoon.works) || mutoon.works.length !== 3) {
    throw new Error('Expected three native mutoon works')
  }
  await mkdir(resolve(dist, 'reference'), { recursive: true })
  await writeFile(resolve(dist, 'reference/mutoon.json'), JSON.stringify({ seq: 0, document: { mutoon } }))
}

// Live Qiraat export (same shape as GET /api/public/v1/qiraat?page=N). Copied at build time, never committed.
if (process.env.QIRAAT_QIRAAT_DIR) {
  const src = process.env.QIRAAT_QIRAAT_DIR
  const out = resolve(dist, 'reference/qiraat')
  await mkdir(out, { recursive: true })
  const names = (await readdir(src)).filter((n) => /^page-\d{3}\.json$/.test(n))
  if (names.length !== 604) throw new Error(`Expected 604 Qiraat page files in ${src}, found ${names.length}`)
  for (let i = 1; i <= 604; i++) {
    const name = `page-${String(i).padStart(3, '0')}.json`
    const page = JSON.parse(await readFile(resolve(src, name), 'utf8'))
    if (page.pageNumber !== i || !Array.isArray(page.variants) || !Array.isArray(page.rulings) || !Array.isArray(page.rules)) {
      throw new Error(`Invalid Qiraat export file ${name}`)
    }
    await writeFile(resolve(out, name), JSON.stringify(page))
  }
}

if (process.env.QIRAAT_MUTSHABEHAT_DB) {
  await mkdir(resolve(dist, 'reference'), { recursive: true })
  const outPath = resolve(dist, 'reference/mutshabehat.json')
  execFileSync('python3', [resolve('pwa/export-mutshabehat.py'), process.env.QIRAAT_MUTSHABEHAT_DB, outPath], {
    stdio: 'inherit',
  })
}

const cssPath = resolve('src/app/globals.css')
const css = await postcss([tailwind({ base: root })]).process(await readFile(cssPath, 'utf8'), { from: cssPath })
const style = css.css + '\n' + (await readFile('pwa/style.css', 'utf8'))
const cssName = `assets/app-${createHash('sha256').update(style).digest('hex').slice(0, 12)}.css`
await mkdir(resolve(dist, 'assets'), { recursive: true })
await writeFile(resolve(dist, cssName), style)

let gitSha = 'dev'
try { gitSha = execFileSync('git', ['rev-parse', '--short', 'HEAD']).toString().trim() } catch {}
const buildId = `${gitSha}-${new Date().toISOString().slice(5, 16).replace(/[-T:]/g, '')}`

const result = await build({
  entryPoints: ['pwa/main.tsx'],
  absWorkingDir: root,
  bundle: true,
  splitting: true,
  format: 'esm',
  target: ['ios16', 'es2020'],
  platform: 'browser',
  minify: true,
  outdir: resolve(dist, 'assets'),
  entryNames: '[name]-[hash]',
  chunkNames: 'chunk-[hash]',
  metafile: true,
  jsx: 'automatic',
  define: {
    'process.env': '{}',
    'process.env.NODE_ENV': '"production"',
    'process.env.NEXT_PUBLIC_STATIC_PWA': '"1"',
    'process.env.NEXT_PUBLIC_APP_VERSION': JSON.stringify(`Firebase PWA ${buildId}`),
  },
  plugins: [
    {
      name: 'static-adapters',
      setup(b) {
        b.onResolve({ filter: /^next\/(link|navigation)$/ }, () => ({ path: resolve('pwa/router.tsx') }))
        b.onResolve({ filter: /^@\/lib\/reader-api$/ }, () => ({ path: resolve('pwa/static-api.ts') }))
      },
    },
  ],
})

const entry = Object.entries(result.metafile.outputs).find(([, v]) => v.entryPoint === 'pwa/main.tsx')?.[0]
if (!entry) throw new Error('Missing app entry')
const entryUrl = '/' + relative(dist, resolve(entry))
const cssUrl = '/' + cssName
await writeFile(
  resolve(dist, 'index.html'),
  (await readFile('pwa/index.html', 'utf8')).replace('__ENTRY__', entryUrl).replace('__CSS__', cssUrl),
)

const version = createHash('sha256').update(entryUrl + cssUrl).digest('hex').slice(0, 12)
const outputs = result.metafile.outputs
const shellFiles = new Set(['/index.html', entryUrl, cssUrl, '/manifest.json', '/icons/qiraat-192.png', '/icons/qiraat-512.png'])
function includeStatic(key) {
  const url = '/' + relative(dist, resolve(key))
  if (shellFiles.has(url) && url !== entryUrl) return
  shellFiles.add(url)
  for (const imported of outputs[key]?.imports ?? []) {
    if (imported.kind === 'import-statement' && outputs[imported.path]) includeStatic(imported.path)
  }
}
includeStatic(entry)
for (const [key, info] of Object.entries(outputs)) {
  if (info.entryPoint?.endsWith('Mushaf1441Viewer.tsx')) includeStatic(key)
}

const sw = `self.addEventListener('install',()=>self.skipWaiting());
const CACHE='qiraat-static-${version}';
const SHELL=${JSON.stringify([...shellFiles])};
self.addEventListener('install', e=>e.waitUntil(caches.open(CACHE).then(c=>c.addAll(SHELL))));
self.addEventListener('activate',e=>e.waitUntil(caches.keys().then(keys=>Promise.all(keys.filter(k=>k.startsWith('qiraat-static-')&&k!==CACHE).map(k=>caches.delete(k)))).then(()=>self.clients.claim())));
self.addEventListener('message',e=>{if(e.data?.type!=='warm-public-assets'||!Array.isArray(e.data.names))return;e.waitUntil(caches.open(CACHE).then(async c=>{for(const name of e.data.names.slice(0,200)){try{const u=new URL(name);if(u.origin!==location.origin||!/^\\/(assets|fonts|reference|quran|icons|banners)\\//.test(u.pathname))continue;if(await c.match(u.href))continue;const r=await fetch(u.href);if(r.ok&&!(r.headers.get('content-type')||'').includes('text/html'))await c.put(u.href,r);}catch{}}}));});
self.addEventListener('fetch',e=>{const r=e.request,u=new URL(r.url);if(r.method!=='GET'||u.origin!==location.origin)return;if(r.mode==='navigate'){e.respondWith(fetch(r).catch(()=>caches.match('/index.html')));return;} if(!/^\\/(assets|fonts|reference|quran|icons|banners)\\//.test(u.pathname))return;e.respondWith(caches.open(CACHE).then(async c=>{const old=await c.match(r);if(old)return old;const response=await fetch(r);if(response.ok&&!(response.headers.get('content-type')||'').includes('text/html'))await c.put(r,response.clone());return response;}));});
`
await writeFile(resolve(dist, 'sw.js'), sw)
console.log('Firebase static PWA:', dist, entryUrl, cssUrl)
