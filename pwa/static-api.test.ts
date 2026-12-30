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

test('Qiraat route serves the bundled live export and falls back to fixtures when a file is missing',async()=>{
  const realFetch=globalThis.fetch
  const page={pageNumber:7,variants:[{id:'v1'}],rules:[],rulings:[{id:'r1',category:'USUL_SAKT'},{id:'r2',category:'USUL_MIM_JAM'}]}
  globalThis.fetch=(async(input:RequestInfo|URL)=>{
    const url=String(input)
    if(url.endsWith('/reference/qiraat/page-007.json'))return new Response(JSON.stringify(page),{status:200,headers:{'content-type':'application/json'}})
    if(url.endsWith('/reference/qiraat/page-008.json'))return new Response('<html></html>',{status:200,headers:{'content-type':'text/html'}})
    return new Response('',{status:404})
  }) as typeof fetch
  try{
    const live=await readerFetch('/api/mushaf-1441/qiraat?page=7');assert.equal(live.headers.get('x-qiraat-source'),'bundled-export')
    const body=await live.json();assert.deepEqual(body.rulings.map((r:{category:string})=>r.category),['USUL_SAKT','USUL_MIM_JAM']);assert.equal(body.variants.length,1)
    assert.equal((await readerFetch('/api/public/v1/qiraat?page=7')).headers.get('x-qiraat-source'),'bundled-export')
    for(const missing of [2,8]){
      const res=await readerFetch(`/api/mushaf-1441/qiraat?page=${missing}&debug=1`);assert.equal(res.headers.get('x-qiraat-source'),'fixtures');assert.ok(Array.isArray((await res.json()).rulings))
    }
  }finally{globalThis.fetch=realFetch}
})
