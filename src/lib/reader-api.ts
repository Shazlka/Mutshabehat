/** Same-origin server implementation. The static Firebase build substitutes its browser adapter at bundle time. */
export function readerFetch(input: string, init?: RequestInit) { return fetch(input, init) }
