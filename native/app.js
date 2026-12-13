import {android,$,el,row,btn,view,tell,field,host,api,date,digits,sys,validCode} from './core.js'
let boot,settings,identity,remote={},commands=[],history=[],generation=0
const now=()=>{$('clock').textContent=date()+' · ایران'}
now();setInterval(now,1000)
const clean=s=>({light:s.light===true,auto:s.auto!==false,beta:s.beta===true})
const save=()=>host('settings',JSON.stringify(settings))
const saveHistory=()=>host('history',JSON.stringify(history))
const cleanHistory=rows=>Array.isArray(rows)?rows.filter(r=>r&&/^[0-9*#]{1,12}$/.test(r.code)&&Number.isSafeInteger(r.at)&&r.at>=0&&r.at<=253402300799999).slice(0,100):[]
function apply(){document.body.classList.toggle('light',settings.light)}
function show(title,back=dial){generation++;return view(title,back)}
async function refresh(report=false){
  if(boot.testing||!navigator.onLine)return
  const data=await api('th-windows',{action:'config',build:boot.build,report,channel:settings.beta?'beta':'stable',installation:identity.installation_id},AbortSignal.timeout(9000))
  remote=data;await host('identity',JSON.stringify({...identity,remote}))
  const overlap=commands.filter(c=>data.shortcuts?.[c.code])
  if(overlap.length)tell('فرمان مدیریتی اولویت دارد. کد شخصی را تغییر دهید '+overlap.map(c=>c.code).join('، '))
}
async function run(code){
  code=digits(code)
  if(!code)return
  if(code==='1395')return openRooms()
  if(sys[code])await host('system',code)
  else {
    try{await refresh()}catch{}
    const target=remote.shortcuts?.[code]
    if(!validCode(code))return tell('این کد رزرو شده است.')
    if(target&&sys[target]&&target!=='1395')await host('system',target)
    else if(target==='1395')return openRooms()
    else if(target)return tell('فرمان رزرو شده است.')
    else if(commands.some(c=>c.code===code))await host('launch','',code)
    else return tell('این کد ثبت نشده است.')
  }
  history.unshift({code,at:Date.now()});history=history.slice(0,100);await saveHistory()
}
function dial(){
  const m=show('تلفن هوشمند',null),pad=el('div','','pad'),box=el('div','','dialer'),code=field('کد دستوری',12)
  code.id='code';code.autocomplete='off'
  code.oninput=()=>code.value=digits(code.value).replace(/[^0-9*#]/g,'')
  const go=btn('اجرای فرمان',()=>run(code.value),'primary wide')
  code.onkeydown=e=>{if(e.key==='Enter')go.click()}
  for(const d of '123456789*0#')pad.append(btn(d,()=>{if(code.value.length<12)code.value+=d}))
  box.append(code,pad,row(btn('پاک کردن',()=>code.value=''),btn('⌫',()=>code.value=code.value.slice(0,-1)),btn('اتاق‌ها · ۱۳۹۵',openRooms)),go)
  m.append(box,row(btn('فرمان‌ها',guide),btn('تاریخچه',()=>{const p=show('تاریخچه');p.append(el('p',history.map(r=>r.code+' · '+date(r.at)).join('\n')||'هنوز فرمانی اجرا نشده است.'),
    btn('پاک کردن',async()=>{if(confirm('تاریخچه پاک شود؟')){history=[];await saveHistory();dial()}}))}),btn('تنظیمات',options),btn('اطلاعیه‌ها',notices),btn('پشتیبانی',support)))
  if(remote.maintenance)m.prepend(el('p',remote.maintenance,'card'))
}
async function guide(){
  commands=await host('commands')
  const m=show('فرمان‌ها')
  m.append(row(btn('افزودن برنامه',()=>assign(true),'primary'),btn('افزودن فایل',()=>assign(false))))
  for(const c of commands)m.append(row(el('span',c.code+' · '+c.label+(remote.shortcuts?.[c.code]?' · تداخل':'')),btn('ویرایش',()=>assign(c.app,c.code)),btn('حذف',async()=>{if(confirm('کد حذف شود؟')){await host('remove','',c.code);await guide()}})))
  m.append(el('h2','راهنمای فرمان‌ها'))
  for(const [code,action] of Object.entries(remote.shortcuts||{}))if(validCode(code)&&sys[action])m.append(el('p',code+' · '+sys[action]+' (مدیریتی)'))
  for(const [code,label] of Object.entries(sys))m.append(row(el('span',label),btn(code,()=>run(code))))
}
async function assign(app,previous=''){
  const v=digits(prompt('کد شخصی',previous)||'')
  if(!v)return
  if(!validCode(v)||commands.some(c=>c.code===v&&v!==previous))return tell('کد نامعتبر، تکراری یا رزرو شده است.')
  await refresh()
  if((!boot.testing&&!navigator.onLine)||!remote.shortcuts||remote.shortcuts[v])return tell('برای بررسی آزاد بودن کد به اینترنت و کد آزاد نیاز دارید.')
  const select=async key=>{await refresh();if(!navigator.onLine||!remote.shortcuts||Object.prototype.hasOwnProperty.call(remote.shortcuts,v))return tell('کد در سامانه رزرو شده یا قابل بررسی نیست.');if(await host(app?'addApp':'addFile',key,v,previous))await guide()}
  if(!app)return select('')
  const m=show('انتخاب برنامه',guide)
  m.append(btn('انتخاب از رایانه',()=>select(''),'wide'))
  for(const item of await host('apps')){
    const b=btn(item.label,()=>select(item.key),'wide'),icon=el('img')
    icon.src='data:image/png;base64,'+item.icon;icon.width=28;icon.alt='';b.prepend(icon);m.append(b)
  }
}
function options(){
  const m=show('تنظیمات')
  for(const [k,t] of Object.entries({light:'ظاهر روشن',auto:'بررسی خودکار نسخه',beta:'دریافت نسخه آزمایشی'})){
    const label=el('label',t,'wide'),check=el('input');check.type='checkbox';check.checked=settings[k]
    check.onchange=async()=>{settings[k]=check.checked;apply();await save()};label.prepend(check);m.append(label)
  }
  const lock=async op=>{if(await host('lock',op)){boot.locked=op!=='disable';options()}else tell('تغییری انجام نشد.')}
  m.append(btn(boot.locked?'تغییر گذرواژه':'قفل با گذرواژه',()=>lock('set'),'wide'))
  if(boot.locked)m.append(btn('غیرفعال کردن قفل',()=>lock('disable'),'wide'))
  m.append(row(btn('پشتیبان تنظیمات',async()=>{await save();await host('backup')}),btn('بازیابی',async()=>{const s=await host('restore');if(s){settings=clean(JSON.parse(s));await save();apply();options()}})),el('p','تلفن هوشمند ویندوز · '+boot.version+' ('+boot.build+')'),btn('بررسی نسخه جدید',()=>updates(true),'wide'))
}
async function updates(manual){
  await refresh(true)
  const r=remote.release
  if(!r||r.version_code<=boot.build){if(manual)tell(navigator.onLine?'نسخه تازه‌ای یافت نشد.':'اتصال اینترنت را بررسی کنید.');return}
  if(!manual&&r.update_policy!=='forced'&&!confirm('نسخه تازه موجود است. مشاهده شود؟'))return
  const m=show('به‌روزرسانی',r.update_policy==='forced'?null:dial)
  m.append(el('p',r.version_name+'\n'+r.release_notes),el('p','SHA-256 '+r.sha256),btn('دریافت و بررسی فایل',async()=>{
    if(await host('updates',JSON.stringify({sha256:r.sha256,bytes:r.bytes,installation:identity.installation_id,channel:settings.beta?'beta':'stable'})))tell('هش فایل تأیید و نصب‌کننده ذخیره شد.')
  },'primary wide'))
}
async function notices(){
  const m=show('اطلاعیه‌ها');await refresh()
  for(const a of remote.announcements||[])m.append(el('p',a,'card'))
  if(!m.childElementCount)m.append(el('p','اطلاعیه‌ای وجود ندارد.'))
}
const ticket=(action,body)=>api('th-support',{action,...identity,...body})
async function support(){
  const m=show('پشتیبانی'),subject=field('موضوع'),message=field('پیام',4000)
  m.append(subject,message,btn('ایجاد درخواست',async()=>{await ticket('create',{subject:subject.value,message:message.value});await support()},'primary'))
  for(const t of (await ticket('list',{include_messages:false})).tickets)m.append(btn(t.subject,()=>thread(t),'wide'))
}
async function thread(t){
  const m=show(t.subject,support)
  const detail=(await ticket('messages',{ticket_id:t.id})).ticket
  for(const a of detail.messages)m.append(el('p',(a.sender_role==='admin'?'مدیر':'شما')+' · '+date(a.created_at)+'\n'+a.message,'card'))
  const f=field('پاسخ',4000)
  if(detail.status!=='closed')m.append(f,row(btn('ارسال',async()=>{await ticket('reply',{ticket_id:t.id,message:f.value});await thread(t)}),
    btn('بستن',async()=>{await ticket('close',{ticket_id:t.id});await support()})))
}
async function openRooms(){
  if(remote.maintenance)return tell(remote.maintenance)
  const {rooms}=await import('./rooms.js')
  await rooms(android?()=>host('exit'):dial)
}
async function start(){
  boot=await host('boot')
  if(android)return openRooms()
  settings=clean(JSON.parse(boot.settings||'{}'));apply()
  const {remote:cached,...stored}=JSON.parse(boot.identity||'{}')
  remote=cached||{};identity=stored
  if(!identity.installation_id){
    identity={installation_id:crypto.randomUUID(),access_token:Array.from(crypto.getRandomValues(new Uint8Array(32)),v=>v.toString(16).padStart(2,'0')).join('')}
    await host('identity',JSON.stringify(identity))
  }
  commands=await host('commands')
  history=cleanHistory(JSON.parse(boot.history||'[]'))
  if(boot.session&&JSON.parse(boot.session).last&&!boot.testing)await openRooms()
  else dial()
  await host('ready')
  if(!boot.testing){
    let reported=false
    window.addEventListener('unhandledrejection',()=>{
      if(reported||!navigator.onLine)return
      reported=true
      api('th-windows',{action:'config',report:true,build:boot.build,error:'startup',installation:identity.installation_id}).catch(()=>{})
    })
  }
  if(!boot.testing)(settings.auto&&!JSON.parse(boot.session||"{}").last?updates(false):refresh(true)).catch(()=>tell('حالت آفلاین · فرمان‌های ذخیره‌شده در دسترس‌اند.'))
}
start().catch(e=>tell('راه‌اندازی انجام نشد. '+e.message))
