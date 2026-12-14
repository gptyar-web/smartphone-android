import {chromium} from 'playwright'
import {readFile} from 'node:fs/promises'
import path from 'node:path'
import {createHash} from 'node:crypto'
import assert from 'node:assert/strict'
const base=process.env.API_URL
assert.equal(base,'http://127.0.0.1:54321')
const dir=process.env.TH_TEST_ARTIFACT, apkDir=process.env.TH_APK_TEST_DIR
const token=await readFile(path.join(dir,'session.tmp'),'utf8')
const origin='http://127.0.0.1:8137'
const file=path.join(apkDir,'TelefonHooshmand-release.apk')
const bytes=await readFile(file)
const digest=createHash('sha256').update(bytes).digest('hex')
const {version_code:versionCode,version_name:versionName}=JSON.parse(await readFile(path.join(apkDir,'metadata.json'),'utf8'))
assert.equal(digest,(await readFile(path.join(apkDir,'release.sha256'),'utf8')).split(' ')[0])
const cert=(await readFile(path.join(apkDir,'release-signature.txt'),'utf8')).match(/Signer #1 certificate SHA-256 digest: ([0-9a-f]{64})/)[1]
assert.equal(cert,'826f166a4963e424352ad12624bb333095f6a12d940007796f25db9d79f592d1')
const apkPath='releases/'+versionCode+'/TelefonHooshmand-'+versionName+'-'+digest.slice(0,24)+'.apk'
const pub=base+'/storage/v1/object/public/telefon-hooshmand-apks/'+apkPath
const key=process.env.ANON_KEY
const service=process.env.SERVICE_ROLE_KEY
const client={apikey:key,authorization:'Bearer '+token,'content-type':'application/json'}
const register=await fetch(base+'/rest/v1/rpc/th_register_verified_release_artifact',{
  method:'POST',headers:{apikey:service,authorization:'Bearer '+service,'content-type':'application/json'},
  body:JSON.stringify({p_version_name:versionName,p_version_code:versionCode,p_path:apkPath,p_hash:digest,p_cert:cert,p_commit:process.env.TH_APK_SOURCE_SHA})
})
assert.ok(register.ok,'isolated registry status '+register.status)
assert.equal((await fetch(pub,{method:'HEAD'})).ok,false,'draft exposure')
const bad=await fetch(base+'/functions/v1/th-ci-release-upload',{method:'POST',headers:{apikey:key,'x-th-action':'publish-apk'}})
assert.equal(bad.status,403)
const browser=await chromium.launch()
try{
 const page=await browser.newPage()
 const html=(await readFile('site/index.html','utf8')).split('<script type="module">')[0]+'</body></html>'
 await page.route(origin+'/',r=>r.fulfill({contentType:'text/html',body:html}))
 await page.route('https://**/*',r=>r.abort())
 await page.goto(origin)
 await page.evaluate(async({token,key,base,versionCode,versionName})=>{
   const {publishAndroid}=await import('/apk-admin.js')
   const db={auth:{getSession:async()=>({data:{session:{access_token:token}}})}}
   window.submitApk=async()=>publishAndroid({db,key,url:base,versionName,versionCode,file:document.getElementById('apkFile').files[0],
     policy:'optional',notes:'نسخه آزمایشی',minSupported:1,channel:'stable',rollout:100})
 },{token,key,base,versionCode,versionName})
 const input=page.locator('#apkFile')
 const altered=Buffer.from(bytes.subarray(0,4096))
 altered[100]^=1
 await input.setInputFiles({name:'altered.apk',mimeType:'application/vnd.android.package-archive',buffer:altered})
 const failed=page.waitForResponse(r=>r.request().method()==='POST'&&r.url().endsWith('/th-ci-release-upload'))
 await assert.rejects(page.evaluate(()=>window.submitApk()))
 assert.equal((await failed).status(),409)
 assert.equal((await fetch(pub,{method:'HEAD'})).ok,false)
 await input.setInputFiles(file)
 const releaseId=await page.evaluate(()=>window.submitApk())
 assert.match(releaseId,/^[a-f0-9-]{36}$/)
 const res=await fetch(pub)
 assert.ok(res.ok,'local download '+res.status)
 assert.ok(bytes.equals(Buffer.from(await res.arrayBuffer())))
 const query=base+'/rest/v1/th_app_releases?select=version_name,version_code,apk_sha256&is_published=eq.true&version_code=eq.'+versionCode
 const current=async()=>await (await fetch(query,{headers:{apikey:key}})).json()
 assert.deepEqual(await current(),[{version_name:versionName,version_code:versionCode,apk_sha256:digest}])
 const undo=await fetch(base+'/rest/v1/rpc/th_unpublish_verified_release',{method:'POST',headers:client,body:JSON.stringify({p_id:releaseId})})
 assert.ok(undo.ok)
 assert.deepEqual(await current(),[])
 console.log('PASS: isolated signed APK registry, no public draft, rejected anonymous and changed bytes, actual browser module upload, publish, identical download, delisting',versionName,versionCode,digest)
}finally{await browser.close()}
