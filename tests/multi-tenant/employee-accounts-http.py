import http.cookiejar,json,urllib.request,urllib.error,os
BASE=os.environ.get('BARSTOCK_TEST_HTTP','http://127.0.0.1:8080/api')
with urllib.request.urlopen(BASE.removesuffix('/api')+'/employee',timeout=15) as page:
    assert page.status==200 and 'text/html' in page.headers.get('Content-Type',''), 'Employee SPA route must load directly'
def client():
    opener=urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()));actor=None
    def call(path,method='GET',body=None,expect=200,headers=None):
        nonlocal actor
        h=dict(headers or {})
        if actor is not None:h.setdefault('X-BarStock-Actor',str(actor))
        if method not in ('GET','HEAD'):
            csrf=call('/auth/csrf');h[csrf['headerName']]=csrf['token']
        data=json.dumps(body).encode() if body is not None else None
        if data is not None:h['Content-Type']='application/json'
        try:
            with opener.open(urllib.request.Request(BASE+path,data=data,headers=h,method=method),timeout=30) as r:code=r.status;raw=r.read()
        except urllib.error.HTTPError as e:code=e.code;raw=e.read()
        assert code==expect,(path,code,expect,raw[:200])
        out=json.loads(raw) if code<400 and raw.startswith((b'{',b'[')) else raw
        if path=='/auth/login' and code==200:actor=out['id']
        return out
    return call
def login(c,login,password,expect=200):return c('/auth/login','POST',{'email':login,'password':password},expect=expect)
def password(c,old,new):c('/auth/password','POST',{'currentPassword':old,'newPassword':new})
master=client();login(master,'master@example.invalid','MasterTest12345');password(master,'MasterTest12345','MasterTestChanged12345')
def company(name,email):
    master('/master/companies','POST',{'name':name,'replyTo':email,'admin':{'name':name,'email':email,'password':'AdminTemp12345','role':'COMPANY_ADMIN'}})
    c=client();login(c,email,'AdminTemp12345');password(c,'AdminTemp12345','AdminFinal12345');return c
ca=company('Workforce Fixture A','workforce-a@example.invalid');cb=company('Workforce Fixture B','workforce-b@example.invalid')
la=ca('/locations','POST',{'name':'Fixture site A','address':'Synthetic address'},201);lb=cb('/locations','POST',{'name':'Fixture site B','address':'Synthetic address'},201)
def create(c,sector,team,loc,name='Synthetic worker',expect=201):return c('/general/employees','POST',{'name':name,'sector':sector,'team':team,'position':'Commi Chef','active':True,'homeLocationId':loc},expect)
create(ca,'KITCHEN','KITCHEN',lb['id'],expect=400)
e=create(ca,'KITCHEN','KITCHEN',la['id']);m=create(ca,'MANAGERS','MANAGER',la['id'],'Synthetic manager');other=create(cb,'FLOOR','FLOOR',lb['id'])
assert e['userId']!=m['userId']
def path(e):return '/admin/employees/'+str(e['id'])+'/account'
account=ca(path(e));assert account['placeholder'] and not account['active'] and account['role']=='EMPLOYEE'
cb(path(e),expect=404);ca(path(other),expect=404)
login(client(),account['login'],'FixtureWrong12345',401)
reason='Synthetic verification'
ca(path(e)+'/role','PUT',{'accountId':account['id'],'role':'COMPANY_ADMIN','reason':reason},400)
ca(path(e)+'/setup','PUT',{'accountId':account['id'],'username':'fixture-cook','temporaryPassword':'EmployeeTemp12345','active':True,'reason':reason})
ca(path(other)+'/link','PUT',{'accountId':other['userId'],'candidateId':account['id'],'reason':reason},404)
emp=client();login(emp,'fixture-cook','EmployeeTemp12345');emp('/employee/me',expect=403);password(emp,'EmployeeTemp12345','EmployeeFinal12345')
assert emp('/employee/me')['location']=='Fixture site A'
for p in ['/general/employees','/general/shifts','/general/managers-notes/locations','/tips/periods','/dashboard','/products','/locations','/admin/users','/master/companies','/future-unlisted']:
    emp(p,expect=403)
emp('/employee/me',headers={'X-BarStock-Workspace':'demo'},expect=403)
manager=ca(path(m));ca(path(m)+'/role','PUT',{'accountId':manager['id'],'role':'COMPANY_ADMIN','reason':reason})
ca(path(m)+'/setup','PUT',{'accountId':manager['id'],'username':'fixture-manager','temporaryPassword':'ManagerTemp12345','active':True,'reason':reason})
mgr=client();login(mgr,'fixture-manager','ManagerTemp12345');password(mgr,'ManagerTemp12345','ManagerFinal12345');assert mgr('/auth/me')['role']=='COMPANY_ADMIN';mgr('/suppliers')
ca(path(m)+'/role','PUT',{'accountId':manager['id'],'role':'EMPLOYEE','reason':reason});mgr('/auth/me',expect=401)
# Deactivating the profile revokes a live employee session; reactivating profile never reactivates identity.
body={'name':'Synthetic worker','sector':'KITCHEN','team':'KITCHEN','position':'Commi Chef','active':False,'homeLocationId':la['id']}
ca('/general/employees/'+str(e['id']),'PUT',body);emp('/auth/me',expect=401);login(client(),'fixture-cook','EmployeeFinal12345',401)
body['active']=True;ca('/general/employees/'+str(e['id']),'PUT',body);assert not ca(path(e))['active']
ca('/admin/users/'+str(account['id'])+'/active','PUT',{'active':True,'reason':reason});login(client(),'fixture-cook','EmployeeFinal12345')
# A second employee cannot bind a foreign user's account. A verified existing own account retains its password.
new=create(ca,'FLOOR','FLOOR',la['id'],'Link fixture')
ca(path(new)+'/link','PUT',{'accountId':new['userId'],'candidateId':other['userId'],'reason':reason},404)
existing=ca('/admin/users','POST',{'name':'Existing synthetic','email':'existing-worker@example.invalid','password':'ExistingTemp12345','role':'USER'})
linked=ca(path(new)+'/link','PUT',{'accountId':new['userId'],'candidateId':existing['id'],'reason':reason});assert linked['id']==existing['id'] and linked['role']=='EMPLOYEE'
old=client();login(old,'existing-worker@example.invalid','ExistingTemp12345');password(old,'ExistingTemp12345','ExistingFinal12345');assert old('/employee/me')['name']=='Link fixture'
print('employee accounts tenant, activation, isolation, role and linkage checks passed')
