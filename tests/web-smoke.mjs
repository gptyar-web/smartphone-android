// Real browser against a local static server; all external API calls are intercepted.
import { chromium } from 'playwright';
import assert from 'node:assert/strict';
const browser=await chromium.launch({headless:true});
const context=await browser.newContext({userAgent:'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/130.0.0.0 Safari/537.36',acceptDownloads:true});
const base='http://127.0.0.1:8080';
const release={"id":"00000000-0000-4000-8000-000000000001","version_name":"9.0.0","version_code":999,"release_notes":"<img src=x onerror=alert(1)>","apk_object_path":"releases/999/TelefonHooshmand-9.0.0.apk","apk_sha256":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","channel":"stable","is_published":true,"published_at":"2026-01-01T00:00:00Z","update_policy":"optional"};
const mock="\nlet session=null;\nconst user={id:'00000000-0000-4000-8000-000000000001',email:'owner@example.test'};\nlet listener=()=>{};\nconst release={\"id\":\"00000000-0000-4000-8000-000000000001\",\"version_name\":\"9.0.0\",\"version_code\":999,\"release_notes\":\"<img src=x onerror=alert(1)>\",\"apk_object_path\":\"releases/999/TelefonHooshmand-9.0.0.apk\",\"apk_sha256\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\",\"channel\":\"stable\",\"is_published\":true,\"published_at\":\"2026-01-01T00:00:00Z\",\"update_policy\":\"optional\"};\nexport function createClient(){\n const query=(table)=>{\n  let one=false,head=false;\n  const q={\n   select(_,options){head=!!options?.head;return q;},eq(){return q;},gte(){return q;},order(){return q;},limit(){return q;},range(){return q;},\n   maybeSingle(){one=true;return q;},single(){one=true;return q;},insert(){return q;},update(){return q;},delete(){return q;},\n   then(resolve,reject){\n    const data=table==='th_admins'?{username:'owner',role:'owner',mfa_required:false}:table==='th_app_settings'?{creator_first_name:'آزمایشی',support_enabled:true}:table==='th_app_releases'?[release]:table==='th_app_installations'?[{install_id:'fixture',app_version_code:999,app_version_name:'=1+1',channel:'stable'}]:[];\n    return Promise.resolve({data:head?null:one?(Array.isArray(data)?data[0]??null:data):(Array.isArray(data)?data:[data]),count:head?1:null,error:null}).then(resolve,reject);\n   }\n  };return q;\n };\n return {from:query,auth:{\n  getSession:async()=>({data:{session},error:null}),\n  getUser:async()=>({data:{user},error:null}),\n  signInWithPassword:async()=>{session={user,access_token:'test-only'};return {data:{user,session},error:null};},\n  signOut:async()=>{session=null;listener('SIGNED_OUT');return {error:null};},\n  onAuthStateChange:fn=>{listener=fn;return {data:{subscription:{unsubscribe(){}}}};},\n  mfa:{getAuthenticatorAssuranceLevel:async()=>({data:{currentLevel:'aal2'},error:null}),listFactors:async()=>({data:{totp:[],phone:[]},error:null})}\n }};\n}";
await context.route('**/*',async route=>{
 const url=new URL(route.request().url());
 if(url.origin===base)return route.continue();
 if(url.hostname==='cdn.jsdelivr.net'||url.hostname==='esm.sh')return route.fulfill({status:200,contentType:'application/javascript',headers:{'access-control-allow-origin':'*'},body:mock});
 if(url.hostname==='efibfevyiepkwpnobaro.supabase.co'){
  const headers={'access-control-allow-origin':'*','access-control-allow-headers':'*','access-control-allow-methods':'GET,HEAD,OPTIONS,POST','access-control-expose-headers':'content-length'};
  if(route.request().method()==='OPTIONS')return route.fulfill({status:204,headers});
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
