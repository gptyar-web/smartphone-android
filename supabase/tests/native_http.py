"""Isolated stack only. Never read or test production memberships."""
import base64, json, os, secrets, uuid, urllib.request, urllib.error
base=os.environ["API_URL"]
assert base=="http://127.0.0.1:54321"
def call(action,token,expected=200,raw=None,**data):
    headers={"apikey":os.environ["ANON_KEY"],"content-type":"application/json"}
    payload=json.dumps(dict(action=action,token=token,**data)).encode()
    if action=="up": headers["x-th-action"]="speed"
    if raw is not None:
        headers.update({"x-th-action":"upload","x-th-metadata":base64.b64encode(payload).decode(),"content-type":"application/octet-stream"})
        payload=raw
    req=urllib.request.Request(base+"/functions/v1/th-groups",data=payload,headers=headers)
    try: resp=urllib.request.urlopen(req,timeout=30)
    except urllib.error.HTTPError as e: resp=e
    body=resp.read()
    assert resp.code==expected,(action,resp.code,body[:100])
    return body if action in ("down","download") and expected==200 else json.loads(body)
a,b,c=[secrets.token_hex(32) for i in range(3)]
room=call("create",a,chat=False)
code=room["code"]
assert call("create",a,chat=False)==room  # recover after lost response
assert len(code)==16 and not call("inspect",b,code=code)["chat"]
guest=call("join",b,code=code)
assert call("sync",b)=={"state":"pending"}
assert call("status",b)["room"]==room["room"]
assert call("join",b,code=code)==guest
for action in ("ice","history","download","hand"):call(action,b,403)
call("accept",a,target=guest["me"])
call("block",a,value=True)
call("join",c,403,code=code)
call("send",b,403,text="disabled")
call("close",b,403)
call("hand",b,value=True)
s1,s2=str(uuid.uuid4()),str(uuid.uuid4())
assert call("sync",a,session=s1)["members"][0]["hand"]
call("lower",a,target=guest["me"])
assert not any(m["hand"] for m in call("sync",b,session=s2)["members"])
call("signal",a,403,session=s1,to=s2,target=guest["me"],data={"test":"offer"})
offer={"key":str(uuid.uuid4()),"sdp":{"type":"offer","sdp":"v=0\r\n"}}
call("signal",a,session=s1,to=s2,target=guest["me"],data=offer)
assert call("sync",b,session=s2)["signals"][0]["payload"]==offer
candidate={"key":offer["key"],"candidate":{"candidate":"candidate:1 1 UDP 2122260223 192.0.2.1 54321 typ host","sdpMid":"0","sdpMLineIndex":0,"usernameFragment":"test"}}
call("signal",a,session=s1,to=s2,target=guest["me"],data=candidate)
assert call("sync",b,session=s2)["signals"][-1]["payload"]==candidate
call("signal",a,403,session=s1,to=s2,target=guest["me"],data={"key":offer["key"],"candidate":{"candidate":""}})

call("leave",a)
assert call("sync",b)["state"]=="active"
assert call("sync",a)["owner"]
assert call("ice",b)["servers"]
assert len(call("down",b))==524288
call("up",b,400,padding="abc")
call("up",b,padding="x"*262144)
call("upload",a,400,name="bad.jpg",raw=b'bad data')
file=call("upload",a,name="sample.txt",raw=b'private group file')
assert call("download",b,id=file["id"])==b'private group file'
call("download",c,410,id=file["id"])
call("discard",a,id=file["id"])
call("download",b,403,id=file["id"])
call("rotate",b,next=c)
call("sync",b,410)
assert call("sync",c)["state"]=="active"
call("close",a)
call("sync",c,410)
print("PASS: group membership, approval, blocked joins, chat-off, hands, targeted signaling, network probes, private files, rotation and closure")

def win(action,expected=200,**body):
    req=urllib.request.Request(base+"/functions/v1/th-windows",json.dumps(dict(action=action,**body)).encode(),
         headers={"apikey":os.environ["ANON_KEY"],"content-type":"application/json"})
    try: resp=urllib.request.urlopen(req,timeout=30)
    except urllib.error.HTTPError as e: resp=e
    payload=resp.read()
    assert resp.code==expected,(action,resp.code,payload[:140])
    return json.loads(payload)
assert win("latest")["release"] is None
win("download",404,sha256="c"*64)
win("publish",403)
win("settings",403)
win("admin",403)
assert "codes" in win("android_codes")
assert win("config",installation=str(uuid.uuid4()),build=1,report=True)["shortcuts"]=={}
print("PASS: public release absence, draft protection, role checks and separated Windows config")
