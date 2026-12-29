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
  const rubDisc = rubQuarter ? ['◔', '◑', '◕', '●'][rubQuarter - 1] : '○'

  return (
    <aside
      dir="rtl"
      aria-label="معلومات الصفحة"
      style={{ width }}
      className="flex h-full shrink-0 flex-col items-stretch justify-between gap-2 border-r-[0.5px] border-[var(--mushaf-rule-soft)] bg-[var(--mushaf-desk)] px-1.5 py-3 text-[var(--mushaf-ink)] select-none"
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
      {/* Top: Surah title, Juz, Hizb + Rub disc */}
      <div className="flex flex-col items-center gap-2 text-center">
        <button
          type="button"
          onClick={onOpenIndex}
          className="w-full rounded-xl px-1 py-1.5 text-center text-[14px] font-black leading-tight text-[var(--mushaf-ink)] transition-opacity active:opacity-70"
          title="فتح الفهرس"
        >
          <span className="line-clamp-3">{surahTitle}</span>
        </button>

        {metadata ? (
          <div className="flex flex-col items-center gap-0.5 text-[12px] font-semibold leading-4 text-[var(--mushaf-brown)]">
            <span>ج {toArabicDigits(metadata.juzNumber)}</span>
            <span className="flex items-center justify-center gap-1">
              <span>ح {toArabicDigits(metadata.hizbNumber)}</span>
              <span aria-hidden="true" className="text-[13px] text-[var(--mushaf-gold)]">{rubDisc}</span>
            </span>
          </div>
        ) : null}

        <div className="my-0.5 h-px w-10 rounded-full bg-[var(--mushaf-ink)]/15" aria-hidden="true" />

        {/* Memorization page-status marks */}
        {memorizationMarks.length > 0 ? (
          <div className="flex w-full flex-col items-center gap-1.5">
            {memorizationMarks.map((mark) => (
              <button
                key={mark.page}
                type="button"
                onClick={() => onOpenMemorizationPage(mark.page)}
                className="flex w-full flex-col items-center justify-center rounded-xl border px-1 py-1 text-[10px] font-bold leading-tight transition-transform active:scale-95"
                style={{
                  borderColor: mark.color,
                  backgroundColor: mark.bg,
                  color: mark.color,
                }}
              >
                {memorizationMarks.length > 1 ? (
                  <span className="text-[9px] opacity-85">{toArabicDigits(mark.page)}</span>
                ) : null}
                <span className="line-clamp-2 text-center">{mark.label}</span>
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
            className="mt-1 w-full truncate rounded-full border px-1.5 py-1 text-[10px] font-bold text-[var(--mushaf-ink)] transition-transform active:scale-95"
            style={{
              borderColor: filterColor,
              background: `color-mix(in srgb, ${filterColor} 18%, var(--qiraat-card-fill))`,
            }}
          >
            {filterName}
          </button>
        ) : null}
      </div>

      {/* Bottom: Vertical Khatma progress bar filling from bottom up (matches iOS ReaderTopBar.khatmaBar) */}
      <button
        type="button"
        onClick={onOpenStatistics}
        aria-label={khatmaLoading ? 'الختمة' : `الختمة ${Math.round(percent)}٪`}
        className="mt-auto flex flex-col items-center gap-1.5 rounded-2xl py-2 transition-transform active:scale-95"
      >
        <div
          className="relative h-24 w-3 overflow-hidden rounded-full border border-[var(--mushaf-rule-soft)] bg-[var(--mushaf-rule-soft)]/50"
          aria-hidden="true"
        >
          <div
            className="absolute inset-x-0 bottom-0 rounded-full transition-all duration-300"
            style={{
              height: `${Math.max(percent, percent > 0 ? 6 : 0)}%`,
              background: 'var(--app-progress, #1A7340)',
            }}
          />
        </div>
        <span className="text-[11px] font-bold tabular-nums text-[var(--mushaf-ink)]">
          {khatmaLoading ? '—' : `${toArabicDigits(Math.round(percent))}٪`}
        </span>
      </button>
    </aside>
  )
}
