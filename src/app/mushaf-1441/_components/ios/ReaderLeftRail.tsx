'use client'

import { useRef } from 'react'
import { toArabicDigits } from '@/lib/reading-view'
import type { Mushaf1441PageMetadata } from '../../../../../packages/quran-data/mushaf1441/pageMetadata'

export interface PageMemoMark {
  page: number
  label: string
  color: string
  bg: string
}

interface ReaderLeftRailProps {
  width: number
  metadata: Mushaf1441PageMetadata | null
  surahTitle: string
  qiraatEnabled: boolean
  filterName?: string
  filterColor?: string
  khatmaPercent: number
  khatmaLoading?: boolean
  memorizationMarks: PageMemoMark[]
  onOpenIndex: () => void
  onOpenReaderPicker: () => void
  onOpenStatistics: () => void
  onOpenMemorizationPage: (page: number) => void
  onToggleChrome: () => void
  onSwipeTurn: (direction: 1 | -1) => void
}

/** The hizb quarter as iOS draws it: a ring with a wedge filled counter-clockwise from the top (right-to-left reading). */
export function RubDisc({ quarter, size = 30 }: { quarter: number | null; size?: number }) {
  const a = ((quarter ?? 0) * Math.PI) / 2
  const x = 12 - 10 * Math.sin(a)
  const y = 12 - 10 * Math.cos(a)
  const wedge = quarter && quarter >= 4 ? 'M12 2a10 10 0 1 0 .01 0Z' : quarter ? `M12 12V2A10 10 0 ${a > Math.PI ? 1 : 0} 0 ${x.toFixed(2)} ${y.toFixed(2)}Z` : ''
  return (
    <svg aria-hidden="true" viewBox="0 0 24 24" style={{ width: size, height: size }} className="text-[color-mix(in_srgb,var(--mushaf-ink)_75%,transparent)]">
      <circle cx="12" cy="12" r="10" fill="none" stroke="currentColor" strokeWidth="1.8" />
      {wedge ? <path d={wedge} fill="currentColor" /> : null}
    </svg>
  )
}

/**
 * Exact port of iOS `ReaderTopBar` with `axis == .vertical` (the left information rail
 * in iPad landscape and iPhone Duo unfolded landscape).
 */
export function ReaderLeftRail({
  width,
  metadata,
  surahTitle,
  qiraatEnabled,
  filterName,
  filterColor,
  khatmaPercent,
  khatmaLoading = false,
  memorizationMarks,
  onOpenIndex,
  onOpenReaderPicker,
  onOpenStatistics,
  onOpenMemorizationPage,
  onToggleChrome,
  onSwipeTurn,
}: ReaderLeftRailProps) {
  const dragStartRef = useRef<{ x: number; y: number } | null>(null)
  const percent = Math.max(0, Math.min(100, khatmaPercent))
  const rubQuarter = metadata ? ((metadata.rubInJuz - 1) % 4) + 1 : null

  const compact = width < 100
  return (
    <aside
      dir="rtl"
      aria-label="معلومات الصفحة"
      style={{ width }}
      className={`flex h-full min-h-0 shrink-0 flex-col items-stretch justify-between gap-2 overflow-hidden bg-[var(--mushaf-desk)] ${compact ? "px-[8px] pb-[12px] pt-[14px]" : "px-[11px] pb-[62px] pt-[18px]"} text-[var(--mushaf-ink)] select-none`}
      onPointerDown={(e) => {
        dragStartRef.current = { x: e.clientX, y: e.clientY }
      }}
      onPointerUp={(e) => {
        const start = dragStartRef.current
        dragStartRef.current = null
        if (!start) return
        const dx = e.clientX - start.x
        const dy = e.clientY - start.y
        if (Math.abs(dx) > 56 && Math.abs(dx) > Math.abs(dy) * 1.5) {
          onSwipeTurn(dx > 0 ? 1 : -1)
        }
      }}
      onClick={(e) => {
        if (!(e.target as HTMLElement).closest('button,a')) onToggleChrome()
      }}
    >
      {/* Top: Surah title, Juz, Hizb + Rub disc (iOS ReaderTopBar, vertical axis) */}
      <div className={`flex shrink-0 flex-col items-start text-start ${compact ? "gap-[12px]" : "gap-[14px]"}`}>
        <button
          type="button"
          onClick={onOpenIndex}
          className={`w-full text-start font-medium ${compact ? "mb-[0px] text-[19px]" : "mb-[18px] text-[22px]"} leading-tight text-[var(--mushaf-ink)] transition-opacity active:opacity-70`}
          title="فتح الفهرس"
        >
          <span className="line-clamp-3">{surahTitle.startsWith('سورة') ? surahTitle : `سورة ${surahTitle}`}</span>
        </button>

        {metadata ? (
          <div className={`flex flex-col items-start font-semibold leading-none ${compact ? "gap-[6px] text-[15px]" : "gap-[16px] text-[23px]"} text-[color-mix(in_srgb,var(--mushaf-ink)_78%,transparent)]`}>
            <span>جزء {toArabicDigits(metadata.juzNumber)}</span>
            <span>حزب {toArabicDigits(metadata.hizbNumber)}</span>
            <RubDisc quarter={rubQuarter} size={compact ? 18 : 30} />
          </div>
        ) : null}

        <div className={`${compact ? "my-0" : "my-[10px]"} h-px w-full bg-[var(--mushaf-ink)]/15`} aria-hidden="true" />

        {/* Memorization page-status marks */}
        {memorizationMarks.length > 0 ? (
          <div className={`flex w-full flex-col items-stretch ${compact ? "gap-[8px]" : "gap-[12px]"}`}>
            {memorizationMarks.map((mark) => (
              <button
                key={mark.page}
                type="button"
                onClick={() => onOpenMemorizationPage(mark.page)}
                className={`flex w-full flex-col items-center justify-center rounded-[12px] border font-semibold leading-none transition-transform active:scale-95 ${compact ? "min-h-[44px] gap-[2px] px-[5px] py-[5px] text-[11px]" : "min-h-[66px] gap-[7px] rounded-[15px] border-2 px-1 py-1.5 text-[15px]"}`}
                style={{ borderColor: `color-mix(in srgb, ${mark.color} 45%, transparent)`, backgroundColor: mark.bg, color: mark.color }}
              >
                <span className={`flex items-center gap-1.5 text-[var(--mushaf-ink)] ${compact ? "text-[15px] font-bold" : "text-[16px]"}`}>
                  <svg aria-hidden="true" viewBox="0 0 20 20" className={compact ? "h-[12px] w-[12px] shrink-0" : "h-[17px] w-[17px] shrink-0"}><circle cx="10" cy="10" r="8" fill="none" stroke="currentColor" strokeWidth="2.4" /></svg>
                  <span>{toArabicDigits(mark.page)}</span>
                </span>
                <span className="text-center">{mark.label}</span>
              </button>
            ))}
          </div>
        ) : null}

        {/* Active Qiraat reader/narrator filter chip */}
        {qiraatEnabled && filterName && filterColor ? (
          <button
            type="button"
            onClick={onOpenReaderPicker}
            aria-label={`القراءات العشر: ${filterName}`}
            className="mt-1 w-full truncate rounded-full border px-2 py-1.5 text-[12px] font-bold text-[var(--mushaf-ink)] transition-transform active:scale-95"
            style={{ borderColor: filterColor, background: `color-mix(in srgb, ${filterColor} 18%, var(--qiraat-card-fill))` }}
          >
            {filterName}
          </button>
        ) : null}
      </div>

      {/* Bottom: vertical Khatma bar, fills from the bottom (iOS ReaderTopBar.khatmaBar) */}
      <button
        type="button"
        onClick={onOpenStatistics}
        aria-label={khatmaLoading ? 'الختمة' : `الختمة ${Math.round(percent)}٪`}
        className="mt-auto flex h-[min(462px,52vh)] min-h-[72px] shrink w-full flex-col items-center gap-2 rounded-[22px] border-2 border-[color-mix(in_srgb,var(--mushaf-gold)_75%,transparent)] bg-[color-mix(in_srgb,var(--mushaf-gold)_14%,var(--mushaf-paper))] px-0 py-3 transition-transform active:scale-95"
      >
        <div className="relative w-[17px] flex-1 overflow-hidden rounded-full bg-[color-mix(in_srgb,var(--mushaf-gold)_26%,var(--mushaf-paper))]" aria-hidden="true">
          <div
            className="absolute inset-x-0 bottom-0 rounded-full transition-all duration-300"
            style={{ height: `${Math.max(percent, percent > 0 ? 6 : 0)}%`, background: 'var(--mushaf-gold)' }}
          />
        </div>
        <span className={`${compact ? "text-[15px]" : "text-[17px]"} font-bold tabular-nums text-[var(--mushaf-ink)]`}>
          {khatmaLoading ? '—' : <bdi dir="ltr">{`${toArabicDigits(Math.round(percent))}٪`}</bdi>}
        </span>
      </button>
    </aside>
  )
}
