'use client'

import { useState } from 'react'
import { MUSHAF_APPEARANCES, type MushafAppearance } from '../mushafTheme'
import { SURAH_BANNER_STYLES, type SurahBannerStyleId } from '../surahBannerStyle'
import { SurahBanner } from '../SurahBanner'
import type { LandscapeViewMode, PageTurnStyleMode } from '../readerLayout'
import { toggleUsulCategory, usulCategoryOptions, type QiraatUsulPrefs } from '../../../../../packages/qiraat-core/features/preferences'
import type { QiraatRuling } from '../../../../../packages/qiraat-core/types'
import { toArabicDigits } from '@/lib/reading-view'

interface IosSettingsSheetProps {
  open: boolean
  onClose: () => void
  appearance: MushafAppearance
  systemPrefersDark: boolean
  onChangeAppearance: (next: MushafAppearance) => void
  bannerStyle: SurahBannerStyleId
  onChangeBannerStyle: (next: SurahBannerStyleId) => void
  pageTurnStyle: PageTurnStyleMode
  onChangePageTurnStyle: (next: PageTurnStyleMode) => void
  landscapeView: LandscapeViewMode
  onChangeLandscapeView: (next: LandscapeViewMode) => void
  supportsLandscapeOption: boolean
  keepScreenAwake: boolean
  onToggleKeepScreenAwake: (next: boolean) => void
  autoHidesFooter: boolean
  onToggleAutoHidesFooter: (next: boolean) => void
  qiraatEnabled: boolean
  onToggleQiraat: (next: boolean) => void
  filterName: string
  onOpenReaderPicker: () => void
  usulPrefs: QiraatUsulPrefs
  loadedRulings: readonly QiraatRuling[]
  onUpdateUsulPrefs: (next: QiraatUsulPrefs) => void
  showSubcategory: boolean
  onToggleShowSubcategory: (next: boolean) => void
  memoShowsBannerMark: boolean
  onToggleMemoBannerMark: (next: boolean) => void
  memoShowsAyahMarker: boolean
  onToggleMemoAyahMarker: (next: boolean) => void
  onOpenStatistics: () => void
  onOpenBookmarks: () => void
  onOpenMemorization: () => void
}

function IosToggle({ checked, onChange, label, disabled = false }: {
  checked: boolean
  onChange: (next: boolean) => void
  label: string
  disabled?: boolean
}) {
  return (
    <button
      type="button"
      role="switch"
      aria-checked={checked}
      disabled={disabled}
      onClick={() => onChange(!checked)}
      className="flex min-h-12 w-full items-center justify-between gap-3 px-4 py-2.5 text-start text-sm font-semibold text-[var(--mushaf-ink)] disabled:opacity-45"
    >
      <span className="flex-1">{label}</span>
      <span
        aria-hidden="true"
        className="relative inline-flex h-7 w-12 shrink-0 items-center rounded-full transition-colors duration-200"
        style={{ background: checked ? '#34C759' : 'rgba(120,120,128,0.32)' }}
      >
        <span
          className={`inline-block size-6 rounded-full bg-white shadow-sm transition-transform duration-200 ${
            checked ? '-translate-x-5' : '-translate-x-0.5'
          }`}
        />
      </span>
    </button>
  )
}

const ACKNOWLEDGEMENTS: readonly string[] = [
  "نص المصحف وخطوط صفحاته (QCF V2) وخط «KFGQPC Uthmanic Script HAFS»: مجمع الملك فهد لطباعة المصحف الشريف، المدينة المنورة. حقوق الخطوط محفوظة للمجمع.",
  "بيانات الكلمات وتخطيط الصفحات وخطوط الصفحات عبر Quran Foundation (Quran.com). Quran data provided by Quran.Foundation.",
  "متن الشاطبية «حرز الأماني ووجه التهاني» للإمام الشاطبي (ت ٥٩٠هـ)، ومتنا «الدرة المضية» و«طيبة النشر» للإمام ابن الجزري (ت ٨٣٣هـ)، من نسخة المكتبة الشاملة (shamela.ws).",
  "شرحا «الوافي» لعبد الفتاح القاضي و«الهادي» لمحمد سالم محيسن."
]

function SectionCard({ title, children }: { title?: string; children: React.ReactNode }) {
  return (
    <section className="space-y-1.5">
      {title ? <h3 className="px-3 text-xs font-bold text-[var(--mushaf-brown)]">{title}</h3> : null}
      <div className="divide-y divide-[var(--mushaf-rule-soft)] overflow-hidden rounded-[20px] bg-[color-mix(in_srgb,white_55%,var(--qiraat-card-fill))]">
        {children}
      </div>
    </section>
  )
}

/**
 * Exact port of iOS `ReaderSettingsView.swift` («الإعدادات»):
 * Grouped iOS Form with Reading & Khatma, Ten Qira'at (with Usul categories),
 * Preferences (5 iOS Appearances, 6 Surah Banner Styles with live preview, Page Turn style,
 * Landscape Reading/Learning view), and Memorization toggles.
 */
export function IosSettingsSheet(props: IosSettingsSheetProps) {
  const [subpage, setSubpage] = useState<'main' | 'appearance' | 'banner' | 'usul'>('main')

  if (!props.open) return null

  const categories = usulCategoryOptions(props.loadedRulings)
  const hiddenCount = props.usulPrefs.disabledCategories.length
  const currentAppearanceLabel = MUSHAF_APPEARANCES.find((a) => a.id === props.appearance)?.nameAr ?? 'تلقائي'
  const currentBannerLabel = SURAH_BANNER_STYLES.find((b) => b.id === props.bannerStyle)?.nameAr ?? 'الأزرق الملكي والذهبي'

  const closeAll = () => {
    setSubpage('main')
    props.onClose()
  }

  return (
    <div
      dir="rtl"
      role="dialog"
      aria-modal="true"
      aria-label="الإعدادات"
      className="fixed inset-0 z-[80] flex items-end justify-center bg-black/35 sm:items-start sm:p-0"
      onClick={(e) => {
        if (e.target === e.currentTarget) closeAll()
      }}
    >
      <div className="ios-settings-sheet flex max-h-[90dvh] w-full max-w-lg flex-col overflow-hidden rounded-t-[28px] bg-[color-mix(in_srgb,#7c7c8a_9%,var(--mushaf-paper))] text-[var(--mushaf-ink)] shadow-2xl sm:mt-[10px] sm:max-h-none sm:h-[calc(100dvh-10px)] sm:max-w-[900px] sm:rounded-b-none sm:rounded-t-[46px]">
        {/* Drag indicator */}
        <div className="flex justify-center pt-2" aria-hidden="true">
          <span className="h-[5px] w-[66px] rounded-full bg-[color-mix(in_srgb,var(--mushaf-ink)_28%,transparent)]" />
        </div>

        {/* Navigation bar */}
        <header className="ios-settings-head flex h-13 shrink-0 items-center justify-between px-4">
          {subpage !== 'main' ? (
            <button
              type="button"
              onClick={() => setSubpage('main')}
              className="min-h-10 rounded-lg px-2 text-sm font-bold text-[var(--app-info)]"
            >
              ‹ الإعدادات
            </button>
          ) : (
            <span className="w-14" />
          )}
          <h2 className="text-base font-black text-[var(--mushaf-ink)]">
            {subpage === 'main'
              ? 'الإعدادات'
              : subpage === 'appearance'
                ? 'المظهر'
                : subpage === 'banner'
                  ? 'شكل ترويسة السورة'
                  : 'أبواب الأصول'}
          </h2>
          <button
            type="button"
            onClick={closeAll}
            className="min-h-10 rounded-full bg-[color-mix(in_srgb,var(--qiraat-card-fill)_85%,transparent)] px-5 text-sm font-black text-[var(--mushaf-ink)] shadow-[0_1px_8px_rgba(0,0,0,0.12)] ring-1 ring-[color-mix(in_srgb,var(--mushaf-ink)_10%,transparent)]"
          >
            تم
          </button>
        </header>

        {/* Scrollable body */}
        <div className="ios-settings-body flex-1 space-y-5 overflow-y-auto p-4 pb-[max(24px,env(safe-area-inset-bottom))]">
          {subpage === 'main' ? (
            <>
              <SectionCard title="قراءة القرآن والختمة">
                <button
                  type="button"
                  onClick={() => { closeAll(); props.onOpenStatistics() }}
                  className="flex min-h-12 w-full items-center justify-between px-4 py-2.5 text-sm font-semibold"
                >
                  <span>إحصائيات القراءة والختمة</span>
                  <span className="text-[var(--mushaf-brown)]">‹</span>
                </button>
                <button
                  type="button"
                  onClick={() => { closeAll(); props.onOpenBookmarks() }}
                  className="flex min-h-12 w-full items-center justify-between px-4 py-2.5 text-sm font-semibold"
                >
                  <span>الفواصل والعلامات</span>
                  <span className="text-[var(--mushaf-brown)]">‹</span>
                </button>
                <IosToggle
                  label="إبقاء الشاشة مضاءة أثناء القراءة"
                  checked={props.keepScreenAwake}
                  onChange={props.onToggleKeepScreenAwake}
                />
                <IosToggle
                  label="إخفاء الشريط السفلي تلقائيًا بعد ١٠ ثوانٍ"
                  checked={props.autoHidesFooter}
                  onChange={props.onToggleAutoHidesFooter}
                />
              </SectionCard>

              <SectionCard title="القراءات العشر">
                <IosToggle
                  label="إظهار علامات القراءات"
                  checked={props.qiraatEnabled}
                  onChange={props.onToggleQiraat}
                />
                <button
                  type="button"
                  disabled={!props.qiraatEnabled}
                  onClick={() => { closeAll(); props.onOpenReaderPicker() }}
                  className="flex min-h-12 w-full items-center justify-between gap-2 px-4 py-2.5 text-sm font-semibold disabled:opacity-45"
                >
                  <span>اختيار القارئ أو الراوي</span>
                  <span className="flex items-center gap-1.5 text-xs text-[var(--mushaf-brown)]">
                    <span>{props.filterName}</span>
                    <span>‹</span>
                  </span>
                </button>
                <IosToggle
                  label="فرش الحروف فقط (إخفاء الأصول)"
                  checked={props.usulPrefs.farshOnly}
                  disabled={!props.qiraatEnabled}
                  onChange={(farshOnly) => props.onUpdateUsulPrefs({ ...props.usulPrefs, farshOnly })}
                />
                <IosToggle
                  label="إظهار التصنيف الفرعي في بطاقة الفرش"
                  checked={props.showSubcategory}
                  disabled={!props.qiraatEnabled}
                  onChange={props.onToggleShowSubcategory}
                />
                <button
                  type="button"
                  disabled={!props.qiraatEnabled || props.usulPrefs.farshOnly}
                  onClick={() => setSubpage('usul')}
                  className="flex min-h-12 w-full items-center justify-between gap-2 px-4 py-2.5 text-sm font-semibold disabled:opacity-45"
                >
                  <span>أبواب الأصول</span>
                  <span className="flex items-center gap-1.5 text-xs text-[var(--mushaf-brown)]">
                    {hiddenCount > 0 ? <span>{`${toArabicDigits(hiddenCount)} مخفية`}</span> : null}
                    <span>‹</span>
                  </span>
                </button>
              </SectionCard>

              <SectionCard title="التفضيلات">
                <button
                  type="button"
                  onClick={() => setSubpage('appearance')}
                  className="flex min-h-12 w-full items-center justify-between gap-2 px-4 py-2.5 text-sm font-semibold"
                >
                  <span>المظهر</span>
                  <span className="flex items-center gap-1.5 text-xs text-[var(--mushaf-brown)]">
                    <span>{currentAppearanceLabel}</span>
                    <span>‹</span>
                  </span>
                </button>

                <button
                  type="button"
                  onClick={() => setSubpage('banner')}
                  className="flex min-h-12 w-full items-center justify-between gap-2 px-4 py-2.5 text-sm font-semibold"
                >
                  <span>شكل ترويسة السورة</span>
                  <span className="flex items-center gap-1.5 text-xs text-[var(--mushaf-brown)]">
                    <span>{currentBannerLabel}</span>
                    <span>‹</span>
                  </span>
                </button>

                {/* Page turn style: تقليب / انزلاق */}
                <div className="flex min-h-12 items-center justify-between gap-3 px-4 py-2.5">
                  <span className="text-sm font-semibold">طريقة تقليب الصفحة</span>
                  <div className="flex rounded-xl border border-[var(--mushaf-rule-soft)] p-0.5 text-xs font-bold">
                    {(['curl', 'slide'] as const).map((mode) => (
                      <button
                        key={mode}
                        type="button"
                        onClick={() => props.onChangePageTurnStyle(mode)}
                        className={`rounded-lg px-3 py-1.5 transition-colors ${
                          props.pageTurnStyle === mode
                            ? 'bg-[var(--mushaf-ink)] text-[var(--mushaf-paper)]'
                            : 'text-[var(--mushaf-brown)]'
                        }`}
                      >
                        {mode === 'curl' ? 'تقليب' : 'انزلاق'}
                      </button>
                    ))}
                  </div>
                </div>

                <p className="px-4 py-2 text-xs leading-5 text-[var(--mushaf-brown)]">
                  التقليب كصفحة الكتاب، والانزلاق يحرّك الصفحة جانبًا. الصفحتان المتقابلتان تُقلَّبان دائمًا. ومع تقليل الحركة تنزلق الصفحة المفردة دائمًا.
                </p>

                {/* Landscape view: قراءة (2 pages) / تعلّم (1 page + Qiraat sidebar) */}
                {props.supportsLandscapeOption ? (
                  <div className="flex min-h-12 items-center justify-between gap-3 px-4 py-2.5">
                    <span className="text-sm font-semibold">العرض الأفقي</span>
                    <div className="flex rounded-xl border border-[var(--mushaf-rule-soft)] p-0.5 text-xs font-bold">
                      {(['reading', 'learning'] as const).map((mode) => (
                        <button
                          key={mode}
                          type="button"
                          onClick={() => props.onChangeLandscapeView(mode)}
                          className={`rounded-lg px-3 py-1.5 transition-colors ${
                            props.landscapeView === mode
                              ? 'bg-[var(--mushaf-ink)] text-[var(--mushaf-paper)]'
                              : 'text-[var(--mushaf-brown)]'
                          }`}
                        >
                          {mode === 'reading' ? 'قراءة' : 'تعلّم'}
                        </button>
                      ))}
                    </div>
                  </div>
                ) : null}
                {props.supportsLandscapeOption ? (
                  <p className="px-4 py-2 text-xs leading-5 text-[var(--mushaf-brown)]">
                    القراءة: صفحتان متقابلتان. التعلّم: صفحة واحدة، وقراءات الكلمة التي تضغطها في شريط جانبي.
                  </p>
                ) : null}
              </SectionCard>

              <SectionCard title="حفظ القرآن">
                <button
                  type="button"
                  onClick={() => { closeAll(); props.onOpenMemorization() }}
                  className="flex min-h-12 w-full items-center justify-between px-4 py-2.5 text-sm font-semibold"
                >
                  <span>لوحة الحفظ والمراجعة</span>
                  <span className="text-[var(--mushaf-brown)]">‹</span>
                </button>
                <IosToggle
                  label="إظهار حالة الحفظ في الشريط العلوي"
                  checked={props.memoShowsBannerMark}
                  onChange={props.onToggleMemoBannerMark}
                />
                <IosToggle
                  label="إظهار حالة الحفظ على المصحف"
                  checked={props.memoShowsAyahMarker}
                  onChange={props.onToggleMemoAyahMarker}
                />
              </SectionCard>

              <SectionCard title="الخصوصية والدعم">
                <a
                  href="https://mutshabehat-v2.vercel.app/privacy"
                  target="_blank"
                  rel="noopener noreferrer"
                  className="flex min-h-12 items-center justify-between px-4 py-2.5 text-sm font-semibold"
                >
                  <span>سياسة الخصوصية</span>
                  <span className="text-xs text-[var(--mushaf-brown)]">يفتح في المتصفح</span>
                </a>
                <a
                  href="https://mutshabehat-v2.vercel.app/support"
                  target="_blank"
                  rel="noopener noreferrer"
                  className="flex min-h-12 items-center justify-between px-4 py-2.5 text-sm font-semibold"
                >
                  <span>الدعم</span>
                  <span className="text-xs text-[var(--mushaf-brown)]">يفتح في المتصفح</span>
                </a>
              </SectionCard>

              <SectionCard>
                <details className="group">
                  <summary className="flex min-h-12 cursor-pointer list-none items-center justify-between px-4 py-2.5 text-sm font-semibold">
                    <span>شكر وتراخيص</span>
                    <span aria-hidden className="text-[var(--mushaf-brown)] transition-transform group-open:rotate-90">‹</span>
                  </summary>
                  <div className="space-y-3 px-4 pb-4 text-xs leading-6 text-[var(--mushaf-brown)]">
                    {ACKNOWLEDGEMENTS.map((item) => <p key={item}>{item}</p>)}
                  </div>
                </details>
              </SectionCard>

              <SectionCard title="معلومات">
                <div className="flex min-h-11 items-center justify-between px-4 py-2 text-sm">
                  <span className="font-semibold">الإصدار</span>
                  <span className="text-xs text-[var(--mushaf-brown)]">{process.env.NEXT_PUBLIC_APP_VERSION ?? 'Firebase PWA'}{typeof window !== 'undefined' ? ` · ${window.innerWidth}×${window.innerHeight}@${window.devicePixelRatio}` : ''}</span>
                </div>
              </SectionCard>
            </>
          ) : subpage === 'appearance' ? (
            <SectionCard title="اختر مظهر المصحف (مطابق لـ iOS)">
              {MUSHAF_APPEARANCES.map((opt) => {
                const selected = props.appearance === opt.id
                const isSysDark = opt.id === 'system' && props.systemPrefersDark
                const bg = isSysDark ? 'rgb(11% 10.5% 9%)' : opt.previewBg
                const border = isSysDark ? '#5A5036' : opt.previewBorder
                const text = isSysDark ? 'rgb(92% 91% 86%)' : opt.previewText
                const accent = isSysDark ? 'rgb(88% 75% 42%)' : opt.previewAccent
                return (
                  <button
                    key={opt.id}
                    type="button"
                    onClick={() => props.onChangeAppearance(opt.id)}
                    className="flex min-h-16 w-full items-center gap-3 px-4 py-3 text-start"
                  >
                    <div
                      className="flex h-11 w-9 shrink-0 flex-col justify-between rounded-lg border p-1.5"
                      style={{ backgroundColor: bg, borderColor: border, color: text }}
                      aria-hidden="true"
                    >
                      <span className="h-1 w-full rounded-full" style={{ backgroundColor: accent }} />
                      <span className="text-center text-[10px] font-bold leading-none">بسم</span>
                      <span className="h-0.5 w-4 self-center rounded-full opacity-50" style={{ backgroundColor: text }} />
                    </div>
                    <div className="min-w-0 flex-1">
                      <p className="text-sm font-black">{opt.nameAr}</p>
                      <p className="text-xs text-[var(--mushaf-brown)]">
                        {opt.id === 'system' ? 'يتبع مظهر الجهاز تلقائيًا' : 'ألوان مطابقة لتطبيق قراءات على iOS'}
                      </p>
                    </div>
                    {selected ? <span className="text-lg font-black text-[var(--app-progress)]">✓</span> : null}
                  </button>
                )
              })}
            </SectionCard>
          ) : subpage === 'banner' ? (
            <SectionCard title="ترويسات السور">
              {SURAH_BANNER_STYLES.map((opt) => {
                const selected = props.bannerStyle === opt.id
                return (
                  <button
                    key={opt.id}
                    type="button"
                    onClick={() => props.onChangeBannerStyle(opt.id)}
                    className="flex w-full flex-col gap-2 px-4 py-3 text-start"
                  >
                    <div className="flex w-full items-center justify-between">
                      <span className="text-sm font-bold">{opt.nameAr}</span>
                      {selected ? <span className="text-base font-black text-[var(--app-progress)]">✓</span> : null}
                    </div>
                    <div className="h-10 w-full">
                      <SurahBanner surahNumber={1} surahName="الفاتحة" ayahCount={7} style={opt.id} compact />
                    </div>
                  </button>
                )
              })}
            </SectionCard>
          ) : (
            <SectionCard title="أبواب الأصول المعروضة">
              {categories.map((cat) => {
                const shown = !props.usulPrefs.disabledCategories.includes(cat.code)
                return (
                  <IosToggle
                    key={cat.code}
                    label={cat.label}
                    checked={shown}
                    onChange={(nextShown) => {
                      props.onUpdateUsulPrefs(toggleUsulCategory(props.usulPrefs, cat.code, nextShown))
                    }}
                  />
                )
              })}
            </SectionCard>
          )}
        </div>
      </div>
    </div>
  )
}
