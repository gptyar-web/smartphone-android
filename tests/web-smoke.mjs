// Real browser against a local static server; all external API calls are intercepted.
import { chromium } from 'playwright';
import { createHash } from 'node:crypto';
import assert from 'node:assert/strict';
const browser=await chromium.launch({headless:true,executablePath:process.env.CHROMIUM});
const context=await browser.newContext({userAgent:'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/130.0.0.0 Safari/537.36',acceptDownloads:true});
const base='http://127.0.0.1:8080';
const release={"id":"00000000-0000-4000-8000-000000000001","version_name":"9.0.0","version_code":999,"release_notes":"<img src=x onerror=alert(1)>","apk_object_path":"releases/999/TelefonHooshmand-9.0.0.apk","apk_sha256":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","channel":"stable","is_published":true,"published_at":"2026-01-01T00:00:00Z","update_policy":"optional"};
const exe=Buffer.alloc(65536,1)
let win={...release,version_name:"1.0.0",version_code:1,arch:'x64',signature:'NotSigned',os:'Windows 10 2004+ / 11',bytes:exe.length,sha256:createHash('sha256').update(exe).digest('hex'),rollout_percent:100}
let uploads=0
const mock="\nlet session=null;\nconst user={id:'00000000-0000-4000-8000-000000000001',email:'owner@example.test'};\nlet listener=()=>{};\nconst release={\"id\":\"00000000-0000-4000-8000-000000000001\",\"version_name\":\"9.0.0\",\"version_code\":999,\"release_notes\":\"<img src=x onerror=alert(1)>\",\"apk_object_path\":\"releases/999/TelefonHooshmand-9.0.0.apk\",\"apk_sha256\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\",\"channel\":\"stable\",\"is_published\":true,\"published_at\":\"2026-01-01T00:00:00Z\",\"update_policy\":\"optional\"};\nexport function createClient(){\n const query=(table)=>{\n  let one=false,head=false;\n  const q={\n   select(_,options){head=!!options?.head;return q;},eq(){return q;},gte(){return q;},order(){return q;},limit(){return q;},range(){return q;},\n   maybeSingle(){one=true;return q;},single(){one=true;return q;},insert(){return q;},update(){return q;},delete(){return q;},\n   then(resolve,reject){\n    const data=table==='th_admins'?{username:'owner',role:'owner',mfa_required:false}:table==='th_app_settings'?{creator_first_name:'آزمایشی',support_enabled:true}:table==='th_app_releases'?[release]:table==='th_app_installations'?[{install_id:'fixture',app_version_code:999,app_version_name:'=1+1',channel:'stable'}]:[];\n    return Promise.resolve({data:head?null:one?(Array.isArray(data)?data[0]??null:data):(Array.isArray(data)?data:[data]),count:head?1:null,error:null}).then(resolve,reject);\n   }\n  };return q;\n };\n return {from:query,auth:{\n  getSession:async()=>({data:{session},error:null}),\n  getUser:async()=>({data:{user},error:null}),\n  signInWithPassword:async()=>{session={user,access_token:'test-only'};return {data:{user,session},error:null};},\n  signOut:async()=>{session=null;listener('SIGNED_OUT');return {error:null};},\n  onAuthStateChange:fn=>{listener=fn;return {data:{subscription:{unsubscribe(){}}}};},\n  mfa:{getAuthenticatorAssuranceLevel:async()=>({data:{currentLevel:'aal2'},error:null}),listFactors:async()=>({data:{totp:[],phone:[]},error:null})}\n }};\n}";
await context.route('**/*',async route=>{
 const url=new URL(route.request().url());
 if(url.origin===base)return route.continue();
 if(url.hostname==='cdn.jsdelivr.net'||url.hostname==='esm.sh')return route.fulfill({status:200,contentType:'application/javascript',headers:{'access-control-allow-origin':'*'},body:mock});
 if(url.hostname==='efibfevyiepkwpnobaro.supabase.co'){
  const headers={'access-control-allow-origin':'*','access-control-allow-headers':'*','access-control-allow-methods':'GET,HEAD,OPTIONS,POST','access-control-expose-headers':'content-length'};
  if(route.request().method()==='OPTIONS')return route.fulfill({status:204,headers});
  if(url.pathname.endsWith('/th-windows')){
    if(route.request().headers()['x-th-action']==='upload'){uploads++;return route.fulfill({status:403,headers,body:'{}'})}
    const {action}=route.request().postDataJSON()
    if(action==='download')return route.fulfill({status:200,headers,body:exe})
    if(action==='admin')return route.fulfill({status:200,headers,contentType:'application/json',body:JSON.stringify({builds:[win],stats:[],cfg:{announcements:[],maintenance:'',shortcuts:{}}})})
    return route.fulfill({status:200,headers,contentType:'application/json',body:JSON.stringify({release:win})})
  }
  if(url.pathname.includes('/rest/v1/th_app_releases'))return route.fulfill({status:200,headers,contentType:'application/json',body:JSON.stringify([release])});
  if(url.pathname.includes('/storage/v1/object/public/'))return route.fulfill({status:200,headers:{...headers,'content-length':'2048'},body:route.request().method()==='HEAD'?'':'x'.repeat(2048)});
  return route.fulfill({status:400,headers,contentType:'application/json',body:'{"error":"unmocked_request"}'});
 }
 return route.abort();
});
const page=await context.newPage();
const errors=[];
page.on('pageerror',e=>errors.push(String(e)));
try{
 await page.goto(base+'/');
 await page.locator('#username').fill('owner@example.test');
 await page.locator('#password').fill('test-password-only');
 await page.locator('#loginBtn').click();
 await page.locator('#appShell').waitFor({state:'visible'});
 await page.waitForFunction(()=>document.querySelector('#overviewReleases').textContent.includes('9.0.0'));
 await page.locator('[data-page="analytics"]').click();
 const download=page.waitForEvent('download');
 await page.locator('#exportAnalyticsBtn').click();
 const csv=await (await download).createReadStream();
 let csvText='';for await(const chunk of csv)csvText+=chunk.toString();
 assert.ok(csvText.includes("'=1+1"),'CSV formula escaped');
 await page.locator('[data-page="windows"]').click()
 await page.locator('#winBuilds h3').waitFor()
 await page.locator('#winForm [name=version_name]').fill('1.0.0')
 await page.locator('#winForm [name=version_code]').fill('1')
 await page.locator('#winForm [name=release_notes]').fill('test')
 await page.locator('#winFile').setInputFiles({name:'invalid.exe',mimeType:'application/octet-stream',buffer:exe})
 await page.locator('#winSubmit').click()
 await page.waitForFunction(()=>document.querySelector('#winStatus').textContent.includes('ساختار'))
 assert.equal(uploads,0)
 console.log('PASS browser: Windows admin view and reject renamed non-PE before upload')
 await page.locator('#logoutBtn').click();
 await page.locator('#loginView').waitFor({state:'visible'});
 assert.equal(await page.locator('#password').inputValue(),'');
 assert.equal(await page.locator('#appShell').isVisible(),false);
 console.log('PASS browser: admin login, analytics CSV escaping, logout (mock backend)');
 await page.goto(base+'/api/download/');
 await page.waitForFunction(()=>document.querySelector('#download').getAttribute('aria-disabled')==='false');
 assert.equal(await page.locator('#notes').textContent(),release.release_notes);
 assert.equal(await page.locator('#notes img').count(),0);
 assert.ok((await page.locator('#checksum').textContent()).includes(release.apk_sha256));
 console.log('PASS browser: stable download metadata, checksum, escaped notes');
 await page.locator('#winDownload').waitFor()
 assert.equal(await page.locator('#winNotes img').count(),0)
 assert.ok(await page.locator('#winSignatureWarning').isVisible(),'unsigned Windows build must show a SmartScreen warning')
 assert.match(await page.locator('#winSignatureWarning').textContent(),/SmartScreen/)
 assert.ok((await page.locator('#winMeta').textContent()).includes('فاقد امضای دیجیتال'))
 const w=page.waitForEvent('download',{timeout:10000})
 await page.goto(base+'/api/download/?direct=1&platform=windows')
 const file=await w
 assert.ok(file.suggestedFilename().endsWith('.exe'))
 let received=Buffer.alloc(0)
 for await (const chunk of await file.createReadStream())received=Buffer.concat([received,chunk])
 assert.deepEqual(received,exe)
 win={...win,is_published:false}
 await page.goto(base+'/api/download/?direct=1&platform=windows')
 await page.waitForFunction(()=>document.querySelector('#winStatus').textContent.includes('دسترس نیست'))
 assert.ok(await page.locator('#winDownload').isDisabled())
 win={...win,is_published:true,sha256:'b'.repeat(64)}
 await page.goto(base+'/api/download/?direct=1&platform=windows')
 await page.waitForFunction(()=>document.querySelector('#winStatus').textContent.includes('تطبیق ندارد'))
 win=null
 await page.goto(base+'/api/download/')
 await page.waitForFunction(()=>document.querySelector('#winStatus').textContent.includes('هنوز'))
 for(const suffix of ['?direct=1','?direct=1&platform=android']){
   const next=page.waitForRequest(r=>r.method()==='GET'&&r.url().endsWith('.apk'),{timeout:10000})
   await page.goto(base+'/api/download/'+suffix)
   await next
 }
 console.log('PASS browser: Windows direct download bytes, draft, mismatch, absent, legacy and Android direct links')
 await page.goto(base+'/windows/play/');
 await page.locator('#dialerView').waitFor({state:'visible'});
 assert.ok(await page.locator('#connectButton').isDisabled());
 for(const digit of '123456')await page.locator('[data-digit="'+digit+'"]').click();
 assert.equal(await page.locator('#digitCount').textContent(),'6 / 6');
 assert.equal(await page.locator('#connectButton').isDisabled(),false);
 await page.locator('[data-action="backspace"]').click();
 assert.ok(await page.locator('#connectButton').isDisabled());
 await page.locator('[data-action="clear"]').click();
 assert.equal(await page.locator('#digitCount').textContent(),'0 / 6');
 console.log('PASS browser: Windows room keypad and six-digit gate (no audio test)');
 assert.deepEqual(errors,[]);
}finally{await context.close();await browser.close();}
