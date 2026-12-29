'use client'

import { toArabicDigits } from '@/lib/reading-view'

interface AyahBookmarkDialogProps {
  target: {
    surahNumber: number
    surahName: string
    ayahNumber: number
    pageNumber: number
  } | null
  isAyahBookmarked: boolean
  isPageBookmarked: boolean
  onToggleAyahBookmark: () => void
  onTogglePageBookmark: () => void
  onUpdateMemorization?: () => void
  onClose: () => void
}

/**
 * Exact port of iOS `ReaderView.swift` `.confirmationDialog("خيارات الفواصل")`
 * shown on long-press of any ayah on the Mushaf page.
 */
export function AyahBookmarkDialog({
  target,
  isAyahBookmarked,
  isPageBookmarked,
  onToggleAyahBookmark,
  onTogglePageBookmark,
  onUpdateMemorization,
  onClose,
}: AyahBookmarkDialogProps) {
  if (!target) return null

  return (
    <div
      dir="rtl"
      role="dialog"
      aria-modal="true"
      aria-label="خيارات الفواصل"
      className="fixed inset-0 z-[90] flex items-end justify-center bg-black/45 p-3 pb-[max(14px,env(safe-area-inset-bottom))] sm:items-center"
      onClick={(e) => {
        if (e.target === e.currentTarget) onClose()
      }}
    >
      <div className="w-full max-w-sm space-y-2">
        <div className="phone-chrome-surface overflow-hidden rounded-2xl border border-[var(--qiraat-card-stroke)] text-center shadow-2xl">
          <div className="border-b border-[var(--mushaf-rule-soft)] px-4 py-3">
            <p className="text-xs font-bold text-[var(--mushaf-brown)]">خيارات الفواصل</p>
            <p className="mt-0.5 text-sm font-black text-[var(--mushaf-ink)]">
              {`${target.surahName} - آية ${toArabicDigits(target.ayahNumber)} (صفحة ${toArabicDigits(target.pageNumber)})`}
            </p>
          </div>
          <div className="divide-y divide-[var(--mushaf-rule-soft)]">
            <button
              type="button"
              onClick={() => { onToggleAyahBookmark(); onClose() }}
              className="flex min-h-13 w-full items-center justify-center px-4 text-base font-bold text-[var(--app-info)] active:bg-[var(--mushaf-rule-soft)]/40"
            >
              {isAyahBookmarked ? 'إزالة فاصل الآية' : 'حفظ فاصل للآية'}
            </button>
            <button
              type="button"
              onClick={() => { onTogglePageBookmark(); onClose() }}
              className="flex min-h-13 w-full items-center justify-center px-4 text-base font-bold text-[var(--app-info)] active:bg-[var(--mushaf-rule-soft)]/40"
            >
              {isPageBookmarked ? 'إزالة فاصل الصفحة' : 'حفظ فاصل للصفحة'}
            </button>
            {onUpdateMemorization ? (
              <button
                type="button"
                onClick={() => { onUpdateMemorization(); onClose() }}
                className="flex min-h-13 w-full items-center justify-center px-4 text-base font-bold text-[var(--app-progress)] active:bg-[var(--mushaf-rule-soft)]/40"
              >
                تحديث حالة الحفظ للصفحة
              </button>
            ) : null}
          </div>
        </div>

        <button
          type="button"
          onClick={onClose}
          className="phone-chrome-surface flex min-h-13 w-full items-center justify-center rounded-2xl border border-[var(--qiraat-card-stroke)] text-base font-black text-[var(--mushaf-ink)] shadow-xl active:opacity-80"
        >
          إلغاء
        </button>
      </div>
    </div>
  )
}
