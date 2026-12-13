"""Isolated test owner and immutable Windows build fixture. No production service."""
import base64, hashlib, hmac, json, os, pathlib, secrets, struct, time
from urllib import request,error

base=os.environ["API_URL"]
assert base=="http://127.0.0.1:54321"
secret=os.environ['SERVICE_ROLE_KEY']
anon=os.environ['ANON_KEY']

def post(route,body,token=secret,expected=(200,201,204)):
    req=request.Request(base+route,data=json.dumps(body).encode(),headers={
        "apikey":secret if token==secret else anon,"Authorization":"Bearer "+token,
        "Content-Type":"application/json"})
    try: resp=request.urlopen(req,timeout=25)
    except error.HTTPError as ex: resp=ex
    assert resp.status in expected,(route,resp.status)
    raw=resp.read()
    return json.loads(raw) if raw else {}
creds={"email":secrets.token_hex(8)+"@example.test","password":secrets.token_hex(24)}
user=post("/auth/v1/admin/users",dict(creds,email_confirm=True))
post("/rest/v1/th_admins",{"user_id":user["id"],"username":"installer_test","role":"owner","mfa_required":True})
login=post("/auth/v1/token?grant_type=password",creds,anon)
access=login["access_token"]
post("/functions/v1/th-windows",{"action":"admin"},access,(403,))
enroll=post("/auth/v1/factors",{"factor_type":"totp","friendly_name":"fixture"},access)
factor="/auth/v1/factors/"+enroll["id"]
challenge=post(factor+"/challenge",{},access)
seed=enroll["totp"]["secret"]
key=base64.b32decode(seed+"="*(-len(seed)%8))
if time.time()%30>27:time.sleep(3)
sig=hmac.new(key,struct.pack(">Q",int(time.time()//30)),hashlib.sha1).digest()
n=sig[-1]&15
code=(struct.unpack(">I",sig[n:n+4])[0]&0x7fffffff)%1000000
verified=post(factor+"/verify",{"challenge_id":challenge["id"],"code":str(code).zfill(6)},access)
session=verified["access_token"]
assert "builds" in post("/functions/v1/th-windows",{"action":"admin"},session)
artifact=pathlib.Path(os.environ["TH_TEST_ARTIFACT"])
raw=next(artifact.glob("*.exe")).read_bytes()
sha=hashlib.sha256(raw).hexdigest()
assert sha==(artifact/"SHA256SUMS").read_text().split()[0]
meta={"version_name":"2.1.9","version_code":220,"arch":"x64","os":"Windows 10 2004+ / 11",
      "bytes":len(raw),"sha256":sha,"signature":(artifact/"signature.txt").read_text().split()[-1],
      "source_commit":os.environ["GITHUB_SHA"],"release_notes":"Local test"}
post("/rest/v1/rpc/th_windows_mutate_v1",{"p_action":"register","p_actor":None,"p_body":meta})
(artifact/"session.tmp").write_text(session)
print("PASS: AAL1 rejected, local test owner verified by TOTP, runner installer checksum matched")
