"""Optional synthetic Chromium smoke: serve frontend dist on loopback and run
BROWSER_EXECUTABLE=/path/to/chromium python tests/managers-preview-browser.py.
No credentials, production URLs, mutations or external requests.
"""
import os, re, hashlib
from pathlib import Path
from urllib.parse import urlparse, parse_qs
from playwright.sync_api import sync_playwright, expect
BASE=os.environ.get('BARSTOCK_PREVIEW_BASE','http://127.0.0.1:49192')
assert urlparse(BASE).hostname in ('127.0.0.1','localhost')
def fakepdf():
    contents=[b'0.1 0.6 0.4 rg 20 780 555 42 re f BT /F1 23 Tf 1 1 1 rg 35 795 Td (MANAGERS NOTES SYNTHETIC PAGE 1) Tj ET BT /F1 18 Tf 0 0 0 rg 35 720 Td (Total sales: EUR 6265.77) Tj ET',
              b'0.1 0.4 0.6 rg 20 780 555 42 re f BT /F1 23 Tf 1 1 1 rg 35 795 Td (MANAGERS NOTES SYNTHETIC PAGE 2) Tj ET']
    objects=[b'<< /Type /Catalog /Pages 2 0 R >>',b'<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 2 >>',
      b'<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 5 0 R >> >> /Contents 6 0 R >>',
      b'<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 5 0 R >> >> /Contents 7 0 R >>',
      b'<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>']+[b'<< /Length '+str(len(s)).encode()+b' >>\nstream\n'+s+b'\nendstream' for s in contents]
    pdf=b'%PDF-1.4\n'; offsets=[]
    for i,ob in enumerate(objects,1):
        offsets.append(len(pdf));pdf+=str(i).encode()+b' 0 obj\n'+ob+b'\nendobj\n'
    xref=len(pdf);pdf+=b'xref\n0 8\n0000000000 65535 f \n'+b''.join(f'{o:010d} 00000 n \n'.encode() for o in offsets)+f'trailer\n<< /Size 8 /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n'.encode()
    return pdf
PDF=Path(os.environ['BARSTOCK_PREVIEW_PDF']).read_bytes() if os.environ.get('BARSTOCK_PREVIEW_PDF') else fakepdf()
with sync_playwright() as pw:
    browser=pw.chromium.launch(executable_path=os.environ.get('BROWSER_EXECUTABLE') or None,headless=True,args=['--no-sandbox','--disable-dev-shm-usage','--disable-gpu'])
    for mobile in (True,False):
        ctx=browser.new_context(viewport={'width':390,'height':844} if mobile else {'width':1500,'height':900},
          is_mobile=mobile,has_touch=mobile,device_scale_factor=2 if mobile else 1,accept_downloads=True,timezone_id='Europe/Dublin')
        page=ctx.new_page();failures=[];pdf_reads=[];errors=[];remote=[];mutations=[];broken=False;hold_pdf=False;held=[]
        page.on('pageerror',lambda e:errors.append(str(e)))
        page.on('console',lambda msg:print('CONSOLE', msg.type, msg.text) if msg.type in ('warning','error') else None)
        def route(r):
            global broken,hold_pdf
            req=r.request;u=urlparse(req.url);p=u.path; q=parse_qs(u.query)
            if u.netloc!=urlparse(BASE).netloc: remote.append(req.url);return r.abort()
            if not p.startswith('/api/'):return r.continue_()
            if req.method!='GET':mutations.append((req.method,p));return r.abort()
            def ok(data):return r.fulfill(json=data,status=200)
            if p=='/api/auth/me':return ok(dict(id=42,name='Synthetic Admin',email='admin@example.invalid',role='COMPANY_ADMIN',companyId=1,multiTenant=True,active=True,mustChangePassword=False))
            if p=='/api/auth/config':return ok(dict(multiTenant=True))
            if p=='/api/general/managers-notes/locations':return ok([dict(id=1,name='Synthetic Pub')])
            if p=='/api/general/managers-notes/managers' or p=='/api/tips/employees':return ok([])
            if p=='/api/general/managers-notes':return ok(dict(locationId=1,startDate=q['startDate'][0],today='2100-01-01',days=[]))
            if p.endswith('/toast/1/period'):return ok([])
            if p.endswith('/toast/1/sales'):return ok(dict(date=q['date'][0],priorDate='2025-12-28',state='FINAL',todayFood=2088.94,todayTotal=6265.77,priorFood=1700,priorTotal=5000,updatedAt='2026-12-31T12:00:00Z',pendingChecks=0,carriedChecks=0,configured=False,canRefresh=False,canConfigure=False,busy=False,approvedEmpty=False,approvedPriorEmpty=False))
            m=re.fullmatch(r'/api/general/managers-notes/1/(\d{4}-\d{2}-\d{2})(/mail(?:/pdf)?)?',p)
            if m:
                date=m.group(1);suffix=m.group(2);h=hashlib.sha256(date.encode()).hexdigest()
                if suffix=='/mail/pdf':
                    assert q['fingerprint']==[h] and req.headers.get('x-barstock-actor')=='42'
                    pdf_reads.append(date)
                    if hold_pdf:held.append(r);return
                    return r.fulfill(status=200,content_type='application/pdf',body=b'%PDF-invalid' if broken else PDF)
                if suffix=='/mail':return ok(dict(reportId=10,reportRevision=2,reportState='FINALIZED',fingerprint=h,salesState='FINAL',filename='Managers-Notes-'+date+'.pdf',subject='Fixture report',pdfAvailable=True,canManage=True,canSend=True,sendDisabledReason=None,deliveryLookupAllowed=False,configRevision=1,recipients=['fixture@example.invalid'],deliveries=[]))
                return ok(dict(id=10,locationId=1,locationName='Synthetic Pub',date=date,revision=2,state='FINALIZED',sections=[dict(key=k,responsible='Synthetic Manager',notes=[]) for k in ('OPENING','CLOSING','KITCHEN')],checklist=[],finalizedBy='Synthetic Manager',finalizedAt='2026-12-31T12:00:00Z'))
            failures.append(p);return r.fulfill(status=404,json=dict(message='Synthetic unexpected path'))
        page.route('**/*',route)
        page.goto(BASE+'/general/managers-notes')
        preview=page.get_by_role('button',name='Vista previa del informe')
        confirm=page.locator('.managers-mail-confirm input')
        button=page.get_by_role('button',name='Enviar reporte por email')
        expect(preview).to_be_enabled(timeout=15000)
        expect(confirm).to_be_disabled();expect(button).to_be_disabled()
        preview.click()
        img=page.locator('.managers-mail-page-image')
        expect(img).to_be_visible(timeout=30000)
        page.wait_for_function('document.querySelector(".managers-mail-page-image")?.naturalWidth > 1000')
        first=img.get_attribute('src')
        assert first.startswith('blob:') and page.locator('.managers-mail-preview iframe').count()==0
        assert page.evaluate('''async () => {const e=document.querySelector('.managers-mail-page-image');const r=await fetch(e.src);const b=new Uint8Array(await r.arrayBuffer());return r.headers.get('content-type')==='image/png'&&b[0]===137&&b[1]===80&&b.length>3000&&e.getBoundingClientRect().width<=innerWidth}''')
        expect(confirm).to_be_enabled();expect(button).to_be_disabled()
        expect(page.get_by_text('Página 1 de 2',exact=True)).to_be_visible()
        confirm.check();expect(button).to_be_enabled()
        page.get_by_role('button',name='Siguiente',exact=True).click()
        expect(page.get_by_text('Página 2 de 2',exact=True)).to_be_visible(timeout=30000)
        expect(confirm).not_to_be_checked()
        page.wait_for_function('document.querySelector(".managers-mail-page-image")?.naturalWidth > 1000')
        second=img.get_attribute('src');assert second!=first
        assert len(pdf_reads)==1, pdf_reads
        assert page.evaluate('''async url=>{try{await fetch(url);return false}catch{return true}}''',first), 'First PNG URL not revoked'
        with page.expect_download() as download:
            page.get_by_role('link',name='Descargar PDF').click()
        assert download.value.path().read_bytes()==PDF
        if os.environ.get('BARSTOCK_PREVIEW_SAMPLE_DIR'):
            out=Path(os.environ['BARSTOCK_PREVIEW_SAMPLE_DIR']);out.mkdir(parents=True,exist_ok=True)
            page.get_by_role('button',name='Anterior',exact=True).click()
            expect(page.get_by_text('Página 1 de 2',exact=True)).to_be_visible(timeout=30000)
            img.screenshot(path=str(out/('preview-mobile.png' if mobile else 'preview-desktop.png')))
        pdfurl=page.get_by_role('link',name='Descargar PDF').get_attribute('href')
        page.get_by_role('button',name='Cerrar vista previa').click()
        expect(img).to_have_count(0);expect(confirm).to_be_disabled()
        assert page.evaluate('''async url=>{try{await fetch(url);return false}catch{return true}}''',pdfurl), 'PDF URL not revoked'
        broken=True;preview.click()
        expect(page.get_by_text('No se pudo generar la imagen del informe.',exact=False)).to_be_visible(timeout=30000)
        expect(page.get_by_role('link',name='Descargar PDF')).to_be_visible()
        expect(confirm).to_be_disabled();expect(button).to_be_disabled()
        broken=False
        preview.click();expect(img).to_be_visible(timeout=30000)
        date=page.get_by_label('Ir a fecha')
        selected=date.input_value()
        current_img=img.get_attribute('src')
        page.evaluate('''d => window.dispatchEvent(new CustomEvent('barstock:managers-sales-updated',{detail:{locationId:1,date:d}}))''',selected)
        expect(img).to_have_count(0);expect(preview).to_be_enabled(timeout=15000)
        expect(confirm).to_be_disabled()
        assert page.evaluate('''async url=>{try{await fetch(url);return false}catch{return true}}''',current_img)
        hold_pdf=True;preview.click()
        page.wait_for_timeout(150)
        assert held and pdf_reads[-1]==selected
        date.fill('2026-12-20')
        hold_pdf=False
        expect(img).to_have_count(0)
        expect(preview).to_be_enabled(timeout=15000)
        expect(confirm).to_be_disabled()
        # A late response from the previous day cannot restore its old image.
        for r in held:
            try:r.fulfill(status=200,content_type='application/pdf',body=PDF)
            except Exception:pass
        page.wait_for_timeout(250)
        expect(img).to_have_count(0)
        expect(page.get_by_role('link',name='Descargar PDF')).to_have_count(0)
        assert not errors,errors
        assert not failures,failures
        assert not remote,remote
        assert not mutations,mutations
        print(('mobile' if mobile else 'desktop')+' PASS: image, two pages, download identical, revocation, corruption, navigation, no external traffic/mutations')
        ctx.close()
    browser.close()
