# Regenerates the bench's R class from the app's resources.
import re,glob,os
from pathlib import Path
here = Path(__file__).resolve().parent
project = here.parent.parent
if not (project / 'android').is_dir():
    project = Path('/work/app')
root = str(project / 'android/app/src/main/res')
n={}
for f in glob.glob(root+'/values/*.xml'):
    s=open(f,encoding='utf-8').read()
    for tag,name in re.findall(r'<(string|color|dimen|bool|integer|style|string-array|array|plurals)\s[^>]*name="([^"]+)"',s): n.setdefault({'string-array':'array'}.get(tag,tag),set()).add(name.replace('.','_'))
    for t in re.findall(r'<item\s[^>]*>',s):
        a=dict(re.findall(r'(\w+)="([^"]+)"',t))
        if 'type' in a and 'name' in a: n.setdefault(a['type'],set()).add(a['name'])
for d in ['drawable','mipmap','xml','anim','layout','raw']:
    for f in glob.glob(f'{root}/{d}*/*'): n.setdefault(d,set()).add(os.path.basename(f).split('.')[0])
i=0x7f010000; o=['package hu.keyboard.proof;','public final class R {']
for k in sorted(n):
    o.append(f'  public static final class {k} {{')
    for x in sorted(n[k]): o.append(f'    public static final int {x} = {i};'); i+=1
    o.append('  }'); i=(i|0xffff)+1
o.append('}'); (here / 'R.java').write_text('\n'.join(o)+'\n')
