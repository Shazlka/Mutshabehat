'use client'

import { useEffect, useRef, useState, type ReactNode } from 'react'
import type { FeatureName } from '../../_features/host/QiraatFeaturesHost'
import { PHONE_MEMORIZATION_READY } from '../phone/flags'
import {
  morePopoverRows,
  phoneFooterItems,
  qiraatPopoverRows,
  type PhoneFooterItemId,
  type QiraatPopoverRowId,
} from '../phone/models'
import { FooterIcon } from '../phone/PhoneFooterBar'

type OpenMenu = 'qiraat' | 'more' | null

interface ReaderRightRailProps {
  visible: boolean
  floating: boolean
  width: number
  qiraatEnabled: boolean
  farshOnly: boolean
  filterName: string
  onOpenIndex: () => void
  onOpenSearch: () => void
  onOpenBookmarks: () => void
  onToggleQiraat: () => void
  onOpenQiraatFeature: (feature: FeatureName) => void
  onOpenMutshabehat: () => void
  onOpenMemorization: () => void
  onOpenRecitation: () => void
  onOpenMutoon: () => void
  onOpenSettings: () => void
  onSwipeTurn: (direction: 1 | -1) => void
  onPopoverOpenChange?: (open: boolean) => void
}

function featureFor(row: QiraatPopoverRowId): FeatureName | null {
  if (row === 'filter') return 'readerPicker'
  if (row === 'legend') return 'legend'
  if (row === 'pageSummary') return 'pageSummary'
  if (row === 'search') return 'search'
  if (row === 'usulIndex') return 'usulIndex'
  return null
}

type IconName = 'check' | 'filter' | 'palette' | 'summary' | 'search' | 'usul' | 'layers' | 'book' | 'mic' | 'library'
const ICONS: Record<IconName, ReactNode> = {
  check: <path d="m4 12.5 5.2 5.3L20 6.5" />,
  filter: <><circle cx="12" cy="12" r="9.5" /><path d="M7.5 9.5h9M8.8 12.5h6.4M10.3 15.5h3.4" /></>,
  palette: <><path d="M12 3a9 9 0 1 0 0 18c1.4 0 2-.9 2-1.8 0-1.2-.9-1.4-.9-2.5 0-.9.7-1.5 1.7-1.5H17a4 4 0 0 0 4-4C21 6.7 17 3 12 3Z" /><circle cx="7.5" cy="11" r="1.1" fill="currentColor" stroke="none" /><circle cx="10" cy="7.3" r="1.1" fill="currentColor" stroke="none" /><circle cx="14.5" cy="7.3" r="1.1" fill="currentColor" stroke="none" /></>,
  summary: <><rect x="3" y="4.5" width="18" height="15" rx="2.5" /><path d="M7 9h10M7 12h10M7 15h6" /></>,
  search: <><circle cx="10.5" cy="10.5" r="6.5" /><path d="m15.5 15.5 5 5" /></>,
  usul: <path d="M4 20V5.5M8 20V9M12 20V4M16.5 20l-1-14.5M20.5 20l-2.3-13" />,
  layers: <><path d="m12 3 9 5-9 5-9-5 9-5Z" fill="currentColor" /><path d="m3 12.5 9 5 9-5M3 16.5l9 5 9-5" /></>,
  book: <path d="M6 3h12a1 1 0 0 1 1 1v14.5a1 1 0 0 1-1 1H7a2 2 0 0 0 0 2h11M6 3a2 2 0 0 0-2 2v14.5A2 2 0 0 0 6 21" fill="currentColor" />,
  mic: <><rect x="9" y="3" width="6" height="11" rx="3" fill="currentColor" /><path d="M5.5 11a6.5 6.5 0 0 0 13 0M12 17.5V21" /></>,
  library: <path d="M4 4h3v16H4zM9 7h3v13H9zM14.2 6l2.9-.7 3.2 13.8-2.9.7z" fill="currentColor" />,
}
function MenuIcon({ name }: { name: IconName }) {
  return (
    <svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" className="ms-auto h-[34px] w-[34px] shrink-0 text-[var(--mushaf-ink)]">
      {ICONS[name]}
    </svg>
  )
}

/**
 * Exact port of iOS `ReaderActionRail.swift`:
 * Vertical 6-item Liquid Glass action rail on the physical right edge in landscape.
 * On iPhone Duo unfolded landscape (`floating: true`), floats neatly along the right edge
 * so both spread pages fill the display cleanly.
 */
export function ReaderRightRail({
  visible,
  floating,
  width,
  qiraatEnabled,
  farshOnly,
  filterName,
  onOpenIndex,
  onOpenSearch,
  onOpenBookmarks,
  onToggleQiraat,
  onOpenQiraatFeature,
  onOpenMutshabehat,
  onOpenMemorization,
  onOpenRecitation,
  onOpenMutoon,
  onOpenSettings,
  onSwipeTurn,
  onPopoverOpenChange,
}: ReaderRightRailProps) {
  const [openMenu, setOpenMenu] = useState<OpenMenu>(null)
  const dragStartRef = useRef<{ x: number; y: number } | null>(null)
  const menuRef = useRef<HTMLDivElement>(null)

  const setMenu = (next: OpenMenu) => {
    setOpenMenu(next)
    onPopoverOpenChange?.(next !== null)
  }

  useEffect(() => {
    if (!openMenu) return
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setMenu(null)
    }
    const onPointerDown = (e: PointerEvent) => {
      if (menuRef.current && !menuRef.current.contains(e.target as Node)) {
        const target = e.target as HTMLElement
        if (!target.closest('[data-rail-menu-trigger="true"]')) {
          setMenu(null)
        }
      }
    }
    window.addEventListener('keydown', onKey)
    window.addEventListener('pointerdown', onPointerDown)
    return () => {
      window.removeEventListener('keydown', onKey)
      window.removeEventListener('pointerdown', onPointerDown)
    }
  }, [openMenu])

  const closeAnd = (action: () => void) => {
    setMenu(null)
    window.setTimeout(action, 0)
  }

  const handleItem = (id: PhoneFooterItemId) => {
    if (id === 'index') closeAnd(onOpenIndex)
    else if (id === 'search') closeAnd(onOpenSearch)
    else if (id === 'bookmarks') closeAnd(onOpenBookmarks)
    else if (id === 'settings') closeAnd(onOpenSettings)
    else if (id === 'qiraat') setMenu(openMenu === 'qiraat' ? null : 'qiraat')
    else if (id === 'more') setMenu(openMenu === 'more' ? null : 'more')
  }

  const rowClass = 'ios-popover-row flex min-h-[81px] w-full items-center gap-3 px-1 text-start text-[23px] font-semibold text-[var(--mushaf-ink)] active:opacity-70 disabled:opacity-45'

  const railContent = (
    <div
      dir="rtl"
      role="toolbar"
      aria-label="أدوات قارئ المصحف"
      style={{ width }}
      className={`flex flex-col items-stretch justify-center ${width < 100 ? 'gap-[6px] px-[6px] py-1' : 'gap-[9px] ps-0 pe-[8px] py-2'} text-[var(--mushaf-ink)] select-none transition-all duration-200 ${
        floating ? 'rounded-2xl' : 'h-full bg-[var(--mushaf-desk)]'
      } ${visible ? 'translate-x-0 opacity-100' : 'pointer-events-none translate-x-4 opacity-0'}`}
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
    >
      {phoneFooterItems(qiraatEnabled).map((item) => {
        const isMenu = item.id === 'qiraat' || item.id === 'more'
        const expanded = openMenu === item.id
        return (
          <button
            key={item.id}
            type="button"
            data-rail-menu-trigger={isMenu ? 'true' : undefined}
            aria-label={item.value ? `${item.label}، ${item.value}` : item.label}
            aria-pressed={item.id === 'qiraat' ? qiraatEnabled : undefined}
            aria-haspopup={isMenu ? 'menu' : undefined}
            aria-expanded={isMenu ? expanded : undefined}
            onClick={() => handleItem(item.id)}
            className={`ios-rail-glass flex w-full flex-col items-center justify-center px-0.5 font-medium leading-none [&_svg]:[stroke-width:2] transition-transform ${width < 100 ? 'min-h-[56px] gap-[4px] rounded-[16px] text-[11px] [&_svg]:h-[22px] [&_svg]:w-[22px]' : 'min-h-[77px] gap-[9px] rounded-[34px] text-[15px] [&_svg]:h-[34px] [&_svg]:w-[34px]'} duration-150 active:scale-95 ${
              expanded ? 'ring-1 ring-[var(--mushaf-gold)]' : ''
            }`}
          >
            <FooterIcon id={item.id} filled={item.id === 'qiraat' && qiraatEnabled} />
            <span className="w-full whitespace-nowrap text-center">{item.label}</span>
          </button>
        )
      })}
    </div>
  )

  return (
    <>
      {floating ? (
        <div
          className="pointer-events-none fixed inset-y-0 right-[8px] z-40 flex items-center"
          style={{ paddingRight: 'env(safe-area-inset-right, 0px)' }}
        >
          <div className={visible ? 'pointer-events-auto' : 'pointer-events-none'}>
            {railContent}
          </div>
        </div>
      ) : (
        railContent
      )}

      {/* Side popover menu opening to the left of the right rail (matches iOS ReaderActionRail.menuArrowEdge) */}
      {openMenu ? (
        <div
          ref={menuRef}
          dir="rtl"
          role="menu"
          aria-label={openMenu === 'qiraat' ? 'قائمة القراءات' : 'قائمة المزيد'}
          style={{
            right: `calc(${width + (floating ? 16 : 8)}px + env(safe-area-inset-right, 0px))`,
          }}
          className="ios-popover-glass fixed bottom-[100px] z-50 w-[min(455px,calc(100vw-130px))] rounded-[42px] px-[26px] py-[10px] shadow-[0_18px_50px_color-mix(in_srgb,var(--mushaf-ink)_20%,transparent)]"
        >
          {openMenu === 'qiraat'
            ? qiraatPopoverRows({ enabled: qiraatEnabled, farshOnly, filterName }).map((row) => (
                <button
                  key={row.id}
                  type="button"
                  role={row.id === 'toggle' ? 'menuitemcheckbox' : 'menuitem'}
                  aria-checked={row.id === 'toggle' ? row.checked : undefined}
                  disabled={row.disabled}
                  onClick={() =>
                    closeAnd(() => {
                      if (row.id === 'toggle') onToggleQiraat()
                      else {
                        const feature = featureFor(row.id)
                        if (feature) onOpenQiraatFeature(feature)
                      }
                    })
                  }
                  className={rowClass}
                >
                  <span>{row.label}</span>
                  <MenuIcon name={row.id === 'toggle' ? 'check' : row.id === 'filter' ? 'filter' : row.id === 'legend' ? 'palette' : row.id === 'pageSummary' ? 'summary' : row.id === 'search' ? 'search' : 'usul'} />
                </button>
              ))
            : morePopoverRows(PHONE_MEMORIZATION_READY).map((row) => (
                <button
                  key={row.id}
                  type="button"
                  role="menuitem"
                  disabled={row.disabled}
                  onClick={() =>
                    closeAnd(() => {
                      if (row.id === 'mutshabehat') onOpenMutshabehat()
                      else if (row.id === 'memorization') onOpenMemorization()
                      else if (row.id === 'recitation') onOpenRecitation()
                      else if (row.id === 'mutoon') onOpenMutoon()
                    })
                  }
                  className={rowClass}
                >
                  <span>{row.label}</span>
                  <MenuIcon name={row.id === 'mutshabehat' ? 'layers' : row.id === 'memorization' ? 'book' : row.id === 'recitation' ? 'mic' : 'library'} />
                </button>
              ))}
        </div>
      ) : null}
    </>
  )
}
