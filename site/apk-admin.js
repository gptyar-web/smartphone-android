// The release form sends the selected bytes only on explicit publication.
// The server matches both metadata and the digest against the CI registry.
export async function publishAndroid({db,url,key,file,versionName,versionCode,policy,minSupported,channel,rollout,notes}){
  const {data:{session}}=await db.auth.getSession()
  if(!session?.access_token)throw Error('نشست مدیریت منقضی شده است.')
  const sha=Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',await file.arrayBuffer())),b=>b.toString(16).padStart(2,'0')).join('')
  const form=new FormData()
  form.append('apk',file)
  form.append('metadata',JSON.stringify({versionName,versionCode,policy,minSupported,channel,rollout,notes,sha}))
  const result=await fetch(url+'/functions/v1/th-ci-release-upload',{
    method:'POST',redirect:'error',headers:{apikey:key,Authorization:'Bearer '+session.access_token,'x-th-action':'publish-apk'},
    body:form,signal:AbortSignal.timeout(180000)})
  const data=await result.json().catch(()=>({}))
  if(!result.ok){
    if(result.status===401||result.status===403)throw Error('مجوز انتشار و تأیید دومرحله‌ای لازم است.')
    if(result.status===409)throw Error('فایل با نسخهٔ تأییدشدهٔ سامانهٔ ساخت سازگار نیست یا این شماره قبلاً مصرف شده است.')
    if(result.status===413)throw Error('حجم فایل از سقف بارگذاری بیشتر است.')
    throw Error('سامانه انتشار پاسخ معتبر نداد. پیش از تلاش مجدد فهرست نسخه‌ها را بررسی کنید.')
  }
  if(!data.release_id||data.apk_sha256!==sha||data.version_code!==versionCode)throw Error('مشخصات پاسخ با فایل بارگذاری‌شده یکسان نیست.')
  return data.release_id
}
