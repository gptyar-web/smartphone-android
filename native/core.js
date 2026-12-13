export const url='https://efibfevyiepkwpnobaro.supabase.co',apikey='sb_publishable_zbEGYX6DGhjFRQf6FWiIWQ_IdYj84nW'
export const android=!!window.THNative
export const $=id=>document.getElementById(id)
export function el(tag,text='',cls=''){
  const n=document.createElement(tag); n.textContent=text; n.className=cls; return n
}
export function row(...children){const r=el('div','','row'); r.append(...children);return r}
export function field(hint,max=120){
  const n=el('input');n.placeholder=hint;n.maxLength=max;n.setAttribute('aria-label',hint);return n
}
let timer
export function tell(message){
  clearTimeout(timer);$('notice').hidden=false;$('notice').textContent=message
  timer=setTimeout(()=>$('notice').hidden=true,6500)
}
export function btn(label,fn,cls=''){
  const n=el('button',label,cls)
  n.onclick=async()=>{n.disabled=true;try{await fn()}catch(e){tell(e.message||'عملیات انجام نشد')}finally{n.disabled=false}}
  return n
}
export function view(title,back){
  $('main').replaceChildren();$('title').textContent=title
  $('back').hidden=!back;$('back').onclick=back||null;window.scrollTo(0,0)
  return $('main')
}
let seq=0
const waiting=new Map()
window.THReply=({id,value,error})=>{
  const entry=waiting.get(id)
  if(!entry)return
  waiting.delete(id)
  error?entry.reject(new Error(error)):entry.resolve(value)
}
if(!android)window.chrome?.webview?.addEventListener('message',e=>window.THReply(e.data))
export function host(op,value='',code='',previous=''){
  return new Promise((resolve,reject)=>{
    const id=++seq,payload={id,op,value,code,previous}
    waiting.set(id,{resolve,reject})
    try{if(android)window.THNative.send(JSON.stringify(payload));else window.chrome.webview.postMessage(payload)}
    catch(e){waiting.delete(id);reject(e)}
  })
}
export async function api(fn,data,signal){
  const r=await fetch(url+'/functions/v1/'+fn,{method:'POST',headers:{apikey,'content-type':'application/json'},cache:'no-store',redirect:'error',body:JSON.stringify(data),signal})
  const body=await r.json()
  if(!r.ok||body.error)throw Object.assign(new Error(body.message||'درخواست انجام نشد. دسترسی یا اتصال را بررسی کنید.'),{reason:body.error})
  return body
}
// Since 2023 Iran has used UTC+03:30 year-round. Some Android WebViews
// still ship older timezone data, so use the fixed civil offset after that date.
const tehranStart=Date.UTC(2023,0,1)
const iranOffset=12600000
function iranDate(t,options){
  const instant=new Date(t)
  if(!Number.isFinite(instant.getTime()))throw Error('تاریخ معتبر نیست.')
  const modern=instant.getTime()>=tehranStart
  const adjusted=modern?new Date(instant.getTime()+iranOffset):instant
  return new Intl.DateTimeFormat('fa-IR-u-ca-persian',{...options,timeZone:modern?'UTC':'Asia/Tehran'}).format(adjusted)
}
export function date(t=Date.now()){
  return iranDate(t,{year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',hourCycle:'h23'})
}
export function digits(t){return String(t??'').replace(/[٠-٩۰-۹]/g,c=>String(c.charCodeAt(0)&15)).trim()}
// Convert a user-entered Solar Hijri civil day to its Gregorian ISO date for
// the database day filter. Intl remains the calendar source of truth.
export function persianDay(input){
  const value=digits(input).replace(/-/g,'/')
  if(!value)return null
  const match=/^(\d{4})\/(\d{1,2})\/(\d{1,2})$/.exec(value)
  if(!match)throw Error('تاریخ شمسی را مانند ۱۴۰۵/۰۹/۲۲ وارد کنید.')
  const y=Number(match[1]),m=Number(match[2]),d=Number(match[3])
  if(y<1200||y>1600||m<1||m>12||d<1||d>(m<=6?31:30))throw Error('تاریخ شمسی معتبر نیست.')
  const formatter=new Intl.DateTimeFormat('en-US-u-ca-persian-nu-latn',{timeZone:'UTC',year:'numeric',month:'numeric',day:'numeric'})
  const start=Date.UTC(y+621,2,18)
  for(let i=0;i<370;i++){
    const candidate=new Date(start+i*86400000)
    const parts=Object.fromEntries(formatter.formatToParts(candidate).filter(p=>p.type!=='literal').map(p=>[p.type,Number(p.value)]))
    if(parts.year===y&&parts.month===m&&parts.day===d)return candidate.toISOString().slice(0,10)
  }
  throw Error('این روز در تقویم شمسی وجود ندارد.')
}
export const sys={'100':'تنظیمات ویندوز','101':'وای‌فای','102':'بلوتوث','103':'اتصال اینترنت','104':'نمایشگر','105':'صدا','106':'تاریخ و ساعت','108':'موقعیت مکانی','111':'تنظیمات برنامه‌ها','113':'دوربین','114':'ماشین‌حساب','115':'مرورگر','117':'تقویم','118':'دسترسی‌پذیری','119':'زبان','120':'حافظه','122':'پخش صدای آزمایشی','123':'مدیریت فایل‌ها','124':'تصاویر','126':'ایمیل','127':'نقشه','1395':'مکالمه بی‌سیم گروهی'}
export const validCode=v=>/^[0-9*#]{1,12}$/.test(v)&&/\d/.test(v)&&!/^(86|1395|1(0[0-9]|1[0-9]|2[0-7])|911|999|000|190|197|9999|9112)$/.test(v.replace(/[*#]/g,''))
