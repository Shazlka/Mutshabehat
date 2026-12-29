'use client'

import { useMemo, useState } from 'react'
import { narratorColor, QIRAAT_MULTI_READER_COLOR, readerColor } from '../../../../../packages/qiraat-core/colors'
import { filterLabel, narratorLabel, searchReaders, toggleCompare } from '../../../../../packages/qiraat-core/features/readerPicker'
import type { QiraatComparisonFilter } from '../../_components/qiraat/types'
import { Glyph } from '../host/Glyph'
import { FeatureSheet } from '../host/FeatureSheet'

/**
 * Exact port of iOS `QiraatFilterGrid.swift`:
 * Three columns of reader cards showing all 10 Imams and their 20 narrators at once,
 * color-coded with the Mushaf's own reader/narrator colors, plus search and optional compare mode.
 */
export function ReaderPicker(props: {
  filter: QiraatComparisonFilter
  onPick: (filter: QiraatComparisonFilter) => void
  onClose: () => void
  onCompare?: (ids: [string, string]) => void
}) {
  const { filter, onPick, onClose, onCompare } = props
  const [query, setQuery] = useState('')
  const [compare, setCompare] = useState<string[]>([])
  const { readers, narrators } = useMemo(() => searchReaders(query), [query])
  const comparing = onCompare !== undefined

  const isSelected = (kind: 'all' | 'reader' | 'reading', id?: string) =>
    filter.kind === kind && (kind === 'all' || (filter.kind === 'reader' ? filter.readerId === id : filter.kind === 'reading' && filter.readingId === id))

  return (
    <FeatureSheet title="اختر القارئ أو الراوي" onClose={onClose} testId="reader-picker">
      <div className="mb-3 flex flex-col gap-2">
        <input
          type="search"
          value={query}
          onChange={(event) => setQuery(event.target.value)}
          placeholder="ابحث عن قارئ أو راوٍ"
          aria-label="ابحث عن قارئ أو راوٍ"
          className="qiraat-phone-card min-h-10 w-full rounded-xl border border-[var(--mushaf-rule)] px-3 py-1.5 text-sm"
        />

        {comparing ? (
          <div className="flex items-center justify-between gap-2">
            <span className="text-xs font-bold text-[var(--qx-muted)]">اختر اثنين للمقارنة ({compare.length}/2)</span>
            <button
              type="button"
              data-testid="compare-go"
              disabled={compare.length !== 2}
              onClick={() => onCompare?.([compare[0], compare[1]])}
              className="min-h-10 rounded-xl border border-[var(--mushaf-ink)] bg-[var(--mushaf-ink)] px-4 text-xs font-bold text-[var(--mushaf-paper)] disabled:opacity-40"
            >
              قارن
            </button>
          </div>
        ) : (
          <button
            type="button"
            aria-pressed={isSelected('all')}
            onClick={() => { onPick({ kind: 'all' }); onClose() }}
            className="flex min-h-11 w-full items-center gap-2 rounded-xl border px-3 py-2 text-start text-sm font-bold transition-transform active:scale-[0.99]"
            style={{
              borderColor: isSelected('all') ? QIRAAT_MULTI_READER_COLOR : `color-mix(in srgb, ${QIRAAT_MULTI_READER_COLOR} 30%, transparent)`,
              background: isSelected('all')
                ? `color-mix(in srgb, ${QIRAAT_MULTI_READER_COLOR} 16%, var(--qiraat-card-fill))`
                : `color-mix(in srgb, ${QIRAAT_MULTI_READER_COLOR} 7%, var(--qiraat-card-fill))`,
            }}
          >
            <span aria-hidden="true" className="inline-block size-2.5 shrink-0 rounded-full" style={{ background: QIRAAT_MULTI_READER_COLOR }} />
            <span className="flex-1 text-[var(--mushaf-ink)]">كل القراء والرواة</span>
            {isSelected('all') ? <span style={{ color: QIRAAT_MULTI_READER_COLOR }}><Glyph>✓</Glyph></span> : null}
          </button>
        )}
      </div>

      {/* iOS 3-column QiraatFilterGrid */}
      <div className="grid grid-cols-2 gap-2 sm:grid-cols-3">
        {readers.map((reader) => {
          const rColor = readerColor(reader.id)
          const readerSelected = comparing ? compare.includes(reader.id) : isSelected('reader', reader.id)
          const readerNarrators = narrators.filter((n) => n.readerId === reader.id)
          const shortName = reader.nameArShort || reader.nameAr
          return (
            <div
              key={reader.id}
              className="flex flex-col gap-1.5 rounded-xl border p-1.5"
              style={{
                background: `color-mix(in srgb, ${rColor} 7%, var(--qiraat-card-fill))`,
                borderColor: `color-mix(in srgb, ${rColor} 28%, transparent)`,
              }}
            >
              <GridTile
                label={`الإمام ${shortName}`}
                color={rColor}
                selected={readerSelected}
                comparing={comparing}
                bold
                onClick={() => {
                  if (comparing) setCompare((c) => toggleCompare(c, reader.id))
                  else { onPick({ kind: 'reader', readerId: reader.id }); onClose() }
                }}
              />
              {readerNarrators.map((narrator) => {
                const nColor = narratorColor(narrator.id)
                const nSelected = comparing ? compare.includes(narrator.id) : isSelected('reading', narrator.id)
                return (
                  <GridTile
                    key={narrator.id}
                    label={narratorLabel(narrator.id)}
                    color={nColor}
                    selected={nSelected}
                    comparing={comparing}
                    onClick={() => {
                      if (comparing) setCompare((c) => toggleCompare(c, narrator.id))
                      else { onPick({ kind: 'reading', readingId: narrator.id }); onClose() }
                    }}
                  />
                )
              })}
            </div>
          )
        })}
      </div>

      {readers.length === 0 ? <p className="mt-3 text-xs text-[var(--qx-muted)]">لا نتائج لـ «{query}».</p> : null}
      <p className="mt-3 text-[11px] text-[var(--qx-muted)]">
        الاختيار الحالي: {filterLabel(filter.kind === 'reading' ? { kind: 'reading', readingId: filter.readingId } : filter)}
      </p>
    </FeatureSheet>
  )
}

function GridTile(props: {
  label: string
  color: string
  selected: boolean
  comparing: boolean
  bold?: boolean
  onClick: () => void
}) {
  const { label, color, selected, comparing, bold, onClick } = props
  return (
    <button
      type="button"
      aria-pressed={selected}
      onClick={onClick}
      className="flex min-h-[38px] w-full items-center gap-1.5 rounded-lg border px-2 py-1 text-start text-xs leading-tight transition-transform active:scale-[0.98]"
      style={{
        borderColor: selected ? color : 'transparent',
        background: selected
          ? `color-mix(in srgb, ${color} 18%, var(--qiraat-card-fill))`
          : 'color-mix(in srgb, var(--qiraat-card-fill) 78%, transparent)',
        fontWeight: bold ? 800 : 600,
        color: 'var(--mushaf-ink)',
      }}
    >
      <span aria-hidden="true" className="size-2 shrink-0 rounded-full" style={{ background: color }} />
      <span className="min-w-0 flex-1 line-clamp-2">{label}</span>
      {selected ? (
        <span aria-hidden="true" className="shrink-0 font-black" style={{ color }}>{comparing ? '☑' : '✓'}</span>
      ) : comparing ? (
        <span aria-hidden="true" className="shrink-0 opacity-40">☐</span>
      ) : null}
    </button>
  )
}
