import {chromium} from 'playwright'
import assert from 'node:assert/strict'
import {readFile} from 'node:fs/promises'
import path from 'node:path'
const endpoint=process.env.API_URL
assert.equal(endpoint,'http://127.0.0.1:54321')
const browser=await chromium.launch()
const origin='https://telefon.invalid'
const fn='/functions/v1/th-groups'
const errors=[]
const offline=new WeakSet()
async function open(interruptUpload=false){
  const p=await browser.newPage({viewport:{width:400,height:890}})
  p.setDefaultTimeout(23000)
  p.on('pageerror',e=>errors.push(e.message))
  p.on('dialog',d=>d.accept())
  await p.route('**/*',async r=>{
    const u=new URL(r.request().url())
    if(u.origin!==origin)return r.abort()
    if(u.pathname===fn){
      if(offline.has(p))return r.abort('internetdisconnected')
      if(interruptUpload&&r.request().headers()['x-th-action']==='upload'){
        interruptUpload=false
        return r.abort('connectionreset')
      }
      if(r.request().postDataJSON && r.request().headers()['x-th-action']!=='upload' && r.request().postDataJSON().action==='ice'){
        return r.fulfill({json:{servers:[],relay:false}})
      }
      const res=await r.fetch({url:endpoint+fn,maxRedirects:0,headers:{...r.request().headers(),apikey:process.env.ANON_KEY}})
      if(res.status()>=400)console.log('Local room response',res.status(),(await res.json()).error)
      return r.fulfill({response:res})
    }
    if(/^\/[a-z]+\.(html|css|js)$/.test(u.pathname)){
      const source=(await readFile(path.resolve('native',u.pathname.slice(1)),'utf8')).replaceAll('https://efibfevyiepkwpnobaro.supabase.co',origin)
      return r.fulfill({body:source,contentType:u.pathname.endsWith('.html')?'text/html':u.pathname.endsWith('.css')?'text/css':'text/javascript'})
    }
    await r.abort()
  })
  await p.addInitScript(()=>{
    window.THNative={send(data){
      const {id,op,value,code}=JSON.parse(data)
      if(op==='membership')localStorage.setItem('testSession',value)
      if(op==='saveFile'){window.savedFile=[code,atob(value)]}
      const result=op==='boot'?{session:localStorage.getItem('testSession')||''}:true
      queueMicrotask(()=>window.THReply({id,value:result}))
    }}
  })
  await p.goto(origin+'/index.html')
  return p
}
const click=(p,t)=>p.getByText(t,{exact:true}).first().click()
const visible=(p,t)=>p.getByText(t,{exact:true}).first().waitFor()
const names=async(p,a)=>{
  await p.getByPlaceholder('نام',{exact:true}).fill(a)
  await p.getByPlaceholder('نام خانوادگی').fill('آزمون')
}
try{
  const owner=await open(true), guest=await open()
  await click(owner,'ایجاد اتاق');await click(owner,'بله');await names(owner,'مالک')
  await click(owner,'ساخت و دریافت کد')
  const invite=await owner.locator('.card').filter({hasText:'کد دعوت'}).textContent()
  const code=invite.split(' ').pop()
  assert.match(code,/^[a-f0-9]{16}$/)
  await guest.getByPlaceholder('کد ورود',{exact:false}).fill(code)
  await click(guest,'درخواست عضویت');await names(guest,'کاربر');await click(guest,'ارسال درخواست')
  await visible(guest,'در انتظار تأیید مدیر')
  assert.equal(await guest.locator('nav').count(),0)
  await click(owner,'پذیرش')
  await click(guest,'بلند کردن دست')
  await click(owner,'پایان نوبت')
  await click(owner,'اعطای مدیریت گروه')
  await visible(owner,'لغو مدیریت گروه')
  await guest.reload()
  await visible(guest,'پیام‌ها')
  console.log('PASS room UI: admission, hand queue, manager permission, persisted reload without reentering code')
  await click(guest,'پیام‌ها')
  await guest.getByPlaceholder('متن پیام').fill('پیام نخست')
  await click(guest,'ارسال')
  await click(owner,'پیام‌ها');await visible(owner,'پیام نخست')
  await click(owner,'سنجاق')
  await visible(guest,'📌 مشاهده پیام سنجاق‌شده')
  await click(owner,'پاسخ');await owner.getByPlaceholder('متن پیام').fill('پاسخ دوم');await click(owner,'ارسال')
  await visible(guest,'پاسخ دوم')
  await guest.locator('article').filter({hasText:'پاسخ دوم'}).locator('select').selectOption('👍')
  await owner.locator('article small').filter({hasText:'👍'}).waitFor()
  await click(guest,'جست‌وجو در پیام‌ها')
  await guest.getByPlaceholder('جست‌وجوی متن').fill('دوم')
  await click(guest,'جست‌وجو')
  await guest.locator('article').nth(1).waitFor({state:'detached'})
  await visible(guest,'پاسخ دوم')
  await click(owner,'اعضا');await click(owner,'پیام خصوصی')
  await owner.getByPlaceholder('متن پیام').fill('گفتگوی خصوصی');await click(owner,'ارسال')
  await visible(owner,'گفتگوی خصوصی')
  await click(guest,'اعضا');await click(guest,'پیام خصوصی');await visible(guest,'گفتگوی خصوصی')
  console.log('PASS room UI: public exchange, pin, reply, emoji, search and private conversation')
  await click(owner,'نظرسنجی');await owner.getByPlaceholder('عنوان نظرسنجی').fill('زمان مناسب')
  await owner.locator('textarea').fill('شنبه\nیکشنبه')
  await click(owner,'ایجاد نظرسنجی')
  await click(guest,'نظرسنجی');await click(guest,'شنبه · 0 رأی')
  await visible(owner,'شنبه · 1 رأی')
  await click(owner,'پایان نظرسنجی')
  await click(owner,'فایل‌ها')
  await owner.locator('input[type=file]').setInputFiles({name:'doc.txt',mimeType:'text/plain',buffer:Buffer.from('native room')})
  await click(owner,'ارسال فایل')
  await visible(owner,'انتقال متوقف شد.')
  await click(owner,'تلاش مجدد');await visible(owner,'doc.txt')
  await click(guest,'فایل‌ها');await visible(guest,'doc.txt');await click(guest,'رد')
  assert.equal(await guest.evaluate(()=>window.savedFile),undefined)
  await click(guest,'دریافت مجدد')
  await visible(guest,'۱۰۰٪ · انجام شد')
  assert.deepEqual(await guest.evaluate(()=>window.savedFile),['doc.txt','native room'])
  await click(owner,'سرعت');await click(owner,'شروع آزمایش')
  await owner.locator('p.card').filter({hasText:'Mbps'}).waitFor()
  offline.add(guest)
  await guest.context().setOffline(true)
  await visible(guest,'اتصال قطع است. تلاش مجدد خودکار…')
  offline.delete(guest)
  await guest.context().setOffline(false)
  await guest.locator('main > small').filter({hasText:'متصل ·'}).waitFor()
  await visible(guest,'doc.txt')
  console.log('PASS room UI: network interruption, automatic recovery and persistent membership')
  await click(owner,'اعضا');await click(owner,'بستن دائمی اتاق')
  await visible(guest,'ایجاد اتاق')
  assert.deepEqual(errors,[])
  console.log('PASS room UI: poll, vote, close, interrupted upload and retry, reject and redownload file, digest, measured bandwidth and creator closure')
}finally{await browser.close()}
