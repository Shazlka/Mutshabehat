import assert from 'node:assert/strict'
import test from 'node:test'
import { readerFetch } from './static-api'
const memory = new Map<string,string>()
Object.defineProperty(globalThis,'location',{value:{origin:'https://qiraat-mobile-sync.web.app'}, configurable:true})
Object.defineProperty(globalThis,'localStorage',{value:{getItem:(k:string)=>memory.get(k)??null,setItem:(k:string,v:string)=>memory.set(k,v)},configurable:true})

test('static Mushaf supports first, middle and last page with authentic metadata and decorations',async()=>{
  for(const page of [1,2,302,604]) {
    const res=await readerFetch(`/api/mushaf-1441/page-words?page=${page}`);assert.equal(res.status,200)
    const json=await res.json();assert.equal(json.pageNumber,page);assert.equal(json.metadata.pageNumber,page);assert.ok(json.lines.length>0);assert.ok(json.lineDecorations)
  }
  assert.equal((await readerFetch('/api/mushaf-1441/page-words?page=605')).status,400)
})
test('static ayah lookup and Qiraat fixture route resolve without backend',async()=>{
  const page=await (await readerFetch('/api/mushaf-1441/page-metadata?ayahKey=2%3A255')).json();assert.equal(page.pageNumber,42)
  const res=await readerFetch('/api/mushaf-1441/qiraat?page=2&debug=1');assert.equal(res.headers.get('x-qiraat-source'),'fixtures');const body=await res.json();assert.ok(Array.isArray(body.variants));assert.ok(Array.isArray(body.rulings))
})
test('local annotation CRUD, cross-page listing and unsupported APIs never use a remote service',async()=>{
  const request=(method:string,body?:unknown)=>({method,body:body===undefined?undefined:JSON.stringify(body)})
  const response=await readerFetch('/api/mushaf-1441/annotations',request('POST',{pageNumber:42,ayahKey:'2:255',annotationType:'bookmark',targetType:'ayah'}));assert.equal(response.status,201)
  const {annotation}=await response.json();assert.ok(annotation.id)
  const all=await (await readerFetch('/api/mushaf-1441/annotations?all=1')).json();assert.equal(all.annotations.length,1)
  await readerFetch(`/api/mushaf-1441/annotations?id=${annotation.id}`,request('PATCH',{title:'Test'}));const data=await (await readerFetch('/api/mushaf-1441/annotations?pageNumber=42')).json();assert.equal(data.annotations[0].title,'Test')
  await readerFetch(`/api/mushaf-1441/annotations?id=${annotation.id}`,request('DELETE'));assert.equal((await (await readerFetch('/api/mushaf-1441/annotations?all=1')).json()).annotations.length,0)
  assert.equal((await readerFetch('/api/mushaf-1441/mutshabehat')).status,503)
})
