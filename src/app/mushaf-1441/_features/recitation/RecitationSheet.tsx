'use client'

import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { FeatureSheet } from '../host/FeatureSheet'
import { toArabicDigits } from '@/lib/reading-view'
import type { MushafPage } from '../../../../../packages/quran-data/mushaf1441/types'

interface RecitationAyah {
  surahNumber: number
  ayahNumber: number
  ayahKey: string
  text: string
}

interface DiffToken {
  word: string
  kind: 'match' | 'missing' | 'extra'
}

function normalizeArabicWord(word: string): string {
  return word
    .replace(/[\u0610-\u061A\u064B-\u065F\u0670\u06D6-\u06ED\u0640]/g, '')
    .replace(/[ٱأإآ]/g, 'ا')
    .replace(/ى/g, 'ي')
    .replace(/ة/g, 'ه')
    .replace(/ؤ/g, 'و')
    .replace(/ئ/g, 'ي')
    .replace(/[^\u0621-\u064A]/g, '')
    .trim()
}

function tokenizeArabic(text: string): string[] {
  return text
    .trim()
    .split(/\s+/)
    .filter((w) => normalizeArabicWord(w).length > 0)
}

function compareRecitation(reference: string, spoken: string): {
  tokens: DiffToken[]
  matched: number
  total: number
  missing: number
  extra: number
} {
  const refWords = tokenizeArabic(reference)
  const spWords = tokenizeArabic(spoken)
  const refNorm = refWords.map(normalizeArabicWord)
  const spNorm = spWords.map(normalizeArabicWord)

  const m = refNorm.length
  const n = spNorm.length
  const dp: number[][] = Array.from({ length: m + 1 }, () => Array<number>(n + 1).fill(0))
  for (let i = m - 1; i >= 0; i -= 1) {
    for (let j = n - 1; j >= 0; j -= 1) {
      if (refNorm[i] === spNorm[j]) dp[i][j] = dp[i + 1][j + 1] + 1
      else dp[i][j] = Math.max(dp[i + 1][j], dp[i][j + 1])
    }
  }

  const tokens: DiffToken[] = []
  let i = 0
  let j = 0
  let matched = 0
  let missing = 0
  let extra = 0
  while (i < m && j < n) {
    if (refNorm[i] === spNorm[j]) {
      tokens.push({ word: refWords[i], kind: 'match' })
      matched += 1
      i += 1
      j += 1
    } else if (dp[i + 1][j] >= dp[i][j + 1]) {
      tokens.push({ word: refWords[i], kind: 'missing' })
      missing += 1
      i += 1
    } else {
      tokens.push({ word: spWords[j], kind: 'extra' })
      extra += 1
      j += 1
    }
  }
  while (i < m) {
    tokens.push({ word: refWords[i], kind: 'missing' })
    missing += 1
    i += 1
  }
  while (j < n) {
    tokens.push({ word: spWords[j], kind: 'extra' })
    extra += 1
    j += 1
  }

  return { tokens, matched, total: m, missing, extra }
}

type SpeechRecognitionCtor = new () => {
  lang: string
  continuous: boolean
  interimResults: boolean
  onresult: ((ev: { results: ArrayLike<{ isFinal: boolean; 0: { transcript: string } }> }) => void) | null
  onerror: ((ev: { error: string }) => void) | null
  onend: (() => void) | null
  start: () => void
  stop: () => void
  abort: () => void
}

function getSpeechRecognitionCtor(): SpeechRecognitionCtor | null {
  if (typeof window === 'undefined') return null
  const w = window as unknown as {
    SpeechRecognition?: SpeechRecognitionCtor
    webkitSpeechRecognition?: SpeechRecognitionCtor
  }
  return w.SpeechRecognition ?? w.webkitSpeechRecognition ?? null
}

/**
 * Exact port of iOS `RecitationSheet.swift` («التسميع»):
 * Step through ayahs of the current Mushaf page, recite from memory via microphone
 * (Web Speech API ar-SA) or manual input, and check word-by-word against Hafs.
 */
export function RecitationSheet({
  pages,
  surahName,
  onClose,
}: {
  pages: MushafPage[]
  surahName: (surah: number) => string
  onClose: () => void
}) {
  const verses = useMemo<RecitationAyah[]>(() => {
    const map = new Map<string, { surahNumber: number; ayahNumber: number; words: string[] }>()
    for (const p of pages) {
      for (const line of p.lines) {
        for (const w of line.words) {
          if (w.charTypeName && w.charTypeName !== 'word') continue
          const existing = map.get(w.ayahKey)
          if (existing) {
            existing.words.push(w.textUthmani)
          } else {
            map.set(w.ayahKey, {
              surahNumber: w.surahNumber,
              ayahNumber: w.ayahNumber,
              words: [w.textUthmani],
            })
          }
        }
      }
    }
    return Array.from(map.entries()).map(([ayahKey, v]) => ({
      surahNumber: v.surahNumber,
      ayahNumber: v.ayahNumber,
      ayahKey,
      text: v.words.join(' '),
    }))
  }, [pages])

  const [index, setIndex] = useState(0)
  const [transcript, setTranscript] = useState('')
  const [checked, setChecked] = useState(false)
  const [listening, setListening] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const recognitionRef = useRef<InstanceType<SpeechRecognitionCtor> | null>(null)
  const baseTranscriptRef = useRef('')

  const speechAvailable = useMemo(() => getSpeechRecognitionCtor() !== null, [])

  const stopListening = useCallback((checkAfter: boolean) => {
    try {
      recognitionRef.current?.stop()
    } catch {
      // Ignore
    }
    recognitionRef.current = null
    setListening(false)
    if (checkAfter) setChecked(true)
  }, [])

  useEffect(() => {
    return () => {
      try {
        recognitionRef.current?.abort()
      } catch {
        // Ignore
      }
    }
  }, [])

  const move = (delta: number) => {
    stopListening(false)
    setTranscript('')
    setChecked(false)
    setError(null)
    setIndex((prev) => Math.max(0, Math.min(verses.length - 1, prev + delta)))
  }

  const startListening = () => {
    const Ctor = getSpeechRecognitionCtor()
    if (!Ctor) {
      setError('التعرّف الصوتي غير مدعوم في هذا المتصفح. يمكنك كتابة الآية يدويًا ومراجعتها.')
      return
    }
    setError(null)
    setChecked(false)
    baseTranscriptRef.current = transcript.trim()
    try {
      const rec = new Ctor()
      rec.lang = 'ar-SA'
      rec.continuous = true
      rec.interimResults = true
      rec.onresult = (event) => {
        const chunks: string[] = []
        for (let i = 0; i < event.results.length; i += 1) {
          chunks.push(event.results[i][0].transcript)
        }
        const combined = [baseTranscriptRef.current, chunks.join(' ').trim()].filter(Boolean).join(' ')
        setTranscript(combined)
      }
      rec.onerror = (ev) => {
        if (ev.error === 'not-allowed') {
          setError('تم رفض إذن الميكروفون. فعّل الإذن من إعدادات المتصفح أو اكتب النص يدويًا.')
        } else if (ev.error !== 'no-speech' && ev.error !== 'aborted') {
          setError('تعذّر التعرّف على الصوت. حاول مرة أخرى أو عدّل النص يدويًا.')
        }
        setListening(false)
      }
      rec.onend = () => {
        setListening(false)
      }
      recognitionRef.current = rec
      setListening(true)
      rec.start()
    } catch {
      setListening(false)
      setError('تعذّر تشغيل الميكروفون.')
    }
  }

  const current = verses[index] ?? null
  const result = useMemo(
    () => (checked && current ? compareRecitation(current.text, transcript) : null),
    [checked, current, transcript],
  )

  return (
    <FeatureSheet title="التسميع" onClose={() => { stopListening(false); onClose() }} testId="recitation-sheet">
      {!current ? (
        <p className="py-6 text-center text-sm text-[var(--mushaf-brown)]">تعذّر تحميل آيات الصفحة.</p>
      ) : (
        <div className="space-y-4">
          {/* Ayah stepper (السابقة · سورة ... · الآية ... · التالية) */}
          <div className="flex items-center justify-between gap-2 rounded-2xl border border-[var(--qiraat-card-stroke)] bg-[var(--qiraat-card-fill)] px-3 py-2">
            <button
              type="button"
              disabled={index === 0 || listening}
              onClick={() => move(-1)}
              className="min-h-10 rounded-xl border border-[var(--mushaf-rule-soft)] px-3 text-xs font-bold text-[var(--mushaf-ink)] disabled:opacity-40"
            >
              السابقة
            </button>
            <div className="min-w-0 text-center">
              <p className="truncate text-sm font-black text-[var(--mushaf-ink)]">
                {`${surahName(current.surahNumber)} · الآية ${toArabicDigits(current.ayahNumber)}`}
              </p>
              <p className="text-[11px] text-[var(--mushaf-brown)]">
                {`${toArabicDigits(index + 1)} / ${toArabicDigits(verses.length)}`}
              </p>
            </div>
            <button
              type="button"
              disabled={index + 1 >= verses.length || listening}
              onClick={() => move(1)}
              className="min-h-10 rounded-xl border border-[var(--mushaf-rule-soft)] px-3 text-xs font-bold text-[var(--mushaf-ink)] disabled:opacity-40"
            >
              التالية
            </button>
          </div>

          <p className="text-sm leading-relaxed text-[var(--mushaf-ink)]">
            اقرأ الآية كاملة من الذاكرة. تُقارن الكلمات بمصحف حفص فقط، دون تقييم التجويد أو الحركات.
          </p>

          {/* Microphone button */}
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={() => (listening ? stopListening(true) : startListening())}
              className="flex min-h-12 flex-1 items-center justify-center gap-2 rounded-2xl px-4 py-2.5 text-sm font-black text-white shadow-sm transition-transform active:scale-[0.99]"
              style={{
                background: listening ? 'var(--app-danger, #B4232A)' : 'var(--app-progress-fill, #1A7340)',
              }}
            >
              <span aria-hidden="true">{listening ? '■' : '🎙'}</span>
              <span>
                {listening
                  ? 'إيقاف ومراجعة'
                  : transcript.trim().length > 0
                    ? 'أكمل التسميع'
                    : 'ابدأ التسميع'}
              </span>
            </button>
          </div>

          <p className="text-xs text-[var(--mushaf-brown)]">
            {speechAvailable
              ? 'قد تعالج خدمة التعرّف على الصوت تسجيلك عبر الإنترنت وقد تخطئ في نقل الكلمات.'
              : 'المتصفح الحالي لا يدعم التعرّف الصوتي مباشرة؛ يمكنك كتابة أو لصق ما قرأت أدناه للمراجعة.'}
          </p>

          {error ? (
            <p role="alert" className="rounded-xl border border-[var(--app-danger)]/40 bg-[var(--app-danger)]/10 p-3 text-xs font-bold text-[var(--app-danger)]">
              {error}
            </p>
          ) : null}

          <textarea
            dir="rtl"
            rows={3}
            value={transcript}
            disabled={listening}
            onChange={(e) => {
              setTranscript(e.target.value)
              setChecked(false)
              setError(null)
            }}
            placeholder="ما قرأت · قابل للتعديل"
            aria-label="ما قرأت · قابل للتعديل"
            className="qiraat-phone-card w-full rounded-2xl border border-[var(--mushaf-rule)] p-3 text-base leading-loose text-[var(--mushaf-ink)] focus:outline-none focus:ring-2 focus:ring-[var(--mushaf-gold)]"
          />

          <div className="flex items-center gap-2">
            <button
              type="button"
              disabled={listening || transcript.trim().length === 0}
              onClick={() => setChecked(true)}
              className="min-h-11 flex-1 rounded-xl border border-[var(--mushaf-ink)] bg-[var(--mushaf-ink)] px-4 text-sm font-bold text-[var(--mushaf-paper)] disabled:opacity-40"
            >
              راجع الكلمات
            </button>
            <button
              type="button"
              disabled={listening}
              onClick={() => {
                setTranscript('')
                setChecked(false)
                setError(null)
              }}
              className="min-h-11 rounded-xl border border-[var(--mushaf-rule)] px-4 text-sm font-bold text-[var(--mushaf-ink)] disabled:opacity-40"
            >
              محاولة جديدة
            </button>
          </div>

          {result ? (
            <div className="space-y-3 rounded-2xl border border-[var(--qiraat-card-stroke)] bg-[var(--qiraat-card-fill)] p-4">
              <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--mushaf-rule-soft)] pb-2">
                <span className="text-sm font-black text-[var(--mushaf-ink)]">
                  {result.missing === 0 && result.extra === 0
                    ? '✓ قراءة مطابقة بالكامل'
                    : `التطابق: ${toArabicDigits(Math.round((result.matched / Math.max(1, result.total)) * 100))}٪`}
                </span>
                <div className="flex items-center gap-3 text-xs font-bold">
                  <span style={{ color: 'var(--app-progress)' }}>صحيح: {toArabicDigits(result.matched)}</span>
                  {result.missing > 0 ? <span style={{ color: 'var(--app-caution)' }}>ناقص: {toArabicDigits(result.missing)}</span> : null}
                  {result.extra > 0 ? <span style={{ color: 'var(--app-danger)' }}>زائد: {toArabicDigits(result.extra)}</span> : null}
                </div>
              </div>

              <div className="flex flex-wrap gap-1.5 text-lg leading-loose" style={{ fontFamily: 'var(--font-amiri-quran), serif' }}>
                {result.tokens.map((tok, i) => (
                  <span
                    key={`${i}-${tok.word}`}
                    className={`rounded-lg px-1.5 py-0.5 ${
                      tok.kind === 'match'
                        ? 'text-[var(--app-progress)]'
                        : tok.kind === 'missing'
                          ? 'bg-[var(--app-caution)]/15 font-bold text-[var(--app-caution)] underline decoration-dashed'
                          : 'bg-[var(--app-danger)]/15 text-[var(--app-danger)] line-through'
                    }`}
                  >
                    {tok.word}
                  </span>
                ))}
              </div>

              <div className="border-t border-[var(--mushaf-rule-soft)] pt-3">
                <p className="mb-1 text-xs font-bold text-[var(--mushaf-brown)]">نص المصحف</p>
                <p className="text-xl leading-[2.1] text-[var(--mushaf-ink)]" style={{ fontFamily: 'var(--font-amiri-quran), serif' }}>
                  {current.text}
                </p>
              </div>
            </div>
          ) : null}
        </div>
      )}
    </FeatureSheet>
  )
}
