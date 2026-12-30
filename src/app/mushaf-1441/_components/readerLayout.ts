'use client'

import { useEffect, useState } from 'react'

export type LandscapeViewMode = 'reading' | 'learning'
export type PageTurnStyleMode = 'curl' | 'slide'
export type ReaderLayoutMode = 'single' | 'spread' | 'learning'

export const LANDSCAPE_VIEW_STORAGE_KEY = 'mushaf:landscapeView:v1'
export const PAGE_TURN_STORAGE_KEY = 'mushaf:pageTurn:v1'

export function isLandscapeViewMode(value: unknown): value is LandscapeViewMode {
  return value === 'reading' || value === 'learning'
}

export function isPageTurnStyleMode(value: unknown): value is PageTurnStyleMode {
  return value === 'curl' || value === 'slide'
}

export function readLandscapeView(): LandscapeViewMode {
  if (typeof window === 'undefined') return 'reading'
  try {
    const stored = window.localStorage.getItem(LANDSCAPE_VIEW_STORAGE_KEY)
    if (isLandscapeViewMode(stored)) return stored
  } catch {
    // Ignore storage errors
  }
  return 'reading'
}

export function saveLandscapeView(mode: LandscapeViewMode): void {
  try {
    window.localStorage.setItem(LANDSCAPE_VIEW_STORAGE_KEY, mode)
  } catch {
    // Ignore storage errors
  }
}

export function readPageTurnStyle(): PageTurnStyleMode {
  if (typeof window === 'undefined') return 'curl'
  try {
    const stored = window.localStorage.getItem(PAGE_TURN_STORAGE_KEY)
    if (isPageTurnStyleMode(stored)) return stored
  } catch {
    // Ignore storage errors
  }
  return 'curl'
}

export function savePageTurnStyle(mode: PageTurnStyleMode): void {
  try {
    window.localStorage.setItem(PAGE_TURN_STORAGE_KEY, mode)
  } catch {
    // Ignore storage errors
  }
}

/**
 * Exact port of iOS MushafCore `Spread.isSpread(width:height:)`:
 * iPad / desktop landscape (`width >= 1024`) OR unfolded foldable display in landscape
 * (`width >= 820 && height >= 580`, e.g. iPhone Duo 951×669).
 *
 * Web difference: a browser tab loses 70-130pt of height to the address bar and toolbars, so the
 * Duo's 951×669 inner screen reports ~540-600 in Safari and the native 580 floor wrongly dropped it
 * to one page. The web floor is 480, still far above a regular phone in landscape (<=450).
 */
export const WEB_FOLDABLE_MIN_HEIGHT = 480

export function isSpreadSize(width: number, height: number): boolean {
  return width > height && (width >= 1024 || (width >= 820 && height >= WEB_FOLDABLE_MIN_HEIGHT))
}

/**
 * Exact port of iOS `ReaderLayout.supportsLandscape(width:height:)`.
 * True for iPad, desktop, and unfolded foldables (short edge >= 580pt, e.g. iPhone Duo 669×951).
 */
export function supportsLandscapeSpread(width: number, height: number): boolean {
  return Math.min(width, height) >= WEB_FOLDABLE_MIN_HEIGHT
}

/**
 * Foldable phone unfolded in landscape (e.g. iPhone Duo 951×669):
 * uses floating right action rail, hinge crease gutter, and stretched full-half pages.
 */
export function isFoldableLandscape(width: number, height: number): boolean {
  return width > height && width >= 820 && width < 1024 && height >= WEB_FOLDABLE_MIN_HEIGHT
}

export function resolveReaderLayout(
  width: number,
  height: number,
  landscapeView: LandscapeViewMode,
): ReaderLayoutMode {
  if (!isSpreadSize(width, height)) return 'single'
  return landscapeView === 'learning' ? 'learning' : 'spread'
}

export function getRailWidth(width: number): number {
  return width >= 1024 ? 108 : 74
}

export function getLearningSidebarWidth(width: number): number {
  return Math.min(400, Math.max(280, Math.floor(width / 3)))
}

/** Inner gutter on each side of the fold crease in landscape spread on a foldable screen (iOS: 8pt each side = 16pt). */
export const FOLDABLE_HINGE_HALF_GAP_PX = 8

export interface ReaderViewportMetrics {
  width: number
  height: number
  isSpreadCapable: boolean
  isFoldableLandscape: boolean
  supportsLandscapeOption: boolean
  railWidth: number
  sidebarWidth: number
  hingeGapPx: number
}

function measureViewport(): { width: number; height: number } {
  if (typeof window === 'undefined') return { width: 390, height: 844 }
  const width = window.innerWidth || document.documentElement.clientWidth || 390
  const height = window.innerHeight || document.documentElement.clientHeight || 844
  return { width, height }
}

export function useReaderViewport(): ReaderViewportMetrics {
  const [size, setSize] = useState<{ width: number; height: number }>(measureViewport)

  useEffect(() => {
    const update = () => {
      const next = measureViewport()
      setSize((prev) => (prev.width === next.width && prev.height === next.height ? prev : next))
    }
    update()
    window.addEventListener('resize', update)
    window.addEventListener('orientationchange', update)
    window.visualViewport?.addEventListener('resize', update)
    return () => {
      window.removeEventListener('resize', update)
      window.removeEventListener('orientationchange', update)
      window.visualViewport?.removeEventListener('resize', update)
    }
  }, [])

  const spreadCapable = isSpreadSize(size.width, size.height)
  const foldable = isFoldableLandscape(size.width, size.height)
  return {
    width: size.width,
    height: size.height,
    isSpreadCapable: spreadCapable,
    isFoldableLandscape: foldable,
    supportsLandscapeOption: supportsLandscapeSpread(size.width, size.height),
    railWidth: getRailWidth(size.width),
    sidebarWidth: getLearningSidebarWidth(size.width),
    hingeGapPx: foldable ? FOLDABLE_HINGE_HALF_GAP_PX * 2 : 0,
  }
}
