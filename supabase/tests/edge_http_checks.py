"""Real HTTP integration tests for Edge Functions, strictly on the isolated CI stack."""
import json, os, time, urllib.request, urllib.error, uuid, secrets
from urllib.parse import urlparse

base=os.environ["API_URL"].rstrip("/")
# Release endpoint must reject requests without a verified GitHub OIDC token.
assert urlparse(base).hostname in ("127.0.0.1","localhost") and urlparse(base).port==54321
key=os.environ["ANON_KEY"]
def request(fn,payload,expected=200,raw=False):
    data=payload if raw else json.dumps(payload).encode()
    req=urllib.request.Request(base+"/functions/v1/"+fn,data=data,headers={"apikey":key,"Authorization":"Bearer "+key,"Content-Type":"application/json"})
    try:
        with urllib.request.urlopen(req,timeout=60) as response:
            status=response.status
            body=response.read()
    except urllib.error.HTTPError as error:
        status=error.code
        body=error.read()
    assert status==expected,(fn,status,expected,body[:300])
    return json.loads(body)
def support(action,**extra):
    return {"action":action,"installation_id":installation,"access_token":token,**extra}
installation=str(uuid.uuid4())
assert request("th-ci-release-upload",{},401)["error"]=="missing_github_oidc_token"
token=secrets.token_hex(32)
# Wait only for initialization, never repeat a mutating request on failure.
for i in range(20):
    try:
        req=urllib.request.Request(base+"/functions/v1/th-support",method="OPTIONS",headers={"apikey":key})
        with urllib.request.urlopen(req,timeout=5) as response:
            if response.status==200: break
    except Exception: time.sleep(2)
else: raise RuntimeError("local functions did not start")
assert request("th-support",support("create",subject="CI fixture",message="first"),201)["success"]
tickets=request("th-support",support("list",limit=1,include_messages=False))["tickets"]
assert len(tickets)==1 and tickets[0]["subject"]=="CI fixture"
tid=tickets[0]["id"]
assert request("th-support",support("messages",ticket_id=tid))["ticket"]["messages"][0]["message"]=="first"
assert request("th-support",dict(support("messages",ticket_id=tid),access_token=secrets.token_hex(32)),404)["error"]=="ticket_not_found"
assert request("th-support",support("reply",ticket_id=tid,message="too soon"),429)["error"]=="please_wait_before_sending"
time.sleep(3.2)
assert request("th-support",support("reply",ticket_id=tid,message="second"))["success"]
assert request("th-support",support("close",ticket_id=tid))["success"]
assert request("th-support",support("reply",ticket_id=tid,message="closed"),409)["error"]=="ticket_closed"
assert request("th-support",b"x"*33000,413,True)["error"]=="body_too_large"
print("PASS: actual support HTTP create/list/page/reply/close, ownership, throttling and body limit",flush=True)
telemetry={"installation_id":installation,"app_version_code":219,"app_version_name":"2.1.8","android_sdk":35,"channel":"stable","event_type":"app_opened"}
assert request("th-app-telemetry",dict(telemetry,app_version_code=-1),400)["error"]=="invalid_payload"
assert request("th-app-telemetry",dict(telemetry,event_type="untrusted"),400)["error"]=="invalid_event"
assert request("th-app-telemetry",telemetry)["success"]
print("PASS: actual telemetry HTTP valid and invalid payloads",flush=True)
host=request("th-voice-room",{"action":"create"})
guest=request("th-voice-room",{"action":"join","code":host["code"]})
assert guest["room_id"]==host["room_id"] and guest["participant_token"]!=host["participant_token"]
request("th-voice-room",{"action":"join","code":host["code"]},409)
identity={"room_id":host["room_id"],"participant_token":host["participant_token"]}
request("th-voice-room",{"action":"heartbeat",**identity,"participant_token":secrets.token_hex(32)},403)
assert request("th-voice-room",{"action":"heartbeat",**identity})["success"]
assert request("th-voice-room",{"action":"leave",**identity})["success"]
assert request("th-voice-room",{"action":"heartbeat",**identity},410)["error"]=="room_closed"
print("PASS: actual voice HTTP creation/join, third participant, credential rejection, leave and closed heartbeat (no media)",flush=True)

# v2 native signaling uses the same legacy room API but never a public channel
# when both participants opt in. All fixture credentials are scoped to this run.
def signal_identity(room):
    return {"room_id":room["room_id"],"participant_token":room["participant_token"]}
def sync(room, after=0, expected=200):
    return request("th-voice-room",{"action":"signal_sync",**signal_identity(room),"after":after},expected)
def send(room,event,payload,expected=200):
    return request("th-voice-room",{"action":"signal_send",**signal_identity(room),"event":event,"payload":payload},expected)
native_host=request("th-voice-room",{"action":"create","signaling_version":2})
assert native_host["signaling_mode"]=="waiting" and sync(native_host)["mode"]=="waiting"
native_guest=request("th-voice-room",{"action":"join","code":native_host["code"],"signaling_version":2})
assert native_guest["signaling_mode"]=="private"
assert sync(native_host)["mode"]=="private" and sync(native_guest)["signals"]==[]
assert send(native_host,"answer",{"type":"answer","sdp":"invalid role"},400)["error"]=="invalid_signal_role"
assert send(native_guest,"offer",{"type":"offer","sdp":"invalid role"},400)["error"]=="invalid_signal_role"
assert send(native_host,"ice",{"sdp":"candidate:fixture","sdpMLineIndex":"invalid"},400)["error"]=="invalid_signal"
assert send(native_host,"ice",{"sdp":"candidate:fixture","sdpMLineIndex":33},400)["error"]=="invalid_signal"
assert send(native_guest,"peer-ready",{})["success"]
assert send(native_guest,"peer-ready",{})["success"]  # idempotent retry
signals=sync(native_host)["signals"]
assert len(signals)==1 and signals[0]["event"]=="peer-ready"
assert sync(native_host,signals[0]["id"])["signals"]==[]
assert sync(native_guest)["signals"]==[]  # no self-echo
# Large SDP is accepted only on signal_send; old API request size remains limited.
offer={"type":"offer","sdp":"v=0\r\n"+"x"*12000,"ignored":"not retained"}
assert send(native_host,"offer",offer)["success"]
guest_signals=sync(native_guest)["signals"]
assert len(guest_signals)==1 and guest_signals[0]["payload"]=={"type":"offer","sdp":offer["sdp"]}
assert send(native_guest,"answer",{"type":"answer","sdp":"v=0\r\nfixture"})["success"]
assert send(native_host,"ice",{"sdp":"candidate:fixture","sdpMLineIndex":0,"sdpMid":"audio"})["success"]
host_signals=sync(native_host,signals[0]["id"])["signals"]
assert len(host_signals)==1 and host_signals[0]["event"]=="answer"
assert len(sync(native_guest,guest_signals[0]["id"])["signals"])==1
foreign={**native_host,"participant_token":host["participant_token"]}
assert sync(foreign,expected=403)["error"]=="invalid_room_credentials"
assert send(foreign,"hangup",{},403)["error"]=="invalid_room_credentials"
for path in ["/rest/v1/th_voice_signals_v2?select=id",
             "/rest/v1/th_voice_signal_limits_v2?select=hits"]:
    direct=urllib.request.Request(base+path,headers={"apikey":key,"Authorization":"Bearer "+key})
    try:
        with urllib.request.urlopen(direct,timeout=10) as response:
            # Even with an empty result, direct access is not intended.
            raise AssertionError(("anonymous direct relay access",response.status))
    except urllib.error.HTTPError as error:
        assert error.code in (401,403,404), error.code
assert request("th-voice-room",{"action":"leave",**signal_identity(native_guest)})["success"]
assert sync(native_host,expected=410)["error"]=="room_closed"
assert send(native_host,"hangup",{},410)["error"]=="room_closed"

# The old join-only web client sends no version. Its established behavior remains.
compat_host=request("th-voice-room",{"action":"create","signaling_version":2})
compat_guest=request("th-voice-room",{"action":"join","code":compat_host["code"]})
assert compat_guest["signaling_mode"]=="legacy" and sync(compat_host)["mode"]=="legacy"
assert send(compat_host,"offer",{"type":"offer","sdp":"legacy"},409)["error"]=="signaling_unavailable"
assert request("th-voice-room",{"action":"leave",**signal_identity(compat_host)})["success"]
print("PASS: real HTTP private v2 signaling negotiation, member isolation, role checks, bounds, cursor, idempotency, closed room rejection, no direct table access and legacy browser fallback",flush=True)

# Stage 2: include inactive reservations without returning their targets or labels.
assert base=="http://127.0.0.1:54321"
service=os.environ["SERVICE_ROLE_KEY"]
rows=[{"code":"731234","package_name":"com.gptyar.application","display_name":"Active fixture","is_active":True},
      {"code":"731235","package_name":"com.gptyar.application","display_name":"Inactive fixture","is_active":False}]
insert=urllib.request.Request(base+"/rest/v1/th_app_shortcuts",data=json.dumps(rows).encode(),
    headers={"apikey":service,"Authorization":"Bearer "+service,"Content-Type":"application/json","Prefer":"return=minimal"})
with urllib.request.urlopen(insert,timeout=10) as res:
    assert res.status==201
codes=request("th-personal-codes",{"action":"android_codes"})
assert set(codes)=={"codes"} and all(isinstance(code,str) for code in codes["codes"])
assert {"731234","731235"}<=set(codes["codes"])
public_req=urllib.request.Request(base+"/rest/v1/th_app_shortcuts?select=code&code=in.(731234,731235)",
    headers={"apikey":key,"Authorization":"Bearer "+key})
with urllib.request.urlopen(public_req,timeout=10) as res:
    assert json.load(res)==[{"code":"731234"}]
assert request("th-personal-codes",{"action":"other"},400)["error"]=="invalid_action"
assert request("th-personal-codes",{"action":"android_codes","installed_apps":[]},400)["error"]=="invalid_action"
assert request("th-personal-codes",b"x"*257,413,True)["error"]=="body_too_large"
print("PASS: real reservation HTTP active/inactive codes, no target/label exposure, unchanged public RLS and bounded input",flush=True)
