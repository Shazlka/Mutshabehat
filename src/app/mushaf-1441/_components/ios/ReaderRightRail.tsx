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

function MenuIcon({ children }: { children: ReactNode }) {
  return <span aria-hidden="true" className="ms-auto text-base text-[var(--mushaf-brown)]">{children}</span>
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

  const rowClass = 'flex min-h-11 w-full items-center gap-2 rounded-xl px-3 py-2 text-start text-sm font-bold text-[var(--mushaf-ink)] hover:bg-[var(--qiraat-badge-fill)] active:opacity-80 disabled:opacity-45'

  const railContent = (
    <div
      dir="rtl"
      role="toolbar"
      aria-label="أدوات قارئ المصحف"
      style={{ width }}
      className={`flex flex-col items-stretch justify-center gap-2 px-1.5 py-2 text-[var(--mushaf-ink)] select-none transition-all duration-200 ${
        floating ? 'rounded-2xl' : 'h-full border-l-[0.5px] border-[var(--mushaf-rule-soft)] bg-[var(--mushaf-desk)]'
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
            className={`ios-rail-glass flex min-h-[54px] w-full flex-col items-center justify-center gap-1 rounded-2xl px-0.5 text-[10px] font-semibold leading-none transition-transform duration-150 active:scale-95 ${
              expanded ? 'ring-1 ring-[var(--mushaf-gold)]' : ''
            }`}
          >
            <FooterIcon id={item.id} filled={item.id === 'qiraat' && qiraatEnabled} />
            <span className="w-full truncate text-center">{item.label}</span>
          </button>
        )
      })}
    </div>
  )

  return (
    <>
      {floating ? (
        <div
          className="pointer-events-none fixed inset-y-0 right-2 z-40 flex items-center"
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
          className="phone-chrome-surface fixed top-1/2 z-50 w-[min(268px,calc(100vw-110px))] -translate-y-1/2 rounded-2xl border p-1.5 shadow-[0_14px_38px_color-mix(in_srgb,var(--mushaf-ink)_22%,transparent)]"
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
                  <MenuIcon>
                    {row.id === 'toggle'
                      ? row.checked ? '✓' : ''
                      : row.id === 'filter'
                        ? '☷'
                        : row.id === 'legend'
                          ? '◐'
                          : row.id === 'pageSummary'
                            ? '▤'
                            : row.id === 'search'
                              ? '⌕'
                              : '☰'}
                  </MenuIcon>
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
                  <MenuIcon>
                    {row.id === 'mutshabehat'
                      ? '◫'
                      : row.id === 'memorization'
                        ? '▣'
                        : row.id === 'recitation'
                          ? '🎙'
                          : '☷'}
                  </MenuIcon>
                </button>
              ))}
        </div>
      ) : null}
    </>
  )
}
