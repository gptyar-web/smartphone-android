import {android,$,el,field,row,btn,view,tell,date,persianDay,host,api,url,apikey} from './core.js'
import {Voice} from './media.js'

const hex=bytes=>Array.from(bytes,v=>v.toString(16).padStart(2,'0')).join('')
const rand=()=>hex(crypto.getRandomValues(new Uint8Array(32)))
const group='th-groups'
let exit,saved,active
const messages={unavailable:'کد صحیح نیست یا ورود بسته است.',rate:'تعداد درخواست‌ها زیاد است. کمی صبر کنید.',capacity:'ظرفیت تکمیل است.',name_required:'نام و نام خانوادگی را وارد کنید.',revoked:'دسترسی لغو یا اتاق بسته شده است.',already_voted:'رأی شما قبلاً ثبت شده است.',denied:'مجوز این کار را ندارید.',invalid_choices:'۲ تا ۸ گزینهٔ مجزا وارد کنید.',pending:'در انتظار تأیید مدیر',maintenance:'اتاق‌ها موقتاً در دسترس نیستند.'}
async function request(action,token,body={}){
  try{return await api(group,{...body,action,token},AbortSignal.timeout(18000))}
  catch(e){if(messages[e.reason])e.message=messages[e.reason];throw e}
}
async function persist(){
  if(!await host('membership',JSON.stringify(saved)))throw Error('ذخیرهٔ امن عضویت انجام نشد.')
}
async function recoverEntry(){
  const p=saved.pending
  if(!p)return null
  const info=await request(p.action,p.token,p.body)
  const item={room:info.room,token:p.token,code:info.code,title:p.title}
  if(!saved.rooms.some(x=>x.room===item.room))saved.rooms.push(item)
  saved.last=item.room;delete saved.pending
  await persist()
  return saved.rooms.find(x=>x.room===item.room)
}
async function recoverRotation(item){
  if(!item.next)return
  try{
    await request('status',item.next)
    item.token=item.next;delete item.next;await persist();return
  }catch(e){if(e.reason!=='revoked')throw e}
  await request('rotate',item.token,{next:item.next})
  item.token=item.next;delete item.next;await persist()
}
export async function rooms(back){
  exit=back
  const boot=await host('boot')
  saved=JSON.parse(boot.session||'{"rooms":[]}')
  if(!Array.isArray(saved.rooms))throw Error('اطلاعات عضویت معتبر نیست.')
  if(saved.pending){
    try{const item=await recoverEntry();if(item)return enter(item)}
    catch(e){tell('درخواست ذخیره‌شده هنوز تکمیل نشده است. در فهرست اتاق‌ها دوباره تلاش کنید.')}
  }
  if(saved.last&&saved.rooms.some(r=>r.room===saved.last))return enter(saved.rooms.find(r=>r.room===saved.last))
  else lobby()
}
function lobby(){
  const m=view('اتاق‌های دائمی',exit)
  m.append(el('h2','مکالمه بی‌سیم گروهی'),el('p','برای برگشت به یک اتاق، نام آن را انتخاب کنید. میکروفون هنگام ورود خاموش است.','muted'))
  for(const item of saved.rooms)m.append(btn((item.title||'اتاق '+item.room.slice(0,8))+(item.code?' · سازنده':''),()=>enter(item),'wide'))
  if(saved.pending){
    m.append(el('p','یک درخواست عضویت یا ساخت اتاق ذخیره شده است. برای جلوگیری از ایجاد اتاق تکراری، ابتدا همان درخواست را تکمیل کنید.','card'),
      btn('تلاش مجدد',async()=>{const item=await recoverEntry();if(item)await enter(item)},'primary wide'))
    return
  }
  m.append(btn('ایجاد اتاق',create,'primary wide'))
  const code=field('کد ورود ۱۶ رقمی و حرفی',16)
  code.dir='ltr';code.autocomplete='off'
  m.append(code,btn('درخواست عضویت',async()=>{
    const token=rand(),value=code.value.trim().toLowerCase()
    if(!/^[a-f0-9]{16}$/.test(value))return tell('کد اتاق را کامل وارد کنید.')
    const {chat}=await request('inspect',token,{code:value})
    details(false,chat,token,value)
  },'wide'))
}
function create(){
  const m=view('ایجاد اتاق',lobby)
  m.append(el('h2','آیا می‌خواهید پیام‌رسان گروهی برای این اتاق فعال باشد؟'),
    row(btn('بله',()=>details(true,true,rand()),'primary'),btn('خیر',()=>details(true,false,rand()))))
}
function details(creator,chat,token,code){
  const m=view(creator?'ساخت اتاق':'درخواست عضویت',lobby)
  const title=field('نام اتاق روی این دستگاه (اختیاری)',32),first=field('نام',40),last=field('نام خانوادگی',40)
  m.append(title)
  if(chat)m.append(el('p','نام نمایشی شما در اتاق دیده می‌شود.'),first,last)
  m.append(btn(creator?'ساخت و دریافت کد':'ارسال درخواست',async()=>{
    if(chat&&(!first.value.trim()||!last.value.trim()))return tell(messages.name_required)
    if(saved.rooms.length>=40)return tell('ظرفیت اتاق‌های ذخیره‌شده پر است.')
    saved.pending={action:creator?'create':'join',token,body:{chat,code,...(chat?{first:first.value,last:last.value}:{})},title:title.value.trim()}
    await persist()
    try{const item=await recoverEntry();if(item)await enter(item)}
    catch(e){
      if(['unavailable','capacity','name_required','invalid_code','revoked'].includes(e.reason)){
        delete saved.pending;await persist()
      }
      throw e
    }
  },'primary wide'))
}
async function enter(item){
  if(active)active.stop()
  if(item.next)await recoverRotation(item)
  saved.last=item.room;await persist()
  active=new Room(item)
  active.start()
}
class Room{
  constructor(item){
    this.item=item;this.session=crypto.randomUUID();this.state={};this.tab='people';this.closed=false
    this.call=(action,data)=>request(action,this.item.token,data)
    this.rotating=false
    this.voice=new Voice(this.call,this.session,(count,mic,relay)=>{
      if(this.closed||!this.mic)return
      this.mic.textContent=mic?'قطع میکروفون':'روشن کردن میکروفون'
      this.mic.className=mic?'primary':''
      this.audio.textContent='ارتباط صوتی با '+count+' نفر'+(relay===false?' · بدون سرور واسط':'')
    },()=>this.sync())
    this.network=navigator.connection?.type||navigator.connection?.effectiveType
    this.networkChange=()=>{
      const next=navigator.connection?.type||navigator.connection?.effectiveType
      if(next&&next!==this.network){this.network=next;this.reconnect()}
    }
    this.reconnect=()=>{
      if(this.closed)return
      this.session=this.voice.session=crypto.randomUUID()
      this.voice.cursor=0
      for(const id of this.voice.peers.keys())this.voice.remove(id)
      this.sync()
    }
  }
  start(){
    const m=view(this.item.title||'اتاق '+this.item.room.slice(0,8),()=>this.leave())
    this.status=el('small','در حال اتصال…');this.body=el('div')
    m.append(this.status,this.body,btn('خروج با حفظ عضویت',()=>this.leave(),'wide'))
    window.addEventListener('online',this.reconnect)
    navigator.connection?.addEventListener('change',this.networkChange)
    this.sync()
  }
  stop(){
    this.closed=true;clearTimeout(this.timer);this.observer?.disconnect()
    this.transfer?.abort();this.speedAbort?.abort();this.voice.stop();window.removeEventListener('online',this.reconnect)
    navigator.connection?.removeEventListener('change',this.networkChange)
    active=null
  }
  async leave(forget=false){
    if(this.closed)return
    this.stop()
    if(forget)saved.rooms=saved.rooms.filter(i=>i.room!==this.item.room)
    else this.call('leave',{session:this.session}).catch(()=>{})
    saved.last=null;await persist();lobby()
  }
  can(right){return this.state.owner||this.state.rights?.includes(right)}
  name(id){return this.state.members?.find(x=>x.id===id)?.label||'عضو پیشین'}
  async mutate(action,extra){
    await this.call(action,extra)
    if(this.closed)return
    this.voice.changed();this.dirty=true;await this.sync()
  }
  async sync(){
    if(this.closed||this.rotating)return
    if(this.busy){this.again=true;return}
    clearTimeout(this.timer);this.busy=true
    try{
      const session=this.session
      const data=await this.call('sync',{session,cursor:this.voice.cursor,revision:this.state.revision})
      if(this.closed||this.rotating)return
      if(session!==this.session){this.again=true;return}
      this.lastOK=Date.now()
      if(data.state==='pending'){this.status.textContent=messages.pending;return}
      this.status.textContent='متصل · '+data.members.filter(m=>m.online).length+' نفر آنلاین'
      const changed=data.revision!==this.state.revision||this.dirty
      const roster=JSON.stringify(data.members)!==JSON.stringify(this.state.members)
      this.state={...this.state,...data};this.dirty=false
      if(!this.panel)this.layout()
      if(this.tab==='people'&&(changed||roster))this.people()
      if(this.tab==='polls'&&changed)this.pollList()
      if(this.tab==='chat'&&roster)this.recipients()
      if(this.tab==='chat'&&changed)await this.history()
      if(this.tab==='files'&&changed)this.fileList()
      try{await this.voice.sync(this.state)}catch{this.audio.textContent='در حال تلاش برای اتصال صدا…'}
    }catch(e){
      if(this.closed||this.rotating)return
      if(e.reason==='revoked'){await this.leave(true);tell(messages.revoked);return}
      this.status.textContent='اتصال قطع است. تلاش مجدد خودکار…'
      if(!this.lastOK||Date.now()-this.lastOK>25000){
        this.voice.mute();for(const id of this.voice.peers.keys())this.voice.remove(id)
        this.body.replaceChildren();this.panel=null;this.state={};this.observer?.disconnect()
      }
    }finally{
      this.busy=false
      if(!this.closed&&!this.rotating)this.timer=setTimeout(()=>this.sync(),this.again||this.state.signals?.length===32?10:this.state.me?3200:6500)
      this.again=false
    }
  }
  layout(){
    this.audio=el('small');this.mic=btn('روشن کردن میکروفون',()=>this.voice.microphone())
    const nav=el('nav')
    this.panel=el('section')
    const tabs={people:'اعضا',...(this.state.chat?{chat:'پیام‌ها'}:{}),files:'فایل‌ها',polls:'نظرسنجی',test:'سرعت'}
    for(const [id,label] of Object.entries(tabs)){
      const button=btn(label,()=>this.select(id));button.dataset.tab=id;nav.append(button)
    }
    this.body.replaceChildren(row(this.mic,btn('پخش صدا',async()=>{for(const p of this.voice.peers.values())await p.audio.play()})),this.audio,nav,this.panel)
    this.select('people')
  }
  select(tab){
    this.observer?.disconnect();this.tab=tab;this.panel.replaceChildren()
    for(const n of this.body.querySelectorAll('nav button'))n.classList.toggle('active',n.dataset.tab===tab)
    if(tab==='people')this.people()
    if(tab==='chat')this.chat()
    if(tab==='files')this.files()
    if(tab==='polls')this.polls()
    if(tab==='test')this.test()
  }
  people(){
    const s=this.state,p=this.panel;p.replaceChildren()
    if(s.owner)p.append(el('p','کد دعوت · '+this.item.code,'card'))
    p.append(btn('نوسازی امن اعتبارنامه عضویت',async()=>{
      if(!confirm('اعتبارنامهٔ محلی این عضویت نوسازی شود؟'))return
      if(this.rotating||this.transfer)return tell('ابتدا عملیات فعلی را پایان دهید.')
      this.rotating=true;clearTimeout(this.timer)
      this.voice.mute()
      try{
        while(this.busy&&!this.closed)await new Promise(resolve=>setTimeout(resolve,100))
        if(this.closed)return
        this.item.next=this.item.next||rand();await persist()
        await recoverRotation(this.item)
      }finally{
        this.rotating=false
        if(!this.closed){
          if(this.item.next){
            // Preserve both credentials on disk. A lost rotation response must
            // not erase this membership as a revocation.
            this.stop();lobby();tell('نوسازی کامل نشد. برای بازیابی دوباره وارد اتاق شوید.')
          }else this.reconnect()
        }
      }
    },'small'))
    if(this.can('admit'))p.append(btn(s.blocked?'باز کردن عضویت':'بستن ورود اعضای جدید',()=>this.mutate('block',{value:!s.blocked})))
    for(const member of s.members){
      const target=member.id,me=target===s.me
      const n=el('div','','card')
      n.append(el('strong',member.label+(me?' · شما':'')+(member.owner?' · سازنده':member.rights.length?' · مدیر':'')))
      const actions=row()
      const op=(label,action,body={})=>actions.append(btn(label,()=>this.mutate(action,{target,...body}),'small'))
      if(member.state==='pending'){op('پذیرش','accept');op('رد','reject')}
      else{
        n.append(el('small',' · '+(member.online?'آنلاین':'آفلاین')+(member.hand?' · ✋ '+date(member.hand):'')))
        if(me)op(member.hand?'لغو درخواست':'بلند کردن دست','hand',{value:!member.hand,target:null})
        if(!me&&member.hand&&this.can('manage'))op('پایان نوبت','lower')
        if(!me&&s.chat)actions.append(btn('پیام خصوصی',()=>{this.select('chat');this.to.value=target;this.to.onchange()},'small'))
        if(!me&&s.owner){
          for(const [right,title] of [['admit','ورود'],['moderate','نظارت'],['manage','مدیریت گروه']]){
            const has=member.rights.includes(right)
            op((has?'لغو ':'اعطای ')+title,'role',{rights:has?member.rights.filter(r=>r!==right):[...member.rights,right]})
          }
        }
        if(!me&&this.can('moderate')&&!member.owner&&(s.owner||!member.rights.length))actions.append(btn('لغو عضویت',()=>confirm('عضویت لغو شود؟')&&this.mutate('revoke',{target}),'danger small'))
      }
      n.append(actions);p.append(n)
    }
    if(s.owner){
      p.append(btn('سقف هر فایل · '+(s.limit/1024)+' کیلوبایت',()=>{
        const kb=Number(prompt('حجم به کیلوبایت، حداکثر ۳۰۷۲',String(s.limit/1024)))
        if(Number.isInteger(kb)&&kb>=1&&kb<=3072)return this.mutate('limit',{bytes:kb*1024})
      }),btn('بستن دائمی اتاق',async()=>{if(confirm('دسترسی همه به این اتاق قطع شود؟')){await this.call('close');await this.leave(true)}},'danger wide'))
    }
  }
  polls(){
    const title=field('عنوان نظرسنجی',150),choices=el('textarea')
    choices.placeholder='هر گزینه در یک سطر، ۲ تا ۸ گزینه';choices.maxLength=648
    this.pollBox=el('div')
    this.panel.append(title,choices,btn('ایجاد نظرسنجی',async()=>{
      await this.mutate('poll',{text:title.value,choices:choices.value.split('\n').filter(Boolean)});title.value=choices.value=''
    },'primary'),this.pollBox)
    this.pollList()
  }
  pollList(){
    this.pollBox.replaceChildren()
    for(const p of this.state.polls||[]){
      const n=el('div','','card');n.append(el('strong',p.title+(p.ended?' · پایان‌یافته':'')))
      p.choices.forEach((v,i)=>{
        const b=btn(v+' · '+p.totals[i]+' رأی',()=>this.mutate('vote',{id:p.id,choice:i}),'wide')
        b.disabled=p.ended||p.voted;n.append(b)
      })
      if(!p.ended&&(this.can('manage')||this.state.me===p.author))n.append(btn('پایان نظرسنجی',()=>this.mutate('end',{id:p.id})))
      this.pollBox.append(n)
    }
  }
  recipients(){
    const prev=this.to.value
    this.to.replaceChildren(new Option('ارسال به گروه',''))
    for(const m of this.state.members)if(m.state==='active'&&m.id!==this.state.me)this.to.append(new Option('خصوصی · '+m.label,m.id))
    if(prev){
      if(!this.state.members.some(m=>m.id===prev&&m.state==='active'))this.to.append(new Option('خصوصی · عضو پیشین',prev))
      this.to.value=prev
    }
  }
  chat(){
    const filter=field('جست‌وجوی متن'),sender=field('فرستنده'),day=field('تاریخ شمسی؛ مانند ۱۴۰۵/۰۹/۲۲',10)
    this.query={};this.reply=null;this.before=null
    this.pinned=el('div');this.log=el('div');this.to=el('select');this.to.setAttribute('aria-label','گیرنده')
    this.recipients()
    const entry=el('textarea');entry.placeholder='متن پیام';entry.maxLength=2000
    this.context=el('small')
    this.to.onchange=()=>{this.reply=null;this.context.textContent='';this.history().catch(e=>tell(e.message))}
    const send=async()=>{
      const dest=this.to.value
      if(dest&&!this.state.members.some(m=>m.id===dest&&m.state==='active'))return tell('این عضو دیگر در اتاق نیست.')
      if(!entry.value.trim())return
      await this.mutate('send',{text:entry.value,target:this.to.value||null,id:this.reply})
      entry.value='';this.context.textContent='';this.reply=null
    }
    this.panel.append(this.pinned,this.to,this.context,entry,row(btn('ارسال',send,'primary'),btn('پاک کردن پاسخ',()=>{this.reply=null;this.context.textContent=''})))
    const details=el('details');details.append(el('summary','جست‌وجو در پیام‌ها'),filter,sender,day,btn('جست‌وجو',()=>{
      this.before=null;this.query={text:filter.value,sender:sender.value,...(day.value.trim()?{day:persianDay(day.value)}:{})};return this.history()
    }),btn('بازنشانی',()=>{this.query={};this.before=null;filter.value=sender.value=day.value='';return this.history()}))
    this.panel.append(details,this.log)
    this.history().catch(e=>tell(e.message))
  }
  async history(){
    const marker=this.marker=Symbol(),s=this.state
    const {messages}=await this.call('history',{...this.query,before:this.before,conversation:this.to.value||null})
    if(this.closed||this.tab!=='chat'||marker!==this.marker)return
    this.observer?.disconnect()
    this.observer=new IntersectionObserver(entries=>{
      for(const entry of entries)if(entry.isIntersecting&&document.visibilityState==='visible'){
        this.observer.unobserve(entry.target)
        this.call('read',{id:entry.target.dataset.id}).then(()=>this.voice.changed()).catch(()=>{})
      }
    },{threshold:0.1})
    this.log.replaceChildren();this.pinned.replaceChildren()
    const go=async id=>{
      const node=$(id)
      if(node){node.scrollIntoView({block:'center'});node.classList.add('active');return}
      const item=(await this.call('history',{id})).messages[0]
      if(!item||this.closed)return tell('پیام در دسترس نیست.')
      this.before=new Date(Date.parse(item.created)+1).toISOString()
      this.query={};this.to.value=item.recipient?(item.author===s.me?item.recipient:item.author):''
      await this.history();$(id)?.scrollIntoView({block:'center'});$(id)?.classList.add('active')
    }
    if(s.pin){
      this.pinned.append(btn('📌 مشاهده پیام سنجاق‌شده',()=>go(s.pin),'wide'))
      if(this.can('manage'))this.pinned.append(btn('برداشتن سنجاق',()=>this.mutate('unpin')))
    }
    if(this.before)this.log.append(btn('آخرین پیام‌ها',()=>{this.before=null;return this.history()}))
    for(const q of messages.slice().reverse()){
      const n=el('article','','card'),mine=q.author===s.me
      n.id=q.id;n.dataset.id=q.id
      n.append(el('strong',q.sender+(q.recipient?' · خصوصی برای '+this.name(q.recipient):'')),
        el('small',' · '+date(q.created)+(q.edited?' · ویرایش شده':'')))
      if(q.parent)n.append(btn('رفتن به پیام اصلی',()=>go(q.parent),'small wide'))
      n.append(el('p',q.body))
      const actions=row(btn('پاسخ',()=>{
        this.reply=q.id;this.context.textContent='پاسخ به '+q.sender+' · '+q.body.slice(0,55)
        this.to.value=q.recipient?(mine?q.recipient:q.author):''
        this.context.scrollIntoView({block:'center'})
      },'small'))
      const react=el('select');react.append(new Option('واکنش',''),...['👍','❤️','😂','👏','😢'].map(x=>new Option(x,x)))
      react.value=q.reactions[s.me]||''
      react.onchange=()=>this.mutate('react',{id:q.id,text:react.value}).catch(e=>tell(e.message))
      if(mine)actions.append(btn('ویرایش',async()=>{const text=prompt('ویرایش پیام',q.body);if(text?.trim())await this.mutate('edit',{id:q.id,text})},'small'))
      if(!q.recipient&&this.can('manage'))actions.append(btn('سنجاق',()=>this.mutate('pin',{id:q.id}),'small'))
      if(mine||(!q.recipient&&this.can('moderate')))actions.append(btn('حذف',()=>confirm('پیام حذف شود؟')&&this.mutate('delete',{id:q.id}),'small danger'))
      n.append(actions,react,el('small',Object.values(q.reactions).join(' ')+(q.readers.length?' · خوانده‌اند '+q.readers.map(id=>this.name(id)).join('، '):' · خوانده نشده')))
      this.log.append(n)
      if(!mine&&!q.readers.includes(s.me))this.observer.observe(n)
    }
    if(messages.length===60)this.log.append(btn('پیام‌های قدیمی‌تر',()=>{this.before=messages[0].created;return this.history()}))
    if(!messages.length)this.log.append(el('p','پیامی برای نمایش وجود ندارد.','muted'))
  }
  files(){
    const file=el('input');file.type='file';file.accept='.txt,.png,.jpg,.jpeg,.pdf,.mp3,.mp4,.ogg'
    this.progress=el('progress');this.progress.max=100;this.progress.value=0
    this.percent=el('small');this.fileBox=el('div');this.search=field('جست‌وجوی فایل')
    this.search.oninput=()=>this.fileList()
    this.retry=btn('تلاش مجدد',()=>this.lastTransfer?.());this.retry.hidden=true
    this.panel.append(el('p','تصویر، متن، PDF، صدا یا ویدئو · حداکثر '+this.state.limit/1024+' کیلوبایت'),file,
      row(btn('ارسال فایل',async()=>{
        const f=file.files[0];if(!f||!f.size||f.size>this.state.limit)return tell('فایل معتبر و با حجم مجاز انتخاب کنید.')
        await this.sendFile(f,true)
      },'primary'),btn('لغو انتقال',()=>this.transfer?.abort()),this.retry),
      this.progress,this.percent,this.search,this.fileBox)
    this.fileList()
  }
  fileList(){
    this.fileBox.replaceChildren()
    for(const f of this.state.files||[]){
      if(!f.name.toLowerCase().includes(this.search.value.toLowerCase()))continue
      const n=el('div','','card')
      n.append(el('strong',f.name),el('p',f.sender+' · '+Math.ceil(f.bytes/1024)+' کیلوبایت · '+date(f.created)))
      const actions=row(btn('پذیرش و دریافت',()=>this.sendFile(f,false),'primary small'),btn('رد',()=>{actions.replaceChildren(btn('دریافت مجدد',()=>this.sendFile(f,false)))}))
      if(f.author===this.state.me||this.can('manage'))actions.append(btn('حذف فایل',()=>confirm('فایل برای همه حذف شود؟')&&this.mutate('discard',{id:f.id}),'small danger'))
      n.append(actions);this.fileBox.append(n)
    }
  }
  async sendFile(file,upload){
    if(this.transfer)return tell('انتقال دیگری در حال انجام است.')
    this.lastTransfer=()=>this.sendFile(file,upload);this.retry.hidden=true
    const xhr=this.transfer=new XMLHttpRequest()
    try{
      const data=await new Promise((resolve,reject)=>{
        xhr.open('POST',url+'/functions/v1/'+group);xhr.responseType='arraybuffer';xhr.timeout=90000
        xhr.setRequestHeader('apikey',apikey)
        const token=this.item.token
        if(upload){
          xhr.setRequestHeader('x-th-action','upload')
          const bytes=new TextEncoder().encode(JSON.stringify({token,name:file.name}))
          xhr.setRequestHeader('x-th-metadata',btoa(String.fromCharCode(...bytes)))
        }else xhr.setRequestHeader('content-type','application/json')
        xhr.onload=()=>xhr.status===200?resolve(xhr.response):reject(new Error('فایل یا مجوز انتقال معتبر نیست.'))
        xhr.onabort=xhr.onerror=xhr.ontimeout=()=>reject(new Error('انتقال متوقف شد.'))
        const stream=upload?xhr.upload:xhr
        stream.onprogress=e=>{
          this.progress.value=Math.min(100,Math.floor(e.loaded*100/(upload?file.size:file.bytes)))
          this.percent.textContent=this.progress.value+'٪'
        }
        xhr.send(upload?file:JSON.stringify({token,id:file.id,action:'download'}))
      })
      if(this.closed)return
      if(!upload){
        if(data.byteLength!==file.bytes||hex(new Uint8Array(await crypto.subtle.digest('SHA-256',data)))!==file.sha256)throw Error('محتوای فایل با نسخهٔ اصلی متفاوت است.')
        const bytes=new Uint8Array(data);let raw=''
        for(let i=0;i<bytes.length;i+=16384)raw+=String.fromCharCode(...bytes.subarray(i,i+16384))
        if(!await host('saveFile',btoa(raw),file.name))throw Error('ذخیره لغو شد.')
      }
      if(upload)this.voice.changed()
      this.progress.value=100;this.percent.textContent='۱۰۰٪ · انجام شد';await this.sync()
    }catch(e){this.percent.textContent=e.message;this.retry.hidden=false}
    finally{this.transfer=null}
  }
  test(){
    const output=el('p','','card'),cancel=btn('لغو آزمایش',()=>this.speedAbort?.abort())
    cancel.disabled=true
    const start=btn('شروع آزمایش',async()=>{
      if(this.speedAbort)return tell('آزمایش در حال انجام است.')
      const controller=this.speedAbort=new AbortController()
      cancel.disabled=false
      const measure=async (action,padding)=>{
        if(controller.signal.aborted)throw new DOMException('آزمایش لغو شد.','AbortError')
        const deadline=new AbortController(),timeout=setTimeout(()=>deadline.abort(),20000)
        const abort=()=>deadline.abort()
        controller.signal.addEventListener('abort',abort,{once:true})
        const body=JSON.stringify({action,token:this.item.token,padding})
        const begin=performance.now()
        try{
          const res=await fetch(url+'/functions/v1/'+group,{method:'POST',
            headers:{apikey,'content-type':'application/json','x-th-action':action==='up'?'speed':'probe'},
            body,cache:'no-store',redirect:'error',signal:deadline.signal})
          if(!res.ok)throw Error('آزمایش شبکه ناموفق بود.')
          const size=(await res.arrayBuffer()).byteLength
          return {size,ms:Math.max(1,performance.now()-begin)}
        }finally{
          clearTimeout(timeout);controller.signal.removeEventListener('abort',abort)
        }
      }
      try{
        output.textContent='در حال اندازه‌گیری…'
        const times=[]
        for(let i=0;i<5;i++)times.push((await measure('ping')).ms)
        const latency=times.reduce((x,y)=>x+y)/times.length
        const jitter=times.slice(1).reduce((a,v,i)=>a+Math.abs(v-times[i]),0)/4
        const downloads=[],uploads=[]
        for(let i=0;i<2;i++)downloads.push(await measure('down'))
        const padding='x'.repeat(262144)
        for(let i=0;i<2;i++)uploads.push(await measure('up',padding))
        const mbps=(n,t)=>n*8/t/1000
        const dl=mbps(downloads.reduce((n,r)=>n+r.size,0),downloads.reduce((n,r)=>n+r.ms,0))
        const ul=mbps(2*padding.length,uploads.reduce((n,r)=>n+r.ms,0))
        const loss=await this.voice.loss()
        if(controller.signal.aborted)return
        const quality=latency<220&&jitter<40&&dl>.15&&ul>.15&&(loss===null||Number(loss)<3)?'مناسب':'احتمال اختلال'
        output.textContent='دانلود '+dl.toFixed(2)+' Mbps\nآپلود '+ul.toFixed(2)+' Mbps\nتأخیر '+Math.round(latency)+' ms\nنوسان '+Math.round(jitter)+' ms\nکیفیت تخمینی مکالمه · '+quality+(loss===null?'\nاتلاف بسته‌ها: نیازمند ارتباط صوتی فعال':'\nاتلاف بسته‌های صوتی '+loss+'٪')
      }catch(e){output.textContent=controller.signal.aborted?'آزمایش لغو شد.':e.message}
      finally{if(this.speedAbort===controller)this.speedAbort=null;cancel.disabled=true}
    },'primary wide')
    this.panel.append(el('p','آزمایش حدود ۱٫۶ مگابایت به‌علاوه سربار شبکه مصرف می‌کند. اندازه‌گیری تا سرور برنامه است، نه حداکثر سرعت خط اینترنت.'),row(start,cancel),output)
  }
}
