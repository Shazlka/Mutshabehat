// Browser-only adapter for the free Firebase Hosting build. Never reads server secrets.
import { loadMushaf1441Page } from '../packages/quran-data/mushaf1441/pageLoader'
import { loadMushaf1441PageDecorations } from '../packages/quran-data/mushaf1441/pageDecorations'
import { getMushaf1441PageMetadata, getMushaf1441PageForAyahKey } from '../packages/quran-data/mushaf1441/pageMetadata'
import { defaultQiraatRepository } from '../packages/qiraat-core/repository'
import type { MushafAnnotation } from '../packages/quran-data/mushaf1441/types'

const KEY = 'qiraat:pwa:annotations:v1'
const json = (body: unknown, status = 200, headers = {}) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', ...headers } })
function annotations(): MushafAnnotation[] {
  const raw = localStorage.getItem(KEY)
  if (!raw) return []
  const data: unknown = JSON.parse(raw)
  if (!Array.isArray(data)) throw new Error('Invalid annotation store')
  return data as MushafAnnotation[]
}
interface QiraatExport { variants: unknown[]; rules: unknown[]; rulings: unknown[] }
/** The native app's live Qiraat export, copied into /reference/qiraat at build time. Null when absent or invalid, so the old fixtures stay the fallback. */
async function bundledQiraatExport(page: number): Promise<QiraatExport | null> {
  if (!Number.isInteger(page) || page < 1 || page > 604) return null
  try {
    const res = await fetch(`/reference/qiraat/page-${String(page).padStart(3, '0')}.json`)
    if (!res.ok || (res.headers.get('content-type') ?? '').includes('text/html')) return null
    const data = (await res.json()) as Partial<QiraatExport>
    return Array.isArray(data.variants) && Array.isArray(data.rules) && Array.isArray(data.rulings) ? (data as QiraatExport) : null
  } catch { return null }
}
export async function readerFetch(input: string, init?: RequestInit): Promise<Response> {
  const u = new URL(input, location.origin)
  const page = Number(u.searchParams.get('page'))
  const method = init?.method ?? 'GET'
  if (u.pathname === '/api/mushaf-1441/page-words') {
    const [data, lineDecorations] = await Promise.all([loadMushaf1441Page(page), loadMushaf1441PageDecorations(page)])
    return data ? json({...data, lineDecorations, metadata: getMushaf1441PageMetadata(page)}) : json({error:'Invalid page'}, 400)
  }
  if (u.pathname === '/api/mushaf-1441/page-metadata') {
    const ayahKey = u.searchParams.get('ayahKey')
    if (ayahKey) { const pageNumber = getMushaf1441PageForAyahKey(ayahKey); return pageNumber ? json({ayahKey,pageNumber}) : json({error:'Not found'},404) }
    const data = getMushaf1441PageMetadata(page)
    return data ? json(data) : json({error:'Not found'},404)
  }
  if (u.pathname === '/api/mushaf-1441/qiraat' || u.pathname === '/api/public/v1/qiraat') {
    const exported = await bundledQiraatExport(page)
    if (exported) return json({ variants: exported.variants, rules: exported.rules, rulings: exported.rulings }, 200, {'x-qiraat-source':'bundled-export'})
    const options = {includeUnpublished: u.searchParams.get('debug') === '1' || u.pathname.includes('/public/')}
    const [variants, rules, rulings] = await Promise.all([
      defaultQiraatRepository.getVariantsForPage(page, options), defaultQiraatRepository.getRulesForPage(page, options), defaultQiraatRepository.getRulingsForPage(page, options),
    ])
    return json({ variants, rules, rulings }, 200, {'x-qiraat-source':'fixtures'})
  }
  if (u.pathname === '/api/public/v1/mutoon') return fetch('/reference/mutoon.json')
  if (u.pathname === '/api/mushaf-1441/annotations') {
    try {
      const items = annotations()
      if (method === 'GET') return json({annotations: u.searchParams.get('all') === '1' ? items : items.filter(a => a.pageNumber === Number(u.searchParams.get('pageNumber')))})
      const id = u.searchParams.get('id')
      if (method === 'DELETE') {
        localStorage.setItem(KEY, JSON.stringify(items.filter(a => a.id !== id)))
        return json({deleted: true})
      }
      const payload = JSON.parse(String(init?.body ?? '{}')) as Partial<MushafAnnotation>
      const old = items.find(a => a.id === id)
      if (method === 'PATCH' && !old) return json({error:'Not found'},404)
      const now = new Date().toISOString()
      const item = { ...old, ...payload, id: old?.id ?? crypto.randomUUID(), userId:'local', createdAt:old?.createdAt ?? now, updatedAt:now, tags:payload.tags ?? old?.tags ?? [], metadata:payload.metadata ?? old?.metadata ?? {} } as MushafAnnotation
      if (!item.pageNumber || !item.ayahKey || !item.annotationType || !item.targetType) return json({error:'Invalid annotation'},400)
      localStorage.setItem(KEY, JSON.stringify([...items.filter(a => a.id !== item.id),item]))
      return json({annotation:item}, method === 'POST' ? 201 : 200)
    } catch { return json({error:'تعذر الوصول إلى التخزين المحلي'}, 500) }
  }
  // Personal database-backed groups, editor and live comparison are deliberately not fabricated.
  if (u.pathname.startsWith('/api/')) return json({error:'لم تُنقل هذه الخدمة إلى Firebase بعد'},503)
  return fetch(input,init)
}
