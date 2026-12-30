'use client'

import Link from 'next/link'
import { useReadingStore } from '@/lib/hooks/useReadingStore'
import { toArabicDigits } from '@/lib/reading-view'

import type { Mushaf1441PageMetadata } from '../../../../../packages/quran-data/mushaf1441/pageMetadata'
import { RubDisc, type PageMemoMark } from '../ios/ReaderLeftRail'

export function PhoneTopBar(props: {
  metadata: Mushaf1441PageMetadata | null
  pageNumber: number
  qiraatEnabled: boolean
  filterName?: string
  filterColor?: string
  surahPickerOpen?: boolean
  memorizationMarks?: PageMemoMark[]
  onOpenMemorizationPage?: (page: number) => void
  onOpenStatistics?: () => void
  onOpenSurahPicker: () => void
  onOpenReaderPicker: () => void
  onToggleChrome?: () => void
}) {
  const { metadata } = props
  const { activeKhatma, loading } = useReadingStore()
  const percent = Math.max(0, Math.min(100, activeKhatma?.percentComplete ?? 0))
  const rubQuarter = metadata ? ((metadata.rubInJuz - 1) % 4) + 1 : null
  const memoMark = props.memorizationMarks?.[0]

  return (
    <header
      className="mushaf-reader-header flex h-[64px] shrink-0 items-center justify-between gap-1.5 border-b-[0.5px] border-[var(--mushaf-rule-soft)] bg-[var(--mushaf-desk)] px-2.5 text-[var(--mushaf-ink)]"
      style={{ paddingTop: 'env(safe-area-inset-top, 0px)' }}
      aria-label="معلومات الصفحة"
      onClick={event => { if (!(event.target as HTMLElement).closest('button,a')) props.onToggleChrome?.() }}
    >
      <div className="flex min-w-0 flex-1 items-center gap-1.5">
        <span className="shrink-0 text-[22px] font-bold tabular-nums" aria-label={`صفحة ${props.pageNumber}`}>{toArabicDigits(props.pageNumber)}</span>
        <button
          type="button"
          onClick={props.onOpenSurahPicker}
          aria-haspopup="dialog"
          aria-expanded={props.surahPickerOpen}
          className="min-h-11 min-w-0 truncate rounded-lg text-start text-[21px] font-medium leading-none text-[var(--mushaf-ink)]"
        >
          {metadata ? metadata.surahNames.map((n) => (n.startsWith('سورة') ? n : `سورة ${n}`)).join(' · ') : 'مصحف المدينة'}
        </button>
      </div>

      {memoMark ? (
        <button
          type="button"
          onClick={() => props.onOpenMemorizationPage?.(memoMark.page)}
          aria-label={`حالة الحفظ: ${memoMark.label}`}
          className="flex min-h-[46px] shrink-0 flex-col items-center justify-center gap-0.5 rounded-[16px] border-2 px-3 py-1 text-[13px] font-semibold leading-none transition-transform active:scale-95"
          style={{
            borderColor: `color-mix(in srgb, ${memoMark.color} 45%, transparent)`,
            backgroundColor: memoMark.bg,
            color: memoMark.color,
          }}
        >
          <svg aria-hidden="true" viewBox="0 0 20 20" className="h-[17px] w-[17px] text-[var(--mushaf-ink)]"><circle cx="10" cy="10" r="8" fill="none" stroke="currentColor" strokeWidth="2.2" /></svg>
          <span>{memoMark.label}</span>
        </button>
      ) : null}

      {props.qiraatEnabled && props.filterName && props.filterColor ? (
        <button
          type="button"
          onClick={props.onOpenReaderPicker}
          aria-label={`القراءات العشر: ${props.filterName}`}
          title="لتغيير القارئ أو الراوي"
          className="min-h-9 max-w-[5.5rem] shrink-0 truncate rounded-full border px-2 py-0.5 text-xs font-bold text-[var(--mushaf-ink)]"
          style={{
            borderColor: props.filterColor,
            background: `color-mix(in srgb, ${props.filterColor} 18%, var(--qiraat-card-fill))`,
          }}
        >
          {props.filterName}
        </button>
      ) : null}

      {props.onOpenStatistics ? (
        <button
          type="button"
          onClick={props.onOpenStatistics}
          aria-label={loading ? 'الختمة' : `ختمة ${toArabicDigits(Math.round(percent))}٪`}
          title="يفتح إحصائيات القراءة"
          className="phone-chrome-surface flex min-h-9 shrink-0 items-center gap-1 rounded-full border px-2 text-xs font-semibold transition-transform active:scale-95"
        >
          <span className="grid size-5 place-items-center rounded-full" style={{ background: `conic-gradient(var(--app-progress, #1A7340) ${percent}%, var(--mushaf-rule-soft) 0)` }} aria-hidden="true"><span className="size-3.5 rounded-full bg-[var(--mushaf-paper)]" /></span>
          <span>{loading ? '—' : `${toArabicDigits(Math.round(percent))}٪`}</span>
        </button>
      ) : (
        <Link href="/reading" aria-label={loading ? 'الختمة' : `الختمة ${Math.round(percent)}٪`} className="phone-chrome-surface flex min-h-9 shrink-0 items-center gap-1 rounded-full border px-2 text-xs font-semibold">
          <span className="grid size-5 place-items-center rounded-full" style={{ background: `conic-gradient(var(--app-progress, #1A7340) ${percent}%, var(--mushaf-rule-soft) 0)` }} aria-hidden="true"><span className="size-3.5 rounded-full bg-[var(--mushaf-paper)]" /></span>
          <span>{loading ? '—' : `${toArabicDigits(Math.round(percent))}٪`}</span>
        </Link>
      )}

      <div
        className="flex shrink-0 flex-col items-start gap-1 text-[14px] font-semibold leading-none text-[color-mix(in_srgb,var(--mushaf-ink)_78%,transparent)]"
        aria-label={`الجزء ${metadata?.juzNumber ?? '—'}، الحزب ${metadata?.hizbNumber ?? '—'}، الربع ${rubQuarter ?? '—'}`}
      >
        <span>جزء {metadata ? toArabicDigits(metadata.juzNumber) : '—'}</span>
        <span className="flex items-center gap-1">
          <span>حزب {metadata ? toArabicDigits(metadata.hizbNumber) : '—'}</span>
          <span className="inline-block h-[20px] w-[20px] [&_svg]:!h-[20px] [&_svg]:!w-[20px]"><RubDisc quarter={rubQuarter} /></span>
        </span>
      </div>
    </header>
  )
}
