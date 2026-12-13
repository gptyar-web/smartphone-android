import {chromium} from 'playwright'
import {readFile,unlink,readdir} from 'node:fs/promises'
import path from 'node:path'
import assert from 'node:assert/strict'
const base=process.env.API_URL
assert.equal(base,'http://127.0.0.1:54321')
const dir=process.env.TH_TEST_ARTIFACT
const jwt=await readFile(path.join(dir,'session.tmp'),'utf8')
await unlink(path.join(dir,'session.tmp'))
const exe=path.join(dir,(await readdir(dir)).find(s=>s.endsWith('.exe')))
const bytes=await readFile(exe)
const browser=await chromium.launch()
const p=await browser.newPage({acceptDownloads:true})
const origin='https://panel.invalid'
const fn='/functions/v1/th-windows'
const html=(await readFile('site/index.html','utf8')).split('<script type="module">')[0]+'</body></html>'
const download=(await readFile('site/api/download/index.html','utf8')).replace('https://efibfevyiepkwpnobaro.supabase.co',origin).replace(/sb_publishable_[a-zA-Z0-9_-]+/,process.env.ANON_KEY)
const errors=[]
p.on('pageerror',e=>errors.push(e.message))
p.on('dialog',d=>d.accept())
await p.route('**/*',async r=>{
  const u=new URL(r.request().url())
  if(u.origin!==origin)return r.abort()
  if(u.pathname==='/')return r.fulfill({contentType:'text/html',body:html})
  if(u.pathname==='/download/')return r.fulfill({contentType:'text/html',body:download})
  if(u.pathname==='/windows-admin.js')return r.fulfill({path:path.resolve('site/windows-admin.js')})
  if(u.pathname===fn){
    const res=await r.fetch({url:base+fn,maxRedirects:0})
    return r.fulfill({response:res})
  }
  return r.abort()
})
const latest=async()=>{
  const r=await fetch(base+fn,{method:'POST',headers:{apikey:process.env.ANON_KEY,'Content-Type':'application/json'},body:'{"action":"latest"}'})
  assert.equal(r.status,200);return (await r.json()).release
}
try{
  assert.equal(await latest(),null)
  await p.goto(origin)
  await p.evaluate(async({jwt,key})=>{
    const {windowsAdmin}=await import('/windows-admin.js')
    document.querySelector('#appShell').classList.remove('hidden')
    document.querySelector('#page-windows').classList.add('active')
    window.panel=windowsAdmin({db:{auth:{getSession:async()=>({data:{session:{access_token:jwt}}})}},
      role:()=> 'owner',url:location.origin,key,toast:()=>{}})
    await panel.load()
  },{jwt,key:process.env.ANON_KEY})
  await p.locator('#winBuilds h3').waitFor({state:'attached',timeout:10000})
  await p.getByText('تکمیل پیش‌نویس',{exact:true}).evaluate(b=>b.click())
  const altered=Buffer.from(bytes)
  altered[altered.length-1]^=1
  await p.locator('#winFile').setInputFiles({name:'altered.exe',mimeType:'application/octet-stream',buffer:altered})
  async function submit(status){
    const next=p.waitForResponse(r=>r.request().headers()['x-th-action']==='upload',{timeout:15000})
    await p.locator('#winForm').evaluate(f=>f.requestSubmit())
    const res=await next
    assert.equal(res.status(),status,'upload status')
    await p.waitForFunction(()=>!document.querySelector('#winSubmit').disabled)
  }
  await submit(409)
  await p.locator('#winFile').setInputFiles(exe)
  await submit(200)
  assert.equal(await latest(),null)
  const next=p.waitForResponse(r=>r.url()===origin+fn&&r.request().postDataJSON().action==='publish')
  await p.locator('#winBuilds button').filter({hasText:'انتشار'}).first().evaluate(b=>b.click())
  assert.equal((await next).status(),200)
  const release=await latest();assert.equal(release.bytes,bytes.length);assert.equal(release.version_name,"2.1.9");assert.equal(release.version_code,220)
  const file=p.waitForEvent('download',{timeout:20000})
  await p.goto(origin+'/download/?platform=windows&direct=1')
  const downloaded=await file
  assert.ok(bytes.equals(await readFile(await downloaded.path())))
  const result=await fetch(base+fn,{method:'POST',headers:{apikey:process.env.ANON_KEY,authorization:'Bearer '+jwt,'content-type':'application/json'},
    body:JSON.stringify({action:'unpublish',sha256:release.sha256,version_code:release.version_code})})
  assert.equal(result.status,200);assert.equal(await latest(),null)
  assert.deepEqual(errors,[])
  console.log('PASS: rejected altered installer, uploaded actual EXE through panel, hid draft, published and downloaded identical bytes, unpublished locally')
}finally{await browser.close()}
