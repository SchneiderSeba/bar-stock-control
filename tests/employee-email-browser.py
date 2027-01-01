"""Synthetic Chromium smoke. Serve frontend dist on loopback; no real service or email."""
import os
from urllib.parse import urlparse
from playwright.sync_api import sync_playwright,expect
BASE=os.environ.get('BARSTOCK_PREVIEW_BASE','http://127.0.0.1:49193')
assert urlparse(BASE).hostname in ('127.0.0.1','localhost')
SECRET='SyntheticOneTimeFixture1234567890'
profiles={1:dict(id=1,userId=71,name='Configured Fixture',sector='FLOOR',position='Waiter',team='FLOOR',
    email='contact@example.invalid',active=True,hourlyCost=12),
 2:dict(id=2,userId=72,name='Pending Fixture',sector='MANAGERS',position='Bar Manager',team='MANAGER',
    email=None,active=True,hourlyCost=20)}
accounts={1:dict(id=71,login='old@example.invalid',role='EMPLOYEE',active=True,mustChangePassword=False,placeholder=False,managementEligible=False),
 2:dict(id=72,login='employee-fixture',role='EMPLOYEE',active=False,mustChangePassword=True,placeholder=True,managementEligible=True)}
calls=[];errors=[];remote=[];stale=False
with sync_playwright() as pw:
    browser=pw.chromium.launch(executable_path=os.environ.get('BROWSER_EXECUTABLE') or None,headless=True,args=['--no-sandbox','--disable-dev-shm-usage','--disable-gpu'])
    ctx=browser.new_context()
    page=ctx.new_page()
    page.on('pageerror',lambda e: errors.append(str(e)))
    def route(r):
        req=r.request;u=urlparse(req.url);p=u.path
        if u.netloc!=urlparse(BASE).netloc:remote.append(req.url);return r.abort()
        if not p.startswith('/api/'):return r.continue_()
        def ok(data):return r.fulfill(json=data,status=200)
        if p=='/api/auth/me':return ok(dict(id=42,name='Synthetic Admin',email='admin@example.invalid',role='COMPANY_ADMIN',companyId=1,multiTenant=True,active=True,mustChangePassword=False))
        if p=='/api/auth/config':return ok(dict(multiTenant=True))
        if p=='/api/auth/csrf':return ok(dict(headerName='X-CSRF-TOKEN',token='fixture'))
        assert req.headers.get('x-barstock-actor')=='42'
        if p in ('/api/locations','/api/general/shifts'):return ok([])
        if p=='/api/general/employees/positions':return ok(['Waiter','Bar Manager'])
        if p in [f'/api/general/employees/{id}' for id in profiles]:
            id=int(p.rsplit('/',1)[1])
            if req.method=='GET':return ok(profiles[id])
            assert req.method=='PUT'
            data=req.post_data_json;assert not set(data)&{'accountId','expectedLogin','confirmed','temporaryPassword'}
            profiles[id].update(data);calls.append(('contact',id));return ok(profiles[id])
        if p.startswith('/api/admin/employees/'):
            id=int(p.split('/')[4]);a=accounts[id];e=profiles[id]
            if p.endswith('/account') and req.method=='GET':return ok(a)
            if p.endswith('/account/email') and req.method=='PUT':
                data=req.post_data_json;calls.append(('email',id))
                assert data['accountId']==a['id'] and data['expectedLogin']==a['login'] and data['expectedContactEmail']==e['email']
                assert data['confirmed'] and data['expectedPlaceholder']==a['placeholder'] and data['expectedManagementEligible']==a['managementEligible']
                if stale:return r.fulfill(json={'message':'La ficha o cuenta cambió.'},status=409)
                pending=a['placeholder'];email=data['email'].lower();e['email']=email;a['login']=email;a['placeholder']=False
                result=dict(account=a,contactEmail=email)
                if pending:
                    assert data['active'] is True
                    a.update(role='COMPANY_ADMIN',active=True,mustChangePassword=True)
                    result['temporaryCredentials']=dict(accountId=a['id'],login=email,role=a['role'],active=True,temporaryPassword=SECRET)
                else:assert data['active'] is None
                return ok(result)
        return r.fulfill(json={'message':'Unexpected fixture request'},status=404)
    page.route('**/*',route)
    page.goto(BASE+'/general/employees/1')
    expect(page.get_by_text('old@example.invalid',exact=True)).to_be_visible(timeout=15000)
    page.get_by_role('button',name='Editar ficha').click()
    page.locator('.labor-people input[type=email]').fill('manual-contact@example.invalid')
    page.get_by_role('button',name='Guardar cambios').click()
    expect(page.get_by_text('manual-contact@example.invalid',exact=True)).to_be_visible()
    expect(page.get_by_text('old@example.invalid',exact=True)).to_be_visible()
    assert calls==[('contact',1)]
    page.get_by_role('button',name='Actualizar email de acceso').click()
    expect(page.get_by_label('Nuevo email de acceso')).to_have_value('manual-contact@example.invalid')
    page.get_by_label('Motivo (sin contraseñas)').fill('Verified fixture')
    page.get_by_role('button',name='Confirmar cambio').click()
    assert calls==[('contact',1)]
    page.get_by_label('Verifiqué la identidad y confirmo este email').check()
    stale=True
    page.get_by_role('button',name='Confirmar cambio').click()
    expect(page.get_by_role('alert')).to_contain_text('La ficha o cuenta cambió.')
    assert calls==[('contact',1),('email',1)] and accounts[1]['login']=='old@example.invalid'
    stale=False;page.reload()
    page.get_by_role('button',name='Actualizar email de acceso').click()
    page.get_by_label('Motivo (sin contraseñas)').fill('Verified fixture')
    page.get_by_label('Verifiqué la identidad y confirmo este email').check()
    page.get_by_role('button',name='Confirmar cambio').click()
    expect(page.get_by_text('Email de contacto y acceso actualizados.',exact=False)).to_be_visible()
    assert profiles[1]['email']==accounts[1]['login']=='manual-contact@example.invalid'
    assert page.get_by_role('dialog').count()==0
    page.goto(BASE+'/general/employees/2')
    page.get_by_role('button',name='Configurar acceso con email').click()
    expect(page.get_by_text('Rol inicial: Administrador.',exact=False)).to_be_visible()
    page.get_by_label('Nuevo email de acceso').fill('pending@example.invalid')
    page.get_by_label('Motivo (sin contraseñas)').fill('Verified fixture')
    page.get_by_label('Verifiqué la identidad y confirmo este email').check()
    page.get_by_role('button',name='Confirmar cambio').click()
    dialog=page.get_by_role('dialog')
    expect(dialog).to_be_visible();expect(dialog.get_by_label('Contraseña temporal',exact=True)).to_have_attribute('type','password')
    page.get_by_role('button',name='Mostrar contraseña').click()
    expect(dialog.get_by_label('Contraseña temporal',exact=True)).to_have_value(SECRET)
    assert page.evaluate("(secret)=>![JSON.stringify(localStorage),JSON.stringify(sessionStorage)].some(x=>x.includes(secret))",SECRET)
    page.get_by_role('button',name='Entendido, ir a la ficha').click()
    expect(dialog).to_have_count(0)
    expect(page.get_by_text('pending@example.invalid',exact=True).first).to_be_visible()
    assert SECRET not in page.content()
    page.reload()
    expect(page.get_by_role('button',name='Actualizar email de acceso')).to_be_visible()
    assert page.get_by_role('dialog').count()==0 and SECRET not in page.content()
    assert calls==[('contact',1),('email',1),('email',1),('email',2)] and not errors and not remote
    browser.close()
print('Chromium: contact-only edit, explicit confirmation, stale conflict, email change, one-time dialog and no secret storage PASS')
