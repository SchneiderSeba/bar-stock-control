import http.cookiejar,json,urllib.request,urllib.error
BASE='http://127.0.0.1:8080/api'
def client():
    opener=urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
    actor=None
    def call(path,method='GET',body=None,expect=200,headers=None):
        nonlocal actor
        h=dict(headers or {})
        if actor is not None:h.setdefault("X-BarStock-Actor",str(actor))
        if method not in ('GET','HEAD'):
            csrf=call('/auth/csrf')
            h[csrf['headerName']]=csrf['token']
        data=json.dumps(body).encode() if body is not None else None
        if data is not None:h['Content-Type']='application/json'
        try:
            with opener.open(urllib.request.Request(BASE+path,data=data,headers=h,method=method),timeout=30) as r:
                code=r.status; raw=r.read()
        except urllib.error.HTTPError as e:code=e.code;raw=e.read()
        assert code==expect,(path,code,expect,raw[:500])
        out=json.loads(raw) if code<400 and raw and raw.startswith((b'{',b'[')) else raw
        if path=='/auth/login' and code==200:actor=out['id']
        return out
    return call
master=client()
master('/auth/login','POST',{'email':'master@example.invalid','password':'MasterTest12345'})
master('/auth/password','POST',{'currentPassword':'MasterTest12345','newPassword':'MasterNew12345'})
master('/suppliers',expect=403)
def create_company(name,email):
    return master('/master/companies','POST',{'name':name,'replyTo':email,'admin':{'name':name,'email':email,'password':'Temp123456789','role':'COMPANY_ADMIN'}})
legacy=next(x for x in master('/master/companies') if x['name']=='Legacy fixture')
assert master('/suppliers',headers={'X-BarStock-Company':str(legacy['id']),'X-BarStock-Support-Reason':'Verify restored legacy rows'})[0]['name']=='Legacy supplier'
a=create_company('Company A','a@example.invalid'); b=create_company('Company B','b@example.invalid')
def admin(email):
    c=client(); c('/auth/login','POST',{'email':email,'password':'Temp123456789'})
    c('/suppliers',expect=403)
    c('/auth/password','POST',{'currentPassword':'Temp123456789','newPassword':'New1234567890'})
    return c
ca=admin('a@example.invalid');cb=admin('b@example.invalid')
ca('/auth/register','POST',{'name':'fake','email':'someone@example.invalid','password':'Temp123456789'},expect=403)
ca('/master/companies',expect=403)
ca('/suppliers',headers={'X-BarStock-Actor':'999999'},expect=401)
sa=ca('/suppliers','POST',{'name':'Same supplier'},expect=201)
sb=cb('/suppliers','POST',{'name':'Same supplier'},expect=201)
assert sa['id']!=sb['id']
def product(supplier):
    return {'sku':'SKU-A','name':'Same product','category':'Beer','unit':'bottle','minimumStock':1,'sellingPrice':3,'supplierId':supplier,'active':True,'kegSizeLitres':None,'supplierSkus':[{'supplierId':supplier,'sku':'VENDOR-A'}],'volumeMl':330}
pa=ca('/products','POST',product(sa['id']),expect=201)
pb=cb('/products','POST',product(sb['id']),expect=201)
assert pa['id']!=pb['id']
cb('/products/'+str(pa['id']),expect=404)
cb('/products/'+str(pa['id'])+'/image',expect=404)
cb('/products/'+str(pa['id']),'PUT',product(sb['id']),expect=404)
ca('/suppliers/'+str(sb['id']),'PUT',{'name':'Forbidden'},expect=404)
assert [x['id'] for x in ca('/products')]==[pa['id']]
assert [x['id'] for x in cb('/products')]==[pb['id']]
assert [x['id'] for x in ca('/suppliers')]==[sa['id']]
assert [x['id'] for x in cb('/suppliers')]==[sb['id']]
ca('/suppliers',headers={'X-BarStock-Company':str(b['id'])},expect=403)
assert len(ca('/admin/users'))==1
assert len(cb('/admin/users'))==1
ca('/admin/users','POST',{'name':'Invalid','email':'invalid@example.invalid','password':'Temp123456789','role':'MASTER'},expect=400)
ha={'X-BarStock-Company':str(a['id']),'X-BarStock-Support-Reason':'CI verification'}
hb={'X-BarStock-Company':str(b['id']),'X-BarStock-Support-Reason':'CI verification'}
assert [x['id'] for x in master('/suppliers',headers=ha)]==[sa['id']]
assert [x['id'] for x in master('/suppliers',headers=hb)]==[sb['id']]
master('/suppliers/'+str(sa['id']),'PUT',{'name':'Changed by support'},headers=ha)
assert ca('/suppliers')[0]['name']=='Changed by support'
assert cb('/suppliers')[0]['name']=='Same supplier'
master('/master/companies/'+str(b['id'])+'/active','PUT',{'active':False})
cb('/suppliers',expect=403)
master('/master/companies/'+str(b['id'])+'/active','PUT',{'active':True})
assert cb('/suppliers')[0]['name']=='Same supplier'
h={'X-BarStock-Workspace':'demo'}
ca('/suppliers','POST',{'name':'Demo A'},headers=h,expect=201)
cb('/suppliers','POST',{'name':'Demo B'},headers=h,expect=201)
assert ca('/suppliers',headers=h)[0]['name']=='Demo A'
assert cb('/suppliers',headers=h)[0]['name']=='Demo B'
ca('/admin/test-data','DELETE')
assert ca('/suppliers',headers=h)==[]
assert cb('/suppliers',headers=h)[0]['name']=='Demo B'
assert ca('/suppliers')[0]['name']=='Changed by support'

# Life cycle: account state and credential generation are independent of employee/payroll records.
def sign(c,email,password,expect=200):
    return c('/auth/login','POST',{'email':email,'password':password},expect=expect)
def state(c,id,value,expect=200,headers=None):
    return c('/admin/users/'+str(id)+'/active','PUT',{'active':value,'reason':'CI lifecycle reason'},expect=expect,headers=headers)
def recover(c,id,password,expect=200,headers=None):
    return c('/admin/users/'+str(id)+'/reset-password','POST',{'temporaryPassword':password,'reason':'CI recovery reason'},expect=expect,headers=headers)
def provision(c,name,email,role='USER'):
    return c('/admin/users','POST',{'name':name,'email':email,'role':role,'password':'Temp123456789'})
def change(c,current,new):
    c('/auth/password','POST',{'currentPassword':current,'newPassword':new})

a_id=ca('/auth/me')['id']
b_id=cb('/auth/me')['id']
assert ca('/auth/me')['active'] is True
state(ca,a_id,False,409)                         # no self-deactivation
recover(ca,a_id,'RecoveryPassword123',409)       # no self-reset via admin endpoint
state(master,a_id,False,409,ha)                  # even master cannot disable last active admin
employee=provision(ca,'CI employee','employee-a@example.invalid')
eid=employee['id']
assert employee['active'] is True and employee['mustChangePassword'] is True
assert 'passwordHash' not in employee and 'sessionVersion' not in employee
state(cb,eid,False,404)                           # global ID does not break tenant scope
recover(cb,eid,'RecoveryPassword123',404)
state(master,eid,False,403)                       # master needs explicit tenant and support reason
state(master,eid,False,400,{'X-BarStock-Company':str(a['id'])})
state(master,eid,False,404,hb)                   # support also stays in its selected tenant
state(ca,eid,False,403,{'X-BarStock-Workspace':'demo'})

u1=client();sign(u1,'employee-a@example.invalid','Temp123456789')
u1('/suppliers',expect=403)
change(u1,'Temp123456789','EmployeePass12345')
u2=client();sign(u2,'employee-a@example.invalid','EmployeePass12345')
u1('/suppliers');u2('/suppliers')
state(u1,eid,False,403)                           # regular users may not administer accounts
assert state(ca,eid,False)['active'] is False
u1('/auth/me',expect=401);u2('/suppliers',expect=401)
sign(client(),'employee-a@example.invalid','EmployeePass12345',401)
assert state(ca,eid,True)['active'] is True
u1('/suppliers',expect=401);u2('/suppliers',expect=401) # old cookies cannot revive after reactivation
u3=client();sign(u3,'employee-a@example.invalid','EmployeePass12345')
u4=client();sign(u4,'employee-a@example.invalid','EmployeePass12345')
recover(ca,eid,'EmployeePass12345',400)           # temporary recovery must use a different credential
assert recover(master,eid,'RecoveryPassword123',headers=ha)['mustChangePassword'] is True
u3('/suppliers',expect=401);u4('/auth/me',expect=401)
sign(client(),'employee-a@example.invalid','EmployeePass12345',401)
u5=client();sign(u5,'employee-a@example.invalid','RecoveryPassword123')
u5('/suppliers',expect=403)
temp_peer=client();sign(temp_peer,'employee-a@example.invalid','RecoveryPassword123')
change(u5,'RecoveryPassword123','EmployeeNewPass123')
temp_peer('/auth/me',expect=401)
u5('/suppliers')
assert state(ca,eid,False)['active'] is False
assert recover(ca,eid,'AnotherTempPass123')['active'] is False
sign(client(),'employee-a@example.invalid','AnotherTempPass123',401)
assert state(master,eid,True,headers=ha)['active'] is True
final_user=client(); sign(final_user,'employee-a@example.invalid','AnotherTempPass123')
final_user('/suppliers',expect=403)
change(final_user,'AnotherTempPass123','LastEmployeePass123')
final_user('/suppliers')
assert next(x for x in ca('/admin/users') if x['id']==eid)['active'] is True
assert all(x['id']!=eid for x in cb('/admin/users'))
# Another administrator can be disabled/reactivated without affecting the surviving administrator.
second=provision(ca,'Second administrator','second-admin-a@example.invalid','COMPANY_ADMIN')
second_session=admin('second-admin-a@example.invalid')
state(ca,second['id'],False);second_session('/auth/me',expect=401)
ca('/suppliers')
assert state(master,second['id'],True,headers=ha)['active'] is True
# Concurrent administrator deactivation: serialize tenant decisions and re-read actor under lock.
from concurrent.futures import ThreadPoolExecutor
race=create_company('Company Race','race-a@example.invalid')
ra=admin('race-a@example.invalid')
other=provision(ra,'Second','race-b@example.invalid','COMPANY_ADMIN')
rb=admin('race-b@example.invalid')
ra_id=ra('/auth/me')['id']
def deactivate_other(c,id):
    try:
        state(c,id,False)
        return 'changed'
    except AssertionError as e:
        assert e.args[0][1] in (401,403,409),e
        return 'denied'
with ThreadPoolExecutor(max_workers=2) as pool:
    left=pool.submit(deactivate_other,ra,other['id'])
    right=pool.submit(deactivate_other,rb,ra_id)
    assert sorted([left.result(),right.result()])==['changed','denied']
race_headers={'X-BarStock-Company':str(race['id']),'X-BarStock-Support-Reason':'Concurrent account verification'}
assert sum(x['active'] and x['role']=='COMPANY_ADMIN' for x in master('/admin/users',headers=race_headers))==1
print('Account lifecycle: self/last-admin guard, recovery, two sessions, concurrent admin, scope and audit: OK')

print('Two-company HTTP isolation, master support, provisioning, suspension, demo reset: OK')

# Managers Notes uses location/date scoping, revision checks, and tenant-protected persistence.
from datetime import datetime
from zoneinfo import ZoneInfo
note_day=datetime.now(ZoneInfo('Europe/Dublin')).date().isoformat()
la=ca('/locations','POST',{'name':'Notes A','address':'Synthetic A'},expect=201)['id']
lb=cb('/locations','POST',{'name':'Notes B','address':'Synthetic B'},expect=201)['id']
assert ca('/general/managers-notes/locations') == [{'id':la,'name':'Notes A'}]
assert cb('/general/managers-notes/locations') == [{'id':lb,'name':'Notes B'}]
ma=ca('/general/employees','POST',{'name':'Synthetic Alpha Manager','position':'FOH Supervisor','sector':'MANAGERS','team':'FLOOR','active':True},expect=201)['id']
mb=cb('/general/employees','POST',{'name':'Synthetic Beta Manager','position':'FOH Supervisor','sector':'MANAGERS','team':'KITCHEN','active':True},expect=201)['id']
assert ca('/general/managers-notes/managers')==[{'id':ma,'name':'Synthetic Alpha Manager','initials':'SAM'}]
assert cb('/general/managers-notes/managers')==[{'id':mb,'name':'Synthetic Beta Manager','initials':'SBM'}]
url='/general/managers-notes/'+str(la)+'/'+note_day
body={'revision':0,'sections':[{'key':'OPENING','responsible':'Synthetic manager','notes':[{'id':'dc7a8eda-acdb-4c1f-8ffc-69ea1242a889','text':'Scoped private fixture'}]},{'key':'CLOSING','responsible':'','notes':[]},{'key':'KITCHEN','responsible':'','notes':[]}],'completedTasks':['TILLS'],'taskAssignments':[{'key':'TILLS','managerId':ma}]}
ca(url,'PUT',{**body,'taskAssignments':[{'key':'TILLS','managerId':mb}]},expect=400)
a_note=ca(url,'PUT',body)
assert a_note['revision']==1 and a_note['sections'][0]['notes'][0]['author']=='Company A'
assert ca(url,'PUT',body)['id']==a_note['id']
cb(url,expect=404);cb(url,'PUT',body,expect=404)
master(url,headers=hb,expect=404)
assert master(url,headers=ha)['id']==a_note['id']
b_url='/general/managers-notes/'+str(lb)+'/'+note_day
assert cb(b_url)['id'] is None
ca(url+'/finalize','POST',{'revision':1})
assert ca(url)['state']=='FINALIZED'
ca(url,'PUT',body,expect=409)
# Demo generation and clearing operate on that tenant's demo schema only.
ca('/admin/test-data','POST')
demo_reports=[ca('/general/managers-notes/'+str(l['id'])+'/'+note_day,headers=h) for l in ca('/general/managers-notes/locations',headers=h)]
assert any(r['id'] is not None for r in demo_reports)
ca('/admin/test-data','DELETE')
assert ca('/general/managers-notes/locations',headers=h)==[]
assert ca(url)['state']=='FINALIZED'
print('Managers Notes: tenant and location isolation, revision, finalization and demo isolation: OK')
