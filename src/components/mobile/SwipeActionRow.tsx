'use client'

import { useRef, useState, type ReactNode, type PointerEvent } from 'react'

/** Native-style RTL trailing action: horizontal drag reveals, explicit tap commits. Vertical scroll always wins. */
export function SwipeActionRow({ children, actionLabel, onAction, className = '' }: {
  children: ReactNode; actionLabel: string; onAction?: () => void; className?: string
}) {
  const width = 84
  const [offset, setOffset] = useState(0)
  const [dragging, setDragging] = useState(false)
  const gesture = useRef<{id: number; x: number; y: number; start: number; horizontal: boolean} | null>(null)
  const suppressClick = useRef(false)
  const down = (e: PointerEvent<HTMLDivElement>) => {
    if (!onAction || e.pointerType === 'mouse') return
    suppressClick.current = false
    gesture.current = {id:e.pointerId,x:e.clientX,y:e.clientY,start:offset,horizontal:false}
  }
  const move = (e: PointerEvent<HTMLDivElement>) => {
    const g = gesture.current
    if (!g || g.id !== e.pointerId) return
    const dx=e.clientX-g.x, dy=e.clientY-g.y
    if (!g.horizontal) {
      if (Math.abs(dy)>9 && Math.abs(dy)>=Math.abs(dx)) { gesture.current=null; return }
      if(Math.abs(dx)<9 || Math.abs(dx)<Math.abs(dy)*1.25) return
      g.horizontal=true; setDragging(true); e.currentTarget.setPointerCapture(e.pointerId)
    }
    e.preventDefault(); setOffset(Math.min(width,Math.max(0,g.start+dx)))
  }
  const end = (e: PointerEvent<HTMLDivElement>, cancelled = false) => {
    const g=gesture.current
    if(!g || g.id!==e.pointerId) return
    gesture.current=null; setDragging(false)
    if(g.horizontal){suppressClick.current=true; setOffset(cancelled?0: Math.max(0,g.start+e.clientX-g.x)>width/2?width:0)}
  }
  return <li className="relative overflow-hidden rounded-xl" dir="rtl">
    {onAction && <button type="button" tabIndex={offset===width?0:-1} aria-hidden={offset!==width} onClick={()=>{setOffset(0);onAction()}} className="absolute inset-y-0 left-0 flex w-[84px] items-center justify-center bg-[#c62828] px-2 text-sm font-bold text-white">{actionLabel}</button>}
    <div className={className} style={{transform:`translateX(${offset}px)`,touchAction:'pan-y',transition:dragging?'none':undefined}} onPointerDown={down} onPointerMove={move} onPointerUp={e=>end(e)} onPointerCancel={e=>end(e,true)} onClickCapture={e=>{if(suppressClick.current){suppressClick.current=false;e.preventDefault();e.stopPropagation()}else if(offset){setOffset(0);e.preventDefault();e.stopPropagation()}}}>
      {children}
    </div>
  </li>
}
