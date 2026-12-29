import { createServer } from 'node:http'
import { createReadStream, statSync } from 'node:fs'
import { resolve, extname } from 'node:path'
const folder=resolve('pwa/dist')
const mime={'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.png':'image/png','.jpg':'image/jpeg','.jpeg':'image/jpeg','.woff2':'font/woff2','.otf':'font/otf'}
createServer((req,res)=>{
  let path=resolve(folder,'.'+new URL(req.url,'http://localhost').pathname);
  if(!path.startsWith(folder+'/')&&path!==folder){res.writeHead(403).end();return}
  try{if(!statSync(path).isFile())path=resolve(folder,'index.html')}catch{if(extname(path)){res.writeHead(404).end();return}path=resolve(folder,'index.html')}
  res.writeHead(200,{'content-type':mime[extname(path)]||'application/octet-stream'});createReadStream(path).pipe(res);
}).listen(Number(process.env.PORT||4179),'127.0.0.1',()=>console.log('Preview http://127.0.0.1:4179/mushaf-1441/'))
