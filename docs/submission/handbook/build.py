"""Windows build from repo root: python docs/submission/handbook/build.py
Needs Segoe UI, Georgia, Consolas, Python ReportLab, Pillow, Pygments,
npm ci --ignore-scripts, Chrome and git history including the snapshot below.
The PDF itself is self-contained. No server or account access is needed.
"""
from pathlib import Path
import sys
sys.stdout.reconfigure(encoding='utf-8')
import re, subprocess, json, textwrap, html, hashlib
from reportlab.pdfgen.canvas import Canvas
from reportlab.pdfbase import pdfmetrics as fm
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.lib.pagesizes import A4
from reportlab.lib.utils import simpleSplit
from PIL import Image
from pygments import highlight
from pygments.lexers import get_lexer_for_filename
from pygments.formatters.html import HtmlFormatter

here=Path(__file__).resolve().parent
root=here.parents[2]
tmp=root/'.tools/book'
tmp.mkdir(exist_ok=True,parents=True)
rev='e54bde7a6d13751380f8212ab77def086aaa69e5'
repo='https://github.com/abhishekpatil324/Offline-CBDC'
snap=repo+'/blob/'+rev+'/'
paths={'b':'backend/src/main/java/dev/offlinecbdc/','a':'android/app/src/main/java/dev/offlinecbdc/relay/',
       's':'backend/src/main/resources/db/migration/','w':'website/src/'}
def path(s):
    return paths[s[0]]+s[2:] if s[:2] in [k+'/' for k in paths] else s
def uri(s):
    return s if '://' in s else snap+path(s)

for k,f in zip('rbgtm',['segoeui','segoeuib','georgia','georgiai','consola']):
    fm.registerFont(TTFont(k,'C:/Windows/Fonts/'+f+'.ttf'))
chapters=[]
pages=[]
for raw in (here/'pages.txt').read_text(encoding='utf8').splitlines():
    if not raw.strip():continue
    if raw.startswith('## '):chapters.append((raw[3:],len(pages)+3))
    elif raw.startswith('# '):pages.append([len(chapters),raw[2:],[]])
    else:pages[-1][2].append(raw)

# Render actual revision-pinned source into line-numbered browser captures.
def codekey(x):
    return hashlib.sha256((rev+'render2'+x).encode()).hexdigest()[:16]
def shots():
    shots=[]
    fmt=HtmlFormatter(nowrap=True,style='friendly')
    for _,_,items in pages:
        for item in items:
            if item[0]!='@':continue
            output=tmp/(codekey(item)+'.png')
            if output.exists():continue
            fn,lo,hi=item[1:].split()
            source=subprocess.check_output(['git','show',rev+':'+path(fn)],cwd=root).decode('utf8').splitlines()
            body=textwrap.dedent('\n'.join(source[int(lo)-1:int(hi)]))
            code=highlight(body,get_lexer_for_filename(fn),fmt).splitlines()
            assert len(code)==int(hi)-int(lo)+1,item
            rows=''.join(f'<div><i>{n}</i><span class="txt">{v}</span></div>' for n,v in enumerate(code,int(lo)))
            css=fmt.get_style_defs('.src')+"""
            body{margin:0;width:1000px;background:#f2f6f6}
            .src{padding:14px 12px 14px 0;font:17.5px/24px Consolas}
            div{display:flex}i{display:block;text-align:right;width:55px;color:#657981;font-style:normal;
            padding-right:14px;border-right:1px solid #c3d4d7;margin-right:15px}
            .txt{width:895px;white-space:pre-wrap;overflow-wrap:anywhere}
            .src .err{border:none;color:#163834}.src .c1,.src .cm{color:#476465}.src .k,.src .kd{color:#904160}
            .src .s,.src .s2{color:#006157}.src .nf{color:#1f5986}"""
            shots.append([str(output),'<style>'+css+'</style><main class="src">'+rows+'</main>'])
    if shots:
        subprocess.run(['node.exe','-e',"""
const {chromium}=require('@playwright/test');
(async()=>{const b=await chromium.launch({channel:'chrome',headless:true});
try{const page=await b.newPage({deviceScaleFactor:2,viewport:{width:1000,height:1200}});
for(const [out,body] of JSON.parse(require('fs').readFileSync(0,'utf8'))){
await page.setContent(body);await page.locator('main').screenshot({path:out});}
}finally{await b.close()}})().catch(e=>{console.error(e);process.exitCode=1})"""],
        input=json.dumps(shots).encode(),cwd=root,check=True)
shots()
W,H=A4
L=42; R=W-L; B=R-L
ink='#152F32';pine='#11564C';sage='#E6F2EB';rose='#953C56';grey='#466163'
line='#C9DAD4';white='#FFFFFF'
doc=Canvas(str(here.parent/'RELAY-Handbook.pdf'),pagesize=A4,invariant=1,pageCompression=1)
doc.setTitle('RELAY | Semester handbook • Offline-CBDC')
doc.setAuthor('Offline-CBDC / RELAY')
doc.setSubject('System design, algorithms, source walkthroughs, operating guide and verification plan')
doc.showOutline()
def sw(s,f,z):return fm.stringWidth(s,f,z)
def txt(x,y,s,f='r',z=11,c=ink,right=False):
    doc.setFillColor(c);doc.setFont(f,z)
    width=sw(s,f,z)
    if not (0 < (x-width if right else x) and (x if right else x+width)<W):print('EDGE',n,s)
    (doc.drawRightString if right else doc.drawString)(x,H-y,s)
def box(x,y,w,h,c):
    doc.setFillColor(c);doc.rect(x,H-y-h,w,h,stroke=0,fill=1)
def rule(y,x=L,w=B):box(x,y,w,.65,line)
def hit(x,y,w,h,target):
    rect=(x,H-y-h,x+w,H-y)
    if type(target)==int:doc.linkRect('',str(target),rect,relative=0,thickness=0)
    else:doc.linkURL(target,rect,relative=0,thickness=0)
def img(file,x,y,w,h):
    with Image.open(file) as im:a,b=im.size
    t=min(w/a,h/b)
    doc.drawImage(str(file),x+(w-a*t)/2,H-y-b*t,width=a*t,height=b*t)
    return b*t
def para(y,s,x=L,w=B,z=11.35,leading=16.15,f='r',c=ink):
    for v in simpleSplit(s,f,z,w):
        if sw(v,f,z)>w+1:print('LONG',n,v)
        txt(x,y+z,v,f,z,c)
        y+=leading
    return y
def start(num,label,level=1):
    global n
    n=num
    doc.bookmarkPage(str(n));doc.addOutlineEntry(label,str(n),level=level,closed=False)
    if n!=1:
        txt(L,35,'RELAY    /    OFFLINE-CBDC','b',9,pine)
        txt(R,35,'SEMESTER HANDBOOK     •     '+rev[:7],'b',8.6,grey,True)
        rule(46)
    rule(790)
    txt(L,809,'CONTENTS    /    02','b',8.6,pine);hit(L,795,85,22,2)
    txt(W/2-71,809,'LOCAL LAB    •    SIMULATED FUNDS','b',8.2,grey)
    txt(R,809,'%02d    /    %02d'%(n,len(pages)+2),'b',9,ink,True)
def link(y,s,target):
    txt(L,y+11,s+'   >','b',10,pine);hit(L,y,sw(s+'   >','b',10)+2,16,target)
    return y+21
start(1,'Status and ratings',0)
box(0,0,W,141,pine)
txt(L,35,'OFFLINE-CBDC     /     SEMESTER HANDBOOK                                    BUILD    '+rev[:7],'b',10,white)
txt(L,88,'RELAY','g',45,white)
txt(230,72,'Offline payments,','g',19,white);txt(230,97,'from request to settlement','g',19,white)
txt(L,124,'github.com/abhishekpatil324/Offline-CBDC     >     Open public repository','b',11,white)
hit(L,103,B,32,repo)
txt(L,179,'Project ratings','g',23,pine)
txt(R,178,'ENGINEERING ASSESSMENT   /   10','b',9,rose,True)
ratings=[('Backend architecture',9),('Database engineering',9),('Security hardening',7),('Offline payment functionality',7),
('Double-spend controls',8),('Transaction recovery',9),('Adaptive authorization',8),('Website and user experience',9),
('Android wallet',8),('Automated experiments',9),('Operations and deployment',7),('Documentation and research',9),
('Semester demo readiness',9),('Real-money readiness',1)]
for i,(s,rating) in enumerate(ratings):
    x=L+(i%2)*(B/2+9)
    y=208+25*(i//2)
    txt(x,y,s,'b',10,ink)
    for j in range(10):box(x+151+7*j,y-7,5.3,7,(rose if rating<8 else pine) if j<rating else line)
    txt(x+242,y,str(rating),'b',11,pine if rating>=8 else rose,True)
para(377,'Scores reflect the evidence in this build. They are judgment calls for a student project. Page 3 explains the scoring and the limits of the tests.',z=10.5,leading=14.8,c=grey)
rule(419)
txt(L,450,'What we completed','g',20,pine)
para(461,'Two Android emulators exchanged signed payments over paired Bluetooth Classic and QR. Two purchases totaling ₹461 settled once each. Mobile login, wallet funding, recovery after restart, adaptive limits, ledger checks and the operations console are implemented.')
para(536,'The final lab run recorded zero extra debits across 1,000 retries. All three GitHub jobs passed. The website, Android app, issuer simulator and research paper are in the repository.',z=11.1)
rule(592)
txt(L,625,'What remains','g',20,rose)
para(638,'Verify the flow on two physical phones, investigate the failed Bluetooth LE authentication test, check camera scans and hardware keys, and replace the local code inbox with a verified delivery process if the project moves beyond the lab.')
box(L,716,B,54,sage)
para(724,'Every balance in the demo is simulated. The receiver’s payment stays pending until the issuer confirms it. Live bank transfers require a separate authorized integration.',L+12,B-24,10.6,15,'b',pine)
doc.showPage()

start(2,'Contents',0)
txt(L,92,'Find your way back','g',29,pine)
para(107,'Click a chapter or page title. Use Contents at the foot of any page to return. Source images open the exact lines in the reviewed revision on GitHub.',z=11)
def toc(i,x,y):
    for ch,title,items in pages[i[0]:i[1]]:
        num=pages.index([ch,title,items])+3
        if num==chapters[ch-1][1]:
            y+=10;txt(x,y+10,('%02d   '%ch)+chapters[ch-1][0].upper(),'b',9,rose)
            hit(x,y,245,15,num);y+=21
        z=min(10.2,215/sw(title,'r',1))
        txt(x,y+10,title,'r',z,ink);txt(x+242,y+10,'%02d'%num,'b',9,pine,True)
        hit(x,y-2,246,16,num);y+=16.6
    return y
split=min([i-3 for _,i in chapters if i>3],key=lambda i:abs(i-len(pages)/2))
end=max(toc((0,split),L,150),toc((split,len(pages)),L+269,150))
assert end<=780,('Contents overflow',end)
doc.showPage()

def table(y,lines):
    rows=[s[1:].split('|') for s in lines]
    k=len(rows[0])
    weights={2:[.29,.71],3:[.235,.363,.402],4:[.31,.23,.23,.23],5:[.3,.175,.175,.175,.175]}[k]
    for i,row in enumerate(rows):
        assert len(row)==k,row
        sizes=[10.25 if i else 9.5]*k
        faces=['b' if (not i or j==0) else 'r' for j in range(k)]
        width=[v*B-16 for v in weights]
        height=13.65*max(len(simpleSplit(s,faces[j],sizes[j],width[j])) for j,s in enumerate(row))+12
        box(L,y,B,height,pine if not i else '#EEF5F2' if i%2 else '#F8FAF9')
        x=L
        for j,s in enumerate(row):
            para(y+4,s,x+8,width[j],sizes[j],13.65,faces[j],white if not i else ink)
            x+=weights[j]*B
        y+=height
    return y+12

def content(items):
    y=122
    items=items.copy()
    while items:
        item=items.pop(0);tag=item[0];s=item[1:]
        if tag=='|':
            lines=[item]
            while items and items[0][0]=='|':lines.append(items.pop(0))
            y=table(y,lines)
        elif tag=='@':
            file,lo,hi=s.split()
            label=Path(file).name+'     /     L'+lo+' – '+hi
            box(L,y,B,23,'#183C3A')
            txt(L+10,y+15,label,'b',9.4,white);txt(R-10,y+15,'VIEW SOURCE    >','b',8.5,white,True)
            h=img(tmp/(codekey(item)+'.png'),L,y+23,B,500)
            hit(L,y,B,h+23,snap+path(file)+'#L'+lo+'-L'+hi)
            y+=h+35
        elif tag=='%':
            files,h,cap=s.split('|')
            files=files.split()
            w=(B+10)/len(files)-10
            def imagefile(f):
                return here/f if f.startswith('member-') else root/'docs/design'/f
            h=max(img(imagefile(f),L+(w+10)*j,y,w,float(h)) for j,f in enumerate(files))
            y=para(y+h+6,cap,z=9.5,leading=13,f='t',c=grey)+11
        elif tag=='*':
            txt(L,y+18,s,'b',14,pine);y+=27
        elif tag=='!':
            h=15*len(simpleSplit(s,'b',10.7,B-28))+20
            box(L,y+1,B,h,sage);box(L,y+1,3,h,pine)
            para(y+9,s,L+14,B-28,10.7,15,'b',pine);y+=h+13
        elif tag=='$':
            rows=[s]
            while items and items[0].startswith('$'):rows.append(items.pop(0)[1:])
            z=min(10.35,(B-22)/max(sw(v,'m',1) for v in rows))
            if z<8:print('SMALL',n,z)
            box(L,y,B,17+15*len(rows),'#173435')
            for j,v in enumerate(rows):txt(L+10,y+18+15*j,v,'m',z,'#F2F9EE')
            y+=29+15*len(rows)
        elif tag=='~':
            title,url=s.split('|')
            y=link(y,title,uri(url))
        elif tag=='>':
            cells=s.split('|');w=(B+17)/len(cells)-17
            for j,v in enumerate(cells):
                x=L+(w+17)*j
                box(x,y,w,48,sage if j<len(cells)-1 else pine)
                for a,q in enumerate(v.split('/')):
                    col=white if j==len(cells)-1 else pine
                    z=min((11 if not a else 9.25),(w-8)/sw(q,'b',1))
                    txt(x+(w-sw(q,'b',z))/2,y+19+14*a,q,'b',z,col)
                if j<len(cells)-1:txt(x+w+3,y+29,'→','b',11,rose)
            y+=62
        elif tag=='-':
            a,b=s.split('|',1)
            txt(L,y+11,a,'b',10.75,rose)
            y=para(y,b,L+29,B-29,z=11.05,leading=15.6)+10
        else:y=para(y,item)+10
    return y-10
for num,(ch,title,items) in enumerate(pages,3):
    chapter,first=chapters[ch-1]
    if num==first:
        doc.bookmarkPage('c'+str(ch))
        doc.addOutlineEntry(chapter,'c'+str(ch),level=0,closed=True)
    start(num,title)
    txt(L,68,'%02d    /    '%ch+chapter.upper(),'b',9,rose)
    txt(L,104,title,'g',min(27,B/sw(title,'g',1)),pine)
    y=content(items)
    print(num,int(y),title)
    assert y<=780,('OVERFLOW',num)
    doc.showPage()
doc.save()
