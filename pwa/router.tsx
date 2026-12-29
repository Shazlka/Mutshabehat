import { useCallback, useSyncExternalStore, type AnchorHTMLAttributes } from 'react'

function subscribe(callback: () => void) {
  window.addEventListener('popstate', callback)
  return () => window.removeEventListener('popstate', callback)
}
export const useLocation = () => useSyncExternalStore(subscribe, () => location.pathname + location.search, () => '/')
export function navigate(href: string) {
  const url = new URL(href, location.href)
  if (url.origin !== location.origin) { location.assign(url); return }
  history.pushState(null, '', url.pathname + url.search + url.hash)
  window.dispatchEvent(new PopStateEvent('popstate'))
  window.scrollTo(0, 0)
}
export function useRouter() {
  const push = useCallback((href: string) => navigate(href), [])
  return { push }
}
export default function Link({ href = '/', prefetch: _prefetch, onClick, ...props }: AnchorHTMLAttributes<HTMLAnchorElement> & { prefetch?: boolean }) {
  return <a href={href} {...props} onClick={event => {
    onClick?.(event)
    if (event.defaultPrevented || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey || event.button !== 0 || props.target === '_blank') return
    event.preventDefault(); navigate(href)
  }} />
}
