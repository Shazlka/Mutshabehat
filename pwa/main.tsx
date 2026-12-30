import { createRoot } from 'react-dom/client'
import { Component, lazy, Suspense, useEffect, useState, type ReactNode } from 'react'
import { navigate, useLocation } from './router'
import { loadMushaf1441Page } from '../packages/quran-data/mushaf1441/pageLoader'
import { loadMushaf1441PageDecorations } from '../packages/quran-data/mushaf1441/pageDecorations'
import { getMushaf1441PageMetadata, MUSHAF_1441_SURAH_OPTIONS } from '../packages/quran-data/mushaf1441/pageMetadata'
import { MUSHAF_APPEARANCE_STORAGE_KEY, isMushafAppearance } from '../src/app/mushaf-1441/_components/mushafTheme'
import type { MushafPage } from '../packages/quran-data/mushaf1441/types'
import type { Mushaf1441PageMetadata } from '../packages/quran-data/mushaf1441/pageMetadata'
import Link from './router'

const Viewer = lazy(() => import('../src/app/mushaf-1441/_components/Mushaf1441Viewer'))
const Memorization = lazy(() => import('../src/app/memorization/page'))
const Reading = lazy(() => import('../src/app/reading/page'))
const MutshabehatView = lazy(() =>
  import('../src/app/mushaf-1441/_features/mutshabehat/MutshabehatPwaView').then((m) => ({ default: m.MutshabehatPwaView })),
)

const getPage = () => {
  const requested = new URLSearchParams(window.location.search).get('page')
  let value = Number(requested || 1)
  if (!requested) try { value = Number(localStorage.getItem('mushaf1441:last-page:v1') || 1) } catch {}
  return Number.isInteger(value) && value >= 1 && value <= 604 ? value : 1
}

const getAppearance = () => {
  try {
    const stored = localStorage.getItem(MUSHAF_APPEARANCE_STORAGE_KEY)
    if (isMushafAppearance(stored)) return stored
  } catch {}
  return 'system'
}

const Loading = () => <div className="pwa-loading" role="status">جارٍ تحميل المصحف…</div>

class AppErrorBoundary extends Component<{ children: ReactNode }, { failed: boolean }> {
  state = { failed: false }
  static getDerivedStateFromError() { return { failed: true } }
  componentDidCatch(error: unknown) { console.error('Qiraat startup/render error', error) }
  render() {
    return this.state.failed
      ? <div className="pwa-loading" role="alert">تعذر فتح التطبيق. أعد تحميل الصفحة للمحاولة مرة أخرى.<button onClick={() => location.reload()}>إعادة المحاولة</button></div>
      : this.props.children
  }
}

function Reader() {
  const [initialPage] = useState(getPage)
  const [data, setData] = useState<{ page: MushafPage; metadata: Mushaf1441PageMetadata } | null>(null)
  const [error, setError] = useState(false)
  useEffect(() => {
    let active = true
    Promise.all([loadMushaf1441Page(initialPage), loadMushaf1441PageDecorations(initialPage)])
      .then(([page, lineDecorations]) => {
        const metadata = getMushaf1441PageMetadata(initialPage)
        if (!page || !metadata) throw new Error('Missing page')
        if (active) setData({ page: { ...page, lineDecorations }, metadata })
      }).catch(() => { if (active) setError(true) })
    return () => { active = false }
  }, [initialPage])
  if (error) return <div className="pwa-loading">تعذر تحميل الصفحة. اتصل بالإنترنت وأعد المحاولة.<button onClick={() => location.reload()}>إعادة المحاولة</button></div>
  if (!data) return <Loading />
  return <Viewer initialPage={data.page} initialPageMetadata={data.metadata} surahOptions={MUSHAF_1441_SURAH_OPTIONS} initialMutshabehatHighlights={null} />
}

function Pending() {
  return (
    <div className="pwa-info">
      <Link href="/mushaf-1441/">‹ المصحف</Link>
      <h1>القراءات العشر</h1>
      <p>هذه الصفحة تعتمد على خادم التطبيق السابق. بيانات المصحف والقراءات والمتشابهات والحفظ والختمة المحلية متاحة بالكامل.</p>
    </div>
  )
}

function App() {
  const locationKey = useLocation()
  const path = locationKey.split('?')[0].replace(/\/$/, '')
  const appearance = getAppearance()

  return (
    <Suspense fallback={<Loading />}>
      {path === '' || path === '/mushaf-1441' ? (
        <Reader key={locationKey} />
      ) : path === '/memorization' ? (
        <div data-mushaf-appearance={appearance} className="min-h-[100dvh]">
          <Memorization />
        </div>
      ) : path === '/reading' ? (
        <div data-mushaf-appearance={appearance} className="min-h-[100dvh]">
          <Reading />
        </div>
      ) : path === '/mutshabehat' ? (
        <div data-mushaf-appearance={appearance} className="min-h-[100dvh]">
          <MutshabehatView
            onSelectPage={(page) => navigate(`/mushaf-1441/?page=${page}`)}
            onClose={() => navigate('/mushaf-1441/')}
          />
        </div>
      ) : (
        <Pending />
      )}
    </Suspense>
  )
}

createRoot(document.getElementById('root')!).render(<AppErrorBoundary><App /></AppErrorBoundary>)

if ('serviceWorker' in navigator) window.addEventListener('load', () => {
  const hadController = Boolean(navigator.serviceWorker.controller)
  navigator.serviceWorker.addEventListener('controllerchange', () => { if (hadController) window.location.reload() })
  void navigator.serviceWorker.register('/sw.js').then(() => navigator.serviceWorker.ready).then(registration => {
    const names = performance.getEntriesByType('resource').map(entry => entry.name)
    registration.active?.postMessage({ type: 'warm-public-assets', names })
  }).catch(console.warn)
})
