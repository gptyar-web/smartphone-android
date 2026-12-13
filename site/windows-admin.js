export function windowsAdmin({db,url,key,role,toast}){
  let generation=0
  const get=id=>document.getElementById(id)
  const msg=t=>{get('winStatus').textContent=t}
  const link='https://gptyar-web.github.io/smartphone-android/api/download/?platform=windows&direct=1'
  async function send(info,file){
    const {data:{session}}=await db.auth.getSession()
    if(!session||!['owner','publisher'].includes(role()))throw Error('دسترسی انتشار لازم است.')
    const headers={apikey:key,authorization:'Bearer '+session.access_token,'content-type':file?'application/octet-stream':'application/json'}
    if(file){
      headers['x-th-action']='upload'
      headers['x-th-metadata']=btoa(String.fromCharCode(...new TextEncoder().encode(JSON.stringify(info))))
    }
    const r=await fetch(url+'/functions/v1/th-windows',{method:'POST',headers,body:file||JSON.stringify(info),cache:'no-store',redirect:'error'})
    const body=await r.json()
    if(!r.ok||body.error)throw Error(({denied:'ورود با حساب مدیر دارای نقش مالک یا ناشر لازم است.',unverified:'فایل باید دقیقاً با خروجی تأییدشدهٔ ساخت ویندوز تطبیق داشته باشد.',
      invalid_installer:'فایل نصب ویندوز معتبر نیست.',digest_mismatch:'هش فایل تطبیق ندارد.',rate:'کمی صبر کنید و دوباره تلاش کنید.'})[body.error]||'عملیات انجام نشد. مشخصات و وضعیت نسخه را بررسی کنید.')
    return body
  }
  function text(tag,content,cls=''){
    const n=document.createElement(tag);n.className=cls;n.textContent=content;return n
  }
  function action(label,fn){
    const b=text('button',label,'btn');b.type='button'
    b.onclick=async()=>{b.disabled=true;try{await fn()}catch(e){msg(e.message);toast(e.message,'error')}finally{b.disabled=false}}
    return b
  }
  function render(b){
    const card=text('article','','panel-card')
    card.append(text('h3',b.version_name+' · ساخت '+b.version_code+' · '+(b.is_published?'منتشر شده':b.published_at?'لغو انتشار':'پیش‌نویس')),
      text('p',[b.os,b.arch,b.channel,b.rollout_percent+'٪',b.update_policy==='forced'?'اجباری':'اختیاری',
        (b.bytes/1048576).toFixed(2)+' MB',b.signature==='Valid'?'امضای معتبر':'بدون امضا',
        b.published_at?new Date(b.published_at).toLocaleString('fa-IR',{timeZone:'Asia/Tehran'}):''].join(' · ')),
      text('p',b.release_notes),text('code',b.sha256))
    const actions=text('div','','table-actions')
    const change=async(action,more={})=>{
      if(!confirm('تغییر وضعیت ساخت '+b.version_code+' انجام شود؟'))return
      await send({action,sha256:b.sha256,version_code:b.version_code,...more});await load()
    }
    actions.append(action(b.is_published?'لغو انتشار':'انتشار',()=>change(b.is_published?'unpublish':'publish')))
    if(b.is_published){
      actions.append(action('تغییر درصد انتشار',async()=>{
        const v=prompt('درصد انتشار از ۰ تا ۱۰۰',String(b.rollout_percent))
        if(v!==null&&/^\d{1,3}$/.test(v)&&Number(v)<=100)await change('rollout',{rollout_percent:Number(v)})
      }))
      if(b.channel==='stable'&&b.rollout_percent===100){
        const a=text('a','دانلود آخرین نسخه پایدار','btn');a.href=link;actions.append(a)
      }
    }else if(!b.published_at)actions.append(action('تکمیل پیش‌نویس',()=>{
      for(const field of ['version_name','version_code','os','arch','channel','rollout_percent','update_policy','release_notes'])
        get('winForm').elements.namedItem(field).value=b[field]
      get('winForm').scrollIntoView()
    }))
    card.append(actions);return card
  }
  async function load(){
    const seq=++generation
    msg('در حال بررسی نسخه‌های ویندوز…')
    get('winBuilds').replaceChildren();get('winSettings').hidden=true
    try{
      const data=await send({action:'admin'})
      if(generation!==seq)return
      get('winBuilds').replaceChildren(...data.builds.map(render))
      msg(data.builds.length?'ساخت‌های ثبت‌شده · '+data.builds.length:'هنوز ساخت ویندوز ثبت نشده است.')
      const count=data.stats.length,updates=data.stats.filter(s=>s.upgraded).length
      const problems=data.stats.filter(s=>s.last_error).map(s=>'ساخت '+s.build+' · '+s.last_error)
      get('winStats').textContent='دستگاه‌های فعال ۹۰ روز گذشته (تا هزار مورد اخیر) · '+count+' | دارای ارتقا · '+updates+' | خطاهای گزارش‌شده · '+problems.length
      get('winErrors').textContent=problems.slice(0,40).join('، ')
      if(role()==='owner'){
        get('winSettings').hidden=false
        get('winMaintenance').value=data.cfg.maintenance
        get('winAnnouncements').value=data.cfg.announcements.join('\n')
        get('winShortcuts').value=Object.entries(data.cfg.shortcuts).map(([k,v])=>k+'='+v).join('\n')
      }
    }catch(e){if(generation===seq)msg(e.message)}
  }
  get('winRefresh').onclick=load
  get('winForm').onsubmit=async e=>{
    e.preventDefault();const button=get('winSubmit');button.disabled=true
    try{
      const file=get('winFile').files[0]
      if(!file||!/\.exe$/i.test(file.name)||file.size<65536||file.size>16777216)throw Error('نصب‌کنندهٔ EXE تا ۱۶ مگابایت انتخاب کنید.')
      const bytes=await file.arrayBuffer(),d=new DataView(bytes),off=d.getUint32(60,true)
      if(d.getUint16(0,true)!==0x5a4d||off<64||off+256>file.size||d.getUint32(off,true)!==0x4550||![332,34404].includes(d.getUint16(off+4,true)))throw Error('ساختار فایل ویندوز معتبر نیست.')
      const sha256=Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',bytes)),v=>v.toString(16).padStart(2,'0')).join('')
      const info=Object.fromEntries(new FormData(get('winForm')))
      info.sha256=sha256;info.version_code=Number(info.version_code);info.rollout_percent=Number(info.rollout_percent)
      msg('در حال ارسال و تطبیق فایل · '+sha256)
      await send(info,file);get('winForm').reset();await load();toast('فایل دریافت و پیش‌نویس ثبت شد.','success')
    }catch(e){msg(e.message)}finally{button.disabled=false}
  }
  get('winSettings').onsubmit=async e=>{
    e.preventDefault()
    try{
      const shortcuts={}
      for(const line of get('winShortcuts').value.split('\n').filter(l=>l.trim())){
        const match=line.trim().match(/^([0-9*#]{1,12})=(\d+|reserved)$/)
        if(!match||shortcuts[match[1]])throw Error('کد تکراری یا نامعتبر است.')
        shortcuts[match[1]]=match[2]
      }
      await send({action:'settings',maintenance:get('winMaintenance').value.trim(),shortcuts,
        announcements:get('winAnnouncements').value.split('\n').filter(x=>x.trim())})
      await load();toast('تنظیمات ویندوز ذخیره شد.','success')
    }catch(e){msg(e.message)}
  }
  return {load,clear(){
    generation++;get('winForm').reset();get('winSettings').reset();get('winSettings').hidden=true
    for(const id of ['winStats','winErrors','winBuilds','winStatus'])get(id).replaceChildren()
  }}
}
