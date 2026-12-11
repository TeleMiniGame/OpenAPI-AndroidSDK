"""Loopback-only fixture. Never a production API or real H5 history implementation."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs, quote
from pathlib import Path
import argparse, hashlib, io, json, time
from PIL import Image, ImageDraw

parser=argparse.ArgumentParser()
parser.add_argument('--log',required=True)
parser.add_argument('--port',type=int,default=8766)
args=parser.parse_args()
log=Path(args.log)
log.parent.mkdir(parents=True,exist_ok=True)
base='http://127.0.0.1:8766'
flow_sessions = {}

def record(data):
    data=dict(time=int(time.time()*1000),**data)
    with log.open('a',encoding='utf-8') as f: f.write(json.dumps(data,ensure_ascii=False)+'\n')

def item(game,fail=False):
    image=f'{base}/image/{"fail-" if fail else ""}{game}.png'
    return dict(id=game,link=f'{base}/en/game/{game}',detail=dict(name=f'Fixture {game}',description='Local controlled data',
        icon=image,small_icon=image,big_icon=image,banner=image,flash=image,m_icon='',
        new_game_published_at=int(time.time())-86400*12,orientation='vertical'))

def long_items(slot, request_id):
    # Same data/items/detail/banner_variants shape as the isolated release response.
    # All URLs and credentials are deliberately replaced with loopback fixture values.
    options=slot.removeprefix('local-long-slot').strip('-').split('-')
    count=int(options[0]) if options[0].isdecimal() else 2
    mode=options[1] if len(options)>1 and options[1]=='composited' else 'overlay'
    fault=options[2] if len(options)>2 else 'none'
    if fault=='unknownMode': mode='unknown'
    items=[]
    for index in range(count):
        game=f'game-{index+1}'
        value=item(game)
        value['link']=f'{base}/en/game/{game}?slot_id={quote(slot)}&encoded=a%2Fb#request_id={request_id}'
        value['detail']['m_icon']=base+'/long-badge.png'
        if fault=='badgeMissing': value['detail'].pop('m_icon')
        if fault=='badgeFail': value['detail']['m_icon']=base+'/long-badge-fail.png'
        variants=[]
        for width,height in ((720,90),(746,90),(750,200)):
            if fault=='missing' and index==0: continue
            failed=fault=='bothfail' or (index==0 and (fault=='primaryfail' or (fault=='swap' and width==750)))
            image=f'{base}/long-image/{"fail-" if failed else ""}{game}/{width}x{height}.png?mode={mode}&encoded=a%2Fb&x-oss-process=image/watermark'
            if fault=='emptyURL' and index==0: image=''
            variants.append(dict(width=width,height=height,url=image))
        value['detail']['banner_variants']=variants
        items.append(value)
    return items,mode

def badge_image():
    image=Image.new('RGBA',(200,100),(255,215,0,255))
    draw=ImageDraw.Draw(image)
    draw.line([(30,80),(30,20),(100,65),(170,20),(170,80)],fill='black',width=14)
    return image

class Handler(BaseHTTPRequestHandler):
    def log_message(self,*args): pass
    def send(self,body,mime='application/json',status=200):
        if isinstance(body,str): body=body.encode()
        self.send_response(status); self.send_header('Content-Type',mime); self.send_header('Content-Length',str(len(body))); self.end_headers()
        self.wfile.write(body)
    def signed(self,params):
        params=dict(params,ts=self.headers.get('ts',''))
        if str(params.get('slot_id','')).startswith('local-flow-'):
            params.pop('request_id',None)
        expected=hashlib.sha256(('local-fixture-secret'+'&'.join(f'{k}={params[k]}' for k in sorted(params))).encode()).hexdigest()
        return self.headers.get('sign')==expected
    def do_GET(self):
        url=urlparse(self.path); params={k:v[0] for k,v in parse_qs(url.query,keep_blank_values=True).items()}
        record(dict(kind='request',method='GET',path=self.path))
        if url.path.endswith('/game/slot'):
            slot=params.get('slot_id','')
            record(dict(kind='slot',params=params,signature_valid=self.signed(params),ts_seconds=len(self.headers.get('ts',''))==10))
            request_id=f'fixture-{time.time_ns()}'
            badge_mode='overlay'
            if slot=='local-long-networkfail':
                self.send('{"code":503,"message":"local controlled outage"}',status=503); return
            if slot.startswith('local-flow-'):
                page = int(params.get('page','1'))
                case = slot.removeprefix('local-flow-')
                if page == 1:
                    sequence = flow_sessions.get(slot, (0,''))[0] + 1
                    flow_sessions[slot] = (sequence, request_id)
                else:
                    sequence, request_id = flow_sessions[slot]
                    if params.get('request_id') != request_id:
                        self.send('{"code":400}',status=400); return
                if case == 'fail' or (case == 'refreshfail' and sequence > 1):
                    self.send('{"code":503}',status=503); return
                start = (sequence-1)*20 if case == 'refresh' else 0
                ids = list(range(start+1, start+(4 if case == 'short' else 10)+1))
                total = len(ids)
                if case == 'paging':
                    ids = [1,2,2,3,4,5,6,7,8,8] if page == 1 else [9,10,11]
                    total = 13
                if case == 'imagepaging':
                    ids = list(range(1,11)) if page == 1 else list(range(11,20))
                    total = 19
                if case.startswith('double'):
                    total = {'doublepartial':13, 'doublefirst':6, 'doubleempty':0}.get(case,32)
                    offset = (page-1)*10
                    ids = [100*sequence+n for n in range(offset+1,min(offset+10,total)+1)]
                    if case == 'doubleduplicates' and page in (1,2):
                        ids[-3:] = [ids[0]]*3
                    if case in ('doublelate','doubledetach') and page == 2 and sequence == 1:
                        time.sleep(2.8)
                    if case == 'doublepagefail' and page == 2 and sequence > 1:
                        self.send('{"code":503}',status=503); return
                if case == 'empty':
                    ids = []; total = 0
                items = []
                for n in ids:
                    game = item(f'game-{n}')
                    game['detail']['icon'] = f'{base}/flow-icon/{n}.png'
                    if case == 'imagefail' or (case == 'imagepaging' and page == 1):
                        game['detail']['icon'] = f'{base}/image/fail-game-{n}.png'
                    game['link'] += f'?slot_id={slot}#request_id={request_id}'
                    items.append(game)
                data=dict(total=total,items=items,request_id=request_id,m_icon_mode='overlay')
                self.send(json.dumps(dict(code=200,data=data))); return
            if slot.startswith('local-long-slot'):
                items,badge_mode=long_items(slot,request_id)
            elif slot.startswith('local-new'):
                suffix = slot.removeprefix('local-new-')
                count = int(suffix) if suffix.isdecimal() else 4
                items=[item(f'game-{i+1}','fail' in slot and i<2) for i in range(count)]
            elif slot=='local-history':
                items=[item(x.strip()) for x in params.get('app_ids','').split(',') if x.strip()]
            elif slot == 'local-three-titles':
                items = [item(f'game-{n}') for n in (1, 2, 3)]
                for entry, name in zip(items, ('Orbit Run', 'Pocket Garden', 'Clockwork Islands: The Long Voyage')):
                    entry['detail']['name'] = name
                # Primary flash, failed flash with banner fallback, and an icon-only response.
                items[1]['detail']['flash'] = base + '/image/fail-game-2.png'
                items[2]['detail'].update(flash='', banner='')
            elif slot=='local-old': items=[item('game-1'),item('game-2')]
            else: items=[item(f'game-{i+1}') for i in range(20)]
            data=dict(total=len(items),items=items,request_id=request_id,m_icon_mode=badge_mode)
            if slot=='local-history': data.update(hall_url=base+'/',history_url=base+'/en/recetlyplayed')
            self.send(json.dumps(dict(code=200,message='success',data=data)))
        elif url.path=='/long-badge-fail.png':
            self.send('local badge unavailable','text/plain',404)
        elif url.path=='/long-badge.png':
            out=io.BytesIO(); badge_image().save(out,format='PNG'); self.send(out.getvalue(),'image/png')
        elif url.path.startswith('/long-image/'):
            if '/fail-' in url.path:
                self.send('local controlled image failure','text/plain',404); return
            width,height=map(int,url.path.rsplit('/',1)[-1].removesuffix('.png').split('x'))
            index=int(url.path.split('game-')[-1].split('/')[0])
            im=Image.new('RGB',(width,height),(30,95,165) if index==1 else (125,55,150))
            draw=ImageDraw.Draw(im)
            draw.rectangle((0,0,width-1,height-1),outline='white',width=2)
            draw.text((20,height//2),f'LOCAL GAME {index} {width}x{height}',fill='white')
            if params.get('mode')=='composited':
                badge_width=round(width*0.0403)
                badge=badge_image().resize((badge_width,round(badge_width/2)),Image.Resampling.LANCZOS)
                im.paste(badge,(width-badge.width,height-badge.height),badge)
            out=io.BytesIO(); im.save(out,format='PNG'); self.send(out.getvalue(),'image/png')
        elif url.path.startswith('/flow-icon/'):
            n = int(url.path.rsplit('/',1)[1].split('.')[0])
            image = Image.new('RGB',(256,256),((n*47)%176+40,(n*127)%176+40,(n*79)%176+40))
            ImageDraw.Draw(image).text((92,124),f'GAME {n}',fill='black')
            out=io.BytesIO(); image.save(out, format='PNG'); self.send(out.getvalue(),'image/png')
        elif url.path.startswith('/image/'):
            if 'fail-' in url.path:
                self.send('missing','text/plain',404); return
            idx=int(url.path.split('game-')[-1].split('.')[0])
            im=Image.new('RGB',(600,400),((idx*43)%180+40,(idx*67)%180+40,(idx*31)%180+40))
            d=ImageDraw.Draw(im); d.rounded_rectangle((60,60,540,340),30,outline='white',width=10)
            d.text((230,180),f'FIXTURE GAME {idx}',fill='white')
            out=io.BytesIO(); im.save(out,format='PNG'); self.send(out.getvalue(),'image/png')
        else:
            record(dict(kind='page',path=self.path))
            # Fragments are not sent in HTTP. This debug page reports its final location to loopback only.
            if url.path=='/opened':
                self.send('{"code":200}'); return
            self.send('<html><body style="background:white;color:black"><h1>LOCAL FIXTURE</h1><p>'+url.path+'</p><p>Not a real H5 history integration.</p>'
                '<p id="location"></p><script>document.getElementById("location").textContent=location.href;'
                'fetch("/opened?url="+encodeURIComponent(location.href));</script></body></html>','text/html')
    def do_POST(self):
        payload=self.rfile.read(int(self.headers.get('Content-Length','0'))).decode()
        try: params=json.loads(payload)
        except ValueError: params={}
        record(dict(kind='event',path=self.path,params=params,signature_valid=self.signed(params)))
        if 'eventfail' in str(params.get('slot_id','')):
            self.send('{"code":503,"message":"local event outage"}',status=503); return
        self.send('{"code":200,"message":"success"}')

ThreadingHTTPServer(('127.0.0.1',args.port),Handler).serve_forever()
