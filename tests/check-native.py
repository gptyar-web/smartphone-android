"""Check repository invariants without logging file contents or credentials."""
import re
import subprocess
from pathlib import Path
assert subprocess.check_output(["git","hash-object","site/windows/play/index.html"],text=True).strip()=="c5cff62f5597f8c167d1bb17e7e72ebdb99b193d", "Web client differs from feature baseline"
markers=[
    rb'-----BEGIN (?:OPENSSH |RSA |EC |DSA |ENCRYPTED )?PRIVATE KEY-----',
    rb'sb_secret_[a-zA-Z0-9_-]{20,}',rb'gh[pousr]_[A-Za-z0-9]{30,}',rb'github_pat_[A-Za-z0-9_]{40,}',
    rb'eyJ[a-zA-Z0-9_-]{8,}\.[a-zA-Z0-9_-]{15,}\.[a-zA-Z0-9_-]{20,}'
]
for name in subprocess.check_output(['git','ls-files','-z']).decode().split('\0'):
    if not name:continue
    assert Path(name).suffix.lower() not in {'.pfx','.p12','.jks','.keystore','.key'},name
    data=Path(name).read_bytes()
    for pattern in markers:
        if re.search(pattern,data):raise RuntimeError('Potential credential in '+name)
shared=Path('supabase/functions/_shared/native.ts').read_text()
assert 'claims.sub!==id||!claims.session_id' in shared and 'claims.aal!=="aal2"' not in shared, "Windows admin endpoint must remain role-based until owner provides MFA integration"
for f in [*Path('native').glob('*.js'),*Path('desktop').glob('*.cs')]:
    source=f.read_text()
    assert 'SUPABASE_SERVICE_ROLE_KEY' not in source and 'innerHTML' not in source
print("PASS: web page blob, sensitive file types, key patterns and native renderer checks")
