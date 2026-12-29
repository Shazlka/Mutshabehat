'use client'

import { SURAH_BANNER_ART, type SurahBannerStyleId } from './surahBannerStyle'
import { toArabicDigits } from '@/lib/reading-view'

interface SurahBannerProps {
  surahNumber: number
  surahName: string
  ayahCount: number
  style: SurahBannerStyleId
  compact?: boolean
}

export function SurahBanner({ surahNumber, surahName, ayahCount, style, compact = false }: SurahBannerProps) {
  if (style === 'classic') {
    const gradientId = `surah-classic-gold-${surahNumber}-${compact ? 'c' : 'f'}`
    const panelId = `surah-classic-panel-${surahNumber}-${compact ? 'c' : 'f'}`
    const patternId = `surah-classic-lattice-${surahNumber}-${compact ? 'c' : 'f'}`
    return (
      <div className="relative flex h-full w-full items-center justify-center px-[0.6%]">
        <svg viewBox="0 0 1000 100" preserveAspectRatio="none" className="h-[92%] w-full overflow-visible" aria-hidden="true">
          <defs>
            <linearGradient id={gradientId} x1="0" y1="0" x2="1" y2="0">
              <stop offset="0" stopColor="var(--mushaf-gold)" stopOpacity="0.92" />
              <stop offset="0.5" stopColor="var(--mushaf-brown)" stopOpacity="0.95" />
              <stop offset="1" stopColor="var(--mushaf-gold)" stopOpacity="0.92" />
            </linearGradient>
            <linearGradient id={panelId} x1="0" y1="0" x2="0" y2="1">
              <stop offset="0" stopColor="var(--qiraat-card-fill)" />
              <stop offset="1" stopColor="var(--mushaf-paper-tinted, var(--mushaf-paper))" />
            </linearGradient>
            <pattern id={patternId} width="16" height="16" patternUnits="userSpaceOnUse">
              <path d="M0 8H16M8 0V16" stroke="var(--mushaf-gold)" strokeOpacity="0.16" strokeWidth="1.2" />
            </pattern>
          </defs>
          <rect x="4" y="4" width="992" height="92" rx="10" fill={`url(#${panelId})`} stroke={`url(#${gradientId})`} strokeWidth="3" />
          <rect x="11" y="11" width="978" height="78" rx="7" fill={`url(#${patternId})`} stroke="var(--mushaf-gold)" strokeOpacity="0.45" strokeWidth="1.2" />
          <path d="M262 15H738Q782 15 806 50Q782 85 738 85H262Q218 85 194 50Q218 15 262 15Z" fill="var(--mushaf-paper-tinted, var(--mushaf-paper))" stroke={`url(#${gradientId})`} strokeWidth="2.8" />
          <circle cx={106} cy={50} r={31} fill="var(--mushaf-paper-tinted, var(--mushaf-paper))" stroke={`url(#${gradientId})`} strokeWidth="2.6" />
          <circle cx={894} cy={50} r={31} fill="var(--mushaf-paper-tinted, var(--mushaf-paper))" stroke={`url(#${gradientId})`} strokeWidth="2.6" />
          <text x={894} y={58} textAnchor="middle" fontSize="28" fontWeight="700" fill="var(--mushaf-ink)" fontFamily="var(--font-amiri-quran), serif">{toArabicDigits(surahNumber)}</text>
          <text x={106} y={58} textAnchor="middle" fontSize="28" fontWeight="700" fill="var(--mushaf-ink)" fontFamily="var(--font-amiri-quran), serif">{toArabicDigits(ayahCount)}</text>
          <text x="500" y="61" textAnchor="middle" fontSize="42" fontWeight="700" fill="var(--mushaf-ink)" fontFamily="var(--font-amiri-quran), serif">
            {`سورة ${surahName}`}
          </text>
        </svg>
      </div>
    )
  }

  const art = SURAH_BANNER_ART[style]
  const titleTextStyle = art.titleGradient
    ? {
        backgroundImage: `linear-gradient(180deg, ${art.titleGradient.join(', ')})`,
        WebkitBackgroundClip: 'text',
        backgroundClip: 'text',
        color: 'transparent',
        filter: `drop-shadow(${art.titleShadow})`,
      }
    : {
        color: art.titleSolid ?? '#171717',
        textShadow: art.titleShadow,
      }

  return (
    <div
      dir="ltr"
      className="relative flex h-[92%] w-full select-none items-center overflow-hidden rounded-[6px]"
      aria-label={`سورة ${surahName}`}
    >
      {/* 3-piece illuminated iOS banner (Left wing, Middle stretch strip, Right wing) */}
      <div className="relative h-full shrink-0">
        <img
          src={art.leftImg}
          alt=""
          aria-hidden="true"
          draggable={false}
          className="block h-full w-auto"
        />
        {/* Left medallion: ayah count (centered in wing's medallion at exact iOS medallionX / wingWidth) */}
        <span
          aria-hidden="true"
          className="pointer-events-none absolute top-1/2 -translate-x-1/2 -translate-y-1/2 font-bold leading-none tabular-nums"
          style={{
            left: `${art.medallionXPercent}%`,
            color: art.digitsColor,
            textShadow: art.digitsShadow,
            fontSize: compact ? '11px' : 'clamp(9px, 2.35cqw, 17px)',
            fontFamily: 'Geeza Pro, var(--font-cairo), system-ui, sans-serif',
          }}
        >
          {toArabicDigits(ayahCount)}
        </span>
      </div>

      <div
        aria-hidden="true"
        className="h-full min-w-0 flex-1 bg-repeat-x"
        style={{
          backgroundImage: `url(${art.middleImg})`,
          backgroundSize: 'auto 100%',
        }}
      />

      <div className="relative h-full shrink-0">
        <img
          src={art.rightImg}
          alt=""
          aria-hidden="true"
          draggable={false}
          className="block h-full w-auto"
        />
        {/* Right medallion: surah number */}
        <span
          aria-hidden="true"
          className="pointer-events-none absolute top-1/2 translate-x-1/2 -translate-y-1/2 font-bold leading-none tabular-nums"
          style={{
            right: `${art.medallionXPercent}%`,
            color: art.digitsColor,
            textShadow: art.digitsShadow,
            fontSize: compact ? '11px' : 'clamp(9px, 2.35cqw, 17px)',
            fontFamily: 'Geeza Pro, var(--font-cairo), system-ui, sans-serif',
          }}
        >
          {toArabicDigits(surahNumber)}
        </span>
      </div>

      {/* Centered surah title */}
      <span
        dir="rtl"
        className="pointer-events-none absolute inset-0 flex items-center justify-center px-[22%] text-center font-bold leading-none"
        style={{
          fontSize: compact ? '17px' : 'clamp(13px, 3.6cqw, 28px)',
          fontFamily: 'var(--font-amiri-quran), Geeza Pro, serif',
        }}
      >
        {art.titlePrefixColor ? (
          <span style={{ textShadow: art.titleShadow }}>
            <span style={{ color: art.titlePrefixColor }}>سورة </span>
            <span style={{ color: art.titleSolid }}>{surahName}</span>
          </span>
        ) : (
          <span style={titleTextStyle}>{`سورة ${surahName}`}</span>
        )}
      </span>
    </div>
  )
}
