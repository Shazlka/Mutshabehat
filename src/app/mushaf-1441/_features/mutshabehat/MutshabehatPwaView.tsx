'use client'

import { useEffect, useMemo, useState } from 'react'
import { toArabicDigits } from '@/lib/reading-view'
import { getMushaf1441PageForAyahKey } from '../../../../../packages/quran-data/mushaf1441/pageMetadata'

export interface PwaMutshabehatPart {
  type: string
  text: string
}

export interface PwaMutshabehatVerse {
  id: string
  surah: string
  surahNumber?: number
  ayah: number
  label?: string
  parts: PwaMutshabehatPart[]
}

export interface PwaMutshabehatGroup {
  id: string
  title: string
  color?: string
  status?: string
  favorite: boolean
  completed: boolean
  note?: string
  unote?: string
  verses: PwaMutshabehatVerse[]
}

const LOCAL_OVERRIDES_KEY = 'qiraat:pwa:mutshabehat:overrides:v1'

interface LocalOverrides {
  favorites: Record<string, boolean>
  completed: Record<string, boolean>
}

function readOverrides(): LocalOverrides {
  try {
    const raw = localStorage.getItem(LOCAL_OVERRIDES_KEY)
    if (!raw) return { favorites: {}, completed: {} }
    const parsed = JSON.parse(raw) as Partial<LocalOverrides>
    return {
      favorites: parsed.favorites ?? {},
      completed: parsed.completed ?? {},
    }
  } catch {
    return { favorites: {}, completed: {} }
  }
}

function writeOverrides(next: LocalOverrides) {
  try {
    localStorage.setItem(LOCAL_OVERRIDES_KEY, JSON.stringify(next))
  } catch {
    // Ignore
  }
}

/**
 * Local iOS-parity Mutshabehat Magazine view powered by the bundled iOS mutshabehat dataset
 * (`/reference/mutshabehat.json` built from iOS `mutshabehat.sqlite`), with search,
 * Surah filter, Favorites filter, diff highlighting, and direct jump to Mushaf page.
 */
export function MutshabehatPwaView({
  onSelectPage,
  onClose,
}: {
  onSelectPage: (page: number) => void
  onClose: () => void
}) {
  const [groups, setGroups] = useState<PwaMutshabehatGroup[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [query, setQuery] = useState('')
  const [filterTab, setFilterTab] = useState<'all' | 'favorites'>('all')
  const [selectedSurah, setSelectedSurah] = useState<string>('')
  const [overrides, setOverrides] = useState<LocalOverrides>(readOverrides)
  const [expandedId, setExpandedId] = useState<string | null>(null)

  useEffect(() => {
    let active = true
    fetch('/reference/mutshabehat.json')
      .then((res) => {
        if (!res.ok) throw new Error('missing')
        return res.json()
      })
      .then((data: { groups?: PwaMutshabehatGroup[] }) => {
        if (active) {
          setGroups(Array.isArray(data.groups) ? data.groups : [])
          setLoading(false)
        }
      })
      .catch(() => {
        if (active) {
          setError('تعذّر تحميل بيانات المتشابهات المضمّنة.')
          setLoading(false)
        }
      })
    return () => { active = false }
  }, [])

  const merged = useMemo(() => {
    return groups.map((g) => ({
      ...g,
      favorite: overrides.favorites[g.id] ?? g.favorite,
      completed: overrides.completed[g.id] ?? g.completed,
    }))
  }, [groups, overrides])

  const surahs = useMemo(() => {
    const set = new Set<string>()
    for (const g of merged) {
      for (const v of g.verses) {
        if (v.surah) set.add(v.surah)
      }
    }
    return Array.from(set)
  }, [merged])

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase()
    return merged.filter((g) => {
      if (filterTab === 'favorites' && !g.favorite) return false
      if (selectedSurah && !g.verses.some((v) => v.surah === selectedSurah)) return false
      if (!q) return true
      if (g.title.toLowerCase().includes(q)) return true
      if ((g.note ?? '').toLowerCase().includes(q)) return true
      return g.verses.some(
        (v) =>
          v.surah.toLowerCase().includes(q) ||
          v.parts.some((p) => p.text.toLowerCase().includes(q)),
      )
    })
  }, [merged, filterTab, selectedSurah, query])

  const toggleFavorite = (id: string, current: boolean) => {
    const next: LocalOverrides = {
      ...overrides,
      favorites: { ...overrides.favorites, [id]: !current },
    }
    setOverrides(next)
    writeOverrides(next)
  }

  return (
    <div
      dir="rtl"
      className="fixed inset-0 z-[80] flex flex-col bg-[var(--mushaf-desk)] text-[var(--mushaf-ink)]"
    >
      {/* iOS top bar */}
      <header
        className="flex h-14 shrink-0 items-center justify-between gap-2 border-b border-[var(--mushaf-rule-soft)] bg-[var(--mushaf-desk)] px-4"
        style={{ paddingTop: 'env(safe-area-inset-top, 0px)' }}
      >
        <button
          type="button"
          onClick={onClose}
          className="min-h-10 rounded-xl px-2 text-sm font-black text-[var(--app-info)]"
        >
          ‹ المصحف
        </button>
        <h1 className="text-base font-black">
          المتشابهات ({toArabicDigits(filtered.length)})
        </h1>
        <span className="w-14" />
      </header>

      {/* Search & filters */}
      <div className="shrink-0 space-y-2 border-b border-[var(--mushaf-rule-soft)] px-4 py-3">
        <div className="mx-auto flex max-w-2xl flex-wrap items-center gap-2">
          <input
            type="search"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="ابحث في المتشابهات أو السور أو الآيات..."
            className="qiraat-phone-card min-h-11 min-w-[200px] flex-1 rounded-xl border border-[var(--mushaf-rule)] px-3 text-sm"
          />
          <select
            value={selectedSurah}
            onChange={(e) => setSelectedSurah(e.target.value)}
            aria-label="تصفية حسب السورة"
            className="qiraat-phone-card min-h-11 rounded-xl border border-[var(--mushaf-rule)] px-3 text-xs font-bold"
          >
            <option value="">كل السور</option>
            {surahs.map((s) => (
              <option key={s} value={s}>{s}</option>
            ))}
          </select>
        </div>

        <div className="mx-auto grid max-w-2xl grid-cols-2 gap-1 rounded-xl bg-[var(--mushaf-rule-soft)]/50 p-1">
          {(['all', 'favorites'] as const).map((tab) => (
            <button
              key={tab}
              type="button"
              onClick={() => setFilterTab(tab)}
              className={`min-h-9 rounded-lg text-xs font-bold transition-colors ${
                filterTab === tab
                  ? 'bg-[var(--qiraat-card-fill)] text-[var(--mushaf-ink)] shadow-xs'
                  : 'text-[var(--mushaf-brown)]'
              }`}
            >
              {tab === 'all' ? 'الكل' : 'المفضلة ★'}
            </button>
          ))}
        </div>
      </div>

      {/* Magazine cards list */}
      <main className="flex-1 overflow-y-auto px-4 py-4 pb-[max(24px,env(safe-area-inset-bottom))]">
        <div className="mx-auto max-w-2xl space-y-3">
          {loading ? (
            <p className="py-12 text-center text-sm text-[var(--mushaf-brown)]">جارٍ تحميل المتشابهات…</p>
          ) : error ? (
            <p className="py-12 text-center text-sm text-[var(--app-danger)]">{error}</p>
          ) : filtered.length === 0 ? (
            <p className="py-12 text-center text-sm text-[var(--mushaf-brown)]">لا توجد مجموعات مطابقة للبحث.</p>
          ) : (
            filtered.slice(0, 120).map((group) => {
              const expanded = expandedId === group.id
              const accent = group.color || 'var(--mushaf-gold)'
              return (
                <article
                  key={group.id}
                  className="overflow-hidden rounded-2xl border border-[var(--qiraat-card-stroke)] bg-[var(--qiraat-card-fill)] shadow-xs"
                  style={{ borderRightWidth: '4px', borderRightColor: accent }}
                >
                  <div className="flex items-start justify-between gap-2 px-4 py-3">
                    <button
                      type="button"
                      onClick={() => setExpandedId(expanded ? null : group.id)}
                      className="min-w-0 flex-1 text-start"
                    >
                      <h2 className="text-base font-black leading-snug text-[var(--mushaf-ink)]">{group.title}</h2>
                      <p className="mt-1 text-xs font-semibold text-[var(--mushaf-brown)]">
                        {`${toArabicDigits(group.verses.length)} مواضع · ${Array.from(new Set(group.verses.map((v) => v.surah))).slice(0, 4).join('، ')}`}
                      </p>
                    </button>
                    <button
                      type="button"
                      onClick={() => toggleFavorite(group.id, group.favorite)}
                      aria-label={group.favorite ? 'إزالة من المفضلة' : 'إضافة إلى المفضلة'}
                      className="min-h-10 min-w-10 rounded-xl text-lg"
                      style={{ color: group.favorite ? 'var(--app-favorite, #8F6A00)' : 'var(--mushaf-brown)' }}
                    >
                      {group.favorite ? '★' : '☆'}
                    </button>
                  </div>

                  {/* Verses list (always show first 2 or all when expanded) */}
                  <div className="divide-y divide-[var(--mushaf-rule-soft)] border-t border-[var(--mushaf-rule-soft)]">
                    {(expanded ? group.verses : group.verses.slice(0, 3)).map((v) => {
                      const pageNum = v.surahNumber ? getMushaf1441PageForAyahKey(`${v.surahNumber}:${v.ayah}`) : null
                      return (
                        <div key={v.id} className="px-4 py-2.5">
                          <div className="mb-1 flex items-center justify-between gap-2">
                            <span className="text-xs font-bold text-[var(--mushaf-brown)]">
                              {`${v.surah} · آية ${toArabicDigits(v.ayah)}`}
                            </span>
                            {pageNum ? (
                              <button
                                type="button"
                                onClick={() => { onSelectPage(pageNum); onClose() }}
                                className="rounded-full border border-[var(--qiraat-card-stroke)] bg-[var(--qiraat-badge-fill)] px-2.5 py-0.5 text-[11px] font-bold text-[var(--qiraat-badge-ink)]"
                              >
                                {`صفحة ${toArabicDigits(pageNum)} ‹`}
                              </button>
                            ) : null}
                          </div>
                          <p className="text-base leading-[2]" style={{ fontFamily: 'var(--font-amiri-quran), serif' }}>
                            {v.parts.map((part, idx) => (
                              <span
                                key={idx}
                                className={
                                  part.type === 'diff' || part.type === 'unique'
                                    ? 'rounded bg-[var(--qiraat-badge-fill)] px-1 font-bold text-[var(--qiraat-variant-ink)]'
                                    : part.type === 'shared'
                                      ? 'font-semibold text-[var(--app-progress)]'
                                      : ''
                                }
                              >
                                {part.text}{' '}
                              </span>
                            ))}
                          </p>
                        </div>
                      )
                    })}
                    {!expanded && group.verses.length > 3 ? (
                      <button
                        type="button"
                        onClick={() => setExpandedId(group.id)}
                        className="w-full py-2 text-center text-xs font-bold text-[var(--app-info)]"
                      >
                        {`عرض كل المواضع (${toArabicDigits(group.verses.length)})`}
                      </button>
                    ) : null}
                  </div>

                  {group.note ? (
                    <div className="border-t border-[var(--mushaf-rule-soft)] bg-[var(--mushaf-desk)]/50 px-4 py-2 text-xs leading-relaxed text-[var(--mushaf-brown)]">
                      {group.note}
                    </div>
                  ) : null}
                </article>
              )
            })
          )}
        </div>
      </main>
    </div>
  )
}
