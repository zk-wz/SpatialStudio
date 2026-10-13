#!/usr/bin/env python3
"""Validate and extract official GNOME and registry sources; apply the shared-backend patch."""
import hashlib,json,pathlib,shutil,subprocess,sys,tarfile,urllib.request
app=pathlib.Path(__file__).resolve().parent
work=app/'workspace'/sys.argv[1]
source=work/'source'
lock=json.loads((app/'versions'/f'{sys.argv[1]}.json').read_text())
if hashlib.sha256(pathlib.Path(__file__).read_bytes()).hexdigest()!=lock['build']['prepareScriptSha256']:
    raise SystemExit('prepare script checksum mismatch')
for name, expected in lock['build']['proxySourceSha256'].items():
    p=app/name
    if not p.resolve().is_relative_to(app.resolve()) or hashlib.sha256(p.read_bytes()).hexdigest()!=expected:
        raise SystemExit('proxy source checksum mismatch')
for item in lock['build']['crates']:
    archive=work/item['filename']
    if not archive.exists():
        with urllib.request.urlopen(item['url'],timeout=60) as response,archive.open('wb') as output:
            shutil.copyfileobj(response,output)
    with archive.open('rb') as stream:
        if hashlib.file_digest(stream,'sha256').hexdigest()!=item['sha256']:
            raise SystemExit('registry source checksum mismatch')
    destination=source/'vendor'/item['directory']
    if destination.exists():shutil.rmtree(destination)
    with tarfile.open(archive) as package:package.extractall(source/'vendor',filter='data')
    if item.get('patch'):
        patch=app/item['patch']['file']
        if hashlib.sha256(patch.read_bytes()).hexdigest()!=item['patch']['sha256']:
            raise SystemExit('shared backend patch checksum mismatch')
        # The GNOME archive has an enclosing Git worktree. Give the extracted
        # registry crate its own root so Git cannot silently skip subdirectory paths.
        subprocess.run(['git','-C',str(destination),'init','-q'],check=True)
        subprocess.run(['git','-C',str(destination),'apply','--check',str(patch)],check=True)
        subprocess.run(['git','-C',str(destination),'apply',str(patch)],check=True)
        subprocess.run(['git','-C',str(destination),'apply','--reverse','--check',str(patch)],check=True)
# Keep the original dependency versions/lock. Narrow only workspace build targets.
p=source/'Cargo.toml';text=p.read_text();start=text.index('members = [');end=text.index(']',start)
text=text[:start]+'members = ["libglycin", "host-proxy"]'+text[end+1:]
start=text.index('default-members = [');end=text.index(']',start)
text=text[:start]+'default-members = ["libglycin", "host-proxy"]'+text[end+1:]
text+='\n[patch.crates-io]\nglycin = { path = "vendor/glycin-3.1.0" }\n'
p.write_text(text)
shutil.copytree(app/'proxy',source/'host-proxy',ignore=shutil.ignore_patterns('Cargo.lock','target'),dirs_exist_ok=True)
