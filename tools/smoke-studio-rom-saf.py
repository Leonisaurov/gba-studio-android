#!/usr/bin/env python3
"""Studio's actual launch and stock Android SAF; disposable API35 AVD only."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import shlex
import struct
import subprocess
import tempfile
import time
import xml.etree.ElementTree as ET
import zlib

APP='studio.gba.app.romqa'
MAIN=APP+'/studio.gba.app.MainActivity'
EDITOR=APP+'/app.gbafangame.editor.EditorActivity'
DOCS={'com.android.documentsui','com.google.android.documentsui'}
TITLE='STUDIO QA'
CODE='SQA1'
FIXTURE='studio-authored-saf-fixture.gba'
DOWNLOAD='/sdcard/Download'
FIXTURE_HELPER='studio.gba.saffixture/studio.gba.saffixture.StageFixture'


def cartridge():
    # Original authored instructions; no cartridge assets copied. This is a
    # header/ROM-inspection fixture, not a physical-cart boot witness.
    rom=bytearray(512)
    rom[0xa0:0xac]=TITLE.encode().ljust(12,b'\x00')
    rom[0xac:0xb0]=CODE.encode()
    rom[0xb2]=0x96
    rom[0xbd]=(-sum(rom[0xa0:0xbd])-0x19)&255
    struct.pack_into('<III',rom,0,0xe3a0002a,0xe2800001,0xeafffffe) # MOV r0,#42; ADD r0,#1; loop
    return bytes(rom)


def ascii_fold(s):
    return (s or '').strip().casefold()


def visible(n):
    m=re.fullmatch(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]',n.get('bounds',''))
    if not m:return None
    x,y,r,b=map(int,m.groups())
    return (x,y,r,b) if 0<=x<r<=400 and 0<=y<b<=720 else None


def activity_owner(raw):
    found=set(re.findall(r'(?m)^\s*topResumedActivity\s*=\s*ActivityRecord\{[^{}\r\n]*?\bu0 ([^\s}]+)',raw))
    if len(found)!=1:return None,None
    part=found.pop().split('/',1)
    return (part[0],part[1]) if len(part)==2 else (None,None)


def focused(raw):
    rows=re.findall(r'(?m)^\s*mCurrentFocus\s*=\s*([^\r\n]+)$',raw)
    result=set()
    for row in rows:
        if row.strip()=='null':continue
        owner=re.search(r'\bu0 ([A-Za-z0-9_.]+)/',row)
        result.add(owner[1] if owner else 'unknown-window')
    return result


def snapshot_owner(root,acts,wm,want):
    owner,component=activity_owner(acts)
    current=root.find('./node')
    if owner not in want or current is None or current.get('package')!=owner:return None
    window=focused(wm)
    if window and window!={owner}:return None
    return owner,component


def unique(tree,owner,predicate):
    nodes=[n for n in tree.iter('node') if n.get('package')==owner and visible(n) and predicate(n)]
    return nodes[0] if len(nodes)==1 else None


def label_for(text, *, button=False):
    return lambda n:(ascii_fold(n.get('text'))==ascii_fold(text) and
                     (not button or (n.get('clickable')=='true' and n.get('enabled')=='true')))


def bps_replay(base,patch):
    if patch[:4]!=b'BPS1' or len(patch)<19:raise AssertionError('not a BPS file')
    src,tgt,seal=struct.unpack('<III',patch[-12:])
    assert zlib.crc32(base)==src and zlib.crc32(patch[:-4])==seal
    at,end=4,len(patch)-12
    def number():
        nonlocal at
        value,scale=0,1
        for _ in range(6):
            assert at<end
            b=patch[at]
            at+=1
            value+=(b&127)*scale
            if b&128:return value
            scale*=128;value+=scale
        raise AssertionError('BPS integer exceeds harness limit')
    assert number()==len(base)
    target_size=number()
    assert 192<=target_size<=32*1024*1024 and number()==0
    out=bytearray()
    while at<end:
        token=number();mode,n=token&3,(token>>2)+1
        assert len(out)+n<=target_size
        if mode==0:
            assert len(out)+n<=len(base)
            out.extend(base[len(out):len(out)+n])
        elif mode==1:
            assert at+n<=end
            out.extend(patch[at:at+n]);at+=n
        else:
            raise AssertionError('Unexpected command from the current Studio exporter')
    assert len(out)==target_size and zlib.crc32(out)==tgt
    return bytes(out)


def media_witness(text,expected):
    checks=re.findall(r'(?m)^(?:INSTRUMENTATION_RESULT: stream=)?STUDIO_AUTHORED_DOWNLOAD_OK (\d+) ([a-f0-9]{64})\r?$',text)
    return checks==[('512',expected)] and bool(re.search(r'(?m)^INSTRUMENTATION_CODE: -1\r?$',text))


class Device:
    def __init__(self,adb,serial):
        self.cmd=[adb,'-s',serial]
    def run(self,*args,seconds=12):
        return subprocess.check_output(self.cmd+list(args),text=True,timeout=seconds).strip()
    def shell(self,*args,seconds=12):
        return self.run('shell',*args,seconds=seconds)
    def ui(self,want):
        path='/data/local/tmp/studio-saf-ui.xml'
        self.shell('rm','-f',path)
        self.shell('uiautomator','dump',path,seconds=12)
        tree=ET.fromstring(self.shell('cat',path,seconds=8))
        acts=self.shell('dumpsys','activity','activities',seconds=8)
        wins=self.shell('dumpsys','window','displays',seconds=8)
        # Refuse to infer ownership from a stale visible node alone.
        auth=snapshot_owner(tree,acts,wins,want)
        return (tree,*auth) if auth else (None,None,None)
    def wait(self,test,description,seconds=34):
        deadline=time.monotonic()+seconds
        while time.monotonic()<deadline:
            try:
                result=test()
                if result is not None and result is not False:return result
            except (subprocess.SubprocessError,ET.ParseError):
                pass
            time.sleep(.3)
        raise AssertionError(description)
    def tap(self,node):
        x,y,r,b=visible(node)
        self.shell('input','tap',str((x+r)//2),str((y+b)//2))
    def app(self,label,*,click=False,scroll=False,component=None,seconds=32):
        def find():
            tree,owner,current=self.ui({APP})
            if owner is None or (component and current!=component):return None
            n=unique(tree,owner,label_for(label,button=click))
            if n is None and scroll:
                panes=[p for p in tree.iter('node') if p.get('package')==owner and
                       p.get('class')=='android.widget.ScrollView' and p.get('scrollable')=='true' and visible(p)]
                if len(panes)==1:
                    x,y,r,b=visible(panes[0]);at=x+min(16,(r-x)//2)
                    if b-y>150:
                        self.shell('input','swipe',str(at),str(y+(b-y)*8//10),str(at),str(y+(b-y)*3//10),'300')
            return n
        value=self.wait(find,'Studio did not show expected owned control: '+label,seconds)
        if click:self.tap(value)
        return value
    def pick_download(self,name=None):
        def check_file():
            tree,owner,_=self.ui(DOCS)
            if owner is None:return None
            if name:
                file=unique(tree,owner,lambda n:n.get('text')==name and n.get('enabled')=='true')
                if file is not None:return ('file',file)
            root=unique(tree,owner,lambda n:n.get('resource-id')=='android:id/title' and
                        ascii_fold(n.get('text')) in ('downloads','descargas') and n.get('enabled')=='true')
            if root is not None:return ('root',root)
            drawer=unique(tree,owner,lambda n:ascii_fold(n.get('content-desc')) in
                ('show roots','mostrar raíces','open navigation drawer','abrir panel de navegación') and
                n.get('enabled')=='true')
            return ('drawer',drawer) if drawer is not None else None
        def open_root():
            kind,node=self.wait(check_file,'Expected DocumentsUI picker or Downloads root')
            if kind=='drawer':
                self.tap(node)
                return self.wait(lambda:(r if (r:=check_file()) and r[0]!='drawer' else None),
                                 'DocumentsUI did not expose Downloads after opening the roots drawer')
            return kind,node
        kind,node=open_root()
        self.tap(node)
        if kind!='file' and name:
            selected=self.wait(lambda:(r[1] if (r:=check_file()) and r[0]=='file' else None),
                               'Stock Downloads did not expose the authored fixture')
            self.tap(selected)
    def save_download(self,suffix):
        self.pick_download()
        def save():
            tree,owner,_=self.ui(DOCS)
            if owner is None:return None
            filename=unique(tree,owner,lambda n:n.get('class')=='android.widget.EditText' and
                            (n.get('resource-id')=='android:id/title' or n.get('resource-id','').endswith(':id/display_name')) and
                            n.get('text','').endswith(suffix))
            if filename is None:return None
            return unique(tree,owner,lambda n:(n.get('resource-id')=='android:id/button1' or
                          n.get('resource-id','') in {p+':id/button_save' for p in DOCS}) and
                          ascii_fold(n.get('text')) in ('save','guardar') and
                          n.get('enabled')=='true' and n.get('clickable')=='true')
        n=self.wait(save,'Exact owned DocumentsUI Save/name not visible on API35')
        self.tap(n)
    def authored_download(self,mode,initial):
        assert mode in ('write','verify')
        outcome=self.shell('am','instrument','-w','-r','-e','mode',mode,FIXTURE_HELPER,seconds=30)
        assert media_witness(outcome,initial),'Ordinary MediaStore Downloads staging/readback was not verified'
    def downloads(self,suffix):
        return {x for x in self.shell('ls','-1',DOWNLOAD).splitlines() if x.endswith(suffix)}
    def fresh_export(self,before,suffix,local,valid):
        def get():
            files=self.downloads(suffix)-before
            if not files:return None
            if len(files)!=1:raise AssertionError('unexpected extra output files')
            name=files.pop()
            if not re.fullmatch(r'[A-Za-z0-9._ ()-]{1,80}',name):
                raise AssertionError('unexpected synthetic export name')
            remote=DOWNLOAD+'/'+name
            n=int(self.shell('stat','-c','%s',shlex.quote(remote)))
            if not 20<n<=32*1024*1024+4096:return None
            self.run('pull',remote,str(local),seconds=18)
            data=local.read_bytes()
            return data if len(data)==n and valid(data) else None
        return self.wait(get,'No complete synthetic output visible in Downloads',seconds=65)


def header_valid(rom):
    return len(rom)>=192 and rom[0xb2]==0x96 and (sum(rom[0xa0:0xbe])+0x19)%256==0


def test_unknown(d,initial):
    d.app('Abrir ROM (.gba)',click=True)
    d.pick_download(FIXTURE)
    d.app(TITLE+' · Esta edición o revisión de la ROM aún no es editable',
          component='app.gbafangame.editor.EditorActivity')
    tree,owner,_=d.ui({APP})
    assert owner==APP
    assert not any(n.get('package')==APP and n.get('enabled')=='true' and n.get('text') in
                   ('Exportar parche BPS','Ver mapa de estructura') for n in tree.iter('node'))
    d.app('Ver código ARM/Thumb',click=True)
    d.app('Código de la ROM')
    def listing():
        tree,owner,_=d.ui({APP})
        if owner is None:return None
        return unique(tree,owner,lambda n:'08000000' in n.get('text','') and
                      re.search(r'08000000\s+MOV\s+R0,',n.get('text',''),re.I) is not None)
    d.wait(listing,'ARM viewer did not display the authored entry instruction')
    d.app('Cerrar',click=True)
    d.app('‹  GBA Studio',click=True)
    d.authored_download('verify',initial)
    print('PASS real Studio launcher -> Android SAF -> unknown valid ROM -> ARM listing; input unchanged',flush=True)


def test_project(d,work,base,initial):
    d.app('＋  Crear juego vacío',click=True)
    d.app('ROM',click=True)
    rom_before=d.downloads('.gba')
    d.app('Exportar ROM  ·  .gba',click=True,scroll=True)
    # This blank project is the same path used by the normal ROM export.
    d.save_download('.gba')
    compiled=d.fresh_export(rom_before,'.gba',work/'compiled.gba',
                            lambda data:len(data)==4*1024*1024 and header_valid(data) and data[0xac:0xb0]==b'GBAS')
    before=d.downloads('.bps')
    d.app('Exportar BPS con una ROM base',click=True,scroll=True)
    d.pick_download(FIXTURE)
    d.app('Confirmar ROM base')
    def confirm():
        tree,owner,_=d.ui({APP})
        if owner is None:return None
        return unique(tree,owner,lambda n:n.get('text','').startswith(TITLE+' · '+CODE+' · Rev. 0'))
    d.wait(confirm,'Selected BPS base title/code/revision did not match the authored file')
    d.app('Compilar parche',click=True)
    d.save_download('.bps')
    def verified_patch(data):
        try:return bps_replay(base,data)==compiled
        except AssertionError:return False
    d.fresh_export(before,'.bps',work/'result.bps',verified_patch)
    d.authored_download('verify',initial)
    print('PASS Android Studio Exportar BPS; independent replay is byte-exact vs standalone compiled ROM',flush=True)


def run(args):
    if os.getenv('RUNNER_ENVIRONMENT')!='github-hosted' or args.serial!='emulator-5558' or not args.disposable_avd:
        raise AssertionError('Only the explicitly disposable CI emulator is accepted')
    d=Device(args.adb,args.serial)
    assert d.shell('getprop','ro.kernel.qemu')=='1' and d.shell('getprop','ro.build.version.sdk')=='35'
    assert d.shell('getprop','sys.boot_completed')=='1' and d.shell('am','get-current-user')=='0'
    assert d.shell('am','get-started-user-state','0')=='RUNNING_UNLOCKED'
    assert d.shell('id','-u')=='2000'
    assert not d.shell('pm','list','packages',APP)
    d.shell('svc','wifi','disable')
    d.shell('svc','data','disable')
    d.shell('wm','size','400x720')
    d.shell('wm','density','160')
    d.shell('input','keyevent','224')
    d.shell('wm','dismiss-keyguard')
    with tempfile.TemporaryDirectory(prefix='studio-saf-') as tmp:
        work=Path(tmp);data=cartridge();rom=work/FIXTURE;rom.write_bytes(data)
        initial=hashlib.sha256(data).hexdigest()
        assert not d.shell('pm','list','packages','studio.gba.saffixture')
        assert 'Success' in d.run('install','--no-streaming',str(args.fixture_apk),seconds=70)
        d.authored_download('write',initial)
        print('PASS stock MediaStore Downloads published and re-read the exact 512-byte authored fixture',flush=True)
        assert 'Success' in d.run('install','--no-streaming',str(args.apk),seconds=90)
        assert 'Status: ok' in d.shell('am','start','-W','-n',MAIN,seconds=30)
        test_unknown(d,initial)
        if args.project_bps:test_project(d,work,data,initial)


def self_test():
    rom=cartridge()
    assert header_valid(rom) and rom[0xac:0xb0]==CODE.encode()
    assert struct.unpack_from('<I',rom)[0]==0xe3a0002a
    sha=hashlib.sha256(rom).hexdigest()
    record='STUDIO_AUTHORED_DOWNLOAD_OK 512 '+sha
    assert media_witness('INSTRUMENTATION_RESULT: stream='+record+'\nINSTRUMENTATION_CODE: -1',sha)
    assert media_witness(record+'\nINSTRUMENTATION_CODE: -1',sha)
    assert not media_witness(record+'\nINSTRUMENTATION_CODE: 0',sha)
    assert not media_witness(record.replace('512','511')+'\nINSTRUMENTATION_CODE: -1',sha)
    assert not media_witness(record+'\n'+record+'\nINSTRUMENTATION_CODE: -1',sha)
    t=ET.fromstring(f'<hierarchy><node package="{APP}" text="Abrir ROM (.gba)" bounds="[4,6][390,94]"/></hierarchy>')
    exact=f'topResumedActivity=ActivityRecord{{1122 u0 {MAIN} t3}}'
    assert snapshot_owner(t,exact,'mCurrentFocus=null',{APP})==(APP,'studio.gba.app.MainActivity')
    assert not snapshot_owner(t,exact,'mCurrentFocus=Window{aa u0 com.android.documentsui/.PickActivity}',{APP})
    assert not snapshot_owner(t,exact.replace('topResumedActivity','LastPausedActivity'),'',{APP})
    assert unique(t,APP,label_for('Abrir ROM (.gba)')) is not None
    assert unique(t,APP,label_for('Abrir ROM (.gba)',button=True)) is None
    # Authored all-literal BPS, decoded independently from Studio Java.
    def v(n):
        data=bytearray()
        while n>=128:
            data.append(n&127);n=(n>>7)-1
        data.append(n|128);return bytes(data)
    raw=b'BPS1'+v(len(rom))+v(len(rom))+v(0)+v((len(rom)-1)*4+1)+rom
    with_crcs=raw+struct.pack('<II',zlib.crc32(rom),zlib.crc32(rom))
    patch=with_crcs+struct.pack('<I',zlib.crc32(with_crcs))
    assert bps_replay(rom,patch)==rom
    for bad in (patch[:-1],patch[:-1]+bytes([patch[-1]^1])):
        try:bps_replay(rom,bad)
        except AssertionError:pass
        else:raise AssertionError('damaged patch was accepted')
    print('PASS authored fixture, owned-window and independent BPS positive/negative controls; no Android execution')


if __name__=='__main__':
    p=argparse.ArgumentParser()
    p.add_argument('--adb',default='adb')
    p.add_argument('--serial')
    p.add_argument('--apk',type=Path)
    p.add_argument('--fixture-apk',type=Path)
    p.add_argument('--disposable-avd',action='store_true')
    p.add_argument('--project-bps',action='store_true')
    p.add_argument('--self-test',action='store_true')
    args=p.parse_args()
    if args.self_test:self_test()
    else:run(args)
