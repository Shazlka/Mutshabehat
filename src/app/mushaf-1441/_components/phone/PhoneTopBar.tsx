'use client'

import Link from 'next/link'
import { useReadingStore } from '@/lib/hooks/useReadingStore'
import { toArabicDigits } from '@/lib/reading-view'

import type { Mushaf1441PageMetadata } from '../../../../../packages/quran-data/mushaf1441/pageMetadata'

export function PhoneTopBar(props: {
  metadata: Mushaf1441PageMetadata | null
  pageNumber: number
  qiraatEnabled: boolean
  filterName?: string
  filterColor?: string
  surahPickerOpen?: boolean
  onOpenSurahPicker: () => void
  onOpenReaderPicker: () => void
  onToggleChrome?: () => void
}) {
  const { metadata } = props
  const { activeKhatma, loading } = useReadingStore()
  const percent = Math.max(0, Math.min(100, activeKhatma?.percentComplete ?? 0))
  const rubQuarter = metadata ? ((metadata.rubInJuz - 1) % 4) + 1 : null
  const rubDisc = rubQuarter ? ['◔', '◑', '◕', '●'][rubQuarter - 1] : '○'
  return (
    <header
      className="mushaf-reader-header hidden h-[52px] shrink-0 items-center justify-between gap-1.5 border-b-[0.5px] border-[var(--mushaf-rule-soft)] bg-[var(--mushaf-desk)] px-2.5 text-[var(--mushaf-ink)] max-md:flex md:hidden"
      aria-label="معلومات الصفحة"
      onClick={event => { if (!(event.target as HTMLElement).closest('button,a')) props.onToggleChrome?.() }}
    >
      <div className="flex min-w-0 flex-1 items-center gap-1.5">
        <span className="shrink-0 text-[18px] font-bold tabular-nums" aria-label={`صفحة ${props.pageNumber}`}>{toArabicDigits(props.pageNumber)}</span>
        <button
          type="button"
          onClick={props.onOpenSurahPicker}
          aria-haspopup="dialog"
          aria-expanded={props.surahPickerOpen}
          className="min-h-11 min-w-0 truncate rounded-lg text-start text-[19px] font-black leading-none text-[var(--mushaf-ink)]"
        >
          {metadata?.surahNames.join(' · ') ?? 'مصحف المدينة'}
        </button>
      </div>
      {props.qiraatEnabled && props.filterName && props.filterColor ? (
        <button
          type="button"
          onClick={props.onOpenReaderPicker}
          aria-label={`القراءات العشر: ${props.filterName}`}
          className="min-h-11 max-w-[5.5rem] shrink-0 truncate rounded-full border px-2 py-0.5 text-xs font-bold text-[var(--mushaf-ink)]"
          style={{
            borderColor: props.filterColor,
            background: `color-mix(in srgb, ${props.filterColor} 18%, var(--qiraat-card-fill))`,
          }}
        >
          {props.filterName}
        </button>
      ) : null}
      <Link href="/reading" aria-label={loading ? 'الختمة' : `الختمة ${Math.round(percent)}٪`} className="phone-chrome-surface flex min-h-9 shrink-0 items-center gap-1 rounded-full px-2 text-xs font-semibold">
        <span className="grid size-5 place-items-center rounded-full" style={{background:`conic-gradient(var(--app-progress, #1A7340) ${percent}%, var(--mushaf-rule-soft) 0)`}} aria-hidden="true"><span className="size-3.5 rounded-full bg-[var(--mushaf-paper)]" /></span>
        <span>{loading ? '—' : `${toArabicDigits(Math.round(percent))}٪`}</span>
      </Link>
      <div
        className="shrink-0 text-end text-[13px] font-semibold leading-4 text-[var(--mushaf-brown)]"
        aria-label={`الجزء ${metadata?.juzNumber ?? '—'}، الحزب ${metadata?.hizbNumber ?? '—'}، الربع ${rubQuarter ?? '—'}`}
      >
        <span className="block">ج {metadata?.juzNumber ?? '—'}</span>
        <span className="flex items-center justify-end gap-1">
          <span aria-hidden="true" className="text-[13px] text-[var(--mushaf-gold)]">{rubDisc}</span>
          <span>ح {metadata?.hizbNumber ?? '—'}</span>
        </span>
      </div>
    </header>
  )
}
