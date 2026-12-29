export type SurahBannerStyleId = 'royal' | 'emerald' | 'minimal' | 'night' | 'marble' | 'classic'

export const SURAH_BANNER_STORAGE_KEY = 'mushaf:surahBanner:v1'

export interface SurahBannerArtSpec {
  id: Exclude<SurahBannerStyleId, 'classic'>
  asset: number
  nameAr: string
  nameEn: string
  leftImg: string
  middleImg: string
  rightImg: string
  medallionXPercent: number
  titleGradient?: [string, string, string?]
  titleSolid?: string
  titlePrefixColor?: string
  titleShadow: string
  digitsColor: string
  digitsShadow: string
}

export const SURAH_BANNER_STYLES: ReadonlyArray<{
  id: SurahBannerStyleId
  nameAr: string
  nameEn: string
}> = [
  { id: 'royal', nameAr: 'الأزرق الملكي والذهبي', nameEn: 'Royal blue and gold' },
  { id: 'emerald', nameAr: 'الزمردي والذهبي', nameEn: 'Emerald and gold' },
  { id: 'minimal', nameAr: 'العاجي والكحلي', nameEn: 'Ivory and navy' },
  { id: 'night', nameAr: 'الليلي المضيء', nameEn: 'Night' },
  { id: 'marble', nameAr: 'الرخام والذهب الوردي', nameEn: 'Marble and rose gold' },
  { id: 'classic', nameAr: 'الكلاسيكي (بلون المظهر)', nameEn: 'Classic (follows the theme)' },
]

export const SURAH_BANNER_ART: Record<Exclude<SurahBannerStyleId, 'classic'>, SurahBannerArtSpec> = {
  emerald: {
    id: 'emerald',
    asset: 1,
    nameAr: 'الزمردي والذهبي',
    nameEn: 'Emerald and gold',
    leftImg: '/banners/SurahBanner1Left.jpg',
    middleImg: '/banners/SurahBanner1Middle.jpg',
    rightImg: '/banners/SurahBanner1Right.jpg',
    medallionXPercent: 42.9,
    titleGradient: ['#F7EBC0', '#E2C266', '#B8902F'],
    titleShadow: '0 1.5px 3px rgba(0,0,0,0.55)',
    digitsColor: '#F3E5AB',
    digitsShadow: '0 1px 2px rgba(0,0,0,0.45)',
  },
  minimal: {
    id: 'minimal',
    asset: 2,
    nameAr: 'العاجي والكحلي',
    nameEn: 'Ivory and navy',
    leftImg: '/banners/SurahBanner2Left.jpg',
    middleImg: '/banners/SurahBanner2Middle.jpg',
    rightImg: '/banners/SurahBanner2Right.jpg',
    medallionXPercent: 63.5,
    titleSolid: '#0F172A',
    titleShadow: '0 1px 2px rgba(15,23,42,0.12)',
    digitsColor: '#F4F5FA',
    digitsShadow: '0 1px 1.5px rgba(0,0,0,0.28)',
  },
  night: {
    id: 'night',
    asset: 3,
    nameAr: 'الليلي المضيء',
    nameEn: 'Night',
    leftImg: '/banners/SurahBanner3Left.jpg',
    middleImg: '/banners/SurahBanner3Middle.jpg',
    rightImg: '/banners/SurahBanner3Right.jpg',
    medallionXPercent: 61.8,
    titleGradient: ['#FFFFFF', '#F4EAD2'],
    titleShadow: '0 0 8px rgba(197,168,128,0.75)',
    digitsColor: '#3EF2DA',
    digitsShadow: '0 0 6px rgba(0,245,212,0.85)',
  },
  marble: {
    id: 'marble',
    asset: 4,
    nameAr: 'الرخام والذهب الوردي',
    nameEn: 'Marble and rose gold',
    leftImg: '/banners/SurahBanner4Left.jpg',
    middleImg: '/banners/SurahBanner4Middle.jpg',
    rightImg: '/banners/SurahBanner4Right.jpg',
    medallionXPercent: 73.4,
    titleSolid: '#333333',
    titlePrefixColor: '#B57B6B',
    titleShadow: '0 1px 2px rgba(0,0,0,0.12)',
    digitsColor: '#2B2B2B',
    digitsShadow: '0 1px 1px rgba(255,255,255,0.6)',
  },
  royal: {
    id: 'royal',
    asset: 5,
    nameAr: 'الأزرق الملكي والذهبي',
    nameEn: 'Royal blue and gold',
    leftImg: '/banners/SurahBanner5Left.jpg',
    middleImg: '/banners/SurahBanner5Middle.jpg',
    rightImg: '/banners/SurahBanner5Right.jpg',
    medallionXPercent: 59.9,
    titleGradient: ['#F8E7A8', '#D4AF37', '#9C7A22'],
    titleShadow: '0 1.5px 3px rgba(0,0,0,0.6)',
    digitsColor: '#F3E1A0',
    digitsShadow: '0 1px 2px rgba(0,0,0,0.5)',
  },
}

export function isSurahBannerStyle(value: unknown): value is SurahBannerStyleId {
  return value === 'royal' || value === 'emerald' || value === 'minimal' || value === 'night' || value === 'marble' || value === 'classic'
}

export function readSurahBannerStyle(): SurahBannerStyleId {
  if (typeof window === 'undefined') return 'royal'
  try {
    const stored = window.localStorage.getItem(SURAH_BANNER_STORAGE_KEY)
    if (isSurahBannerStyle(stored)) return stored
  } catch {
    // Ignore storage errors
  }
  return 'royal'
}

export function saveSurahBannerStyle(style: SurahBannerStyleId): void {
  try {
    window.localStorage.setItem(SURAH_BANNER_STORAGE_KEY, style)
  } catch {
    // Ignore storage errors
  }
}
