"""Real HTTP integration tests for Edge Functions, strictly on the isolated CI stack."""
import json, os, time, urllib.request, urllib.error, uuid, secrets
from urllib.parse import urlparse

base=os.environ["API_URL"].rstrip("/")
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
